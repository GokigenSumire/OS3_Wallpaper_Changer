package dev.abdus.apps.shimmer.media

/** Main-thread gate: one request per presented asset, including a single-item queue. */
class MediaCompletionGate {
    private var consumed: Any? = null
    fun claim(token: Any, current: Any?, ready: Boolean): Boolean {
        if (!ready || token !== current || consumed === token) return false
        consumed = token
        return true
    }
}
