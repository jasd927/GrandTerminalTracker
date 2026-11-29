package com.example.grandterminaltracker

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.database.FirebaseDatabase

class LocationTrackingService : Service() {

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private var busId: String = ""
    private var busName: String = ""
    private var bodyNumber: String = ""
    private val dbUrl = "https://grandterminaltracker-default-rtdb.asia-southeast1.firebasedatabase.app/"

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
        showToast("Acquiring GPS fix for $busName #$bodyNumber...")

        fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                pushLocationToFirebase(loc, isFirst = true)
            } else {
                val cts = CancellationTokenSource()
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnSuccessListener { freshLoc ->
                        if (freshLoc != null) {
                            pushLocationToFirebase(freshLoc, isFirst = true)
                        } else {
                            showToast("GPS returned null — turn ON Location & Google Location Accuracy")
                        }
                    }
                    .addOnFailureListener { e ->
                        showToast("GPS Error: ${e.message}")
                    }
            }
        }

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(0f)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                pushLocationToFirebase(loc, isFirst = false)
            }
        }

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )

        return START_STICKY
    }

    private fun pushLocationToFirebase(loc: Location, isFirst: Boolean) {
        val speedKmh = if (loc.hasSpeed()) loc.speed * 3.6 else 0.0

        val telemetry = BusTelemetry(
            busId = busId,
            busName = busName,
            bodyNumber = bodyNumber,
            latitude = loc.latitude,
            longitude = loc.longitude,
            speedKmh = speedKmh,
            lastUpdated = System.currentTimeMillis()
        )

        FirebaseDatabase.getInstance(dbUrl)
            .getReference("active_buses")
            .child(busId)
            .setValue(telemetry)
            .addOnSuccessListener {
                if (isFirst) {
                    showToast("LIVE in Firebase! ($busName #$bodyNumber)")
                }
            }
            .addOnFailureListener { e ->
                showToast("Firebase Error: ${e.message}")
            }
    }

    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        }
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
            FirebaseDatabase.getInstance(dbUrl)
                .getReference("active_buses")
                .child(busId)
                .removeValue()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
