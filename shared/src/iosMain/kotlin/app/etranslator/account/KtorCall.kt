package app.etranslator.account

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException

/** [HttpCall] trên iOS: Ktor engine Darwin (NSURLSession). */
class KtorCall(private val client: HttpClient = HttpClient(Darwin)) : HttpCall {
    override suspend fun call(url: String, headers: Map<String, String>, body: String?): Pair<Int, ByteArray> = try {
        val res = if (body == null) {
            client.get(url) { headers.forEach { (k, v) -> header(k, v) } }
        } else {
            client.post(url) {
                headers.forEach { (k, v) -> header(k, v) }
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        res.status.value to res.readRawBytes()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw HttpUnreachable(e.toString())
    }
}
