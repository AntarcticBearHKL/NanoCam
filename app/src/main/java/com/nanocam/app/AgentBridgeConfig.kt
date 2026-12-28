package com.nanocam.app

import android.content.Context
import java.security.SecureRandom

/**
 * Local-only settings for NanoCam's Agent bridge. The bridge listens on
 * 127.0.0.1 only and always requires this per-install bearer token.
 */
class AgentBridgeConfig(context: Context) {
    private val prefs = context.getSharedPreferences("nanocam_agent_bridge", Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun ensureToken(): String {
        val existing = prefs.getString(KEY_TOKEN, null)
        if (!existing.isNullOrBlank()) return existing
        return rotateToken()
    }

    fun rotateToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val token = "nc_" + bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_TOKEN, token).apply()
        return token
    }

    companion object {
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TOKEN = "token"
        const val DEFAULT_PORT = 8787
        const val PORT_ATTEMPTS = 12
    }
}
