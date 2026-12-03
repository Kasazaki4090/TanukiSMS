package io.github.tanukisms.app.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.tanukisms.app.MainActivity
import io.github.tanukisms.app.receiver.NotificationActionReceiver

object TanukiNotificationHelper {
    const val CHANNEL_OTP = "tanuki_otp_channel"
    const val CHANNEL_SPAM = "tanuki_spam_channel"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val otpChannel = NotificationChannel(
            CHANNEL_OTP,
            "验证码提取提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "收到短信验证码并自动提取时显示快捷复制通知"
        }
        val spamChannel = NotificationChannel(
            CHANNEL_SPAM,
            "垃圾短信拦截提醒",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "垃圾短信被拦截并移入回收箱时的静默记录通知"
        }
        manager.createNotificationChannel(otpChannel)
        manager.createNotificationChannel(spamChannel)
    }

    fun showOtpNotification(
        context: Context,
        code: String,
        company: String?,
        sender: String,
        autoCancelSec: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            code.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val copyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_COPY_OTP
            putExtra(NotificationActionReceiver.EXTRA_OTP_CODE, code)
        }
        val copyPending = PendingIntent.getBroadcast(
            context,
            code.hashCode() + 1,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val titlePrefix = company?.takeIf { it.isNotBlank() } ?: sender
        val builder = NotificationCompat.Builder(context, CHANNEL_OTP)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("$titlePrefix · 验证码 $code")
            .setContentText("点击复制验证码到剪贴板")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(android.R.drawable.ic_menu_edit, "复制 $code", copyPending)

        if (autoCancelSec > 0) {
            builder.setTimeoutAfter(autoCancelSec * 1000L)
        }

        NotificationManagerCompat.from(context).notify(code.hashCode(), builder.build())
    }
}
