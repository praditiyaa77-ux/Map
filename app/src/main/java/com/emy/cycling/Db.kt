package com.emy.cycling

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Db(ctx: Context) : SQLiteOpenHelper(ctx, "emy_cycling.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE trips(id INTEGER PRIMARY KEY AUTOINCREMENT, start_time INTEGER, dur_sec INTEGER, " +
                "dist_m REAL, max_kmh REAL, avg_kmh REAL, kcal INTEGER, ascent REAL, descent REAL)"
        )
        db.execSQL(
            "CREATE TABLE points(trip_id INTEGER, lat REAL, lon REAL, alt REAL, spd REAL, t INTEGER)"
        )
        db.execSQL("CREATE INDEX idx_points_trip ON points(trip_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}

    fun saveTrip(t: Trip, pts: List<Pt>): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("start_time", t.start); put("dur_sec", t.durationSec); put("dist_m", t.distanceM)
                put("max_kmh", t.maxKmh); put("avg_kmh", t.avgKmh); put("kcal", t.kcal)
                put("ascent", t.ascent); put("descent", t.descent)
            }
            val id = db.insert("trips", null, cv)
            for (p in pts) {
                val c = ContentValues().apply {
                    put("trip_id", id); put("lat", p.lat); put("lon", p.lon)
                    put("alt", p.alt); put("spd", p.speedKmh); put("t", p.time)
                }
                db.insert("points", null, c)
            }
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    private fun read(c: android.database.Cursor) = Trip(
        c.getLong(0), c.getLong(1), c.getLong(2), c.getDouble(3), c.getFloat(4),
        c.getFloat(5), c.getInt(6), c.getDouble(7), c.getDouble(8)
    )

    private val cols = "id,start_time,dur_sec,dist_m,max_kmh,avg_kmh,kcal,ascent,descent"

    fun trips(): List<Trip> {
        val out = ArrayList<Trip>()
        readableDatabase.rawQuery("SELECT $cols FROM trips ORDER BY start_time DESC", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun trip(id: Long): Trip? {
        readableDatabase.rawQuery("SELECT $cols FROM trips WHERE id=?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) read(c) else null
        }
    }

    fun points(id: Long): List<Pt> {
        val out = ArrayList<Pt>()
        readableDatabase.rawQuery(
            "SELECT lat,lon,alt,spd,t FROM points WHERE trip_id=? ORDER BY t", arrayOf(id.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(Pt(c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getFloat(3), c.getLong(4)))
        }
        return out
    }

    fun delete(id: Long) {
        writableDatabase.delete("points", "trip_id=?", arrayOf(id.toString()))
        writableDatabase.delete("trips", "id=?", arrayOf(id.toString()))
    }
}
