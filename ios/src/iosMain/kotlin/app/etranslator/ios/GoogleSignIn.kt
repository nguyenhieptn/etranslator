@file:OptIn(ExperimentalForeignApi::class)

package app.etranslator.ios

import app.etranslator.platform.Log
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorCodeCanceledLogin
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLQueryItem
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault
import platform.UIKit.UIApplication
import platform.darwin.NSObject

/** Client ID OAuth loại iOS (Google Cloud Console, project expanda, bundle app.etranslator.dev). Không phải bí mật. */
const val GOOGLE_IOS_CLIENT_ID = "462010840994-ech5gj3cbponq774f3cisuibtqlsn6bs.apps.googleusercontent.com"
private val REDIRECT_SCHEME = "com.googleusercontent.apps." + GOOGLE_IOS_CLIENT_ID.removeSuffix(".apps.googleusercontent.com")
private val REDIRECT_URI = "$REDIRECT_SCHEME:/oauthredirect"

/**
 * "Đăng nhập bằng Google" trên iPhone không cần SDK của Google: OAuth 2.0 + PKCE trong ASWebAuthenticationSession
 * (trang đăng nhập Google của hệ thống, dùng chung phiên Safari), đổi mã lấy ID token (client iOS không có secret).
 * Trả ID token cho máy chủ expanda kiểm tra; null = người dùng đóng trang. Lỗi khác ném Exception.
 */
object GoogleSignIn {
    private val http by lazy { HttpClient(Darwin) }
    private var session: ASWebAuthenticationSession? = null // giữ tham chiếu tới khi xong

    private val anchor = object : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
        override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor =
            UIApplication.sharedApplication.keyWindow
    }

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun idToken(): String? {
        val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val verifier = b64.encode(random(32))
        val challenge = b64.encode(sha256(verifier.encodeToByteArray()))
        val state = b64.encode(random(16))
        val url = "https://accounts.google.com/o/oauth2/v2/auth" +
            "?client_id=${GOOGLE_IOS_CLIENT_ID.encodeURLParameter()}" +
            "&redirect_uri=${REDIRECT_URI.encodeURLParameter()}" +
            "&response_type=code&scope=${"openid email profile".encodeURLParameter()}" +
            "&code_challenge=$challenge&code_challenge_method=S256&state=$state&prompt=select_account"
        val callback = withContext(Dispatchers.Main) { authorize(url) } ?: return null
        val items = NSURLComponents(uRL = callback, resolvingAgainstBaseURL = false).queryItems.orEmpty()
            .associate { (it as NSURLQueryItem).name to (it.value ?: "") }
        if (items["state"] != state) throw IllegalStateException("google: state mismatch")
        items["error"]?.let { throw IllegalStateException("google: $it") }
        val code = items["code"] ?: throw IllegalStateException("google: no code")
        val res = http.submitForm(
            "https://oauth2.googleapis.com/token",
            parameters {
                append("code", code)
                append("client_id", GOOGLE_IOS_CLIENT_ID)
                append("redirect_uri", REDIRECT_URI)
                append("code_verifier", verifier)
                append("grant_type", "authorization_code")
            },
        )
        val body = res.bodyAsText()
        if (res.status.value !in 200..299) {
            Log.log("account", "google token exchange HTTP ${res.status.value}")
            throw IllegalStateException("google: token HTTP ${res.status.value}")
        }
        return Json.parseToJsonElement(body).jsonObject["id_token"]?.jsonPrimitive?.content
            ?: throw IllegalStateException("google: no id_token")
    }

    private suspend fun authorize(url: String): NSURL? = suspendCancellableCoroutine { cont ->
        val s = ASWebAuthenticationSession(NSURL(string = url), REDIRECT_SCHEME) { callback, error ->
            session = null
            when {
                callback != null -> cont.resume(callback)
                error?.code == ASWebAuthenticationSessionErrorCodeCanceledLogin -> cont.resume(null)
                else -> {
                    Log.log("account", "google sign-in failed: ${error?.code} ${error?.localizedDescription}")
                    cont.resume(null).also { failed = true }
                }
            }
        }
        failed = false
        s.presentationContextProvider = anchor
        s.prefersEphemeralWebBrowserSession = false
        session = s
        if (!s.start()) {
            session = null
            cont.resume(null)
        }
        cont.invokeOnCancellation { s.cancel() }
    }

    /** Lần đăng nhập gần nhất hỏng vì lỗi (không phải người dùng bấm đóng). */
    var failed = false
        private set

    private fun random(n: Int): ByteArray {
        val b = ByteArray(n)
        b.usePinned { SecRandomCopyBytes(kSecRandomDefault, n.convert(), it.addressOf(0)) }
        return b
    }

    private fun sha256(data: ByteArray): ByteArray {
        val out = UByteArray(CC_SHA256_DIGEST_LENGTH)
        data.usePinned { d -> out.usePinned { o -> CC_SHA256(d.addressOf(0), data.size.convert(), o.addressOf(0)) } }
        return out.asByteArray()
    }
}
