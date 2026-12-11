package app.etranslator.account

import android.content.Context
import android.os.Build
import app.etranslator.data.KeyVault
import app.etranslator.data.PrefsKeyValue
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/** [Account] dùng chung, gắn với SharedPreferences "account" + Android Keystore + OkHttp. */
fun Account(context: Context): Account {
    val prefs = PrefsKeyValue(context.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE))
    return Account(
        api = AccountApi(OkHttpCall(defaultHttp())),
        kv = prefs,
        token = object : SecretStore {
            override fun load() = prefs.string("token_enc")?.let(KeyVault::decrypt)
            override fun save(secret: String) = prefs.put("token_enc", KeyVault.encrypt(secret))
            override fun delete() = prefs.put("token_enc", null)
        },
        device = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80),
    )
}

private fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()
