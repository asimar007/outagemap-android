package com.outagemap.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build

/**
 * Posts the alerts AlertRules decided on. One notification per service, replaced as its status changes,
 * with the service's logo as its picture. The small status-bar icon stays the app's own, because
 * Android draws it as a single-colour silhouette. Channels and ids are unchanged from the Java version.
 */
object Notifier {
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_MAINTENANCE = "maintenance"
    const val CHANNEL_RECOVERIES = "recoveries"
    const val EXTRA_SERVICE = "com.outagemap.app.extra.SERVICE"
    const val ACTION_OPEN_SERVICE = "com.outagemap.app.action.OPEN_SERVICE"
    private const val TEST_ID = NotificationText.TEST_ID

    // Primer colours, as in web/app/globals.css
    private const val COLOR_OUTAGE = 0xFFCF222E.toInt()
    private const val COLOR_DEGRADED = 0xFF9A6700.toInt()
    private const val COLOR_MAINTENANCE = 0xFF0969DA.toInt()
    private const val COLOR_OPERATIONAL = 0xFF1F883D.toInt()

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val alerts = NotificationChannel(CHANNEL_ALERTS, "Outages and degraded performance", NotificationManager.IMPORTANCE_HIGH)
        alerts.description = "A service you follow went down or got worse."
        val maintenance = NotificationChannel(CHANNEL_MAINTENANCE, "Scheduled maintenance", NotificationManager.IMPORTANCE_DEFAULT)
        maintenance.description = "A service you follow started maintenance."
        val recoveries = NotificationChannel(CHANNEL_RECOVERIES, "Recoveries", NotificationManager.IMPORTANCE_DEFAULT)
        recoveries.description = "A service you follow is operational again."
        nm.createNotificationChannels(listOf(alerts, maintenance, recoveries))
    }

    fun canPost(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
                c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val nm = c.getSystemService(NotificationManager::class.java)
        return nm != null && nm.areNotificationsEnabled()
    }

    fun deliver(c: Context, alerts: List<AlertRules.Alert>, services: List<ServiceInfo>, now: Long) {
        if (alerts.isEmpty()) return
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        ensureChannels(c)
        val allowed = canPost(c)

        val showing = HashSet<Int>()
        try {
            for (sbn in nm.activeNotifications) showing.add(sbn.id)
        } catch (e: RuntimeException) {
            // Treat as nothing showing.
        }

        for (a in alerts) {
            val s = Monitor.find(services, a.service) ?: continue
            val id = NotificationText.idFor(s.name)
            if (a.kind == AlertRules.CLEARED) {
                nm.cancel(id)
                continue
            }
            // Easing off only refreshes a notice that is still on screen.
            if (a.kind == AlertRules.EASED && id !in showing) continue
            if (!allowed) continue
            nm.notify(id, build(c, a, s, id, now))
        }
    }

    private fun build(c: Context, a: AlertRules.Alert, s: ServiceInfo, id: Int, now: Long): Notification {
        val channel: String
        val color: Int
        if (a.kind == AlertRules.RECOVERED) {
            channel = CHANNEL_RECOVERIES
            color = COLOR_OPERATIONAL
        } else if (a.status == Status.MAINTENANCE) {
            channel = CHANNEL_MAINTENANCE
            color = COLOR_MAINTENANCE
        } else {
            channel = CHANNEL_ALERTS
            color = if (a.status == Status.OUTAGE) COLOR_OUTAGE else COLOR_DEGRADED
        }
        val title = NotificationText.title(a, s.name)
        val text = NotificationText.body(a, s.host(), now)

        val b = Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_stat_outage)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setColor(color)
                .setWhen(now)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openApp(c, s.name, id))
                .addAction(Notification.Action.Builder(
                        Icon.createWithResource(c, R.drawable.ic_stat_outage), "Open status page", openUrl(c, s.url, id)).build())
        logo(c, s.name)?.let { b.setLargeIcon(Icon.createWithBitmap(it)) }
        if (a.kind == AlertRules.EASED) b.setOnlyAlertOnce(true)
        return b.build()
    }

    /**
     * The service's logo on a white disc, for the notification's picture. Drawn with the light
     * theme's colours whatever the phone's theme, because the disc behind it is always white.
     */
    private fun logo(c: Context, service: String): Bitmap? {
        val res = Logos.of(service)
        if (res == 0) return null
        return try {
            val config = Configuration(c.resources.configuration)
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
            val drawable = c.createConfigurationContext(config).getDrawable(res) ?: return null
            val size = Math.round(64 * c.resources.displayMetrics.density)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val r = size / 2f
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(r, r, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = size / 64f
            paint.color = 0xFFD1D9E0.toInt()
            canvas.drawCircle(r, r, r - paint.strokeWidth / 2, paint)
            val inset = Math.round(size * 0.24f)
            drawable.setBounds(inset, inset, size - inset, size - inset)
            drawable.draw(canvas)
            bitmap
        } catch (e: RuntimeException) {
            null // the alert still goes out, without a picture
        }
    }

    /** Removes the alerts of services the user no longer follows (or of every service when alerts are off). */
    fun clearUnfollowed(c: Context, settings: NotifySettings, services: List<ServiceInfo>) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        for (s in services) {
            if (!settings.enabled || settings.isMuted(s.name)) nm.cancel(NotificationText.idFor(s.name))
        }
    }

    /** Returns false when Android won't show it (permission denied or notifications off). */
    fun postTest(c: Context): Boolean {
        ensureChannels(c)
        if (!canPost(c)) return false
        val nm = c.getSystemService(NotificationManager::class.java) ?: return false
        val text = "You'll get an alert like this when a service you follow goes down."
        val n = Notification.Builder(c, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_stat_outage)
                .setContentTitle("Notifications are working")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setColor(COLOR_OPERATIONAL)
                .setAutoCancel(true)
                .setContentIntent(openApp(c, null, TEST_ID))
                .build()
        nm.notify(TEST_ID, n)
        return true
    }

    private fun openApp(c: Context, service: String?, requestCode: Int): PendingIntent {
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (service != null) i.setAction(ACTION_OPEN_SERVICE).putExtra(EXTRA_SERVICE, service)
        return PendingIntent.getActivity(c, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun openUrl(c: Context, url: String, requestCode: Int): PendingIntent {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(c, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
