package com.emy.cycling

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Gpx {
    fun build(trip: Trip, pts: List<Pt>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Emy Cycling\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("<trk><name>Emy Cycling ").append(iso.format(Date(trip.start))).append("</name><trkseg>\n")
        for (p in pts) {
            sb.append("<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.1f</ele><time>%s</time></trkpt>\n"
                .format(Locale.US, p.lat, p.lon, p.alt, iso.format(Date(p.time))))
        }
        sb.append("</trkseg></trk>\n</gpx>\n")
        return sb.toString()
    }
}
