package com.nexus.studio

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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service that keeps the process alive while meetings, planning,
 * or agent tasks are in flight. Without it Android kills the whole process
 * (and every coroutine) when the app sits backgrounded with the screen off.
 */
class KeeperService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(
            CHANNEL, "NEXUS Office", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Agent office sedang bekerja di background"
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(this, 0,
            packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("NEXUS AI Office")
            .setContentText("Agent sedang rapat / mengerjakan task")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID, n)
        }
        return START_STICKY
    }

    companion object {
        private const val CHANNEL = "nexus_keeper"
        private const val ID = 42

        fun start(ctx: Context) {
            val i = Intent(ctx, KeeperService::class.java)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, KeeperService::class.java))
        }
    }
}

/** Reference-counted keep-alive for background work. */
object Keeper {
    private var count = 0

    @Synchronized fun acquire(ctx: Context) {
        count++
        KeeperService.start(ctx)
    }

    @Synchronized fun release(ctx: Context) {
        if (count > 0) count--
        if (count == 0) KeeperService.stop(ctx)
    }
}
