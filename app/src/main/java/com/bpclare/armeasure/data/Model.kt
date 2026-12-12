// What is kept: items (a car seat, a cushion, anything measured), each with its measurements and photos. Saved as JSON
// beside the item's photos in the app's own files (Store.kt); nothing goes to a server.
package com.bpclare.armeasure.data

import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.geo.smoothLength
import com.bpclare.armeasure.geo.traceLength
import org.json.JSONArray
import org.json.JSONObject

/** LINE: the straight distance between two taps. PATH: a trace, the pieces between its taps added up. */
enum class Kind { LINE, PATH }

data class Measurement(
    val id: String,
    val name: String,
    val kind: Kind,
    /** What AR read, in meters. */
    val arMeters: Double?,
    /** A tape reading typed over it, in meters (it wins over AR when given). */
    val tapeMeters: Double? = null,
    /** The tapped points in AR's world space (meters), kept to redraw or re-measure later. */
    val points: List<V3> = emptyList(),
    /** The photo's file name in the item's folder, with the measurement drawn on. */
    val photo: String? = null,
    val createdAt: Long,
    /** Set when deleted: hidden, kept, restorable. */
    val deletedAt: Long? = null,
    /** A trace closed back on its first point (a loop round a shape); its length includes the piece back to the start. */
    val closed: Boolean = false,
    /** A trace measured along its smoothed curve (Bryan, Nov 29: on for new traces; switched on the measurement). */
    val smooth: Boolean = false,
    /** Taken on a scan (its id): along the surface (a PATH of the surface line) or straight (a LINE). */
    val scanId: String? = null,
) {
    /** Can be smoothed: a trace of 3 points or more tapped in AR (a line along a scan's surface is already exact). */
    val smoothable: Boolean get() = kind == Kind.PATH && points.size >= 3 && scanId == null
    /** AR's reading along the smoothed curve, or null when it can't be smoothed. */
    val smoothMeters: Double? get() = if (smoothable) smoothLength(points, closed) else null
    /** AR's reading as straight pieces between the taps (as saved). */
    val straightMeters: Double? get() = if (smoothable) traceLength(points, closed) else arMeters
    /** The number that counts: the tape's, else AR's (smoothed when switched on). */
    val meters: Double? get() = tapeMeters ?: if (smooth && smoothable) smoothMeters else arMeters
}

/** A 3D scan of (part of) an item (Bryan, Nov 29: "Several scans per item"): its model is a GLB file in the item's folder. */
data class Scan(
    val id: String,
    val name: String,
    /** The model's file name in the item's folder (.glb). */
    val file: String,
    val vertices: Int,
    val triangles: Int,
    val createdAt: Long,
    /** Set when deleted: hidden, kept, restorable. */
    val deletedAt: Long? = null,
    /** For a model opened from another scanner's file (Bryan, Dec 12: the Pika): the original file, kept in the item's
     *  folder and sent with the scan; the units it was read in (FileUnits name); and how fine the detail kept is, in
     *  meters, when a very large model was thinned to fit the phone (null when nothing was thinned). */
    val source: String? = null,
    val units: String? = null,
    val detailMeters: Double? = null,
)

data class Item(
    val id: String,
    val name: String,
    /** The checklist it follows (Templates.kt), or null for free measuring. */
    val template: String?,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val measurements: List<Measurement> = emptyList(),
    /** Plain photos (the system camera's) in the item's folder. */
    val photos: List<String> = emptyList(),
    /** Plain photos deleted: their files kept, restorable. */
    val deletedPhotos: List<String> = emptyList(),
    /** Set when the item is in Trash. */
    val deletedAt: Long? = null,
    val scans: List<Scan> = emptyList(),
) {
    val liveScans: List<Scan> get() = scans.filter { it.deletedAt == null }
    val deletedScans: List<Scan> get() = scans.filter { it.deletedAt != null }
    /** The measurements not deleted. */
    val live: List<Measurement> get() = measurements.filter { it.deletedAt == null }
    val deletedMeasurements: List<Measurement> get() = measurements.filter { it.deletedAt != null }
}

object ItemJson {
    fun toJson(i: Item): JSONObject = JSONObject().apply {
        put("version", 1)
        put("id", i.id)
        put("name", i.name)
        put("template", i.template ?: JSONObject.NULL)
        put("notes", i.notes)
        put("createdAt", i.createdAt)
        put("updatedAt", i.updatedAt)
        put("measurements", JSONArray().apply { i.measurements.forEach { put(toJson(it)) } })
        put("photos", JSONArray().apply { i.photos.forEach { put(it) } })
        put("deletedPhotos", JSONArray().apply { i.deletedPhotos.forEach { put(it) } })
        put("deletedAt", i.deletedAt ?: JSONObject.NULL)
        put("scans", JSONArray().apply { i.scans.forEach { put(toJson(it)) } })
    }

    fun toJson(s: Scan): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("file", s.file)
        put("vertices", s.vertices)
        put("triangles", s.triangles)
        put("createdAt", s.createdAt)
        put("deletedAt", s.deletedAt ?: JSONObject.NULL)
        if (s.source != null) put("source", s.source)
        if (s.units != null) put("units", s.units)
        if (s.detailMeters != null) put("detailMeters", s.detailMeters)
    }

    fun scan(o: JSONObject) = Scan(
        id = o.getString("id"),
        name = o.optString("name", "Scan"),
        file = o.getString("file"),
        vertices = o.optInt("vertices"),
        triangles = o.optInt("triangles"),
        createdAt = o.optLong("createdAt"),
        deletedAt = o.optLongOrNull("deletedAt"),
        source = o.optString("source").takeIf { it.isNotEmpty() },
        units = o.optString("units").takeIf { it.isNotEmpty() },
        detailMeters = if (o.has("detailMeters")) o.optDouble("detailMeters") else null,
    )

    fun toJson(m: Measurement): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("name", m.name)
        put("kind", m.kind.name)
        put("arMeters", m.arMeters ?: JSONObject.NULL)
        put("tapeMeters", m.tapeMeters ?: JSONObject.NULL)
        put("points", JSONArray().apply { m.points.forEach { p -> put(JSONArray().put(p.x).put(p.y).put(p.z)) } })
        put("closed", m.closed)
        put("smooth", m.smooth)
        put("scanId", m.scanId ?: JSONObject.NULL)
        put("photo", m.photo ?: JSONObject.NULL)
        put("createdAt", m.createdAt)
        put("deletedAt", m.deletedAt ?: JSONObject.NULL)
    }

    fun item(o: JSONObject): Item = Item(
        id = o.getString("id"),
        name = o.optString("name", "Item"),
        template = o.optStr("template"),
        notes = o.optString("notes", ""),
        createdAt = o.optLong("createdAt"),
        updatedAt = o.optLong("updatedAt", o.optLong("createdAt")),
        measurements = o.optJSONArray("measurements")?.let { a -> (0 until a.length()).map { measurement(a.getJSONObject(it)) } }.orEmpty(),
        photos = o.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
        deletedPhotos = o.optJSONArray("deletedPhotos")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
        deletedAt = o.optLongOrNull("deletedAt"),
        scans = o.optJSONArray("scans")?.let { a -> (0 until a.length()).map { scan(a.getJSONObject(it)) } }.orEmpty(),
    )

    fun measurement(o: JSONObject): Measurement = Measurement(
        id = o.getString("id"),
        name = o.optString("name", "Measurement"),
        kind = runCatching { Kind.valueOf(o.optString("kind", "LINE")) }.getOrDefault(Kind.LINE),
        arMeters = o.optNum("arMeters"),
        tapeMeters = o.optNum("tapeMeters"),
        points = o.optJSONArray("points")?.let { a ->
            (0 until a.length()).map { k -> a.getJSONArray(k).let { p -> V3(p.getDouble(0), p.getDouble(1), p.getDouble(2)) } }
        }.orEmpty(),
        closed = o.optBoolean("closed", false),
        smooth = o.optBoolean("smooth", false),
        scanId = o.optStr("scanId"),
        photo = o.optStr("photo"),
        createdAt = o.optLong("createdAt"),
        deletedAt = o.optLongOrNull("deletedAt"),
    )

    private fun JSONObject.optLongOrNull(k: String): Long? = if (has(k) && !isNull(k)) getLong(k) else null
    private fun JSONObject.optNum(k: String): Double? = if (has(k) && !isNull(k)) getDouble(k) else null
    private fun JSONObject.optStr(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null
}
