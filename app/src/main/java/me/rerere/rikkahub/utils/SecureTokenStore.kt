package me.rerere.rikkahub.utils

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.core.content.edit
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import me.rerere.common.util.formatExceptionForLog

/**
 * 敏感令牌的本机存储：AES/GCM 密钥放 Android Keystore，密文放普通 SharedPreferences。
 *
 * 用于反馈查询凭证与管理员令牌。Keystore 不可用时**不降级为明文**：
 * 写入抛异常、读取返回 null，调用方据此提示「本机安全存储不可用」。
 * 该 prefs 文件不进入应用自身的备份导出；Android 系统备份由 manifest 的 backup 规则排除。
 */
object SecureTokenStore {
    private const val TAG = "SecureTokenStore"
    private const val PREFS = "secure_tokens"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "rm_secure_tokens_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    class UnavailableException(cause: Throwable?) : IllegalStateException("secure storage unavailable", cause)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAvailable(): Boolean = runCatching {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        keyStore.containsAlias(KEY_ALIAS) || generateKey() != null
    }.isSuccess

    fun put(context: Context, name: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = Base64.getEncoder().encodeToString(cipher.iv) + ":" +
            Base64.getEncoder().encodeToString(encrypted)
        prefs(context).edit(commit = true) { putString(name, packed) }
    }

    fun get(context: Context, name: String): String? {
        val packed = prefs(context).getString(name, null) ?: return null
        return runCatching {
            val separator = packed.indexOf(':')
            require(separator > 0) { "malformed" }
            val iv = Base64.getDecoder().decode(packed.substring(0, separator))
            val data = Base64.getDecoder().decode(packed.substring(separator + 1))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrElse {
            // 密钥被系统清除（换机恢复、用户清凭据）后密文无法解密：删掉坏条目，不返回半截数据。
            Log.w(TAG, formatExceptionForLog("secure-token.read", it))
            prefs(context).edit { remove(name) }
            null
        }
    }

    fun remove(context: Context, name: String) {
        prefs(context).edit { remove(name) }
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return generateKey()
    }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }
}
