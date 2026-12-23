package com.example.core.auth

import android.content.Context
import android.content.SharedPreferences

/**
 * Menyimpan status bootstrap akun admin awal dan daftar userId yang wajib
 * mengganti password pada login pertama tanpa mengubah skema Room DB Host v14.
 *
 * Catatan keamanan: tidak pernah menyimpan password atau hash password.
 */
interface AuthBootstrapStateStore {
    fun isBootstrapSeeded(): Boolean
    fun markBootstrapSeeded()
    fun mustChangePassword(userId: String): Boolean
    fun setMustChangePassword(userId: String, required: Boolean)
}

class InMemoryAuthBootstrapStateStore : AuthBootstrapStateStore {
    private var seeded: Boolean = false
    private val forcedChangeUserIds = mutableSetOf<String>()

    override fun isBootstrapSeeded(): Boolean = seeded

    override fun markBootstrapSeeded() {
        seeded = true
    }

    override fun mustChangePassword(userId: String): Boolean {
        return forcedChangeUserIds.contains(userId)
    }

    override fun setMustChangePassword(userId: String, required: Boolean) {
        if (required) {
            forcedChangeUserIds.add(userId)
        } else {
            forcedChangeUserIds.remove(userId)
        }
    }
}

class PrefsAuthBootstrapStateStore(
    private val prefs: SharedPreferences,
) : AuthBootstrapStateStore {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    override fun isBootstrapSeeded(): Boolean {
        return prefs.getBoolean(KEY_BOOTSTRAP_SEEDED, false)
    }

    override fun markBootstrapSeeded() {
        prefs.edit().putBoolean(KEY_BOOTSTRAP_SEEDED, true).apply()
    }

    override fun mustChangePassword(userId: String): Boolean {
        if (userId.isBlank()) return false
        val current = prefs.getStringSet(KEY_FORCE_CHANGE_USER_IDS, emptySet()).orEmpty()
        return current.contains(userId)
    }

    override fun setMustChangePassword(userId: String, required: Boolean) {
        if (userId.isBlank()) return
        val next = prefs.getStringSet(KEY_FORCE_CHANGE_USER_IDS, emptySet()).orEmpty().toMutableSet()
        if (required) {
            next.add(userId)
        } else {
            next.remove(userId)
        }
        prefs.edit().putStringSet(KEY_FORCE_CHANGE_USER_IDS, next).apply()
    }

    companion object {
        private const val PREFS_NAME = "posmawar_auth_bootstrap_state_v1"
        private const val KEY_BOOTSTRAP_SEEDED = "bootstrap_admin_seeded"
        private const val KEY_FORCE_CHANGE_USER_IDS = "force_password_change_user_ids"
    }
}
