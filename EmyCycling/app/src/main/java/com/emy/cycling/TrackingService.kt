package com.emy.cycling

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat

class TrackingService : Service(), LocationListener {
    private lateinit var lm: LocationManager

    override fun onBind(i: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val n = buildNotif("Merekam perjalanan…")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(1, n)
        try {
            lm.removeUpdates(this)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        } catch (e: SecurityException) {
            stopSelf()
        }
        return START_STICKY
    }

    private fun buildNotif(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("track", "Perekaman perjalanan", NotificationManager.IMPORTANCE_LOW))
        }
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "track")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Emy Cycling")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onLocationChanged(loc: Location) {
        val auto = getSharedPreferences("emy", MODE_PRIVATE).getBoolean("auto_pause", true)
        Tracker.onLocation(loc, auto)
        if (Tracker.running) {
            val txt = "%.2f km · %s".format(Tracker.distanceM / 1000.0, fmtDur(Tracker.movingSec.toLong()))
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, buildNotif(txt))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}

    override fun onDestroy() {
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        super.onDestroy()
    }
}
