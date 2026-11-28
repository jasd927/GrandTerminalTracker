package com.example.grandterminaltracker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class DriverActivity : AppCompatActivity() {

    private var isBroadcasting = false
    private lateinit var etBusName: EditText
    private lateinit var etBodyNumber: EditText
    private lateinit var btnToggle: Button
    private lateinit var tvStatus: TextView

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        if (fineGranted) {
            startTrackingService()
        } else {
            Toast.makeText(this, "Location permission is required!", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_driver)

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

    private fun startTrackingService() {
        val name = etBusName.text.toString().trim()
        val number = etBodyNumber.text.toString().trim()

        val serviceIntent = Intent(this, LocationTrackingService::class.java).apply {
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

    private fun stopTrackingService() {
        stopService(Intent(this, LocationTrackingService::class.java))
        isBroadcasting = false
        etBusName.isEnabled = true
        etBodyNumber.isEnabled = true
        btnToggle.text = "Start Trip Broadcast"
        tvStatus.text = "Status: Offline"
    }
}
