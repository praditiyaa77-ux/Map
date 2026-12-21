package com.emy.cycling

import android.location.Location

/** State perjalanan yang sedang berjalan (dipakai bersama oleh service dan UI). */
object Tracker {
    val points = ArrayList<Pt>()
    var running = false
    var paused = false
    var autoPaused = false
    var startTime = 0L
    var distanceM = 0.0
    var movingSec = 0.0
    var maxKmh = 0f
    var curKmh = 0f
    var accuracy = -1f
    var bearing = 0f
    var ascent = 0.0
    var descent = 0.0
    var lat = 0.0
    var lon = 0.0
    var hasFix = false
    var lastFixAt = 0L
    var weightKg = 70f
    var listener: (() -> Unit)? = null

    private var lastLoc: Location? = null
    private var lastAlt = Double.NaN
    private var stillSince = 0L

    val avgKmh: Float get() = if (movingSec > 0) (distanceM / movingSec * 3.6).toFloat() else 0f

    /** Estimasi kalori (MET kasar, berat badan default 70 kg). */
    val kcal: Int
        get() {
            val a = avgKmh
            val met = when {
                a < 16 -> 4.0
                a < 20 -> 6.8
                a < 25 -> 8.0
                a < 30 -> 10.0
                else -> 12.0
            }
            return (met * weightKg.toDouble() * movingSec / 3600.0).toInt()
        }

    fun reset() {
        points.clear()
        running = false; paused = false; autoPaused = false
        startTime = 0L; distanceM = 0.0; movingSec = 0.0
        maxKmh = 0f; curKmh = 0f; accuracy = -1f; bearing = 0f
        ascent = 0.0; descent = 0.0; hasFix = false; lastFixAt = 0L
        lastLoc = null; lastAlt = Double.NaN; stillSince = 0L
    }

    fun togglePause() {
        paused = !paused
        autoPaused = false
        stillSince = 0L
        if (paused) curKmh = 0f
        listener?.invoke()
    }

    fun onLocation(loc: Location, autoPause: Boolean) {
        accuracy = loc.accuracy
        lastFixAt = System.currentTimeMillis()
        if (loc.accuracy > 35f) { listener?.invoke(); return }
        hasFix = true
        lat = loc.latitude; lon = loc.longitude
        if (running) Guide.update(lat, lon)

        val prev = lastLoc
        var kmh = when {
            loc.hasSpeed() -> loc.speed * 3.6f
            prev != null && loc.time > prev.time -> prev.distanceTo(loc) / ((loc.time - prev.time) / 1000f) * 3.6f
            else -> 0f
        }
        if (kmh > 90f) { listener?.invoke(); return }
        if (loc.hasBearing() && kmh > 2f) bearing = loc.bearing
        lastLoc = loc

        if (!running || paused) {
            curKmh = 0f
            listener?.invoke()
            return
        }

        val moving = kmh >= 2f
        if (autoPause) {
            if (!moving) {
                if (stillSince == 0L) stillSince = loc.time
                if (loc.time - stillSince >= 5000) autoPaused = true
            } else {
                stillSince = 0L
                autoPaused = false
            }
        } else {
            autoPaused = false
        }
        curKmh = if (autoPaused) 0f else kmh

        if (prev != null && !autoPaused) {
            val dt = (loc.time - prev.time) / 1000.0
            if (dt > 0 && dt <= 10) movingSec += dt
            val d = prev.distanceTo(loc)
            if (moving && d >= 1f) distanceM += d
        }

        if (!autoPaused) {
            if (accuracy <= 20f && kmh > maxKmh) maxKmh = kmh
            val alt = if (loc.hasAltitude()) loc.altitude else 0.0
            if (moving && loc.hasAltitude()) {
                if (lastAlt.isNaN()) lastAlt = alt
                else {
                    val d = alt - lastAlt
                    if (d >= 3) { ascent += d; lastAlt = alt }
                    else if (d <= -3) { descent += -d; lastAlt = alt }
                }
            }
            if (moving || points.isEmpty()) points.add(Pt(loc.latitude, loc.longitude, alt, kmh, loc.time))
        }
        listener?.invoke()
    }
}
