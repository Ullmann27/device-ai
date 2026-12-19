package at.heinz.deviceai.navigation

import at.heinz.deviceai.worldview.GeoPoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * Invented test geography: "Teststraße" runs east for about 2.3 km, then a left turn into "Beispielweg" leads about
 * 1.1 km north to the destination "Testdorf". Answers are shaped like Valhalla and Nominatim answers (fields as in
 * their documentation and as seen in a real answer on 18.12.2026), the data is made up.
 */
internal object NavTestData {
    val start = GeoPoint(47.0, 15.40)
    val corner = GeoPoint(47.0, 15.43)
    val end = GeoPoint(47.01, 15.43)
    const val CORNER_INDEX = 23
    const val END_INDEX = 34

    fun line(a: GeoPoint, b: GeoPoint, parts: Int): List<GeoPoint> = (0..parts).map { i ->
        GeoPoint(a.latitude + (b.latitude - a.latitude) * i / parts, a.longitude + (b.longitude - a.longitude) * i / parts)
    }

    val shape: List<GeoPoint> = line(start, corner, CORNER_INDEX) + line(corner, end, END_INDEX - CORNER_INDEX).drop(1)

    fun maneuvers(withLanes: Boolean = true): JSONArray = JSONArray()
        .put(JSONObject().put("type", 1).put("instruction", "Richtung Osten auf Teststraße fahren.")
            .put("verbal_pre_transition_instruction", "Richtung Osten auf Teststraße fahren.")
            .put("street_names", JSONArray().put("Teststraße")).put("time", 180.0).put("length", 2.28)
            .put("begin_shape_index", 0).put("end_shape_index", CORNER_INDEX).put("bearing_after", 90))
        .put(JSONObject().put("type", 15).put("instruction", "Links abbiegen auf Beispielweg.")
            .put("verbal_transition_alert_instruction", "Links abbiegen auf Beispielweg.")
            .put("verbal_pre_transition_instruction", "Links abbiegen auf Beispielweg.")
            .put("street_names", JSONArray().put("Beispielweg")).put("time", 90.0).put("length", 1.11)
            .put("begin_shape_index", CORNER_INDEX).put("end_shape_index", END_INDEX)
            .put("bearing_before", 90).put("bearing_after", 0)
            .also { if (withLanes) it.put("lanes", JSONArray()
                .put(JSONObject().put("directions", 8).put("active", 8))
                .put(JSONObject().put("directions", 2))) })
        .put(JSONObject().put("type", 4).put("instruction", "Sie haben Ihr Ziel erreicht.").put("time", 0.0)
            .put("length", 0.0).put("begin_shape_index", END_INDEX).put("end_shape_index", END_INDEX))

    fun trip(points: List<GeoPoint> = shape, seconds: Double = 270.0, km: Double = 3.39,
             maneuvers: JSONArray = maneuvers()): JSONObject = JSONObject()
        .put("legs", JSONArray().put(JSONObject().put("maneuvers", maneuvers).put("shape", Polyline6.encode(points))
            .put("summary", JSONObject().put("time", seconds).put("length", km))))
        .put("summary", JSONObject().put("time", seconds).put("length", km).put("has_toll", false)
            .put("has_highway", false).put("has_ferry", false))
        .put("status", 0).put("units", "kilometers").put("language", "de-DE")

    fun routeJson(seconds: Double = 270.0, km: Double = 3.39, alternates: List<JSONObject> = emptyList()): String {
        val root = JSONObject().put("trip", trip(seconds = seconds, km = km))
        if (alternates.isNotEmpty()) root.put("alternates", JSONArray().also { array -> alternates.forEach { array.put(JSONObject().put("trip", it)) } })
        return root.toString()
    }

    fun route(seconds: Double = 270.0): PlannedRoute = ValhallaRoutes.parse(routeJson(seconds), RouteWishes()).first()

    const val NOMINATIM_TESTDORF = """[{"place_id":1,"lat":"47.0100000","lon":"15.4300000","category":"place","type":"village",
        "name":"Testdorf","display_name":"Testdorf, Steiermark, Österreich",
        "address":{"village":"Testdorf","state":"Steiermark","country":"Österreich","country_code":"at"}}]"""

    const val NOMINATIM_FUEL = """[
        {"lat":"47.0050000","lon":"15.4100000","category":"shop","type":"convenience","name":"Tankstellen-Kiosk Probe"},
        {"lat":"47.0100000","lon":"15.4300000","category":"amenity","type":"fuel","name":"Probetank Nord",
         "address":{"road":"Beispielweg","house_number":"9","town":"Testdorf","country_code":"at"}},
        {"lat":"47.0020000","lon":"15.4050000","category":"amenity","type":"fuel","name":"Probetank Süd"}]"""

    fun matrixJson(vararg seconds: Double?): String = JSONObject().put("sources_to_targets", JSONArray().put(JSONArray().also { row ->
        seconds.forEachIndexed { i, s ->
            row.put(JSONObject().put("from_index", 0).put("to_index", i).put("time", s ?: JSONObject.NULL))
        }
    })).toString()

    fun fix(point: GeoPoint, at: Long, speed: Double? = 13.9, bearing: Double? = 90.0, accuracy: Double = 5.0) =
        NavFix(point, accuracy, speed, bearing, at)
}
