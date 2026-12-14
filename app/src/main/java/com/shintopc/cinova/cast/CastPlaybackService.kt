package com.shintopc.cinova.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.shintopc.cinova.R

/**
 * Foreground service kept alive during active Chromecast sessions so Android does not freeze
 * [CastMediaProxy], [CastSubtitleServer], or network sockets when the phone screen turns off.
 */
class CastPlaybackService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                CastSupport.disconnect(this)
                CastSubtitleServer.stop()
                CastMediaProxy.stop()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val device = intent?.getStringExtra(EXTRA_DEVICE).orEmpty().ifBlank { "Chromecast" }
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Casting media" }
                ensureChannel()
                val notification = buildNotification(device, title)
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceCompat.startForeground(
                            this,
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Failed to enter foreground for CastPlaybackService: ${err.message}")
                }
                acquireLocks()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseLocks()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            runCatching {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CINOVA:CastPlaybackWakeLock").apply {
                    setReferenceCounted(false)
                    acquire(MAX_LOCK_MS)
                }
            }
        }
        if (wifiLock?.isHeld != true) {
            runCatching {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "CINOVA:CastPlaybackWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Chromecast playback",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps Chromecast proxy and playback active while the screen is off"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(deviceName: String, mediaTitle: String): Notification {
        val openIntent = Intent(this, CastExpandedControllerActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, CastPlaybackService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Casting to $deviceName")
            .setContentText(mediaTitle)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Stop casting", stopPending)
            .build()
    }

    companion object {
        private const val TAG = "CastPlaybackService"
        private const val CHANNEL_ID = "cinova_cast_playback"
        private const val NOTIFICATION_ID = 4412
        private const val MAX_LOCK_MS = 4 * 60 * 60 * 1000L // 4 hours safety timeout
        private const val ACTION_START = "com.shintopc.cinova.cast.ACTION_START"
        private const val ACTION_STOP = "com.shintopc.cinova.cast.ACTION_STOP"
        private const val EXTRA_DEVICE = "device"
        private const val EXTRA_TITLE = "title"

        fun start(context: Context?, deviceName: String?, mediaTitle: String?) {
            val ctx = context?.applicationContext ?: return
            val intent = Intent(ctx, CastPlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_DEVICE, deviceName.orEmpty())
                putExtra(EXTRA_TITLE, mediaTitle.orEmpty())
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent)
                } else {
                    ctx.startService(intent)
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to start CastPlaybackService: ${err.message}")
            }
        }

        fun stop(context: Context?) {
            val ctx = context?.applicationContext ?: return
            runCatching {
                ctx.stopService(Intent(ctx, CastPlaybackService::class.java))
            }
        }
    }
}
