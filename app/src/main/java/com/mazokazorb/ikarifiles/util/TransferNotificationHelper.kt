package com.mazokazorb.ikarifiles.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mazokazorb.ikarifiles.MainActivity
import com.mazokazorb.ikarifiles.R

class TransferCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TransferNotificationHelper.ACTION_CANCEL_TRANSFER) return
        val taskId = intent.getIntExtra(TransferNotificationHelper.EXTRA_TASK_ID, -1)
        if (taskId > 0) {
            TransferQueueManager.cancel(taskId)
        }
    }
}

object TransferNotificationHelper {
    const val CHANNEL_ID = "ikarifiles_transfers"
    const val PROGRESS_NOTIF_ID = 4201
    const val RESULT_NOTIF_ID = 4202
    const val ACTION_CANCEL_TRANSFER = "com.mazokazorb.ikarifiles.action.CANCEL_TRANSFER"
    const val EXTRA_TASK_ID = "extra_task_id"

    @Volatile
    private var lastUpdateMs = 0L

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.transfer_notif_channel),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.transfer_notif_channel_desc)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun updateProgress(context: Context, head: TransferTask, pendingCount: Int, force: Boolean = false) {
        if (!canNotify(context)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateMs < 400L) return
        lastUpdateMs = now
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            PROGRESS_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(context, TransferCancelReceiver::class.java).apply {
            action = ACTION_CANCEL_TRANSFER
            putExtra(EXTRA_TASK_ID, head.id)
        }
        val cancelPi = PendingIntent.getBroadcast(
            context,
            head.id,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val indeterminate = head.totalBytes <= 0L
        val max = if (indeterminate) 0 else 100
        val progress = if (indeterminate) 0 else ((head.doneBytes * 100L) / head.totalBytes).toInt().coerceIn(0, 100)
        val title = if (pendingCount > 1) "${head.label} ($pendingCount)" else head.label
        val speedTxt = TransferQueueManager.formatSpeed(head.speedBytesPerSec)
        val etaTxt = TransferQueueManager.formatEta(head.etaSeconds)
        val extraStats = listOf(speedTxt, if (etaTxt.isNotEmpty()) "~$etaTxt" else "").filter { it.isNotEmpty() }.joinToString(" • ")
        val baseSub = if (indeterminate) {
            if (head.doneBytes > 0L) FormatUtils.formatBytes(head.doneBytes)
            else context.getString(R.string.transfer_notif_working)
        } else {
            "${FormatUtils.formatBytes(head.doneBytes)} / ${FormatUtils.formatBytes(head.totalBytes)} ($progress%)"
        }
        val sub = if (extraStats.isNotEmpty()) "$baseSub • $extraStats" else baseSub

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(sub)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(max, progress, indeterminate)
            .setContentIntent(openPi)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.transfer_notif_cancel),
                cancelPi
            )
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(PROGRESS_NOTIF_ID, notif) }
    }

    fun cancelProgress(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(PROGRESS_NOTIF_ID) }
    }

    fun showResult(context: Context, label: String, success: Boolean, error: String? = null) {
        if (!canNotify(context)) return
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            RESULT_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (success) {
            context.getString(R.string.transfer_notif_done)
        } else {
            context.getString(R.string.transfer_notif_failed)
        }
        val text = if (success) label else listOfNotNull(label, error).joinToString(" — ")

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error
            )
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(RESULT_NOTIF_ID, notif) }
    }
}
