package com.example.grandterminaltracker

data class BusTelemetry(
    val busId: String = "",
    val busName: String = "",
    val bodyNumber: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val speedKmh: Double = 0.0,
    val lastUpdated: Long = 0L
)