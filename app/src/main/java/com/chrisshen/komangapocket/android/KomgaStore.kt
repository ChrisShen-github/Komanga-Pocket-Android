package com.chrisshen.komangapocket.android

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class SavedKomgaServer(
    val id: String,
    val nickname: String,
    val credentials: KomgaCredentials,
    val identity: KomgaIdentity,
) {
    val scope: String get() = KomgaReadingSync.scope(credentials.address, identity.id)
    val displayName: String get() = nickname.ifBlank {
        Uri.parse(credentials.address).encodedAuthority ?: credentials.address
    }
}

internal data class SavedKomgaConnections(
    val profiles: List<SavedKomgaServer> = emptyList(),
    val activeId: String? = null,
) {
    val active: SavedKomgaServer? get() = profiles.firstOrNull { it.id == activeId }
}

internal class KomgaStoreException(message: String) : Exception(message)

internal class KomgaStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("komga_connection", Context.MODE_PRIVATE)

    suspend fun load(): SavedKomgaConnections = storageOperation("读取不到已保存的登录信息，请重新连接。") {
        loadLocked()
    }

    suspend fun save(credentials: KomgaCredentials, identity: KomgaIdentity): SavedKomgaConnections =
        storageOperation("无法安全保存登录信息。") {
            val current = loadLocked()
            val index = current.profiles.indexOfFirst {
                it.credentials.address == credentials.address && it.identity.id == identity.id
            }
            val replaced = current.profiles.getOrNull(index)
            val profile = SavedKomgaServer(
                replaced?.id ?: UUID.randomUUID().toString(),
                replaced?.nickname.orEmpty(),
                credentials,
                identity,
            )
            val profiles = current.profiles.toMutableList()
            if (replaced == null) profiles.add(0, profile) else profiles[index] = profile
            SavedKomgaConnections(profiles, profile.id).also(::persist)
        }

    suspend fun select(id: String): SavedKomgaConnections = storageOperation("无法切换已保存的连接。") {
        val current = loadLocked()
        check(current.profiles.any { it.id == id })
        current.copy(activeId = id).also(::persist)
    }

    suspend fun rename(id: String, name: String): SavedKomgaConnections = storageOperation("无法保存服务器名称。") {
        val current = loadLocked()
        check(current.profiles.any { it.id == id })
        current.copy(profiles = current.profiles.map { if (it.id == id) it.copy(nickname = name.trim()) else it })
            .also(::persist)
    }

    suspend fun remove(id: String): SavedKomgaConnections = storageOperation("无法移除已保存的连接。") {
        val current = loadLocked()
        val remaining = current.profiles.filterNot { it.id == id }
        if (remaining.size == current.profiles.size) return@storageOperation current
        val activeId = if (current.activeId == id) remaining.firstOrNull()?.id else current.activeId
        SavedKomgaConnections(remaining, activeId).also(::persist)
    }

    private fun loadLocked(): SavedKomgaConnections {
        preferences.getString(Vault, null)?.let { value ->
            val json = decrypt(value)
            check(json.getInt("version") == VaultVersion)
            val records = json.getJSONArray("profiles")
            val profiles = List(records.length()) { index ->
                val record = records.getJSONObject(index)
                decodeServer(record, record.getString("id"), record.getString("nickname"))
            }
            val activeId = if (json.isNull("active")) null else json.getString("active")
            check(profiles.map { it.id }.toSet().size == profiles.size)
            check(if (profiles.isEmpty()) activeId == null else profiles.any { it.id == activeId })
            return SavedKomgaConnections(profiles, activeId)
        }
        val legacy = preferences.getString(Profile, null) ?: return SavedKomgaConnections()
        val profile = decodeServer(decrypt(legacy), UUID.randomUUID().toString(), "")
        return SavedKomgaConnections(listOf(profile), profile.id).also(::persist)
    }

    private fun decrypt(saved: String): JSONObject {
        val packed = Base64.decode(saved, Base64.NO_WRAP)
        check(packed.size >= 1 + IvSize + TagSize && packed[0] == EncodingVersion)
        val key = checkNotNull(keyStore().getKey(Alias, null) as? SecretKey)
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TagSize * 8, packed, 1, IvSize))
        return JSONObject(cipher.doFinal(packed, 1 + IvSize, packed.size - 1 - IvSize).toString(Charsets.UTF_8))
    }

    private fun decodeServer(json: JSONObject, id: String, nickname: String): SavedKomgaServer =
        SavedKomgaServer(
            id = id,
            nickname = nickname,
            credentials = KomgaCredentials(
                address = json.getString("address"),
                auth = KomgaAuth.valueOf(json.getString("auth")),
                username = json.getString("username"),
                secret = json.getString("secret"),
            ),
            identity = KomgaIdentity(json.getString("userId"), json.getString("userName")),
        )

    private fun persist(vault: SavedKomgaConnections) {
        val profiles = JSONArray()
        for (server in vault.profiles) {
            profiles.put(JSONObject()
                .put("id", server.id)
                .put("nickname", server.nickname)
                .put("address", server.credentials.address)
                .put("auth", server.credentials.auth.name)
                .put("username", server.credentials.username)
                .put("secret", server.credentials.secret)
                .put("userId", server.identity.id)
                .put("userName", server.identity.name))
        }
        val json = JSONObject()
            .put("version", VaultVersion)
            .put("active", vault.activeId ?: JSONObject.NULL)
            .put("profiles", profiles)
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
        check(cipher.iv.size == IvSize)
        val packed = byteArrayOf(EncodingVersion) + cipher.iv + cipher.doFinal(json.toString().toByteArray())

        // Persist the full vault and retire the legacy slot in the same preferences transaction.
        check(preferences.edit().putString(Vault, Base64.encodeToString(packed, Base64.NO_WRAP))
            .remove(Profile).commit())
    }

    private fun encryptionKey(): SecretKey {
        val store = keyStore()
        (store.getKey(Alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Provider).apply {
            init(
                KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(Provider).apply { load(null) }

    private suspend fun <T> storageOperation(message: String, action: () -> T): T = lock.withLock {
        try {
            withContext(Dispatchers.IO) { action() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw KomgaStoreException(message)
        }
    }

    private companion object {
        private val lock = Mutex()
        private const val Provider = "AndroidKeyStore"
        private const val Alias = "komanga_komga_connection_v1"
        private const val Profile = "active_server"
        private const val Vault = "saved_connections"
        private const val Transformation = "AES/GCM/NoPadding"
        private const val EncodingVersion: Byte = 1
        private const val VaultVersion = 2
        private const val IvSize = 12
        private const val TagSize = 16
    }
}
