package com.elkhatep.aiplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

class VisionEngine(private val context: Context) {

    data class HierarchicalShot(
        val id: String,
        val title: String,
        val targetBase64: String,
        val tapOnMatch: Boolean = true,
        val threshold: Float = 0.72f,
        val children: MutableList<HierarchicalShot> = mutableListOf(),
        val elseChildren: MutableList<HierarchicalShot> = mutableListOf()
    )

    data class VisionScenario(
        val id: String,
        val name: String,
        val rootShots: MutableList<HierarchicalShot>
    )

    data class StepExecutionResult(
        val matchedShot: HierarchicalShot?,
        val point: PointF,
        val confidence: Float,
        val pathLabel: String
    )

    private val scenariosDir = File(context.filesDir, "hierarchical_scenarios").apply { mkdirs() }
    private val cache = mutableMapOf<String, Pair<Bitmap, Bitmap>>()

    fun bitmapToBase64(bmp: Bitmap): String {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun base64ToBitmap(b64: String): Bitmap? {
        return try {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun shotToJson(shot: HierarchicalShot): JSONObject {
        return JSONObject().apply {
            put("id", shot.id)
            put("title", shot.title)
            put("targetBase64", shot.targetBase64)
            put("tapOnMatch", shot.tapOnMatch)
            put("threshold", shot.threshold.toDouble())
            put("children", JSONArray().apply { shot.children.forEach { put(shotToJson(it)) } })
            put("elseChildren", JSONArray().apply { shot.elseChildren.forEach { put(shotToJson(it)) } })
        }
    }

    private fun jsonToShot(obj: JSONObject): HierarchicalShot {
        val childrenList = mutableListOf<HierarchicalShot>()
        val cArr = obj.optJSONArray("children")
        if (cArr != null) {
            for (i in 0 until cArr.length()) childrenList.add(jsonToShot(cArr.getJSONObject(i)))
        }

        val elseList = mutableListOf<HierarchicalShot>()
        val eArr = obj.optJSONArray("elseChildren")
        if (eArr != null) {
            for (i in 0 until eArr.length()) elseList.add(jsonToShot(eArr.getJSONObject(i)))
        }

        return HierarchicalShot(
            id = obj.getString("id"),
            title = obj.optString("title", "لقطة"),
            targetBase64 = obj.getString("targetBase64"),
            tapOnMatch = obj.optBoolean("tapOnMatch", true),
            threshold = obj.optDouble("threshold", 0.72).toFloat(),
            children = childrenList,
            elseChildren = elseList
        )
    }

    fun saveScenario(scenario: VisionScenario) {
        val json = JSONObject().apply {
            put("id", scenario.id)
            put("name", scenario.name)
            put("rootShots", JSONArray().apply { scenario.rootShots.forEach { put(shotToJson(it)) } })
        }
        File(scenariosDir, "${scenario.id}.json").writeText(json.toString())
    }

    fun createNewScenario(name: String): VisionScenario {
        val scn = VisionScenario("scn_${System.currentTimeMillis()}", name, mutableListOf())
        saveScenario(scn)
        return scn
    }

    fun getAllScenarios(): List<VisionScenario> {
        val list = mutableListOf<VisionScenario>()
        val files = scenariosDir.listFiles { f -> f.extension == "json" }?.sortedByDescending { it.lastModified() } ?: return list
        for (file in files) {
            try {
                val obj = JSONObject(file.readText())
                val arr = obj.getJSONArray("rootShots")
                val roots = mutableListOf<HierarchicalShot>()
                for (i in 0 until arr.length()) roots.add(jsonToShot(arr.getJSONObject(i)))
                list.add(VisionScenario(obj.getString("id"), obj.getString("name"), roots))
            } catch (_: Exception) {}
        }
        return list
    }

    fun deleteScenario(id: String) {
        File(scenariosDir, "$id.json").delete()
    }

    fun deepCloneShot(shot: HierarchicalShot): HierarchicalShot {
        return jsonToShot(shotToJson(shot)).copy(id = "shot_${System.nanoTime()}")
    }

    fun evaluateHierarchy(screen: Bitmap, shots: List<HierarchicalShot>, depthPrefix: String = ""): StepExecutionResult? {
        for ((index, shot) in shots.withIndex()) {
            val currentLabel = if (depthPrefix.isEmpty()) "${index + 1}" else "$depthPrefix.${index + 1}"
            val match = locateTemplateOnScreen(screen, shot.targetBase64, shot.threshold)

            if (match != null) {
                if (shot.children.isNotEmpty()) {
                    val childResult = evaluateHierarchy(screen, shot.children, currentLabel)
                    if (childResult != null) return childResult
                }
                if (shot.tapOnMatch) {
                    return StepExecutionResult(shot, match.first, match.second, currentLabel)
                }
            } else if (shot.elseChildren.isNotEmpty()) {
                val elseResult = evaluateHierarchy(screen, shot.elseChildren, "$currentLabel(ELSE)")
                if (elseResult != null) return elseResult
            }
        }
        return null
    }

    private fun getCachedPair(b64: String): Pair<Bitmap, Bitmap>? {
        cache[b64]?.let { return it }
        val orig = base64ToBitmap(b64) ?: return null
        val matrix = Matrix().apply { preScale(-1f, 1f) }
        val flip = Bitmap.createBitmap(orig, 0, 0, orig.width, orig.height, matrix, false)
        return Pair(orig, flip).also { cache[b64] = it }
    }

    private fun locateTemplateOnScreen(screen: Bitmap, templateB64: String, threshold: Float): Pair<PointF, Float>? {
        val pair = getCachedPair(templateB64) ?: return null
        val orig = pair.first
        val flip = pair.second

        val sW = screen.width
        val sH = screen.height
        val tW = orig.width
        val tH = orig.height
        if (sW <= tW || sH <= tH) return null

        val screenPx = IntArray(sW * sH).also { screen.getPixels(it, 0, sW, 0, 0, sW, sH) }
        val origPx = IntArray(tW * tH).also { orig.getPixels(it, 0, tW, 0, 0, tW, tH) }
        val flipPx = IntArray(tW * tH).also { flip.getPixels(it, 0, tW, 0, 0, tW, tH) }

        val endX = sW - tW
        val endY = sH - tH
        var bestScore = 0f
        var bestX = -1
        var bestY = -1
        var bestPx = origPx

        for (y in 40..endY step 5) {
            for (x in 0..endX step 5) {
                val s1 = computeScore(screenPx, sW, x, y, origPx, tW, tH, step = 3)
                if (s1 > bestScore) { bestScore = s1; bestX = x; bestY = y; bestPx = origPx }
                val s2 = computeScore(screenPx, sW, x, y, flipPx, tW, tH, step = 3)
                if (s2 > bestScore) { bestScore = s2; bestX = x; bestY = y; bestPx = flipPx }
            }
        }

        if (bestScore >= (threshold - 0.12f) && bestX != -1) {
            val minX = (bestX - 5).coerceIn(0, endX)
            val maxX = (bestX + 5).coerceIn(0, endX)
            val minY = (bestY - 5).coerceIn(0, endY)
            val maxY = (bestY + 5).coerceIn(0, endY)

            for (y in minY..maxY step 2) {
                for (x in minX..maxX step 2) {
                    val exact = computeScore(screenPx, sW, x, y, bestPx, tW, tH, step = 2)
                    if (exact > bestScore) { bestScore = exact; bestX = x; bestY = y }
                }
            }
        }

        return if (bestScore >= threshold && bestX != -1) {
            Pair(PointF(bestX + tW / 2f, bestY + tH / 2f), bestScore)
        } else null
    }

    private fun computeScore(
        screen: IntArray, sW: Int, startX: Int, startY: Int,
        tpl: IntArray, tW: Int, tH: Int, step: Int
    ): Float {
        var simSum = 0f
        var count = 0
        for (py in 0 until tH step step) {
            val sRow = (startY + py) * sW + startX
            val tRow = py * tW
            for (px in 0 until tW step step) {
                val c1 = screen[sRow + px]
                val c2 = tpl[tRow + px]
                val diff = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF)) +
                           abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF)) +
                           abs((c1 and 0xFF) - (c2 and 0xFF))
                simSum += (1f - diff / 765f)
                count++
            }
        }
        return if (count == 0) 0f else simSum / count
    }
}\n