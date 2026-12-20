package com.emy.cycling

data class Pt(val lat: Double, val lon: Double, val alt: Double, val speedKmh: Float, val time: Long)

data class Trip(
    val id: Long,
    val start: Long,
    val durationSec: Long,
    val distanceM: Double,
    val maxKmh: Float,
    val avgKmh: Float,
    val kcal: Int,
    val ascent: Double,
    val descent: Double
)
