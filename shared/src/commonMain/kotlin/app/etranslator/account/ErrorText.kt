package app.etranslator.account

import app.etranslator.text.S
import app.etranslator.text.UiText
import app.etranslator.text.text

/** Thông báo cho người dùng theo mã lỗi của máy chủ expanda (theo ngôn ngữ giao diện). */
fun ApiError.text(lang: String = UiText.lang()): String = when (code) {
    "network" -> S.aerr_network.text(lang)
    "invalid_credentials" -> S.aerr_invalid_credentials.text(lang)
    "account_locked" -> S.aerr_account_locked.text(lang, ((retryAfter ?: 900) + 59) / 60)
    "email_not_allowed" -> S.aerr_email_not_allowed.text(lang)
    "email_taken" -> S.aerr_email_taken.text(lang)
    "username_taken" -> S.aerr_username_taken.text(lang)
    "invalid_username" -> S.aerr_invalid_username.text(lang)
    "invalid_email" -> S.aerr_invalid_email.text(lang)
    "password_too_short" -> S.aerr_password_too_short.text(lang)
    "code_invalid" -> S.aerr_code_invalid.text(lang)
    "code_expired" -> S.aerr_code_expired.text(lang)
    "wait_before_resend" -> S.aerr_wait_resend.text(lang, retryAfter ?: 60)
    "mail_failed" -> S.aerr_mail_failed.text(lang)
    "account_blocked" -> S.aerr_account_blocked.text(lang)
    "account_pending" -> S.aerr_account_pending.text(lang)
    "too_many_requests" -> S.aerr_too_many.text(lang)
    "no_balance" -> S.aerr_no_balance.text(lang)
    "invalid_purchase", "purchase_used", "play_unreachable", "play_not_configured" -> S.aerr_purchase_failed.text(lang)
    "payment_not_configured" -> S.aerr_payment_not_configured.text(lang)
    "too_many_pending_orders" -> S.aerr_too_many_pending.text(lang)
    "user_key_limit" -> S.aerr_key_limit.text(lang)
    "global_key_limit", "upstream_error", "upstream_unreachable" -> S.aerr_service.text(lang)
    "invalid_google_token", "google_unreachable" -> S.aerr_google_failed.text(lang)
    "google_not_configured" -> S.aerr_service.text(lang)
    "email_not_verified_google" -> S.aerr_google_unverified.text(lang)
    else -> S.aerr_generic.text(lang, code)
}
