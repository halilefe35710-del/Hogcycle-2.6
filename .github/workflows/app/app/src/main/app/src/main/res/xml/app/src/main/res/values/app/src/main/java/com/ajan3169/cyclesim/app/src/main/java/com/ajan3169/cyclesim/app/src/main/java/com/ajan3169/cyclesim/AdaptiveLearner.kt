package com.ajan3169.cyclesim

import android.content.Context
import org.json.JSONObject
import java.io.File

data class LearnedState(
    val zoneScores: MutableMap<String, Float>,
    val pushThresholdOffset: Float,
    val totalEvaluatedMoves: Int,
    val positiveMoves: Int
)

class AdaptiveLearner(context: Context) {

    private val file = File(context.filesDir, "learning_weights.json")
    private val learningRate = 0.08f

    private var state: LearnedState = loadOrInit()

    private var lastDecision: PlayDecision? = null
    private var lastThreatBeforeMove: LaneThreat = LaneThreat.NONE
    private var lastElixirBeforeMove: Float = 5.0f
    private var ticksSinceMove: Int = 0

    fun recordMove(decision: PlayDecision, threatBefore: LaneThreat, elixirBefore: Float) {
        // Önceki hamle hâlâ değerlendirilmediyse nötr/hafif sonuçla kapat
        if (lastDecision != null) {
            finalizePendingMove(currentThreat = threatBefore, currentElixir = elixirBefore)
        }
        lastDecision = decision
        lastThreatBeforeMove = threatBefore
        lastElixirBeforeMove = elixirBefore
        ticksSinceMove = 0
    }

    fun observeTick(currentThreat: LaneThreat, currentElixir: Float) {
        val pending = lastDecision ?: return
        ticksSinceMove++

        // Hamleden 2-4 tick sonra geri bildirim üret:
        // - Savunma/tehdit varken tehdit kaybolduysa olumlu
        // - Hücum/döndürme sonrası iksir taşmadıysa ve yeni ani tehdit yoksa hafif olumlu
        if (ticksSinceMove >= 3) {
            val reward = computeReward(pending, currentThreat, currentElixir)
            applyReward(pending, reward)
            clearPending()
        }
    }

    fun finalizePendingMove(currentThreat: LaneThreat, currentElixir: Float) {
        val pending = lastDecision ?: return
        val reward = computeReward(pending, currentThreat, currentElixir)
        applyReward(pending, reward)
        clearPending()
    }

    private fun computeReward(
        decision: PlayDecision,
        currentThreat: LaneThreat,
        currentElixir: Float
    ): Float {
        var r = 0f
        if (lastThreatBeforeMove != LaneThreat.NONE) {
            r += if (currentThreat == LaneThreat.NONE) 1.0f else -0.6f
        } else if (decision.state == BotState.COUNTER_PUSH || decision.state == BotState.CYCLE_TO_WINCON) {
            r += if (currentElixir < 9.8f) 0.5f else -0.4f
        } else if (decision.state == BotState.PREVENT_LEAK) {
            r += if (lastElixirBeforeMove >= 9.2f && currentElixir < 9.5f) 0.6f else -0.2f
        }
        return r.coerceIn(-1.0f, 1.0f)
    }

    private fun applyReward(decision: PlayDecision, reward: Float) {
        val currentScore = state.zoneScores[decision.zoneKey] ?: 1.0f
        val updatedScore = (currentScore + learningRate * reward).coerceIn(0.4f, 2.0f)
        state.zoneScores[decision.zoneKey] = updatedScore

        val newOffset = if (decision.state == BotState.COUNTER_PUSH) {
            (state.pushThresholdOffset - learningRate * 0.5f * reward).coerceIn(-1.0f, 1.0f)
        } else {
            state.pushThresholdOffset
        }

        val total = state.totalEvaluatedMoves + 1
        val positives = state.positiveMoves + if (reward > 0f) 1 else 0

        state = LearnedState(
            zoneScores = state.zoneScores,
            pushThresholdOffset = newOffset,
            totalEvaluatedMoves = total,
            positiveMoves = positives
        )
        save()
    }

    private fun clearPending() {
        lastDecision = null
        ticksSinceMove = 0
    }

    fun getZoneScore(zoneKey: String): Float = state.zoneScores[zoneKey] ?: 1.0f

    fun getPushThresholdOffset(): Float = state.pushThresholdOffset

    fun getSummaryText(): String {
        val winRate = if (state.totalEvaluatedMoves == 0) {
            0
        } else {
            ((state.positiveMoves.toFloat() / state.totalEvaluatedMoves) * 100f).toInt()
        }
        val offsetStr = String.format("%+.2f", state.pushThresholdOffset)
        return "Öğrenme: ${state.totalEvaluatedMoves} hamle (%$winRate+) | Eşiğe etki: $offsetStr"
    }

    fun resetLearning() {
        state = defaultState()
        clearPending()
        save()
    }

    private fun loadOrInit(): LearnedState {
        if (!file.exists()) {
            val def = defaultState()
            state = def
            save()
            return def
        }
        return try {
            val obj = JSONObject(file.readText())
            val zObj = obj.optJSONObject("zone_scores") ?: JSONObject()
            val map = defaultZones().toMutableMap()
            zObj.keys().forEach { key ->
                map[key] = zObj.optDouble(key, 1.0).toFloat().coerceIn(0.4f, 2.0f)
            }
            LearnedState(
                zoneScores = map,
                pushThresholdOffset = obj.optDouble("push_threshold_offset", 0.0).toFloat().coerceIn(-1.0f, 1.0f),
                totalEvaluatedMoves = obj.optInt("total_evaluated_moves", 0),
                positiveMoves = obj.optInt("positive_moves", 0)
            )
        } catch (_: Exception) {
            defaultState()
        }
    }

    private fun save() {
        val root = JSONObject()
        val zObj = JSONObject()
        state.zoneScores.forEach { (k, v) -> zObj.put(k, v) }
        root.put("zone_scores", zObj)
        root.put("push_threshold_offset", state.pushThresholdOffset)
        root.put("total_evaluated_moves", state.totalEvaluatedMoves)
        root.put("positive_moves", state.positiveMoves)
        file.writeText(root.toString(2))
    }

    private fun defaultZones(): Map<String, Float> = mapOf(
        "bridge_left" to 1.0f,
        "bridge_right" to 1.0f,
        "center_pull" to 1.0f,
        "mid_defense" to 1.0f,
        "backline_left" to 1.0f,
        "backline_right" to 1.0f
    )

    private fun defaultState(): LearnedState = LearnedState(
        zoneScores = defaultZones().toMutableMap(),
        pushThresholdOffset = 0.0f,
        totalEvaluatedMoves = 0,
        positiveMoves = 0
    )
}
