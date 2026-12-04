package io.github.tanukisms.app.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.tanukisms.app.TanukiSmsApplication
import io.github.tanukisms.app.notification.OtpActionExecutor
import io.github.tanukisms.rules.model.SmsDecision
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * ContentProvider invoked synchronously by AOSP `TanukiSmsBridge` inside
 * `InboundSmsHandler.dispatchIntent` when TanukiSMS is built into `system_ext/priv-app`.
 */
class TanukiTelephonyProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val callingUid = Binder.getCallingUid()
        if (callingUid != Process.PHONE_UID &&
            callingUid != Process.SYSTEM_UID &&
            callingUid != Process.myUid()
        ) {
            return null
        }

        if (method != METHOD_EVALUATE || extras == null) {
            return null
        }

        val app = context?.applicationContext as? TanukiSmsApplication ?: return null
        val sender = extras.getString("sender").orEmpty()
        val body = extras.getString("body").orEmpty()
        val subId = extras.getInt("subId", -1)
        val phoneId = extras.getInt("phoneId", -1)
        val timestamp = extras.getLong("timestamp", System.currentTimeMillis())
        val isContact = extras.getBoolean("isContact", false)

        val decision = runBlocking {
            withTimeoutOrNull(1500L) {
                app.repository.handleSystemBuiltInSms(
                    sender = sender,
                    body = body,
                    subId = subId,
                    phoneId = phoneId,
                    timestamp = timestamp,
                    isContact = isContact,
                )
            }
        } ?: return Bundle().apply { putBoolean("shouldBlock", false) }

        if (decision is SmsDecision.OtpAllow) {
            OtpActionExecutor.execute(
                context = app,
                code = decision.otp.code,
                company = decision.otp.company,
                sender = sender,
                actions = decision.actions,
                alreadyAutoInput = false,
            )
        }

        return Bundle().apply {
            putBoolean("shouldBlock", decision.shouldBlock)
            if (decision is SmsDecision.OtpAllow) {
                putString("otpCode", decision.otp.code)
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val METHOD_EVALUATE = "evaluate"
    }
}
