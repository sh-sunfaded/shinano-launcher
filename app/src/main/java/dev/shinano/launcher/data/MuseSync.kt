package dev.shinano.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import dev.shinano.launcher.domain.EditorReport
import dev.shinano.launcher.domain.LimitedRead
import dev.shinano.launcher.domain.PolicyCheck
import dev.shinano.launcher.domain.PolicyResult
import dev.shinano.launcher.domain.ServerUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

/**
 * API サーバとのやりとり(SPEC-M18 第9節)。本人が URL とキーを入れるまで、一切通信しない。
 * 送るのは集計だけ([EditorReport])。受け取った方針は検証して「承認待ち」に置くだけで、適用はしない。
 * キーは Android Keystore の鍵で暗号化して置き、ログ・画面・バックアップに出さない。
 */
class MuseSync(context: Context, private val configs: EditorConfigRepository, private val report: suspend () -> EditorReport, private val scope: CoroutineScope) {
    /** @property url 未設定なら null */
    data class Status(val url: String? = null, val lastAt: Long = 0, val message: String? = null, val busy: Boolean = false)

    private class Failure(message: String) : Exception(message)

    private val prefs: SharedPreferences = context.getSharedPreferences("muse_connection", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _status = MutableStateFlow(Status(prefs.getString(URL_KEY, null), prefs.getLong(LAST, 0), prefs.getString(MESSAGE, null)))
    val status: StateFlow<Status> = _status

    /** 接続先を保存する。形がおかしければ false(前の設定のまま)。 */
    suspend fun connect(url: String, key: String): Boolean = withContext(Dispatchers.IO) {
        val base = ServerUrl.normalize(url) ?: return@withContext false
        if (!ServerUrl.isValidKey(key)) return@withContext false
        mutex.withLock {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secret(create = true)) }
                val sealed = cipher.doFinal(key.toByteArray())
                prefs.edit(commit = true) {
                    clear()
                    putString(URL_KEY, base)
                    putString(KEY, encode(sealed))
                    putString(IV, encode(cipher.iv))
                }
                _status.value = Status(base)
                true
            } catch (e: Exception) {
                Log.w(TAG, "could not store the connection: ${e.javaClass.simpleName}")
                false
            }
        }
    }

    /** 切断: URL もキーも消す。承認済みの方針はそのまま使う。 */
    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            prefs.edit(commit = true) { clear() }
            runCatching { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(ALIAS) }
            _status.value = Status()
        }
    }

    /** ホームに戻ったとき。前回から 1 時間たっていれば、やりとりする。 */
    fun onHome() {
        val s = _status.value
        if (s.url != null && System.currentTimeMillis() - s.lastAt !in 0 until INTERVAL_MS) scope.launch { sync() }
    }

    suspend fun sync() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val url = _status.value.url ?: return@withLock
            _status.value = _status.value.copy(busy = true)
            val message = try {
                exchange(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Failure) {
                e.message.orEmpty()
            } catch (e: Exception) {
                Log.w(TAG, "sync failed: ${e.javaClass.simpleName}")
                "Couldn't reach the server"
            }
            val now = System.currentTimeMillis()
            prefs.edit { putLong(LAST, now); putString(MESSAGE, message) }
            _status.value = Status(url, now, message)
        }
    }

    private suspend fun exchange(url: String): String {
        val key = readKey() ?: throw Failure("Enter the launcher key again")
        val body = report().toJson().toByteArray()
        request("$url/v1/reports", key) {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setFixedLengthStreamingMode(body.size)
            outputStream.use { it.write(body) }
            if (responseCode != 204) throw failure(responseCode)
        }
        return request("$url/v1/policy", key) {
            prefs.getString(ETAG, null)?.let { setRequestProperty("If-None-Match", it) }
            when (responseCode) {
                200 -> receive(inputStream.use { LimitedRead.readAtMost(it, PolicyCheck.MAX_BYTES) }?.decodeToString(), getHeaderField("ETag"))
                204 -> "Connected. No policy yet"
                304 -> "Up to date"
                else -> throw failure(responseCode)
            }
        }
    }

    private suspend fun receive(text: String?, etag: String?): String {
        val config = configs.read()
        val result = if (text == null) PolicyResult.Rejected(null, "TOO_LARGE")
        else PolicyCheck.check(text, config.policy?.version, config.declined.filterValues { it == PolicyCheck.DECLINED }.keys)
        val message = when (result) {
            is PolicyResult.Ok -> {
                configs.update { it.copy(pendingPolicy = result.policy) }
                "New policy ${result.policy.version} is waiting for your approval"
            }
            is PolicyResult.Rejected -> {
                result.version?.let { v -> configs.update { it.withDeclined(v, result.code) } }
                "The new policy was rejected (${result.code})"
            }
            PolicyResult.Known -> "Up to date"
        }
        prefs.edit { putString(ETAG, etag) }
        return message
    }

    private fun failure(code: Int) = Failure(
        when (code) {
            401 -> "The server rejected the key"
            in 300..399 -> "The server tried to redirect. Check the URL"
            else -> "The server answered $code"
        },
    )

    private inline fun <T> request(url: String, key: String, block: HttpsURLConnection.() -> T): T {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            // 別のサーバへ転送されると、キーが渡ってしまう。
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $key")
            return connection.block()
        } finally {
            connection.disconnect()
        }
    }

    private fun readKey(): String? = runCatching {
        val sealed = Base64.decode(prefs.getString(KEY, null)!!, Base64.NO_WRAP)
        val iv = Base64.decode(prefs.getString(IV, null)!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, secret(create = false), GCMParameterSpec(128, iv)) }
        String(cipher.doFinal(sealed))
    }.getOrNull()

    private fun secret(create: Boolean): SecretKey {
        (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "no key" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private companion object {
        const val TAG = "MuseSync"
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "muse_connection"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TIMEOUT_MS = 15_000
        const val INTERVAL_MS = 60L * 60 * 1000
        const val URL_KEY = "url"
        const val KEY = "key"
        const val IV = "iv"
        const val ETAG = "etag"
        const val LAST = "last_at"
        const val MESSAGE = "message"
    }
}
