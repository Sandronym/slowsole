package com.slowsole.app.data.settings

import android.content.Context
import java.security.MessageDigest
import java.util.Locale

class BackroomAuthStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun verify(username: String, password: String): Boolean =
        BackroomAuth.verify(username, password, preferences.getString(KEY_HASH, null) ?: BackroomAuth.DEFAULT_CREDENTIAL_HASH)

    fun updatePassword(password: String): Boolean {
        val clean = password.trim()
        if (clean.length < MIN_PASSWORD_LENGTH) return false
        preferences.edit().putString(KEY_HASH, BackroomAuth.hashCredentials(DEFAULT_USERNAME, clean)).apply()
        return true
    }

    companion object {
        const val DEFAULT_USERNAME = "admin"
        const val DEFAULT_PASSWORD = "fffssias"
        const val MIN_PASSWORD_LENGTH = 4
        private const val PREFERENCES_NAME = "slowsole_backroom"
        private const val KEY_HASH = "admin_credential_hash"
    }
}

object BackroomAuth {
    private const val SALT = "leaflover-backroom-v1::"
    val DEFAULT_CREDENTIAL_HASH: String = hashCredentials(BackroomAuthStore.DEFAULT_USERNAME, BackroomAuthStore.DEFAULT_PASSWORD)

    fun hashCredentials(username: String, password: String): String {
        val normalizedUser = username.trim().lowercase(Locale.ROOT)
        val input = "$SALT$normalizedUser:$password"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verify(username: String, password: String, expectedHash: String): Boolean {
        if (username.isBlank() || password.isEmpty()) return false
        val actual = hashCredentials(username, password)
        return MessageDigest.isEqual(actual.toByteArray(Charsets.UTF_8), expectedHash.toByteArray(Charsets.UTF_8))
    }
}
