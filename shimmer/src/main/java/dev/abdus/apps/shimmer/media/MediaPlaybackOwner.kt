package dev.abdus.apps.shimmer.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class MediaFrameState { PREPARING, VIDEO, STILL, ENDED, WAITING_NEXT, WAITING_LOOP, FALLBACK_ERROR, FALLBACK_HDR, FALLBACK_BUSY, FALLBACK_TIMEOUT }

/** One renderer's control plane. GL never waits for its main-looper player or vice versa. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MediaPlaybackOwner(
    context: Context,
    private val requestRender: () -> Unit,
    private val audioEligible: Boolean = false,
    private val wallpaperTarget: dev.abdus.apps.shimmer.p10.WallpaperTarget = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME,
    private val formalPlayback: Boolean = audioEligible,
    private val queuePreview: Boolean = false,
    private val playerFactory: (Context, androidx.media3.datasource.DataSource.Factory) -> Player = { app, source ->
        ExoPlayer.Builder(app).setLooper(Looper.getMainLooper())
            .setMediaSourceFactory(DefaultMediaSourceFactory(source)).build()
    },
) {
    private val app = context.applicationContext
    private val allowed = AtomicBoolean(true)
    private val soundVisible = AtomicBoolean(false)
    private val sessions = ConcurrentHashMap.newKeySet<Session>()
    private val restartPolicy = MediaRestartPolicy()
    // Main-looper only. Identity is the presentation asset, never its URI. Weak references avoid retaining bitmaps.
    private data class PlayRun(val asset: java.lang.ref.WeakReference<Any>, val clip: MediaClip,
        val config: Any, var completed: Int = 0)
    private val playRuns = mutableListOf<PlayRun>()
    private fun playRun(asset: Any, clip: MediaClip, config: Any): PlayRun {
        playRuns.removeAll { it.asset.get() == null || it.asset.get() === asset && (it.clip != clip || it.config != config) }
        return playRuns.firstOrNull { it.asset.get() === asset && it.clip == clip && it.config == config }
            ?: PlayRun(java.lang.ref.WeakReference(asset), clip, config).also {
                if (playRuns.size >= 8) playRuns.removeAt(0)
                playRuns.add(it)
            }
    }
    companion object {
        const val START_TIMEOUT_MS = 8_000L
        private val main = Handler(Looper.getMainLooper())
        private val budget = MediaDecoderBudget(2)
        private val waiting = LinkedHashSet<Session>()
        private val owners = Collections.newSetFromMap(WeakHashMap<MediaPlaybackOwner, Boolean>())
        private val transientPermits = Semaphore(2)
        private var transientHolds = 0
        // Main looper only. A consumed foreground frame establishes the audible candidate.
        private val audioCandidates = LinkedHashSet<Session>()
        private val audioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        private fun reconcileAudio() {
            val selected = audioCandidates.lastOrNull { it.canPlaySound() }
            // Mute and abandon focus first, so a crossfade or two visible engines cannot overlap audio.
            audioCandidates.filter { it !== selected }.forEach { it.applySound(false) }
            selected?.applySound(true)
        }
        /** Poster/thumbnail decoding yields continuous decoders; all app video leases stay <= 2. */
        suspend fun <T> withTransientDecoder(block: suspend () -> T): T = transientPermits.withPermit {
            val lease = Any()
            var held = false
            var acquired = false
            try {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    transientHolds++
                    held = true
                    synchronized(owners) { owners.toList() }.forEach { owner ->
                        owner.sessions.forEach { it.visibilityChanged() }
                    }
                    check(budget.acquire(lease)) { "Transient video decoder budget exhausted" }
                    acquired = true
                }
                withContext(Dispatchers.IO) { block() }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (acquired) budget.release(lease)
                    if (held) transientHolds--
                    if (held && transientHolds == 0) synchronized(owners) { owners.toList() }.forEach { owner ->
                        owner.sessions.forEach { it.visibilityChanged() }
                    }
                }
            }
        }
        fun settingsChanged() { onMain { synchronized(owners) { owners.toList() }.forEach { owner ->
            owner.sessions.forEach { it.updateMode() }
        }; reconcileAudio() } }
        private fun onMain(block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
        }
        private fun released(session: Session) {
            budget.release(session)
            waiting.remove(session)
            waiting.toList().forEach { it.reconcile() }
        }
    }
    init { synchronized(owners) { owners.add(this) } }
    fun setAllowed(value: Boolean) {
        allowed.set(value)
        soundVisible.set(value)
        onMain { sessions.forEach { it.visibilityChanged() }; reconcileAudio() }
    }
    fun observeKeyguard(locked: Boolean) { onMain {
        val restart = MediaPreferences.restartSettings(app, wallpaperTarget)
        if (restartPolicy.observe(locked, restart.enabled && restart.onLock, restart.enabled && restart.onUnlock)) {
            sessions.forEach { it.restartFromBeginning() }
        }
    } }
    fun open(clip: MediaClip, surface: Surface, playbackAsset: Any = Any()): Session = Session(clip, surface, playbackAsset).also {
        sessions.add(it)
        onMain { it.updateMode() }
    }

    inner class Session internal constructor(val clip: MediaClip, private val surface: Surface, private val playbackAsset: Any) {
        @Volatile var state: MediaFrameState = MediaFrameState.PREPARING
            private set
        @Volatile var mode: MotionMode = MotionMode.LOOP
            private set
        @Volatile var videoAspect: Float = if (clip.videoHeight > 0) clip.videoWidth.toFloat() / clip.videoHeight else 0f
            private set
        @Volatile var outputGeneration: Long = 0
            private set
        @Volatile var producerReady: Boolean = false
            private set
        @Volatile var transientlyPaused: Boolean = false
            private set
        @Volatile var resumeFrameHeld: Boolean = false
            private set
        private val closed = AtomicBoolean(false)
        private var player: Player? = null
        private var position = 0L
        private var hasFrame = false
        private var advanceOnEnd = false
        private var playCount = 0
        private var run: PlayRun? = null
        private fun nativeRepeat(): Int = if (loopSettings.choice == dev.abdus.apps.shimmer.p5.TransitionChoice.NONE &&
            (playCount == 0 || (run?.completed ?: 0) + 1 < playCount)) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        private var loopSettings = dev.abdus.apps.shimmer.p5.TransitionSettings(choice = dev.abdus.apps.shimmer.p5.TransitionChoice.NONE)
        @Volatile private var endProof: (() -> Boolean)? = null
        private var hasAudioTrack = false
        private var soundApplied = false
        private val soundFocus = WallpaperSoundFocus(app) { audible ->
            player?.volume = if (audible && soundApplied && canPlaySound()) 1f else 0f
        }
        internal fun canPlaySound(): Boolean = audioEligible && allowed.get() && !closed.get() && soundVisible.get() &&
            player != null && hasFrame && hasAudioTrack && MediaSoundService.isReady && mode != MotionMode.STILL && MediaPreferences.soundEnabled(app, clip.kind, wallpaperTarget) &&
            MediaPreferences.itemSoundEnabled(app, clip.uri, wallpaperTarget)
        internal fun applySound(enabled: Boolean) {
            val instance = player ?: return
            if (soundApplied == enabled) return
            if (!enabled) soundFocus.stop()
            instance.trackSelectionParameters = instance.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !enabled).build()
            instance.setAudioAttributes(audioAttributes, false)
            soundApplied = enabled
            if (enabled) soundFocus.start()
        }
        private val timeout = Runnable {
            if (!closed.get() && allowed.get() && !hasFrame && player != null) {
                state = MediaFrameState.FALLBACK_TIMEOUT
                transientlyPaused = false
                releasePlayer()
                requestRender()
            }
        }
        internal fun updateMode() {
            if (closed.get()) return
            val base = if (queuePreview) MotionMode.LOOP else MediaPreferences.playbackMode(app, clip.kind, wallpaperTarget)
            val count = if (queuePreview) 0 else MediaPreferences.playbackCount(app, clip.kind, wallpaperTarget)
            val advance = base != MotionMode.STILL && count > 0 && MediaPreferences.advanceOnEnd(app, clip.kind, wallpaperTarget)
            val next = base
            val nextLoop = if (formalPlayback && next == MotionMode.LOOP)
                MediaLoopPreferences.load(app, clip.kind, wallpaperTarget) else
                dev.abdus.apps.shimmer.p5.TransitionSettings(choice = dev.abdus.apps.shimmer.p5.TransitionChoice.NONE)
            val changed = next != mode || count != playCount || advance != advanceOnEnd || loopSettings != nextLoop
            run = playRun(playbackAsset, clip, listOf(next, count, advance, nextLoop))
            playCount = count
            loopSettings = nextLoop
            advanceOnEnd = advance
            mode = next
            if (changed) {
                resumeFrameHeld = false
                position = 0
                hasFrame = false
                releasePlayer(savePosition = false)
                state = MediaFrameState.PREPARING
            }
            if (next == MotionMode.STILL) {
                transientlyPaused = false
                state = MediaFrameState.STILL
                releasePlayer()
                requestRender()
            } else if (count > 0 && (run?.completed ?: 0) >= count) {
                // EGL recreation may reopen the same presentation after it has finished.
                // Do not silently add another play while awaiting a queued next-item request.
                state = if (advance) MediaFrameState.WAITING_NEXT else MediaFrameState.ENDED
                if (endProof?.invoke() != true && advance) {
                    val generation = outputGeneration
                    endProof = { !closed.get() && state == MediaFrameState.WAITING_NEXT && outputGeneration == generation }
                }
                requestRender()
            } else {
                reconcile()
                if (state in setOf(MediaFrameState.WAITING_NEXT, MediaFrameState.WAITING_LOOP)) requestRender()
            }
        }
        internal fun visibilityChanged() {
            if (!allowed.get() || transientHolds > 0) {
                resumeFrameHeld = mode != MotionMode.STILL && (hasFrame || resumeFrameHeld)
                transientlyPaused = allowed.get() && transientHolds > 0 && mode != MotionMode.STILL &&
                    (state == MediaFrameState.VIDEO || transientlyPaused)
                releasePlayer(); waiting.remove(this)
            }
            else {
                if (state.name.startsWith("FALLBACK_")) { state = MediaFrameState.PREPARING; hasFrame = false }
                updateMode()
            }
        }
        internal fun restartFromBeginning() {
            if (closed.get() || mode == MotionMode.STILL) return
            if (playCount > 0 && (run?.completed ?: 0) >= playCount) return
            resumeFrameHeld = false
            releasePlayer(savePosition = false)
            position = 0L
            hasFrame = false
            transientlyPaused = false
            state = MediaFrameState.PREPARING
            reconcile() // Retains zero position while hidden; never bypasses the decode budget.
            requestRender()
        }
        internal fun reconcile() {
            if (closed.get() || !allowed.get() || transientHolds > 0 || mode == MotionMode.STILL || state in setOf(MediaFrameState.ENDED, MediaFrameState.WAITING_NEXT, MediaFrameState.WAITING_LOOP)) return
            if (clip.hdr && !queuePreview) { state = MediaFrameState.FALLBACK_HDR; requestRender(); return }
            if (player != null || state in setOf(MediaFrameState.FALLBACK_ERROR, MediaFrameState.FALLBACK_TIMEOUT)) return
            if (!budget.acquire(this)) {
                state = MediaFrameState.FALLBACK_BUSY
                waiting.add(this)
                requestRender()
                return
            }
            waiting.remove(this)
            state = MediaFrameState.PREPARING
            hasFrame = false
            hasAudioTrack = false
            outputGeneration++
            producerReady = false
            try {
                val factory = DefaultDataSource.Factory(app)
                val dataSource = androidx.media3.datasource.DataSource.Factory {
                    val source = factory.createDataSource()
                    clip.range?.let { ClipDataSource(source, it) } ?: source
                }
                val instance = playerFactory(app, dataSource)
                player = instance
                instance.trackSelectionParameters = instance.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                instance.repeatMode = nativeRepeat()
                instance.volume = 0f
                soundApplied = false
                instance.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (player !== instance || closed.get() || reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
                        if (playCount > 0) {
                            run?.let { it.completed = (it.completed + 1).coerceAtMost(playCount) }
                            // This repeat has entered the next play; disable repetition before its final end.
                            instance.repeatMode = nativeRepeat()
                        }
                    }
                    override fun onRenderedFirstFrame() {
                        if (player !== instance || closed.get() || !allowed.get()) return
                        producerReady = true
                        transientlyPaused = false
                        requestRender()
                    }
                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                        if (player !== instance || closed.get()) return
                        val audio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
                        if (hasAudioTrack != audio) { hasAudioTrack = audio; reconcileAudio() }
                        val hdr = tracks.groups.any { group ->
                            group.type == C.TRACK_TYPE_VIDEO && (0 until group.length).any { index ->
                                group.isTrackSelected(index) && group.getTrackFormat(index).colorInfo?.colorTransfer in
                                    setOf(C.COLOR_TRANSFER_HLG, C.COLOR_TRANSFER_ST2084)
                            }
                        }
                        if (hdr && !queuePreview) {
                            transientlyPaused = false
                            state = MediaFrameState.FALLBACK_HDR
                            releasePlayer()
                            requestRender()
                        }
                    }
                    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                        if (player === instance && videoSize.width > 0 && videoSize.height > 0) {
                            videoAspect = videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio / videoSize.height
                            if (queuePreview) requestRender()
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        if (player !== instance || closed.get()) return
                        state = MediaFrameState.FALLBACK_ERROR
                        transientlyPaused = false
                        releasePlayer()
                        requestRender()
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (player !== instance || closed.get()) return
                        if (playbackState == Player.STATE_ENDED && (playCount > 0 || loopSettings.choice != dev.abdus.apps.shimmer.p5.TransitionChoice.NONE)) {
                            if (playCount > 0) run?.let { it.completed = (it.completed + 1).coerceAtMost(playCount) }
                            val repeatAgain = playCount == 0 || (run?.completed ?: 0) < playCount
                            transientlyPaused = false
                            // Hold the last consumed GPU frame while the current formal engine advances.
                            resumeFrameHeld = (advanceOnEnd || repeatAgain) && hasFrame
                            state = when {
                                repeatAgain -> MediaFrameState.WAITING_LOOP
                                advanceOnEnd -> MediaFrameState.WAITING_NEXT
                                else -> MediaFrameState.ENDED
                            }
                            releasePlayer(savePosition = false)
                            val generation = outputGeneration
                            endProof = { !closed.get() && state in setOf(MediaFrameState.WAITING_NEXT, MediaFrameState.WAITING_LOOP) && outputGeneration == generation }
                            requestRender()
                        }
                    }
                })
                instance.setVideoSurface(surface)
                val item = MediaItem.Builder().setUri(clip.uri)
                if (clip.range != null) item.setMimeType(MimeTypes.VIDEO_MP4)
                instance.setMediaItem(item.build())
                instance.seekTo(position)
                instance.prepare()
                instance.playWhenReady = true
                main.postDelayed(timeout, START_TIMEOUT_MS)
            } catch (_: RuntimeException) {
                state = MediaFrameState.FALLBACK_ERROR
                transientlyPaused = false
                releasePlayer()
                requestRender()
            }
        }
        /** A decoder callback is insufficient. The surface consumer confirms the frame. */
        fun frameConsumed(generation: Long = outputGeneration) { onMain {
            if (!closed.get() && allowed.get() && mode != MotionMode.STILL && player != null &&
                producerReady && generation == outputGeneration) {
                val firstConsumed = !hasFrame
                hasFrame = true; state = MediaFrameState.VIDEO; main.removeCallbacks(timeout)
                resumeFrameHeld = false
                if (firstConsumed) {
                    audioCandidates.remove(this); audioCandidates.add(this)
                    reconcileAudio()
                }
            }
        } }
        /** Proof expires on close, mode change or decoder restart, including the same URI. */
        fun completionProof(): (() -> Boolean)? = endProof?.takeIf { it() }
        fun close(afterDetach: () -> Unit = {}) {
            if (!closed.compareAndSet(false, true)) { onMain(afterDetach); return }
            sessions.remove(this)
            onMain {
                waiting.remove(this)
                try { releasePlayer() } finally { afterDetach() }
            }
        }
        private fun releasePlayer(savePosition: Boolean = true) {
            main.removeCallbacks(timeout)
            val old = player
            applySound(false)
            audioCandidates.remove(this)
            player = null
            reconcileAudio()
            producerReady = false
            if (old != null) outputGeneration++
            if (old != null) {
                try {
                    if (savePosition) position = old.currentPosition.coerceAtLeast(0)
                    old.clearVideoSurface(surface)
                } finally { try { old.release() } finally { released(this) } }
            } else released(this)
        }
    }
}
