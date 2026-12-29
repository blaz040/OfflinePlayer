package com.offlineplayer.core.database

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.offlineplayer.core.model.ServerCredentials
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

interface CredentialStore {
    fun get(credentialRef: String): ServerCredentials
    fun save(credentialRef: String, credentials: ServerCredentials)
    fun delete(credentialRef: String)
}

@Singleton
class EncryptedCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : CredentialStore {

    private val json = Json { ignoreUnknownKeys = true }

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun get(credentialRef: String): ServerCredentials {
        val raw = prefs.getString(credentialRef, null) ?: return ServerCredentials()
        return runCatching { json.decodeFromString<ServerCredentials>(raw) }
            .getOrDefault(ServerCredentials())
    }

    override fun save(credentialRef: String, credentials: ServerCredentials) {
        prefs.edit().putString(credentialRef, json.encodeToString(credentials)).apply()
    }

    override fun delete(credentialRef: String) {
        prefs.edit().remove(credentialRef).apply()
    }

    private companion object {
        const val PREFS_NAME = "offlineplayer_encrypted_creds"
    }
}
