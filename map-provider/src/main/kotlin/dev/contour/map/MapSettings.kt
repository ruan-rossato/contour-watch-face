package dev.contour.map

import android.content.Context
import dev.contour.terrain.Layer

/** How strongly lines are drawn. */
enum class Brightness(val factor: Float) { FULL(1f), DULLED(.68f), DULLER(.48f) }

/** What the wearer chose to see. */
data class MapSettings(val layers: Set<Layer>, val spanMetres: Int, val brightness: Brightness) {
    /** Identifies a drawing made with these settings. */
    val key get() = "${layers.sorted().joinToString(",")} $spanMetres $brightness"

    fun save(context: Context) = preferences(context).edit()
        .putStringSet("layers", layers.map { it.name }.toSet())
        .putInt("span", spanMetres)
        .putString("brightness", brightness.name)
        .apply()

    companion object {
        val SPANS = listOf(1_200, 2_000, 3_000)
        private val DEFAULT = MapSettings(Layer.entries.toSet() - Layer.BUILDINGS - Layer.CONTOURS, 2_000, Brightness.DULLER)

        private fun preferences(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

        fun load(context: Context): MapSettings {
            val saved = preferences(context)
            return MapSettings(
                saved.getStringSet("layers", null)?.let { names -> Layer.entries.filter { it.name in names }.toSet() }
                    ?: DEFAULT.layers,
                saved.getInt("span", DEFAULT.spanMetres),
                Brightness.entries.find { it.name == saved.getString("brightness", null) } ?: DEFAULT.brightness,
            )
        }
    }
}
