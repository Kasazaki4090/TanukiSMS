package io.github.tanukisms.app.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.tanukisms.app.TanukiSmsApplication
import io.github.tanukisms.app.notification.OtpActionExecutor
import io.github.tanukisms.rules.model.SmsDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
            if (decision.actions.markAsRead || decision.actions.deleteSms) {
                scheduleInboxAction(
                    context = app,
                    sender = sender,
                    body = body,
                    markAsRead = decision.actions.markAsRead,
                    deleteSms = decision.actions.deleteSms,
                )
            }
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

    private fun scheduleInboxAction(
        context: Context,
        sender: String,
        body: String,
        markAsRead: Boolean,
        deleteSms: Boolean,
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                delay(3000L)
                val inboxUri = Uri.parse("content://sms/inbox")
                val resolver = context.contentResolver
                val minDate = System.currentTimeMillis() - 60_000L
                val targetId = resolver.query(
                    inboxUri,
                    arrayOf("_id", "address", "body"),
                    "date >= ?",
                    arrayOf(minDate.toString()),
                    "date DESC",
                )?.use { cursor ->
                    var matchedId: String? = null
                    while (cursor.moveToNext()) {
                        val rowBody = cursor.getString(2) ?: ""
                        val rowAddr = cursor.getString(1) ?: ""
                        if (rowBody == body && (sender.isBlank() || rowAddr.contains(sender) || sender.contains(rowAddr))) {
                            matchedId = cursor.getString(0)
                            break
                        }
                    }
                    matchedId
                } ?: return@launch

                if (deleteSms) {
                    resolver.delete(inboxUri, "_id = ?", arrayOf(targetId))
                } else if (markAsRead) {
                    val values = ContentValues().apply {
                        put("read", 1)
                        put("seen", 1)
                    }
                    resolver.update(inboxUri, values, "_id = ?", arrayOf(targetId))
                }
            }
        }
    }
}
