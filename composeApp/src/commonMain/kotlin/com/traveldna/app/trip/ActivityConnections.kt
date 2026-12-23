package com.traveldna.app.trip

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal data class MapCoordinate(val longitude: Double, val latitude: Double)
internal data class SchematicConnection(val sourceId: String, val targetId: String, val mode: TransportMode?,
    val path: List<MapCoordinate>, val arrow: List<MapCoordinate>)

private data class ProjectedPoint(val x: Double, val y: Double) {
    fun coordinate() = MapCoordinate(x, (2 * atan(exp(y * PI / 180)) - PI / 2) * 180 / PI)
}

private fun ActivityMapPoint.project() = ProjectedPoint(longitude,
    ln(tan(PI / 4 + latitude.coerceIn(-85.05112878, 85.05112878) * PI / 360)) * 180 / PI)

internal fun schematicConnections(points: List<ActivityMapPoint>): List<SchematicConnection> =
    points.zipWithNext().mapNotNull { (source, target) ->
        val start = source.project()
        val rawEnd = target.project()
        // Keep the schematic connection on the shortest world copy at the antimeridian.
        var dx = rawEnd.x - start.x
        if (dx > 180) dx -= 360
        if (dx < -180) dx += 360
        val end = rawEnd.copy(x = start.x + dx)
        val dy = end.y - start.y
        val length = hypot(dx, dy)
        if (length < 0.000000001) return@mapNotNull null
        val mode = connectionMode(source, target)
        val control = ProjectedPoint((start.x + end.x) / 2 - dy * 0.18,
            (start.y + end.y) / 2 + dx * 0.18)
        fun position(t: Double): ProjectedPoint = if (mode == TransportMode.FLIGHT) {
            ProjectedPoint((1 - t) * (1 - t) * start.x + 2 * (1 - t) * t * control.x + t * t * end.x,
                (1 - t) * (1 - t) * start.y + 2 * (1 - t) * t * control.y + t * t * end.y)
        } else ProjectedPoint(start.x + dx * t, start.y + dy * t)
        val tip = position(0.6)
        val previous = position(0.58)
        val heading = atan2(tip.y - previous.y, tip.x - previous.x)
        val size = length * 0.035
        val backX = cos(heading) * size
        val backY = sin(heading) * size
        val sideX = -sin(heading) * size * 0.6
        val sideY = cos(heading) * size * 0.6
        val arrow = listOf(ProjectedPoint(tip.x - backX + sideX, tip.y - backY + sideY), tip,
            ProjectedPoint(tip.x - backX - sideX, tip.y - backY - sideY))
        SchematicConnection(source.id, target.id, mode,
            (if (mode == TransportMode.FLIGHT) (0..24).map { position(it / 24.0) } else listOf(start, end)).map { it.coordinate() },
            arrow.map { it.coordinate() })
    }

internal fun activityConnectionsGeoJson(connections: List<SchematicConnection>): String = buildJsonObject {
    put("type", "FeatureCollection")
    putJsonArray("features") {
        connections.forEach { connection ->
            for ((kind, coordinates) in listOf("path" to connection.path, "arrow" to connection.arrow)) {
                add(buildJsonObject {
                    put("type", "Feature")
                    putJsonObject("properties") {
                        put("sourceId", connection.sourceId)
                        put("targetId", connection.targetId)
                        put("mode", connection.mode?.name ?: "UNSPECIFIED")
                        put("kind", kind)
                    }
                    putJsonObject("geometry") {
                        put("type", "LineString")
                        putJsonArray("coordinates") {
                            coordinates.forEach { point ->
                                add(kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(point.longitude)); add(JsonPrimitive(point.latitude)) })
                            }
                        }
                    }
                })
            }
        }
    }
}.toString()
