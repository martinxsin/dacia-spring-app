package cz.daciaspring.app.data.api

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RateLimitState(
    val blockedUntilEpochMs: Long = 0L,
    val reason: String? = null
) {
    fun isBlocked(nowMs: Long = System.currentTimeMillis()): Boolean = blockedUntilEpochMs > nowMs
    fun remainingMinutes(nowMs: Long = System.currentTimeMillis()): Int {
        val diffMs = blockedUntilEpochMs - nowMs
        if (diffMs <= 0L) return 0
        return ((diffMs + 59_999L) / 60_000L).toInt()
    }
}

/**
 * Circuit breaker that immediately pauses automatic & background refreshes whenever
 * Dacia/Renault (Kamereon 429/overloaded) or Gigya reports a rate limit / temporary lockout.
 * Persisted in SharedPreferences so background WorkManager jobs also honor the pause.
 */
class RateLimitGuard(context: Context? = null) {
    private val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(loadPersisted())
    val state: StateFlow<RateLimitState> = _state.asStateFlow()

    fun isBlocked(nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = _state.value
        if (current.blockedUntilEpochMs > 0L && current.blockedUntilEpochMs <= nowMs) {
            clear()
            return false
        }
        return current.isBlocked(nowMs)
    }

    fun trip(cooldownMinutes: Int = DEFAULT_COOLDOWN_MINUTES, reason: String) {
        val until = System.currentTimeMillis() + cooldownMinutes.coerceAtLeast(1) * 60_000L
        val next = RateLimitState(blockedUntilEpochMs = until, reason = reason)
        _state.value = next
        prefs?.edit()
            ?.putLong(KEY_UNTIL, until)
            ?.putString(KEY_REASON, reason)
            ?.apply()
    }

    fun clear() {
        _state.value = RateLimitState()
        prefs?.edit()
            ?.remove(KEY_UNTIL)
            ?.remove(KEY_REASON)
            ?.apply()
    }

    private fun loadPersisted(): RateLimitState {
        if (prefs == null) return RateLimitState()
        val until = prefs.getLong(KEY_UNTIL, 0L)
        val reason = prefs.getString(KEY_REASON, null)
        return if (until > System.currentTimeMillis()) {
            RateLimitState(blockedUntilEpochMs = until, reason = reason)
        } else {
            RateLimitState()
        }
    }

    companion object {
        private const val PREFS_NAME = "spring_rate_limit_guard"
        private const val KEY_UNTIL = "blocked_until_ms"
        private const val KEY_REASON = "blocked_reason"
        const val DEFAULT_COOLDOWN_MINUTES = 20
        const val GIGYA_LOCKOUT_COOLDOWN_MINUTES = 60
    }
}
