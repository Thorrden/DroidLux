package dev.droidlux.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import dev.droidlux.MainActivity
import dev.droidlux.R

/**
 * Keeps the app process alive while Linux runs or an install is going, so Android doesn't kill a session the
 * moment the user switches apps. Shows one quiet notification with a Stop button. Can be turned off in Settings.
 */
class LinuxService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Sessions.stopEverything(this)
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Linux running", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, LinuxService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_linux)
            .setContentTitle(if (Installer.busy) "Downloading and installing…" else "Linux is running")
            .setContentText("Tap to open DroidLux")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop Linux", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "linux"
        private const val ACTION_STOP = "dev.droidlux.STOP"

        /** Starts or stops the service to match what is running. */
        fun update(ctx: Context) {
            val app = ctx.applicationContext
            val keep = app.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("background", false)
            val needed = Installer.busy || (keep && Sessions.running.value.isNotEmpty())
            val i = Intent(app, LinuxService::class.java)
            runCatching { if (needed) app.startForegroundService(i) else app.stopService(i) }
        }
    }
}
