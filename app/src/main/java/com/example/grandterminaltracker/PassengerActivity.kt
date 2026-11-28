package com.example.grandterminaltracker

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.database.*
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.util.Locale
import kotlin.math.*

class PassengerActivity : AppCompatActivity() {

    private lateinit var mapView: MapView
    private lateinit var tvTitle: TextView
    private lateinit var tvDetails: TextView
    private lateinit var btnCenterMe: ImageButton
    private lateinit var btnCenterTerminal: ImageButton
    private var myLocationOverlay: MyLocationNewOverlay? = null
    private val busMarkers = HashMap<String, Marker>()
    private val busDataMap = HashMap<String, BusTelemetry>()
    private var selectedBusId: String? = null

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
            myLocationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(this), mapView).apply {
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
            val userDistToTerminalKm =
                EtaCalculator.calculateDistanceKm(userLoc.latitude, userLoc.longitude)
            val distFormatted = String.format(Locale.US, "%.2f", userDistToTerminalKm)
            tvDetails.text =
                "Your Distance to Grand Terminal: $distFormatted km\nWaiting for drivers to start broadcasting..."
        } else {
            tvDetails.text =
                "Locating your distance to Grand Terminal...\nWaiting for drivers to start broadcasting..."
        }
    }

    private fun listenToActiveBuses() {
        val dbRef = FirebaseDatabase.getInstance().getReference("active_buses")
        dbRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val activeIds = mutableSetOf<String>()

                for (child in snapshot.children) {
                    val bus = child.getValue(BusTelemetry::class.java) ?: continue
                    activeIds.add(bus.busId)
                    busDataMap[bus.busId] = bus

                    val point = GeoPoint(bus.latitude, bus.longitude)
                    val existingMarker = busMarkers[bus.busId]

                    if (existingMarker == null) {
                        val marker = Marker(mapView).apply {
                            position = point
                            title = "${bus.busName} #${bus.bodyNumber}"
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

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun updateDashboardCard(bus: BusTelemetry) {
        val distToTerminalKm = EtaCalculator.calculateDistanceKm(bus.latitude, bus.longitude)
        val (etaTerminalMins, isTrafficFallback) = EtaCalculator.calculateEtaMinutes(
            distToTerminalKm,
            bus.speedKmh
        )

        val terminalDistFormatted = String.format(Locale.US, "%.2f", distToTerminalKm)
        val speedFormatted = String.format(Locale.US, "%.1f", bus.speedKmh)
        val trafficNote = if (isTrafficFallback) " (Traffic Fallback: 20 km/h)" else ""

        val userLoc = myLocationOverlay?.myLocation
        val toYouLine = if (userLoc != null) {
            val distToYouKm = calculateDistanceToPointKm(
                bus.latitude, bus.longitude,
                userLoc.latitude, userLoc.longitude
            )
            val (etaYouMins, _) = EtaCalculator.calculateEtaMinutes(distToYouKm, bus.speedKmh)
            val youDistFormatted = String.format(Locale.US, "%.2f", distToYouKm)
            "To You: $youDistFormatted km (~$etaYouMins mins)"
        } else {
            "To You: Locating your GPS..."
        }

        tvTitle.text = "${bus.busName} #${bus.bodyNumber}"
        tvDetails.text =
            "$toYouLine\nTo Grand Terminal: $terminalDistFormatted km (~$etaTerminalMins mins)\nSpeed: $speedFormatted km/h$trafficNote"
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
}