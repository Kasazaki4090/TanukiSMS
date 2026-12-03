package io.github.tanukisms.app.receiver

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_COPY_OTP) {
            val code = intent.getStringExtra(EXTRA_OTP_CODE).orEmpty()
            if (code.isNotBlank()) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("OTP Code", code))
                Toast.makeText(context, "已复制验证码 $code", Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        const val ACTION_COPY_OTP = "io.github.tanukisms.action.COPY_OTP"
        const val EXTRA_OTP_CODE = "otp_code"
    }
}
