package app.etranslator.account

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import app.etranslator.diag.EventLog
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * Client ID OAuth loại Web của expanda (Google Cloud Console, project expanda). Không phải bí mật.
 * Client loại Android (package app.etranslator + SHA-1 khóa ký) chỉ cần tồn tại trên Console, không dùng mã của nó ở đây.
 */
const val GOOGLE_WEB_CLIENT_ID = "462010840994-l253li616o7i828s5p48tq9n9p93geid.apps.googleusercontent.com"

/**
 * Mở bảng "Đăng nhập bằng Google" của Android và trả ID token (máy chủ expanda tự kiểm tra).
 * null = người dùng đóng bảng. Lỗi khác (không có Google Play, không tới được Google, ví dụ ở Trung Quốc không VPN)
 * thì ném [ApiError] "invalid_google_token" để màn hình hiện thông báo chung.
 * [context] phải là Activity (Credential Manager cần để hiện giao diện).
 */
suspend fun googleIdToken(context: Context): String? {
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(GetSignInWithGoogleOption.Builder(GOOGLE_WEB_CLIENT_ID).build())
        .build()
    val result = try {
        CredentialManager.create(context).getCredential(context, request)
    } catch (e: GetCredentialCancellationException) {
        return null
    } catch (e: GetCredentialException) {
        EventLog.log("account", "google sign-in failed: ${e.type}: ${e.message}")
        throw ApiError("invalid_google_token", 0)
    }
    val cred = result.credential
    if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleIdTokenCredential.createFrom(cred.data).idToken
    }
    EventLog.log("account", "google sign-in: unexpected credential ${cred.type}")
    throw ApiError("invalid_google_token", 0)
}
