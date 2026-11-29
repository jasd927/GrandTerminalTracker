package com.example.grandterminaltracker

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.database.FirebaseDatabase

class DriverActivity : AppCompatActivity() {

    private var isBroadcasting = false
    private lateinit var etBusName: EditText
    private lateinit var etBodyNumber: EditText
    private lateinit var btnToggle: Button
    private lateinit var tvStatus: TextView
    private val dbUrl = "https://grandterminaltracker-default-rtdb.asia-southeast1.firebasedatabase.app/"
    private lateinit var fusedClient: FusedLocationProviderClient
    private var foregroundCallback: LocationCallback? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        if (fineGranted || coarseGranted) {
            startTrackingService()
        } else {
            Toast.makeText(this, "Location permission is required!", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_driver)

        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        etBusName = findViewById(R.id.etBusName)
        etBodyNumber = findViewById(R.id.etBodyNumber)
        btnToggle = findViewById(R.id.btnToggleBroadcast)
        tvStatus = findViewById(R.id.tvDriverStatus)

        btnToggle.setOnClickListener {
            if (!isBroadcasting) checkPermissionsAndStart() else stopTrackingService()
        }
    }

    private fun checkPermissionsAndStart() {
        val name = etBusName.text.toString().trim()
        val number = etBodyNumber.text.toString().trim()
        if (name.isEmpty() || number.isEmpty()) {
            Toast.makeText(this, "Enter both Bus Name and Body Number", Toast.LENGTH_SHORT).show()
            return
        }

        val requiredPerms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requiredPerms.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missing = requiredPerms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) startTrackingService()
        else permissionLauncher.launch(missing.toTypedArray())
    }

    @SuppressLint("MissingPermission")
    private fun startTrackingService() {
        val name = etBusName.text.toString().trim()
        val number = etBodyNumber.text.toString().trim()
        val busId = "${name.replace(" ", "_")}_$number"

        fusedClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                uploadPoint(busId, name, number, loc, showToast = true)
            } else {
                val cts = CancellationTokenSource()
                fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnSuccessListener { freshLoc ->
                        if (freshLoc != null) {
                            uploadPoint(busId, name, number, freshLoc, showToast = true)
                        } else {
                            Toast.makeText(
                                this,
                                "Please turn ON Location & Google Location Accuracy in Settings!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
            }
        }

        val req = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(0f)
            .build()

        foregroundCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                uploadPoint(busId, name, number, loc, showToast = false)
            }
        }
        fusedClient.requestLocationUpdates(req, foregroundCallback!!, Looper.getMainLooper())

        val serviceIntent = Intent(this, LocationTrackingService::class.java).apply {
            putExtra("BUS_ID", busId)
            putExtra("BUS_NAME", name)
            putExtra("BODY_NUMBER", number)
        }
        ContextCompat.startForegroundService(this, serviceIntent)

        isBroadcasting = true
        etBusName.isEnabled = false
        etBodyNumber.isEnabled = false
        btnToggle.text = "Stop Trip Broadcast"
        tvStatus.text = "Status: LIVE Broadcasting ($name #$number)"
    }

    private fun uploadPoint(
        busId: String,
        name: String,
        number: String,
        loc: Location,
        showToast: Boolean
    ) {
        val speedKmh = if (loc.hasSpeed()) loc.speed * 3.6 else 0.0
        val telemetry = BusTelemetry(
            busId = busId,
            busName = name,
            bodyNumber = number,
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
                if (showToast) {
                    Toast.makeText(this, "LIVE in Firebase! ($name #$number)", Toast.LENGTH_SHORT).show()
                }
            }
            .addOnFailureListener { e ->
                if (showToast) {
                    Toast.makeText(this, "Firebase Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun stopTrackingService() {
        foregroundCallback?.let { fusedClient.removeLocationUpdates(it) }
        foregroundCallback = null
        stopService(Intent(this, LocationTrackingService::class.java))
        isBroadcasting = false
        etBusName.isEnabled = true
        etBodyNumber.isEnabled = true
        btnToggle.text = "Start Trip Broadcast"
        tvStatus.text = "Status: Offline"
    }

    override fun onDestroy() {
        super.onDestroy()
        foregroundCallback?.let { fusedClient.removeLocationUpdates(it) }
    }
}
