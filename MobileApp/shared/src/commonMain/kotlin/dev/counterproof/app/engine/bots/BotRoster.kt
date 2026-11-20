package dev.counterproof.app.engine.bots

/** The shipped probers. */
object BotRoster {
    fun default(): List<Prober> = listOf(ScatterProber(), EdgewalkerProber(), SaboteurProber(), GradientProber())

    fun byId(id: String): Prober? = default().firstOrNull { it.id == id }
}
