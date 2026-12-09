package app.etranslator.account

import android.content.Context
import app.etranslator.R

/** Thông báo cho người dùng theo mã lỗi của máy chủ expanda (theo ngôn ngữ giao diện). */
fun ApiError.text(context: Context): String = when (code) {
    "network" -> context.getString(R.string.aerr_network)
    "invalid_credentials" -> context.getString(R.string.aerr_invalid_credentials)
    "account_locked" -> context.getString(R.string.aerr_account_locked, ((retryAfter ?: 900) + 59) / 60)
    "email_not_allowed" -> context.getString(R.string.aerr_email_not_allowed)
    "email_taken" -> context.getString(R.string.aerr_email_taken)
    "username_taken" -> context.getString(R.string.aerr_username_taken)
    "invalid_username" -> context.getString(R.string.aerr_invalid_username)
    "invalid_email" -> context.getString(R.string.aerr_invalid_email)
    "password_too_short" -> context.getString(R.string.aerr_password_too_short)
    "code_invalid" -> context.getString(R.string.aerr_code_invalid)
    "code_expired" -> context.getString(R.string.aerr_code_expired)
    "wait_before_resend" -> context.getString(R.string.aerr_wait_resend, retryAfter ?: 60)
    "mail_failed" -> context.getString(R.string.aerr_mail_failed)
    "account_blocked" -> context.getString(R.string.aerr_account_blocked)
    "account_pending" -> context.getString(R.string.aerr_account_pending)
    "too_many_requests" -> context.getString(R.string.aerr_too_many)
    "no_balance" -> context.getString(R.string.aerr_no_balance)
    "invalid_purchase", "purchase_used", "play_unreachable", "play_not_configured" -> context.getString(R.string.aerr_purchase_failed)
    "payment_not_configured" -> context.getString(R.string.aerr_payment_not_configured)
    "too_many_pending_orders" -> context.getString(R.string.aerr_too_many_pending)
    "user_key_limit" -> context.getString(R.string.aerr_key_limit)
    "global_key_limit", "upstream_error", "upstream_unreachable" -> context.getString(R.string.aerr_service)
    "invalid_google_token", "google_unreachable" -> context.getString(R.string.aerr_google_failed)
    "google_not_configured" -> context.getString(R.string.aerr_service)
    "email_not_verified_google" -> context.getString(R.string.aerr_google_unverified)
    else -> context.getString(R.string.aerr_generic, code)
}
