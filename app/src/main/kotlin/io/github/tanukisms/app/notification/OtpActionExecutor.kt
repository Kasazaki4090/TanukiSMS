package io.github.tanukisms.app.notification

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.tanukisms.app.service.AutoInputAccessibilityService
import io.github.tanukisms.rules.model.OtpActionSettings

object OtpActionExecutor {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun execute(
        context: Context,
        code: String,
        company: String?,
        sender: String,
        actions: OtpActionSettings,
        alreadyAutoInput: Boolean = false,
    ) {
        if (code.isBlank()) return
        val label = company?.takeIf { it.isNotBlank() } ?: sender

        if (actions.copyToClipboard) {
            mainHandler.post {
                runCatching {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("OTP Code", code))
                }
            }
        }

        if (actions.showToast) {
            mainHandler.post {
                val suffix = if (actions.copyToClipboard) "（已复制）" else ""
                Toast.makeText(
                    context.applicationContext,
                    "$label 验证码: $code$suffix",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }

        if (actions.showNotification) {
            TanukiNotificationHelper.showOtpNotification(
                context = context,
                code = code,
                company = company,
                sender = sender,
                autoCancelSec = actions.autoCancelNotificationSec,
            )
        }

        if (actions.autoInput && !alreadyAutoInput) {
            mainHandler.postDelayed(
                { AutoInputAccessibilityService.instance?.tryInputCode(code, actions.autoEnter) },
                actions.autoInputDelayMs.coerceIn(50L, 5000L),
            )
        }
    }
}
