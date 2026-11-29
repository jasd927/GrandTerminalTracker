package com.example.grandterminaltracker

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.firebase.database.*
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.IMyLocationConsumer
import org.osmdroid.views.overlay.mylocation.IMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.util.Locale
import kotlin.math.*

class PassengerActivity : AppCompatActivity() {

    private lateinit var mapView: MapView
    private lateinit var tvTitle: TextView
    private lateinit var tvDetails: TextView
    private lateinit var btnCenterBus: ImageButton
    private lateinit var btnCenterMe: ImageButton
    private lateinit var btnCenterTerminal: ImageButton
    private var myLocationOverlay: MyLocationNewOverlay? = null
    private var fusedLocationProvider: FusedOsmLocationProvider? = null
    private val busMarkers = HashMap<String, Marker>()
    private val busDataMap = HashMap<String, BusTelemetry>()
    private var selectedBusId: String? = null
    private val dbUrl = "https://grandterminaltracker-default-rtdb.asia-southeast1.firebasedatabase.app/"

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            enablePassengerLocationDot()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().userAgentValue = "GrandTerminalLiveBusTracker/1.0 (BatangasApp)"
        setContentView(R.layout.activity_passenger)

        mapView = findViewById(R.id.osmMapView)
        tvTitle = findViewById(R.id.tvSelectedBusTitle)
        tvDetails = findViewById(R.id.tvSelectedBusDetails)
        btnCenterBus = findViewById(R.id.btnCenterBus)
        btnCenterMe = findViewById(R.id.btnCenterMe)
        btnCenterTerminal = findViewById(R.id.btnCenterTerminal)

        setupMap()
        setupButtons()
        checkLocationPermission()
        updateNoBusCard()
        listenToActiveBuses()
    }

    private fun setupMap() {
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)

        val terminalPoint = GeoPoint(EtaCalculator.TERMINAL_LAT, EtaCalculator.TERMINAL_LNG)
        mapView.controller.setZoom(14.0)
        mapView.controller.setCenter(terminalPoint)

        val terminalMarker = Marker(mapView).apply {
            position = terminalPoint
            title = "Grand Terminal (Destination)"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }
        mapView.overlays.add(terminalMarker)
    }

    private fun setupButtons() {
        btnCenterBus.setOnClickListener {
            if (busDataMap.isEmpty()) {
                Toast.makeText(this, "No active buses broadcasting yet", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val busKeys = busDataMap.keys.toList()
            val nextIndex = if (selectedBusId != null && busKeys.contains(selectedBusId)) {
                (busKeys.indexOf(selectedBusId) + 1) % busKeys.size
            } else {
                0
            }

            val targetBus = busDataMap[busKeys[nextIndex]] ?: return@setOnClickListener
            selectedBusId = targetBus.busId
            updateDashboardCard(targetBus)

            val busPoint = GeoPoint(targetBus.latitude, targetBus.longitude)
            mapView.controller.animateTo(busPoint)
            mapView.controller.setZoom(16.0)
            busMarkers[targetBus.busId]?.showInfoWindow()
        }

        btnCenterMe.setOnClickListener {
            val userLoc = myLocationOverlay?.myLocation
            if (userLoc != null) {
                mapView.controller.animateTo(userLoc)
                mapView.controller.setZoom(16.0)
                if (busDataMap.isEmpty()) {
                    updateNoBusCard()
                }
            } else {
                Toast.makeText(this, "Still locating your GPS...", Toast.LENGTH_SHORT).show()
                checkLocationPermission()
            }
        }

        btnCenterTerminal.setOnClickListener {
            val terminalPoint = GeoPoint(EtaCalculator.TERMINAL_LAT, EtaCalculator.TERMINAL_LNG)
            mapView.controller.animateTo(terminalPoint)
            mapView.controller.setZoom(15.0)
        }
    }

    private fun checkLocationPermission() {
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            enablePassengerLocationDot()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun enablePassengerLocationDot() {
        if (myLocationOverlay == null) {
            val provider = FusedOsmLocationProvider(this)
            fusedLocationProvider = provider
            myLocationOverlay = MyLocationNewOverlay(provider, mapView).apply {
                enableMyLocation()
                runOnFirstFix {
                    runOnUiThread {
                        if (busDataMap.isEmpty()) {
                            updateNoBusCard()
                        } else {
                            selectedBusId?.let { id ->
                                busDataMap[id]?.let { updateDashboardCard(it) }
                            }
                        }
                    }
                }
            }
            mapView.overlays.add(myLocationOverlay)
            mapView.invalidate()
        }
    }

    private fun updateNoBusCard() {
        tvTitle.text = "No Active Buses Inbound"
        val userLoc = myLocationOverlay?.myLocation
        if (userLoc != null) {
            val userDistToTerminalKm = EtaCalculator.calculateDistanceKm(userLoc.latitude, userLoc.longitude)
            val (estMins, _) = EtaCalculator.calculateEtaMinutes(userDistToTerminalKm, 0.0)
            val distFormatted = String.format(Locale.US, "%.2f", userDistToTerminalKm)
            tvDetails.text = "Your Distance to Grand Terminal: $distFormatted km (~$estMins mins by bus)\nWaiting for drivers to start broadcasting..."
        } else {
            tvDetails.text = "Locating your distance to Grand Terminal...\nWaiting for drivers to start broadcasting..."
        }
    }
    private fun listenToActiveBuses() {
        val dbRef = FirebaseDatabase.getInstance(dbUrl).getReference("active_buses")
        dbRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val activeIds = mutableSetOf<String>()

                for (child in snapshot.children) {
                    val bId = child.child("busId").getValue(String::class.java) ?: child.key ?: continue
                    val bName = child.child("busName").getValue(String::class.java) ?: "Bus"
                    val bNum = child.child("bodyNumber").getValue(String::class.java) ?: ""
                    val lat = (child.child("latitude").value as? Number)?.toDouble() ?: continue
                    val lng = (child.child("longitude").value as? Number)?.toDouble() ?: continue
                    val spd = (child.child("speedKmh").value as? Number)?.toDouble() ?: 0.0
                    val updated = (child.child("lastUpdated").value as? Number)?.toLong() ?: 0L

                    val bus = BusTelemetry(bId, bName, bNum, lat, lng, spd, updated)
                    activeIds.add(bus.busId)
                    busDataMap[bus.busId] = bus

                    val point = GeoPoint(bus.latitude, bus.longitude)
                    val isStationary = bus.speedKmh < 1.0
                    val statusTag = if (isStationary) "Stationary" else "Moving"
                    val existingMarker = busMarkers[bus.busId]

                    if (existingMarker == null) {
                        val marker = Marker(mapView).apply {
                            position = point
                            title = "${bus.busName} #${bus.bodyNumber} ($statusTag)"
                            icon = ContextCompat.getDrawable(
                                this@PassengerActivity,
                                android.R.drawable.ic_menu_directions
                            )
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setOnMarkerClickListener { _, _ ->
                                selectedBusId = bus.busId
                                updateDashboardCard(bus)
                                true
                            }
                        }
                        busMarkers[bus.busId] = marker
                        mapView.overlays.add(marker)
                    } else {
                        existingMarker.position = point
                        existingMarker.title = "${bus.busName} #${bus.bodyNumber} ($statusTag)"
                    }

                    if (selectedBusId == null || selectedBusId == bus.busId) {
                        selectedBusId = bus.busId
                        updateDashboardCard(bus)
                    }
                }

                val iterator = busMarkers.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (!activeIds.contains(entry.key)) {
                        mapView.overlays.remove(entry.value)
                        busDataMap.remove(entry.key)
                        iterator.remove()
                    }
                }

                if (activeIds.isEmpty()) {
                    selectedBusId = null
                    updateNoBusCard()
                }

                mapView.invalidate()
            }

            override fun onCancelled(error: DatabaseError) {
                Toast.makeText(
                    this@PassengerActivity,
                    "Firebase blocked: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        })
    }

    private fun updateDashboardCard(bus: BusTelemetry) {
        val distToTerminalKm = EtaCalculator.calculateDistanceKm(bus.latitude, bus.longitude)
        val (etaTerminalMins, isTrafficFallback) = EtaCalculator.calculateEtaMinutes(distToTerminalKm, bus.speedKmh)

        val terminalDistFormatted = String.format(Locale.US, "%.2f", distToTerminalKm)
        val isStationary = bus.speedKmh < 1.0
        val speedFormatted = if (isStationary) "0.0" else String.format(Locale.US, "%.1f", bus.speedKmh)
        val movementBadge = if (isStationary) "Stationary" else "Moving"
        val speedNote = when {
            isStationary -> " (Broadcasting — Not Moving, Traffic Est. 20 km/h)"
            isTrafficFallback -> " (Traffic Fallback: 20 km/h)"
            else -> ""
        }

        val userLoc = myLocationOverlay?.myLocation
        val passengerLines = if (userLoc != null) {
            val busToYouKm = calculateDistanceToPointKm(
                bus.latitude, bus.longitude,
                userLoc.latitude, userLoc.longitude
            )
            val (etaBusToYouMins, _) = EtaCalculator.calculateEtaMinutes(busToYouKm, bus.speedKmh)
            val busToYouFormatted = String.format(Locale.US, "%.2f", busToYouKm)

            val youToTerminalKm = EtaCalculator.calculateDistanceKm(userLoc.latitude, userLoc.longitude)
            val (etaYouToTerminalMins, _) = EtaCalculator.calculateEtaMinutes(youToTerminalKm, bus.speedKmh)
            val youToTerminalFormatted = String.format(Locale.US, "%.2f", youToTerminalKm)

            "Bus to You: $busToYouFormatted km (~$etaBusToYouMins mins)\n" +
                    "You to Grand Terminal: $youToTerminalFormatted km (~$etaYouToTerminalMins mins)"
        } else {
            "Bus to You: Locating your GPS..."
        }

        tvTitle.text = "${bus.busName} #${bus.bodyNumber} • $movementBadge"
        tvDetails.text = "$passengerLines\nBus to Grand Terminal: $terminalDistFormatted km (~$etaTerminalMins mins)\nBus Speed: $speedFormatted km/h$speedNote"
    }

    private fun calculateDistanceToPointKm(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2).pow(2.0)
        return r * (2 * atan2(sqrt(a), sqrt(1 - a)))
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
        myLocationOverlay?.enableMyLocation()
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
        myLocationOverlay?.disableMyLocation()
    }

    override fun onDestroy() {
        super.onDestroy()
        fusedLocationProvider?.destroy()
    }

    private class FusedOsmLocationProvider(activity: AppCompatActivity) : IMyLocationProvider {
        private val fusedClient = LocationServices.getFusedLocationProviderClient(activity)
        private var consumer: IMyLocationConsumer? = null
        private var lastLocation: Location? = null

        private val locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                lastLocation = loc
                consumer?.onLocationChanged(loc, this@FusedOsmLocationProvider)
            }
        }

        @SuppressLint("MissingPermission")
        override fun startLocationProvider(myLocationConsumer: IMyLocationConsumer?): Boolean {
            consumer = myLocationConsumer
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) {
                    lastLocation = loc
                    consumer?.onLocationChanged(loc, this)
                }
            }
            val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 3000L)
                .setMinUpdateIntervalMillis(1500L)
                .setMinUpdateDistanceMeters(0f)
                .build()
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            return true
        }

        override fun stopLocationProvider() {
            fusedClient.removeLocationUpdates(locationCallback)
        }

        override fun getLastKnownLocation(): Location? = lastLocation

        override fun destroy() {
            stopLocationProvider()
            consumer = null
        }
    }
}
