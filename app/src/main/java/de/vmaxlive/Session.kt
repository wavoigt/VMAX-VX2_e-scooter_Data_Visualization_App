package de.vmaxlive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Ein Messpunkt. Fehlende Werte sind NaN (leere CSV-Zelle, Luecke in der Kurve). */
data class Sample(
    val tSec: Float,
    val gear: Float,
    val speedKmh: Float,
    val powerW: Float,
    val tempC: Float,
    val soc: Float,
)

enum class Link { IDLE, SCANNING, CONNECTING, CONNECTED }

data class SessionState(
    val link: Link = Link.IDLE,
    val sessionId: Int = 0,
    val samples: List<Sample> = emptyList(),
    val csvName: String? = null,
    val lastRaw: String = "",
    val message: String = "",
    val cfgRev: Int = 0,
    val paused: Boolean = false,
    val connLost: Boolean = false,
)

object SessionRepository {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()
    fun update(f: (SessionState) -> SessionState) = _state.update(f)
}

/** Vom Parser gelieferte (Teil-)Werte. null = in diesem Paket nicht enthalten. */
data class ScooterUpdate(
    val gear: Int? = null,
    val speedKmh: Float? = null,
    val powerW: Float? = null,
    val tempC: Float? = null,
    val soc: Float? = null,
)

/** Letzte bekannte Werte; der Sampler schreibt alle 500 ms eine Zeile daraus. */
class LiveValues {
    @Volatile var gear = Float.NaN
    @Volatile var speed = Float.NaN
    @Volatile var power = Float.NaN
    @Volatile var temp = Float.NaN
    @Volatile var soc = Float.NaN

    fun merge(u: ScooterUpdate) {
        u.gear?.let { gear = it.toFloat() }
        u.speedKmh?.let { speed = it }
        u.powerW?.let { power = it }
        u.tempC?.let { temp = it }
        u.soc?.let { soc = it }
    }

    fun reset() {
        gear = Float.NaN; speed = Float.NaN; power = Float.NaN; temp = Float.NaN; soc = Float.NaN
    }

    val hasAny: Boolean
        get() = !(gear.isNaN() && speed.isNaN() && power.isNaN() && temp.isNaN() && soc.isNaN())
}
