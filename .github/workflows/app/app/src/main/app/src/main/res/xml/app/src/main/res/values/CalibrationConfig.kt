package com.ajan3169.cyclesim

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class NormPoint(
    val x: Float,
    val y: Float
)

data class CalibrationData(
    val slots: List<NormPoint>,
    val elixirStartX: Float,
    val elixirEndX: Float,
    val elixirY: Float,
    val zones: Map<String, NormPoint>
)

class CalibrationConfig(private val context: Context) {

    private val file = File(context.filesDir, "calibration.json")

    fun load(): CalibrationData {
        if (!file.exists()) {
            val defaultData = defaultCalibration()
            save(defaultData)
            return defaultData
        }
        return try {
            val raw = JSONObject(file.readText())
            val slotArr = raw.getJSONArray("slots")
            val slots = (0 until slotArr.length()).map { i ->
                val item = slotArr.getJSONObject(i)
                NormPoint(
                    x = item.getDouble("x").toFloat(),
                    y = item.getDouble("y").toFloat()
                )
            }
            val elixirObj = raw.getJSONObject("elixir_bar")
            val zonesObj = raw.getJSONObject("zones")
            val zoneMap = mutableMapOf<String, NormPoint>()
            zonesObj.keys().forEach { key ->
                val z = zonesObj.getJSONObject(key)
                zoneMap[key] = NormPoint(
                    x = z.getDouble("x").toFloat(),
                    y = z.getDouble("y").toFloat()
                )
            }
            CalibrationData(
                slots = if (slots.size == 4) slots else defaultCalibration().slots,
                elixirStartX = elixirObj.getDouble("start_x").toFloat(),
                elixirEndX = elixirObj.getDouble("end_x").toFloat(),
                elixirY = elixirObj.getDouble("y").toFloat(),
                zones = zoneMap
            )
        } catch (_: Exception) {
            defaultCalibration()
        }
    }

    fun save(data: CalibrationData) {
        val root = JSONObject()
        val slotArr = JSONArray()
        data.slots.forEach { p ->
            slotArr.put(JSONObject().put("x", p.x).put("y", p.y))
        }
        root.put("slots", slotArr)
        root.put(
            "elixir_bar",
            JSONObject()
                .put("start_x", data.elixirStartX)
                .put("end_x", data.elixirEndX)
                .put("y", data.elixirY)
        )
        val zonesObj = JSONObject()
        data.zones.forEach { (k, p) ->
            zonesObj.put(k, JSONObject().put("x", p.x).put("y", p.y))
        }
        root.put("zones", zonesObj)
        file.writeText(root.toString(2))
    }

    fun defaultCalibration(): CalibrationData = CalibrationData(
        slots = listOf(
            NormPoint(0.25f, 0.87f),
            NormPoint(0.43f, 0.87f),
            NormPoint(0.61f, 0.87f),
            NormPoint(0.79f, 0.87f)
        ),
        elixirStartX = 0.23f,
        elixirEndX = 0.88f,
        elixirY = 0.945f,
        zones = mapOf(
            "bridge_left" to NormPoint(0.26f, 0.52f),
            "bridge_right" to NormPoint(0.74f, 0.52f),
            "center_pull" to NormPoint(0.50f, 0.62f),
            "mid_defense" to NormPoint(0.50f, 0.70f),
            "backline_left" to NormPoint(0.28f, 0.76f),
            "backline_right" to NormPoint(0.72f, 0.76f)
        )
    )
}
