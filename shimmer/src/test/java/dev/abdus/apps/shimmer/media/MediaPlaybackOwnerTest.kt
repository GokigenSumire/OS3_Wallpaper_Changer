package dev.abdus.apps.shimmer.media

import android.content.Context
import android.os.Looper
import android.view.Surface
import android.graphics.SurfaceTexture
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionParameters
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MediaPlaybackOwnerTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val sessions = mutableListOf<MediaPlaybackOwner.Session>()
    private val surfaces = mutableListOf<Surface>()
    private val textures = mutableListOf<SurfaceTexture>()
    private val players = mutableListOf<Fake>()
    private var renders = 0
    private var soundService: org.robolectric.android.controller.ServiceController<MediaSoundService>? = null
    private fun owner(audio: Boolean = false, visible: Boolean = true, target: dev.abdus.apps.shimmer.p10.WallpaperTarget = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME, formal: Boolean = audio, queuePreview: Boolean = false) = MediaPlaybackOwner(context, { renders++ }, audio, target, formal, queuePreview) { _, _ -> Fake().also(players::add).proxy }
        .also {
            if (audio && soundService == null) {
                soundService = org.robolectric.Robolectric.buildService(MediaSoundService::class.java).create().startCommand(0, 1)
            }
            if (visible) it.setAllowed(true)
        }
    private fun open(owner: MediaPlaybackOwner, motion: Boolean = false, hdr: Boolean = false, asset: Any = Any()): MediaPlaybackOwner.Session {
        val surface = Surface(SurfaceTexture(0).also(textures::add)).also(surfaces::add)
        return owner.open(MediaClip("content://tests/original", if (motion) MediaKind.MOTION_PHOTO else MediaKind.VIDEO, hdr = hdr), surface, asset).also(sessions::add)
    }
    @Test fun desktopModeChangeMustNotChangeTheLiveLockPlayer() {
        val desktop = open(owner())
        val lock = open(owner(target = dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK))
        shadowOf(Looper.getMainLooper()).idle()
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.STILL)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(MotionMode.STILL, desktop.mode)
        assertEquals(MotionMode.LOOP, lock.mode)
    }
    @Test fun queuePreviewLoopsSilentlyEvenWhenWallpaperIsStaticAndReleasesOnClose() {
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.STILL)
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val wallpaper = open(owner())
        val preview = open(owner(queuePreview = true))
        val player = players.single()
        player.firstFrame()
        preview.frameConsumed()
        assertEquals(MediaFrameState.STILL, wallpaper.state)
        assertEquals(MediaFrameState.VIDEO, preview.state)
        assertEquals(Player.REPEAT_MODE_ONE, player.repeat)
        assertTrue(player.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(0f, player.volume, 0f)
        assertNull(preview.completionProof())
        preview.close()
        assertTrue(player.released)
    }
    @Test fun lockModeChangeDoesNotReleaseOrRestartTheDesktopDecoder() {
        val desktop = open(owner())
        val lock = open(owner(target = dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK))
        shadowOf(Looper.getMainLooper()).idle()
        val desktopPlayer = players.first()
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.STILL, dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(MotionMode.LOOP, desktop.mode)
        assertFalse(desktopPlayer.released)
        assertEquals(MotionMode.STILL, lock.mode)
    }
    @Before fun resetMode() {
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.LOOP)
        dev.abdus.apps.shimmer.p10.WallpaperTarget.values().forEach { target ->
            listOf(MediaKind.MOTION_PHOTO, MediaKind.VIDEO).forEach {
                MediaPreferences.setAdvanceOnEnd(context, it, target, false)
                MediaLoopPreferences.save(context, it, target, dev.abdus.apps.shimmer.p5.TransitionSettings(choice = dev.abdus.apps.shimmer.p5.TransitionChoice.NONE))
            }
        }
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, false)
        MediaPreferences.setSoundEnabled(context, MediaKind.MOTION_PHOTO, false)
        MediaPreferences.setMotionMode(context, MotionMode.LOOP)
        MediaPreferences.setRestartOnLock(context, false)
        MediaPreferences.setRestartOnUnlock(context, false)
    }
    @Test fun perItemMuteAppliesImmediatelyWithoutRestartAndCannotOverrideGlobalMute() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val session = open(owner(audio = true)); val p = players.single()
        p.firstFrame(); session.frameConsumed(); p.position = 900
        MediaPreferences.setItemSoundEnabled(context, "content://tests/original", target, false)
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(0f, p.volume, 0f)
        MediaPreferences.setItemSoundEnabled(context, "content://tests/original", target, true)
        assertFalse(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(1, players.size)
        assertEquals(900L, p.position)
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, false)
        MediaPreferences.setItemSoundEnabled(context, "content://tests/original", target, true)
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
    }
    @Test fun itemMuteIsScopedToExactUriAndWallpaperTarget() {
        val home = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true, dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK)
        MediaPreferences.setItemSoundEnabled(context, "content://tests/original", home, false)
        val session = open(owner(audio = true, target = dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK))
        val p = players.single(); p.firstFrame(); session.frameConsumed()
        assertFalse(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        MediaPreferences.setItemSoundEnabled(context, "content://tests/other", dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK, false)
        assertFalse(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
    }
    @Test fun soundSwitchEnablesConsumedVisibleVideoAndMutesWithoutRestartingIt() {
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val session = open(owner(audio = true)); val p = players.single()
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        p.firstFrame(); session.frameConsumed()
        assertFalse(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, false)
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(0f, p.volume, 0f)
        assertEquals(1, players.size)
        assertEquals(MediaFrameState.VIDEO, session.state)
    }
    @Test fun silentVideoNeverClaimsAudioFocus() {
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val session = open(owner(audio = true)); val p = players.single()
        p.firstFrame(audio = false); session.frameConsumed()
        assertEquals(MediaFrameState.VIDEO, session.state)
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(0f, p.volume, 0f)
        val manager = context.getSystemService(android.media.AudioManager::class.java)
        assertNull(shadowOf(manager).lastAudioFocusRequest)
    }
    @Test fun creationBeforeFirstVisibilityCannotEmitSound() {
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val owner = owner(audio = true, visible = false)
        val session = open(owner); val p = players.single()
        p.firstFrame(); session.frameConsumed()
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        owner.setAllowed(true)
        assertFalse(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
    }
    @Test fun previewStaysMutedWithBothSoundSwitchesOn() {
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        MediaPreferences.setSoundEnabled(context, MediaKind.MOTION_PHOTO, true)
        val session = open(owner()); players.single().firstFrame(); session.frameConsumed()
        assertTrue(players.single().parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(0f, players.single().volume, 0f)
    }
    @Test fun onlyLatestConsumedWallpaperCanHaveAudioAndHideReleasesIt() {
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val home = owner(audio = true); val a = open(home)
        players[0].firstFrame(); a.frameConsumed()
        val lock = owner(audio = true); val b = open(lock)
        players[1].firstFrame(); b.frameConsumed()
        assertTrue(players[0].parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertFalse(players[1].parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        lock.setAllowed(false); home.setAllowed(false)
        assertTrue(players.all { it.released && it.volume == 0f })
    }
    @Test fun motionSoundIsIndependentAndStillModeReleasesItsPlayer() {
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        val session = open(owner(audio = true), motion = true)
        val p = players.single(); p.firstFrame(); session.frameConsumed()
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        MediaPreferences.setSoundEnabled(context, MediaKind.MOTION_PHOTO, true)
        assertFalse(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        MediaPreferences.setMotionMode(context, MotionMode.STILL)
        assertTrue(p.released)
        assertEquals(0f, p.volume, 0f)
        assertEquals(MediaFrameState.STILL, session.state)
    }
    @Test fun videoHasIndependentOnceStillAndLoopModes() {
        val session = open(owner()); val loop = players.single()
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.STILL)
        assertTrue(loop.released); assertEquals(MediaFrameState.STILL, session.state)
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.ONCE)
        assertEquals(Player.REPEAT_MODE_OFF, players.last().repeat)
        players.last().ended()
        assertEquals(MediaFrameState.ENDED, session.state); assertTrue(players.last().released)
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.LOOP)
        assertEquals(Player.REPEAT_MODE_ONE, players.last().repeat)
        assertEquals(MotionMode.LOOP, MediaPreferences.motionMode(context))
    }
    @Test fun advanceAfterFinitePlaybackRetainsConsumedFrameAtTheEnd() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.ONCE)
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, target, true)
        val owner = owner(); val session = open(owner); val p = players.single()
        assertEquals(Player.REPEAT_MODE_OFF, p.repeat)
        p.firstFrame(); session.frameConsumed(); p.ended()
        assertEquals(MediaFrameState.WAITING_NEXT, session.state)
        assertTrue(p.released); assertTrue(session.resumeFrameHeld)
        val proof = session.completionProof()!!; assertTrue(proof())
        p.ended(); session.frameConsumed()
        owner.setAllowed(false); owner.setAllowed(true)
        assertEquals(1, players.size)
        assertEquals(MediaFrameState.WAITING_NEXT, session.state)
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, target, false)
        assertFalse(proof())
        assertEquals(2, players.size); assertEquals(Player.REPEAT_MODE_OFF, players.last().repeat)
    }
    @Test fun completionAppliesToMotionPhotosButNeverOverridesStillModeOrOtherTarget() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.MOTION_PHOTO, target, true)
        MediaPreferences.setMotionMode(context, MotionMode.STILL, target)
        val owner = owner(target = target); val session = open(owner, motion = true)
        assertTrue(players.isEmpty()); assertEquals(MediaFrameState.STILL, session.state)
        MediaPreferences.setMotionMode(context, MotionMode.ONCE, target)
        assertEquals(Player.REPEAT_MODE_OFF, players.last().repeat)
        players.last().firstFrame(); session.frameConsumed(); players.last().ended()
        assertEquals(MediaFrameState.WAITING_NEXT, session.state)
        open(owner())
        assertEquals(Player.REPEAT_MODE_ONE, players.last().repeat)
    }
    @Test fun failedAndClosedPlaybackCannotBecomeCompleted() {
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME, true)
        val session = open(owner()); val p = players.single()
        p.fail(); p.ended()
        assertEquals(MediaFrameState.FALLBACK_ERROR, session.state)
        session.close(); p.ended()
        assertEquals(MediaFrameState.FALLBACK_ERROR, session.state)
    }
    @Test fun loopTransitionRetainsAFrameAndIssuesOneStableProofPerSession() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaLoopPreferences.save(context, MediaKind.VIDEO, target, dev.abdus.apps.shimmer.p5.TransitionSettings())
        val session = open(owner(formal = true)); val p = players.single()
        assertEquals(Player.REPEAT_MODE_OFF, p.repeat)
        p.firstFrame(); session.frameConsumed(); p.ended()
        assertEquals(MediaFrameState.WAITING_LOOP, session.state)
        assertTrue(session.resumeFrameHeld)
        val proof = session.completionProof()!!; assertSame(proof, session.completionProof()); assertTrue(proof())
        session.close(); assertFalse(proof())
    }
    @Test fun previewNativeLoopIsUnaffectedByFormalLoopEffects() {
        MediaLoopPreferences.save(context, MediaKind.VIDEO, dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME, dev.abdus.apps.shimmer.p5.TransitionSettings())
        open(owner(formal = false))
        assertEquals(Player.REPEAT_MODE_ONE, players.single().repeat)
    }
    @Test fun nextItemAndStillModesTakePriorityOverLoopEffects() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaLoopPreferences.save(context, MediaKind.MOTION_PHOTO, target, dev.abdus.apps.shimmer.p5.TransitionSettings())
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.MOTION_PHOTO, target, true)
        MediaPreferences.setMotionMode(context, MotionMode.ONCE)
        val session = open(owner(formal = true), motion = true); val p = players.single()
        p.firstFrame(); session.frameConsumed(); p.ended()
        assertEquals(MediaFrameState.WAITING_NEXT, session.state)
        val proof = session.completionProof()!!
        MediaPreferences.setMotionMode(context, MotionMode.STILL)
        assertFalse(proof()); assertNull(session.completionProof()); assertEquals(MediaFrameState.STILL, session.state)
    }
    @Test fun oncePlaybackDoesNotBecomeALoopWithLoopEffectsSelected() {
        MediaLoopPreferences.save(context, MediaKind.VIDEO, dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME, dev.abdus.apps.shimmer.p5.TransitionSettings())
        MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, MotionMode.ONCE)
        val session = open(owner(formal = true)); players.single().ended()
        assertEquals(MediaFrameState.ENDED, session.state); assertNull(session.completionProof())
    }
    @Test fun finiteNativeRepeatsStopAfterExactlyThreeTotalPlaysWithoutRecreatingDecoder() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 3)
        val session = open(owner()); val p = players.single()
        p.firstFrame(); session.frameConsumed()
        p.repeatEvent(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        p.repeatEvent(); assertEquals(Player.REPEAT_MODE_ONE, p.repeat)
        assertEquals(MediaFrameState.VIDEO, session.state); assertNull(session.completionProof())
        p.repeatEvent(); assertEquals(Player.REPEAT_MODE_OFF, p.repeat)
        assertFalse(p.released); assertEquals(1, players.size)
        p.ended(); assertEquals(MediaFrameState.ENDED, session.state); assertTrue(p.released)
        assertNull(session.completionProof())
    }
    @Test fun finitePlaysAdvanceOnlyAfterLastPlayAndOnlyForSelectedTarget() {
        val home = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaPreferences.setPlaybackCount(context, MediaKind.MOTION_PHOTO, 2)
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.MOTION_PHOTO, home, true)
        val a = open(owner(target = home), motion = true); val first = players.last()
        first.firstFrame(); a.frameConsumed(); first.repeatEvent()
        assertNull(a.completionProof()); first.ended()
        assertEquals(MediaFrameState.WAITING_NEXT, a.state); assertNotNull(a.completionProof())
        MediaPreferences.setPlaybackCount(context, MediaKind.MOTION_PHOTO, 2, dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK)
        val b = open(owner(target = dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK), motion = true)
        players.last().repeatEvent(); players.last().ended()
        assertEquals(MediaFrameState.ENDED, b.state)
    }
    @Test fun unlimitedNeverAdvancesEvenWithCompletionSwitchEnabled() {
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME, true)
        val a = open(owner()); val p = players.single(); p.firstFrame(); a.frameConsumed()
        repeat(5) { p.repeatEvent() }
        assertEquals(Player.REPEAT_MODE_ONE, p.repeat); assertNull(a.completionProof())
        assertEquals(MediaFrameState.VIDEO, a.state); assertFalse(p.released)
    }
    @Test fun finiteLoopTransitionsRetainCountAcrossSessionsOfSamePresentationAsset() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 3)
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, target, true)
        MediaLoopPreferences.save(context, MediaKind.VIDEO, target, dev.abdus.apps.shimmer.p5.TransitionSettings())
        val owner = owner(formal = true); val asset = Any()
        repeat(3) { index ->
            val s = open(owner, asset = asset); val p = players.last()
            assertEquals(Player.REPEAT_MODE_OFF, p.repeat)
            p.firstFrame(); s.frameConsumed(); p.ended()
            assertEquals(if (index == 2) MediaFrameState.WAITING_NEXT else MediaFrameState.WAITING_LOOP, s.state)
            val proof = s.completionProof()!!; assertTrue(proof()); s.close(); assertFalse(proof())
        }
        assertEquals(3, players.size)
    }
    @Test fun unlimitedLoopEffectsStillLoopWithCompletionSwitchEnabled() {
        val target = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, target, true)
        MediaLoopPreferences.save(context, MediaKind.VIDEO, target, dev.abdus.apps.shimmer.p5.TransitionSettings())
        val s = open(owner(formal = true)); players.single().ended()
        assertEquals(MediaFrameState.WAITING_LOOP, s.state)
    }
    @Test fun finiteCountSurvivesVisibilitySoundAndRestartOfTheCurrentPlay() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 3)
        val owner = owner(); val s = open(owner); val p = players.single()
        p.firstFrame(); s.frameConsumed(); p.repeatEvent(); p.position = 800
        MediaPreferences.setSoundEnabled(context, MediaKind.VIDEO, true)
        assertEquals(1, players.size)
        owner.setAllowed(false); p.repeatEvent(); owner.setAllowed(true)
        val resumed = players.last(); assertEquals(800L, resumed.seek)
        resumed.firstFrame(); s.frameConsumed(); resumed.repeatEvent()
        assertEquals(Player.REPEAT_MODE_OFF, resumed.repeat)
        s.restartFromBeginning(); val restarted = players.last()
        assertEquals(0L, restarted.seek); assertEquals(Player.REPEAT_MODE_OFF, restarted.repeat)
        restarted.ended(); assertEquals(MediaFrameState.ENDED, s.state)
    }
    @Test fun changingCountInvalidatesOldProofAndOldCallbacksCannotSpendNewCount() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 1)
        MediaPreferences.setAdvanceOnEnd(context, MediaKind.VIDEO, dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME, true)
        val s = open(owner()); val old = players.single(); old.ended(); val proof = s.completionProof()!!
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 3)
        assertFalse(proof()); old.repeatEvent(); old.ended()
        val next = players.last(); next.repeatEvent(); assertEquals(Player.REPEAT_MODE_ONE, next.repeat)
        next.repeatEvent(); assertEquals(Player.REPEAT_MODE_OFF, next.repeat); next.ended()
        assertEquals(MediaFrameState.WAITING_NEXT, s.state)
    }
    @Test fun sameUriWithDifferentAssetStartsItsOwnCount() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 2)
        val owner = owner(); val a = open(owner); players.last().repeatEvent(); a.close()
        val b = open(owner); val p = players.last()
        assertEquals(Player.REPEAT_MODE_ONE, p.repeat); p.repeatEvent(); p.ended()
        assertEquals(MediaFrameState.ENDED, b.state)
    }
    @Test fun reopeningCompletedPresentationDoesNotAddAnotherPlay() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 2)
        val owner = owner(); val asset = Any(); val a = open(owner, asset = asset)
        players.last().repeatEvent(); players.last().ended(); a.close()
        val b = open(owner, asset = asset)
        assertEquals(1, players.size); assertEquals(MediaFrameState.ENDED, b.state)
        b.restartFromBeginning(); assertEquals(1, players.size)
        assertEquals(MediaFrameState.ENDED, b.state)
    }
    @Test fun keyguardRestartPreservesCompletedCountAndNeverRepeatsAfterTheLimit() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 3)
        MediaPreferences.setRestartSettings(context, MediaRestartSettings(true, true, true))
        val owner = owner(); owner.observeKeyguard(false); val s = open(owner)
        players.last().repeatEvent() // One full play completed; restart only the second play.
        owner.observeKeyguard(true)
        val second = players.last(); assertEquals(0L, second.seek)
        assertEquals(Player.REPEAT_MODE_ONE, second.repeat)
        owner.observeKeyguard(true); assertEquals(2, players.size)
        second.repeatEvent(); assertEquals(Player.REPEAT_MODE_OFF, second.repeat)
        owner.observeKeyguard(false)
        val third = players.last(); assertEquals(Player.REPEAT_MODE_OFF, third.repeat)
        third.ended(); assertEquals(MediaFrameState.ENDED, s.state)
        owner.observeKeyguard(true); owner.observeKeyguard(false)
        assertEquals(3, players.size); assertEquals(MediaFrameState.ENDED, s.state)
    }
    @Test fun finiteCompletionWithBothAdvanceSwitchesOffCannotIssueNextItemProof() {
        for (motion in listOf(false, true)) {
            val kind = if (motion) MediaKind.MOTION_PHOTO else MediaKind.VIDEO
            MediaPreferences.setPlaybackCount(context, kind, 2)
            val s = open(owner(), motion = motion); val p = players.last()
            p.firstFrame(); s.frameConsumed(); p.repeatEvent(); p.ended()
            assertEquals(MediaFrameState.ENDED, s.state); assertNull(s.completionProof())
            p.ended(); s.frameConsumed(); assertNull(s.completionProof()); s.close()
        }
    }
    @Test fun finiteLoopEffectsDoNotAdvanceAfterTheLimitWhenSwitchIsOff() {
        val home = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        for (motion in listOf(false, true)) {
            val kind = if (motion) MediaKind.MOTION_PHOTO else MediaKind.VIDEO
            MediaPreferences.setPlaybackCount(context, kind, 2)
            MediaLoopPreferences.save(context, kind, home, dev.abdus.apps.shimmer.p5.TransitionSettings())
            val owner = owner(formal = true); val asset = Any()
            val first = open(owner, motion = motion, asset = asset); players.last().ended()
            assertEquals(MediaFrameState.WAITING_LOOP, first.state); first.close()
            val second = open(owner, motion = motion, asset = asset); players.last().ended()
            assertEquals(MediaFrameState.ENDED, second.state); assertNull(second.completionProof()); second.close()
        }
    }
    @Test fun disabledRestartGroupKeepsSelectedTriggersButDoesNotSeek() {
        MediaPreferences.setRestartSettings(context, MediaRestartSettings(false, true, true))
        val owner = owner(); owner.observeKeyguard(false); open(owner)
        owner.observeKeyguard(true); owner.observeKeyguard(false)
        assertEquals(1, players.size)
    }
    @Test fun maximumCountDoesNotStopBefore999TotalPlays() {
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 999)
        val s = open(owner()); val p = players.single()
        repeat(997) { p.repeatEvent(); assertEquals(Player.REPEAT_MODE_ONE, p.repeat) }
        p.repeatEvent(); assertEquals(Player.REPEAT_MODE_OFF, p.repeat)
        p.ended(); assertEquals(MediaFrameState.ENDED, s.state)
    }
    @After fun close() {
        sessions.forEach { it.close() }
        soundService?.destroy()
        shadowOf(Looper.getMainLooper()).idle()
        surfaces.forEach { it.release() }
        textures.forEach { it.release() }
    }
    @Test fun audioDisabledAndOnlyConsumedFrameMarksVideo() {
        val session = open(owner())
        assertEquals(MediaFrameState.PREPARING, session.state)
        val p = players.single()
        assertTrue(p.parameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertEquals(Player.REPEAT_MODE_ONE, p.repeat)
        p.firstFrame()
        assertEquals(MediaFrameState.PREPARING, session.state)
        session.frameConsumed()
        assertEquals(MediaFrameState.VIDEO, session.state)
    }
    @Test fun noFrameTimesOutReleasesCodecAndRequestsFallbackDraw() {
        val session = open(owner())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MediaPlaybackOwner.START_TIMEOUT_MS))
        assertEquals(MediaFrameState.FALLBACK_TIMEOUT, session.state)
        assertTrue(players.single().released)
        assertTrue(renders > 0)
        session.frameConsumed()
        assertEquals(MediaFrameState.FALLBACK_TIMEOUT, session.state)
    }
    @Test fun consumedFrameCancelsStartupTimeout() {
        val session = open(owner())
        players.single().firstFrame()
        session.frameConsumed()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MediaPlaybackOwner.START_TIMEOUT_MS + 1))
        assertEquals(MediaFrameState.VIDEO, session.state)
        assertFalse(players.single().released)
    }
    @Test fun consumedFrameIsRetainedAcrossVisibilityUntilANewGenerationIsConsumed() {
        val owner = owner(); val session = open(owner)
        players.single().firstFrame(); session.frameConsumed()
        val oldGeneration = session.outputGeneration
        owner.setAllowed(false)
        assertTrue(session.resumeFrameHeld)
        owner.setAllowed(true)
        assertEquals(MediaFrameState.PREPARING, session.state)
        assertTrue(session.resumeFrameHeld)
        session.frameConsumed(oldGeneration)
        assertTrue(session.resumeFrameHeld)
        players.last().firstFrame()
        session.frameConsumed()
        assertFalse(session.resumeFrameHeld)
        assertEquals(MediaFrameState.VIDEO, session.state)
    }
    @Test fun unconsumedFirstFrameCannotBeRetainedAndExplicitRestartClearsRetention() {
        val owner = owner(); val session = open(owner)
        players.single().firstFrame()
        owner.setAllowed(false)
        assertFalse(session.resumeFrameHeld)
        owner.setAllowed(true)
        players.last().firstFrame(); session.frameConsumed()
        owner.setAllowed(false)
        assertTrue(session.resumeFrameHeld)
        session.restartFromBeginning()
        assertFalse(session.resumeFrameHeld)
    }
    @Test fun invisibleReleasesAndResumeGetsNewPlayerAtSavedPosition() {
        val owner = owner(); val session = open(owner)
        val old = players.single(); old.position = 1234
        owner.setAllowed(false)
        assertTrue(old.released)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(9000))
        owner.setAllowed(true)
        assertEquals(2, players.size)
        assertEquals(1234L, players.last().seek)
        old.fail()
        assertEquals(MediaFrameState.PREPARING, session.state)
    }
    @Test fun lockingResetsHiddenPositionOnceWithoutCreatingAHiddenPlayer() {
        MediaPreferences.setRestartOnLock(context, true)
        val owner = owner(); owner.observeKeyguard(false)
        val session = open(owner); val first = players.single()
        first.position = 4200
        owner.setAllowed(false)
        owner.observeKeyguard(true); owner.observeKeyguard(true)
        assertEquals(1, players.size)
        owner.setAllowed(true)
        assertEquals(0L, players.last().seek)
        assertEquals(2, players.size)
        owner.observeKeyguard(true)
        assertEquals(2, players.size)
        assertEquals("content://tests/original", session.clip.uri)
    }
    @Test fun unlockSettingIsIndependentAndRejectsOldOutputAfterRestart() {
        MediaPreferences.setRestartOnUnlock(context, true)
        val owner = owner(); owner.observeKeyguard(true)
        val session = open(owner); val old = players.single(); val generation = session.outputGeneration
        old.firstFrame(); session.frameConsumed(); old.position = 900
        owner.observeKeyguard(false)
        assertTrue(old.released)
        assertEquals(0L, players.last().seek)
        assertEquals(MediaFrameState.PREPARING, session.state)
        old.firstFrame(); session.frameConsumed(generation)
        assertEquals(MediaFrameState.PREPARING, session.state)
        owner.observeKeyguard(false)
        assertEquals(2, players.size)
    }
    @Test fun eventsWithBothOptionsOffRetainNormalSavedPosition() {
        val owner = owner(); owner.observeKeyguard(false); open(owner)
        players.single().position = 650
        owner.setAllowed(false); owner.observeKeyguard(true); owner.observeKeyguard(false)
        owner.setAllowed(true)
        assertEquals(650L, players.last().seek)
    }
    @Test fun eventCannotExceedAnEndedOncePhotoLimitOrCreateAStillDecoder() {
        MediaPreferences.setRestartOnUnlock(context, true)
        MediaPreferences.setMotionMode(context, MotionMode.ONCE)
        val owner = owner(); owner.observeKeyguard(true)
        val session = open(owner, motion = true)
        players.single().ended()
        assertEquals(MediaFrameState.ENDED, session.state)
        owner.observeKeyguard(false)
        assertEquals(0L, players.last().seek)
        assertEquals(1, players.size)
        assertEquals(MediaFrameState.ENDED, session.state)
        MediaPreferences.setMotionMode(context, MotionMode.STILL)
        val count = players.size
        owner.observeKeyguard(true); owner.observeKeyguard(false)
        assertEquals(count, players.size)
        assertEquals(MediaFrameState.STILL, session.state)
    }
    @Test fun stillAndOnceModesPreserveOneAssetAndReleaseOnEnd() {
        val owner = owner(); val session = open(owner, motion = true)
        MediaPreferences.setMotionMode(context, MotionMode.STILL)
        assertEquals(MediaFrameState.STILL, session.state)
        assertTrue(players.first().released)
        session.frameConsumed()
        assertEquals(MediaFrameState.STILL, session.state)
        MediaPreferences.setMotionMode(context, MotionMode.ONCE)
        assertEquals(Player.REPEAT_MODE_OFF, players.last().repeat)
        players.last().ended()
        assertEquals(MediaFrameState.ENDED, session.state)
        assertTrue(players.last().released)
    }
    @Test fun thirdDecoderWaitsAndIsWokenWhenSlotReleased() {
        val a = open(owner()); open(owner()); val c = open(owner())
        assertEquals(2, players.size)
        assertEquals(MediaFrameState.FALLBACK_BUSY, c.state)
        a.close()
        assertEquals(3, players.size)
        assertEquals(MediaFrameState.PREPARING, c.state)
    }
    @Test fun closedOrHdrSessionCannotCreateAPlayer() {
        val owner = owner(); val session = open(owner, hdr = true)
        assertEquals(MediaFrameState.FALLBACK_HDR, session.state)
        assertTrue(players.isEmpty())
        session.close()
        owner.setAllowed(false); owner.setAllowed(true)
        assertTrue(players.isEmpty())
    }
    @Test fun decoderFailureAndLateCallbackDoNotReviveReleasedSession() {
        val session = open(owner())
        val old = players.single()
        old.fail()
        assertEquals(MediaFrameState.FALLBACK_ERROR, session.state)
        assertTrue(old.released)
        session.frameConsumed()
        assertEquals(MediaFrameState.FALLBACK_ERROR, session.state)
        session.close()
        old.ended()
        assertEquals(MediaFrameState.FALLBACK_ERROR, session.state)
    }
    @Test fun resumeRequiresFreshFramesForItsOwnStartupDeadline() {
        val owner = owner(); val session = open(owner)
        players.single().firstFrame()
        session.frameConsumed()
        owner.setAllowed(false); owner.setAllowed(true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MediaPlaybackOwner.START_TIMEOUT_MS))
        assertEquals(MediaFrameState.FALLBACK_TIMEOUT, session.state)
    }
    @Test fun failedPlayerConstructionDoesNotLeakDecoderLease() {
        val owner = MediaPlaybackOwner(context, {}) { _, _ -> throw IllegalStateException("allocation") }
        assertEquals(MediaFrameState.FALLBACK_ERROR, open(owner).state)
        open(owner()); open(owner())
        assertEquals(2, players.size)
    }
    @Test fun previousOutputBuffersCannotAdmitNewPlayerOrCancelItsDeadline() {
        val owner = owner(); val session = open(owner)
        val old = players.single(); val generation = session.outputGeneration
        old.firstFrame(); session.frameConsumed(generation)
        assertEquals(MediaFrameState.VIDEO, session.state)
        owner.setAllowed(false); owner.setAllowed(true)
        assertTrue(session.outputGeneration > generation)
        old.firstFrame(); session.frameConsumed(generation)
        assertEquals(MediaFrameState.PREPARING, session.state)
        players.last().firstFrame()
        session.frameConsumed(generation)
        assertEquals(MediaFrameState.PREPARING, session.state)
        session.frameConsumed(session.outputGeneration)
        assertEquals(MediaFrameState.VIDEO, session.state)
    }
    @Test fun actualHdrTrackOverridesMissingRetrieverHdrMetadata() {
        val session = open(owner())
        val fake = players.single()
        val format = androidx.media3.common.Format.Builder().setSampleMimeType("video/hevc")
            .setColorInfo(androidx.media3.common.ColorInfo.Builder()
                .setColorTransfer(androidx.media3.common.C.COLOR_TRANSFER_HLG).build()).build()
        val group = androidx.media3.common.Tracks.Group(androidx.media3.common.TrackGroup(format), false,
            intArrayOf(androidx.media3.common.C.FORMAT_HANDLED), booleanArrayOf(true))
        val tracks = androidx.media3.common.Tracks(listOf(group))
        fake.listeners.forEach { it.onTracksChanged(tracks) }
        assertEquals(MediaFrameState.FALLBACK_HDR, session.state)
        assertTrue(fake.released)
        fake.firstFrame(); session.frameConsumed()
        assertEquals(MediaFrameState.FALLBACK_HDR, session.state)
    }
    private fun <T> background(block: suspend () -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val task = scope.async { block() }
        try {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!task.isCompleted && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            assertTrue("Background operation did not complete", task.isCompleted)
            return runBlocking { task.await() }
        } finally { scope.cancel() }
    }
    @Test fun posterExtractionYieldsBothContinuousDecodersAndRestoresThem() {
        open(owner()); open(owner())
        assertEquals(2, players.size)
        background {
            MediaPlaybackOwner.withTransientDecoder {
                assertTrue(players.take(2).all { it.released })
                assertEquals(2, players.size)
            }
        }
        assertEquals(4, players.size)
        assertTrue(players.take(2).all { it.released })
        assertTrue(players.takeLast(2).none { it.released })
    }
    @Test fun failedTransientDecodeDoesNotLeaveContinuousPlaybackSuspended() {
        open(owner())
        assertThrows(java.io.IOException::class.java) {
            background { MediaPlaybackOwner.withTransientDecoder<Unit> { throw java.io.IOException("bad frame") } }
        }
        assertEquals(2, players.size)
        assertTrue(players.first().released)
        assertFalse(players.last().released)
    }
    @Test fun nestedTransientLeasesDoNotResumeUntilTheLastOneEnds() {
        open(owner())
        background {
            MediaPlaybackOwner.withTransientDecoder {
                MediaPlaybackOwner.withTransientDecoder { assertEquals(1, players.size) }
                assertEquals(1, players.size)
            }
        }
        assertEquals(2, players.size)
    }

    private class Fake {
        val listeners = mutableListOf<Player.Listener>()
        var parameters = TrackSelectionParameters.Builder().build()
        var repeat = Player.REPEAT_MODE_OFF
        var released = false
        var position = 0L
        var seek = -1L
        var volume = 0f
        val proxy = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "addListener" -> { listeners += args!![0] as Player.Listener; null }
                "getTrackSelectionParameters" -> parameters
                "setTrackSelectionParameters" -> { parameters = args!![0] as TrackSelectionParameters; null }
                "setRepeatMode" -> { repeat = args!![0] as Int; null }
                "setVolume" -> { volume = args!![0] as Float; null }
                "getCurrentPosition" -> position
                "seekTo" -> { seek = args!!.last() as Long; null }
                "release" -> { released = true; null }
                else -> null
            }
        } as Player
        fun ended() { listeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_ENDED) } }
        fun repeatEvent(reason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            listeners.toList().forEach { it.onMediaItemTransition(null, reason) }
        }
        fun firstFrame(audio: Boolean = true) {
            if (audio) {
                val format = androidx.media3.common.Format.Builder().setSampleMimeType("audio/mp4a-latm").build()
                val group = androidx.media3.common.Tracks.Group(androidx.media3.common.TrackGroup(format), false,
                    intArrayOf(androidx.media3.common.C.FORMAT_HANDLED), booleanArrayOf(false))
                listeners.toList().forEach { it.onTracksChanged(androidx.media3.common.Tracks(listOf(group))) }
            }
            listeners.toList().forEach { it.onRenderedFirstFrame() }
        }
        fun fail() { listeners.toList().forEach { it.onPlayerError(PlaybackException("test", null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)) } }
    }
}
