package app.etranslator.account

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** [HttpCall] trên Android: OkHttp, chạy trên Dispatchers.IO. */
class OkHttpCall(private val http: OkHttpClient) : HttpCall {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    override suspend fun call(url: String, headers: Map<String, String>, body: String?): Pair<Int, ByteArray> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url)
                .apply { if (body != null) post(body.toRequestBody(jsonType)) }
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            try {
                http.newCall(req).execute().use { it.code to (it.body?.bytes() ?: ByteArray(0)) }
            } catch (e: IOException) {
                throw HttpUnreachable(e.toString())
            }
        }
}
