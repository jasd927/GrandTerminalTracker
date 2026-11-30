package com.example.grandterminaltracker

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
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
    private var activeBusId = ""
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

        restoreBroadcastState()

        btnToggle.setOnClickListener {
            if (!isBroadcasting) checkPermissionsAndStart() else stopTrackingService()
        }
    }

    private fun restoreBroadcastState() {
        val prefs = getSharedPreferences("DriverBroadcastPrefs", Context.MODE_PRIVATE)
        val savedBroadcasting = prefs.getBoolean("IS_BROADCASTING", false)
        activeBusId = prefs.getString("BUS_ID", "") ?: ""
        val savedName = prefs.getString("BUS_NAME", "") ?: ""
        val savedNumber = prefs.getString("BODY_NUMBER", "") ?: ""

        if (savedBroadcasting && activeBusId.isNotEmpty()) {
            isBroadcasting = true
            etBusName.setText(savedName)
            etBodyNumber.setText(savedNumber)
            etBusName.isEnabled = false
            etBodyNumber.isEnabled = false
            btnToggle.text = "Stop Trip Broadcast"
            tvStatus.text = "Status: LIVE Broadcasting ($savedName #$savedNumber)"
            startForegroundLocationUpdates(activeBusId, savedName, savedNumber)
        }
    }

    private fun saveBroadcastState(broadcasting: Boolean, busId: String, name: String, number: String) {
        getSharedPreferences("DriverBroadcastPrefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("IS_BROADCASTING", broadcasting)
            .putString("BUS_ID", busId)
            .putString("BUS_NAME", name)
            .putString("BODY_NUMBER", number)
            .apply()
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

        isBroadcasting = true
        activeBusId = busId
        saveBroadcastState(true, busId, name, number)

        etBusName.isEnabled = false
        etBodyNumber.isEnabled = false
        btnToggle.text = "Stop Trip Broadcast"
        tvStatus.text = "Status: LIVE Broadcasting ($name #$number)"

        fusedClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null && isBroadcasting) {
                uploadPoint(busId, name, number, loc, showToast = true)
            } else if (isBroadcasting) {
                val cts = CancellationTokenSource()
                fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnSuccessListener { freshLoc ->
                        if (freshLoc != null && isBroadcasting) {
                            uploadPoint(busId, name, number, freshLoc, showToast = true)
                        } else if (isBroadcasting) {
                            Toast.makeText(
                                this,
                                "Turn ON Phone Location (GPS) in quick settings!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
            }
        }

        startForegroundLocationUpdates(busId, name, number)

        val serviceIntent = Intent(this, LocationTrackingService::class.java).apply {
            putExtra("BUS_ID", busId)
            putExtra("BUS_NAME", name)
            putExtra("BODY_NUMBER", number)
        }
        ContextCompat.startForegroundService(this, serviceIntent)
    }

    @SuppressLint("MissingPermission")
    private fun startForegroundLocationUpdates(busId: String, name: String, number: String) {
        foregroundCallback?.let { fusedClient.removeLocationUpdates(it) }
        val req = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(0f)
            .build()

        foregroundCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!isBroadcasting) return
                val loc = result.lastLocation ?: return
                uploadPoint(busId, name, number, loc, showToast = false)
            }
        }
        fusedClient.requestLocationUpdates(req, foregroundCallback!!, Looper.getMainLooper())
    }

    private fun uploadPoint(
        busId: String,
        name: String,
        number: String,
        loc: Location,
        showToast: Boolean
    ) {
        if (!isBroadcasting) return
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
                if (showToast && isBroadcasting) {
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
        val busToRemove = activeBusId
        isBroadcasting = false
        activeBusId = ""
        saveBroadcastState(false, "", "", "")

        foregroundCallback?.let { fusedClient.removeLocationUpdates(it) }
        foregroundCallback = null

        stopService(Intent(this, LocationTrackingService::class.java))

        if (busToRemove.isNotEmpty()) {
            FirebaseDatabase.getInstance(dbUrl)
                .getReference("active_buses")
                .child(busToRemove)
                .removeValue()
                .addOnSuccessListener {
                    Toast.makeText(this, "Trip Stopped & Removed from Map", Toast.LENGTH_SHORT).show()
                }
        }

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
