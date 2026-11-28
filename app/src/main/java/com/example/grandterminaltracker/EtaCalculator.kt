package com.example.grandterminaltracker

import kotlin.math.*

object EtaCalculator {
    // Batangas City Grand Terminal coordinates
    const val TERMINAL_LAT = 13.7937
    const val TERMINAL_LNG = 121.0616

    fun calculateDistanceKm(busLat: Double, busLng: Double): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(TERMINAL_LAT - busLat)
        val dLng = Math.toRadians(TERMINAL_LNG - busLng)

        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(busLat)) * cos(Math.toRadians(TERMINAL_LAT)) *
                sin(dLng / 2).pow(2)

        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusKm * c
    }

    fun calculateEtaMinutes(distanceKm: Double, liveSpeedKmh: Double): Pair<Int, Boolean> {
        val isTrafficFallback = liveSpeedKmh < 5.0
        val effectiveSpeed = if (isTrafficFallback) 20.0 else liveSpeedKmh
        val minutes = ((distanceKm / effectiveSpeed) * 60.0).roundToInt()
        return Pair(max(1, minutes), isTrafficFallback)
    }
}
