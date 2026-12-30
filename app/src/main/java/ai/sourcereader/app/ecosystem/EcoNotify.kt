package ai.sourcereader.app.ecosystem

import ai.sourcereader.app.R
import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** One helper owns every channel and notification for this app. */
class EcoNotify(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(NotificationManager::class.java)

    init {
        createChannels()
    }

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        EcoChannel.entries.forEach { channel ->
            val existing = manager.getNotificationChannel(channel.id)
            if (existing != null) return@forEach
            val next = NotificationChannel(channel.id, channelTitle(channel), importance(channel.importance)).apply {
                description = channelDescription(channel)
                if (channel == EcoChannel.ISSUES) enableVibration(true)
                if (channel == EcoChannel.PLAYBACK) setShowBadge(false)
            }
            manager.createNotificationChannel(next)
        }
    }

    fun post(kind: EcoNoticeKind, id: Int, body: String, title: String = EcoChannelPolicy.titleFor(kind)): Boolean {
        if (!hasPermission(appContext)) return false
        val channel = EcoChannelPolicy.channelFor(kind)
        val notification = NotificationCompat.Builder(appContext, channel.id)
            .setSmallIcon(R.drawable.ic_info)
            .setContentTitle(EcoChannelPolicy.sanitize(title))
            .setContentText(EcoChannelPolicy.sanitize(body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(EcoChannelPolicy.sanitize(body)))
            .setPriority(
                when (channel.importance) {
                    EcoImportance.HIGH -> NotificationCompat.PRIORITY_HIGH
                    EcoImportance.DEFAULT -> NotificationCompat.PRIORITY_DEFAULT
                    EcoImportance.LOW -> NotificationCompat.PRIORITY_LOW
                },
            )
            .setAutoCancel(kind != EcoNoticeKind.PLAYBACK)
            .setOnlyAlertOnce(kind != EcoNoticeKind.ISSUE_ERROR)
            .build()
        return runCatching {
            manager.notify(id, notification)
            true
        }.getOrDefault(false)
    }

    fun status(id: Int, body: String, done: Boolean = false) =
        post(if (done) EcoNoticeKind.STATUS_DONE else EcoNoticeKind.STATUS_START, id, body)

    fun packProgress(id: Int, title: String, percent: Int) = status(id, "$title: ${percent.coerceIn(0, 100)}%")

    fun issueWarning(id: Int, body: String) = post(EcoNoticeKind.ISSUE_WARNING, id, body)
    fun issueError(id: Int, body: String) = post(EcoNoticeKind.ISSUE_ERROR, id, body)
    fun lockout(retryAfterMs: Long) {
        val seconds = ((retryAfterMs + 999) / 1000).coerceAtLeast(1)
        post(EcoNoticeKind.LOCKOUT, LOCKOUT_ID, "Too many tries. Try again in $seconds seconds.")
    }

    private fun channelTitle(channel: EcoChannel): String = when (channel) {
        EcoChannel.STATUS -> "Reading status"
        EcoChannel.ISSUES -> "Reading issues and alerts"
        EcoChannel.PLAYBACK -> "Playback"
    }

    private fun channelDescription(channel: EcoChannel): String = when (channel) {
        EcoChannel.STATUS -> "Download and reading status."
        EcoChannel.ISSUES -> "Warnings, errors and lockout alerts. No document text."
        EcoChannel.PLAYBACK -> "Ongoing media controls only."
    }

    private fun importance(value: EcoImportance): Int = when (value) {
        EcoImportance.LOW -> NotificationManager.IMPORTANCE_LOW
        EcoImportance.DEFAULT -> NotificationManager.IMPORTANCE_DEFAULT
        EcoImportance.HIGH -> NotificationManager.IMPORTANCE_HIGH
    }

    companion object {
        const val LOCKOUT_ID = 4202
        private const val PREFS = "eco-notify"
        private const val KEY_ASKED = "notification_permission_asked"

        fun hasPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /** Ask once on Android 13+, after the user has seen the app. Denial never blocks reading. */
        fun askOnce(activity: Activity, request: () -> Unit) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasPermission(activity)) return
            val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_ASKED, false)) return
            prefs.edit().putBoolean(KEY_ASKED, true).apply()
            runCatching(request)
        }
    }
}
