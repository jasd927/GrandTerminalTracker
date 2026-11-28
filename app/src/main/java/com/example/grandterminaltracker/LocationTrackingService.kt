package com.example.grandterminaltracker

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import com.google.firebase.database.FirebaseDatabase

class LocationTrackingService : Service() {

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private var busId: String = ""
    private var busName: String = ""
    private var bodyNumber: String = ""

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        busName = intent?.getStringExtra("BUS_NAME") ?: "Bus"
        bodyNumber = intent?.getStringExtra("BODY_NUMBER") ?: "0000"
        busId = "${busName.replace(" ", "_")}_$bodyNumber"

        startForeground(101, createNotification("$busName #$bodyNumber"))

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val speedKmh = loc.speed * 3.6

                val telemetry = BusTelemetry(
                    busId = busId,
                    busName = busName,
                    bodyNumber = bodyNumber,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    speedKmh = speedKmh,
                    lastUpdated = System.currentTimeMillis()
                )

                FirebaseDatabase.getInstance()
                    .getReference("active_buses")
                    .child(busId)
                    .setValue(telemetry)
            }
        }

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )

        return START_STICKY
    }

    private fun createNotification(busLabel: String): Notification {
        val channelId = "bus_tracking_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Live Bus GPS Broadcast",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Broadcasting Live Location")
            .setContentText("Active Fleet: $busLabel")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::locationCallback.isInitialized) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
        }
        if (busId.isNotEmpty()) {
            FirebaseDatabase.getInstance().getReference("active_buses").child(busId).removeValue()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
