package bg.tradepulse24.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.DataKeys
import bg.tradepulse24.engine.Keys
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API ключовете се криптират с ключ от Android Keystore (AES-GCM). Ключът не може да се извади от телефона,
 * а файлът с настройки е изключен от облачните копия. Нищо не се изпраща никъде освен до съответната услуга.
 */
class Secrets(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val alias = "tradepulse24-keys"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return generator.generateKey()
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String = runCatching {
        val (iv, data) = text.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrDefault("")

    fun get(name: String): String = prefs.getString(name, null)?.let { decrypt(it) } ?: ""

    fun set(name: String, value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) prefs.edit().remove(name).apply() else prefs.edit().putString(name, encrypt(clean)).apply()
    }

    fun keys(): Keys = Keys(get(TIINGO), get(TWELVE), get(GROQ), get(GEMINI), EXTRA.associateWith { get(it) }.filterValues { it.isNotEmpty() })

    companion object {
        const val TIINGO = "tiingo"
        const val TWELVE = "twelve"
        const val GROQ = "groq"
        const val GEMINI = "gemini"
        /** Само за обновления от частно GitHub хранилище (fine-grained токен с право само за четене). */
        const val GITHUB = "github"

        /** Платени AI доставчици и „Друг“ (съвместим с OpenAI адрес). */
        val PAID_AI = listOf(AiClient.OPENAI, AiClient.CLAUDE, AiClient.MISTRAL, AiClient.DEEPSEEK, AiClient.XAI, AiClient.OPENROUTER, AiClient.CUSTOM)
        /** Ключове за данни: резултати от календара и новини. */
        val DATA = listOf(DataKeys.JBLANKED, DataKeys.FMP, DataKeys.FINNHUB, DataKeys.ALPHA_VANTAGE, DataKeys.TRADING_ECONOMICS)
        /** Още източници на цени освен Tiingo и Twelve Data. */
        val PRICE_EXTRA = listOf(DataKeys.OANDA, DataKeys.POLYGON)
        val EXTRA = PAID_AI + DATA + PRICE_EXTRA
        val ALL = listOf(TIINGO, TWELVE, GROQ, GEMINI) + EXTRA + GITHUB
    }
}
