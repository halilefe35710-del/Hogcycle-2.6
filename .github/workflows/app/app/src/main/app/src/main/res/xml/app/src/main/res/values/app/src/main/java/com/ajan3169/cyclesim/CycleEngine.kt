package com.ajan3169.cyclesim

enum class TacticalRole {
    WIN_CONDITION,
    BACKLINE_DEFENSE,
    CENTER_PULL,
    CHEAP_CYCLE,
    LANE_SUPPORT,
    AREA_CLEAR
}

enum class BotState {
    WAIT,
    PREVENT_LEAK,
    DEFEND,
    CYCLE_TO_WINCON,
    COUNTER_PUSH
}

enum class LaneThreat {
    NONE, LEFT, RIGHT, BOTH
}

data class CycleCard(
    val id: String,
    val name: String,
    val cost: Int,
    val role: TacticalRole,
    val defaultZone: String
)

data class PlayDecision(
    val slotIndex: Int,
    val card: CycleCard,
    val zoneKey: String,
    val state: BotState,
    val reason: String
)

class CycleEngine {

    private val allCards: List<CycleCard> = listOf(
        CycleCard("hog", "Hog Rider", 4, TacticalRole.WIN_CONDITION, "bridge_left"),
        CycleCard("musk", "Musketeer", 4, TacticalRole.BACKLINE_DEFENSE, "backline_right"),
        CycleCard("ice_golem", "Ice Golem", 2, TacticalRole.CENTER_PULL, "center_pull"),
        CycleCard("cannon", "Cannon", 3, TacticalRole.CENTER_PULL, "center_pull"),
        CycleCard("skeles", "Skeletons", 1, TacticalRole.CHEAP_CYCLE, "mid_defense"),
        CycleCard("ice_spirit", "Ice Spirit", 1, TacticalRole.CHEAP_CYCLE, "mid_defense"),
        CycleCard("log", "The Log", 2, TacticalRole.LANE_SUPPORT, "bridge_left"),
        CycleCard("fireball", "Fireball", 4, TacticalRole.AREA_CLEAR, "bridge_left")
    )

    private val hand: MutableList<CycleCard> = allCards.take(4).toMutableList()
    private val queue: ArrayDeque<CycleCard> = ArrayDeque(allCards.drop(4))

    var elixir: Float = 5.0f
        private set
    var elapsedSec: Float = 0f
    var threat: LaneThreat = LaneThreat.NONE
    var lastPlayedId: String? = null
        private set
    var currentState: BotState = BotState.WAIT
        private set

    fun syncExternalElixir(detectedElixir: Float) {
        elixir = detectedElixir.coerceIn(0f, 10f)
    }

    fun tickTime(dtSec: Float, useInternalRegen: Boolean) {
        elapsedSec += dtSec
        if (useInternalRegen) {
            val rate = when {
                elapsedSec >= 300f -> 0.56f
                elapsedSec >= 180f -> 0.56f
                else -> 0.35f
            }
            elixir = (elixir + rate * dtSec).coerceIn(0f, 10f)
        }
    }

    fun getHandSnapshot(): List<CycleCard> = hand.toList()
    fun getQueueSnapshot(): List<CycleCard> = queue.toList()

    fun hogDistanceInQueue(): Int {
        val idx = queue.indexOfFirst { it.id == "hog" }
        return if (idx == -1) 0 else idx + 1
    }

    fun evaluateNextMove(): PlayDecision? {
        val isDoubleElixir = elapsedSec >= 180f
        val pushThreshold = if (isDoubleElixir) 5.5f else 7.0f

        if (threat != LaneThreat.NONE) {
            val defSlot = findDefenseSlot()
            if (defSlot != null) {
                val card = hand[defSlot]
                if (elixir >= card.cost) {
                    currentState = BotState.DEFEND
                    val zone = pickDefensiveZone(card, threat)
                    return PlayDecision(defSlot, card, zone, currentState, "Tehdit ($threat) -> ${card.name} ($zone)")
                }
            }
            currentState = BotState.WAIT
            return null
        }

        if (elixir >= 9.5f) {
            val cycleSlot = findCheapCycleSlot()
            if (cycleSlot != null) {
                val card = hand[cycleSlot]
                currentState = BotState.PREVENT_LEAK
                val zone = if (card.id == "log") pickPushZone(threat) else "mid_defense"
                return PlayDecision(cycleSlot, card, zone, currentState, "İksir doldu -> sızıntı önleme (${card.name})")
            }
        }

        val hogSlot = hand.indexOfFirst { it.id == "hog" }
        if (hogSlot != -1 && elixir >= pushThreshold) {
            currentState = BotState.COUNTER_PUSH
            val zone = pickPushZone(threat)
            return PlayDecision(hogSlot, hand[hogSlot], zone, currentState, "Hog hazır (${elixir.toInt()} iksir) -> $zone")
        }

        val hogDist = hogDistanceInQueue()
        val cycleMinElixir = if (isDoubleElixir) 6.5f else 8.0f
        if (hogSlot == -1 && hogDist in 1..2 && elixir >= cycleMinElixir) {
            val cycleSlot = findCheapCycleSlot()
            if (cycleSlot != null) {
                val card = hand[cycleSlot]
                currentState = BotState.CYCLE_TO_WINCON
                return PlayDecision(cycleSlot, card, card.defaultZone, currentState, "Hog $hogDist adım uzakta -> ${card.name} ile dön")
            }
        }

        currentState = BotState.WAIT
        return null
    }

    fun commitPlay(decision: PlayDecision) {
        if (decision.slotIndex !in 0..3) return
        val played = hand[decision.slotIndex]
        elixir = (elixir - played.cost).coerceAtLeast(0f)
        lastPlayedId = played.id

        val nextFromQueue = queue.removeFirst()
        hand[decision.slotIndex] = nextFromQueue
        queue.addLast(played)
    }

    private fun findDefenseSlot(): Int? {
        val candidates = hand.mapIndexedNotNull { idx, c ->
            if (c.id == "hog") return@mapIndexedNotNull null
            if (c.id == lastPlayedId && c.cost <= 2) return@mapIndexedNotNull null
            val priority = when (c.role) {
                TacticalRole.CENTER_PULL -> 1
                TacticalRole.CHEAP_CYCLE -> 2
                TacticalRole.BACKLINE_DEFENSE -> 3
                TacticalRole.LANE_SUPPORT -> 4
                TacticalRole.AREA_CLEAR -> 5
                TacticalRole.WIN_CONDITION -> 99
            }
            Triple(idx, c, priority)
        }.sortedBy { it.third }

        return candidates.firstOrNull { it.second.cost.toFloat() <= elixir }?.first
    }

    private fun findCheapCycleSlot(): Int? {
        val cheap = hand.mapIndexedNotNull { idx, c ->
            if (c.id == "hog" || c.cost > 2) return@mapIndexedNotNull null
            val penalty = if (c.id == lastPlayedId) 10 else 0
            Pair(idx, c.cost + penalty)
        }.sortedBy { it.second }
        return cheap.firstOrNull()?.first
    }

    private fun pickDefensiveZone(card: CycleCard, threat: LaneThreat): String = when (card.role) {
        TacticalRole.CENTER_PULL, TacticalRole.CHEAP_CYCLE -> "center_pull"
        TacticalRole.BACKLINE_DEFENSE -> when (threat) {
            LaneThreat.LEFT -> "backline_right"
            LaneThreat.RIGHT -> "backline_left"
            else -> "backline_right"
        }
        else -> when (threat) {
            LaneThreat.LEFT -> "bridge_left"
            LaneThreat.RIGHT -> "bridge_right"
            else -> "mid_defense"
        }
    }

    private fun pickPushZone(threat: LaneThreat): String = when (threat) {
        LaneThreat.LEFT -> "bridge_right"
        LaneThreat.RIGHT -> "bridge_left"
        else -> "bridge_left"
    }
}
