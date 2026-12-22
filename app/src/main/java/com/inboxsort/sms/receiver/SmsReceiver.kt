package com.inboxsort.sms.receiver

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.inboxsort.sms.MainActivity
import com.inboxsort.sms.data.SmsCategory
import com.inboxsort.sms.data.SmsClassifier
import com.inboxsort.sms.data.SmsRepository

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isEmpty()) return

        val subId = intent.getIntExtra(
            "android.telephony.extra.SUBSCRIPTION_INDEX",
            intent.getIntExtra(
                "subscription",
                SubscriptionManager.getDefaultSmsSubscriptionId()
            )
        )

        val grouped = messages.groupBy { it.originatingAddress ?: "Unknown" }
        val repo = SmsRepository(context)
        val simLabel = repo.getSimLabel(subId, repo.getActiveSims())

        ensureChannel(context)

        for ((sender, parts) in grouped) {
            val fullBody = parts.joinToString(separator = "") { it.messageBody ?: "" }
            val timestamp = parts.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()

            repo.insertIncomingSms(sender, fullBody, timestamp, subId)

            val category = SmsClassifier.classify(sender, fullBody)
            val otp = if (category == SmsCategory.OTP) SmsClassifier.extractOtp(fullBody) else null

            showNotification(
                context = context,
                sender = sender,
                displayName = repo.resolveDisplayName(sender),
                body = fullBody,
                category = category,
                otp = otp,
                simLabel = simLabel
            )
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SMS Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming SMS notifications with SIM badge and OTP quick-copy"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun showNotification(
        context: Context,
        sender: String,
        displayName: String,
        body: String,
        category: SmsCategory,
        otp: String?,
        simLabel: String?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = (sender.hashCode() + System.currentTimeMillis().toInt())

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val titleParts = buildList {
            add(displayName)
            add(category.label)
            if (!simLabel.isNullOrBlank()) add(simLabel)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(titleParts.joinToString(" • "))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPending)
            .setAutoCancel(true)

        if (!otp.isNullOrBlank()) {
            val copyIntent = Intent(context, CopyOtpReceiver::class.java).apply {
                putExtra(CopyOtpReceiver.EXTRA_OTP, otp)
                putExtra(CopyOtpReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val copyPending = PendingIntent.getBroadcast(
                context,
                notifId + 1,
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_menu_edit,
                "Copy OTP $otp",
                copyPending
            )
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    companion object {
        const val CHANNEL_ID = "inboxsort_sms_channel"
    }
}
