package com.example.core.hostserver

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/**
 * Menyimpan identitas acak perangkat Host (non-PII) dan preferensi port lokal
 * pada SharedPreferences privat aplikasi.
 */
class HostIdentityStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    @Synchronized
    fun getOrCreateHostId(): String {
        val existing = prefs.getString(KEY_HOST_UUID, null)?.trim()
        if (!existing.isNullOrEmpty()) {
            return existing
        }
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_HOST_UUID, generated).apply()
        return generated
    }

    fun getConfiguredPort(): Int {
        val saved = prefs.getInt(KEY_HOST_PORT, HostServerConstants.DEFAULT_PORT)
        return if (saved in HostServerConstants.MIN_PORT..HostServerConstants.MAX_PORT) {
            saved
        } else {
            HostServerConstants.DEFAULT_PORT
        }
    }

    fun saveConfiguredPort(port: Int) {
        if (port in HostServerConstants.MIN_PORT..HostServerConstants.MAX_PORT) {
            prefs.edit().putInt(KEY_HOST_PORT, port).apply()
        }
    }

    fun wasStoppedExplicitlyByUser(): Boolean {
        return prefs.getBoolean(KEY_USER_STOPPED, false)
    }

    fun setStoppedExplicitlyByUser(stoppedByUser: Boolean) {
        prefs.edit().putBoolean(KEY_USER_STOPPED, stoppedByUser).apply()
    }

    fun wasServerWantedRunning(): Boolean {
        return prefs.getBoolean(KEY_SERVER_WANTED_RUNNING, false)
    }

    fun setServerWantedRunning(wanted: Boolean) {
        prefs.edit().putBoolean(KEY_SERVER_WANTED_RUNNING, wanted).apply()
    }

    private companion object {
        const val PREFS_NAME = "posmawar_host_server_prefs"
        const val KEY_HOST_UUID = "host_uuid"
        const val KEY_HOST_PORT = "host_port"
        const val KEY_USER_STOPPED = "user_explicitly_stopped"
        const val KEY_SERVER_WANTED_RUNNING = "server_wanted_running"
    }
}
