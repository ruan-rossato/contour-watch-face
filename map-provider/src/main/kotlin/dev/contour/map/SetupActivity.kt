package dev.contour.map

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import dev.contour.terrain.Layer
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Obtains the location permission, then offers the map settings.
 * Android requires "all the time" to be asked separately.
 */
class SetupActivity : Activity() {
    private val scope = MainScope()
    private lateinit var message: TextView
    private lateinit var button: Button
    private lateinit var options: View
    private var redraw: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        message = TextView(this).apply { gravity = Gravity.CENTER; textSize = 14f }
        button = Button(this).apply { setText(R.string.setup_button); setOnClickListener { askNext() } }
        options = settingsList()
        val margin = resources.displayMetrics.widthPixels / 8
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            // Room to scroll the first and last lines away from the narrow ends of a round screen.
            setPadding(margin, margin * 3 / 2, margin, margin * 3)
            addView(message)
            addView(button)
            addView(options)
        }
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(column)
            requestFocus() // so that the crown or bezel scrolls it
        })
    }

    private fun settingsList() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val chosen = MapSettings.load(context)
        addView(heading(R.string.settings_layers))
        for (layer in Layer.entries) addView(CheckBox(context).apply {
            setText(name(layer))
            isChecked = layer in chosen.layers
            isSaveEnabled = false // the saved settings decide
            setOnCheckedChangeListener { _, on -> change { it.copy(layers = if (on) it.layers + layer else it.layers - layer) } }
        })
        addView(heading(R.string.settings_width))
        addView(choices(MapSettings.SPANS, chosen.spanMetres, { getString(R.string.kilometres, it / 1000f) }) { span ->
            change { it.copy(spanMetres = span) }
        })
        addView(heading(R.string.settings_brightness))
        addView(choices(Brightness.entries, chosen.brightness, { getString(name(it)) }) { brightness ->
            change { it.copy(brightness = brightness) }
        })
        addView(TextView(context).apply {
            setText(R.string.credits)
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(0, 40, 0, 0)
        })
    }

    private fun heading(text: Int) = TextView(this).apply {
        setText(text)
        textSize = 13f
        alpha = .7f
        isAccessibilityHeading = true
        setPadding(0, 32, 0, 8)
    }

    private fun <T> choices(all: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) = RadioGroup(this).apply {
        for (option in all) addView(RadioButton(context).apply {
            id = View.generateViewId()
            text = label(option)
            isSaveEnabled = false
            isChecked = option == chosen
            setOnClickListener { onChoose(option) }
        })
    }

    /** Saves at once, but waits for the wearer to finish ticking before drawing. */
    private fun change(edit: (MapSettings) -> MapSettings) {
        edit(MapSettings.load(this)).save(this)
        message.setText(R.string.setup_drawing)
        redraw?.cancel()
        redraw = scope.launch {
            delay(SETTLE_MS)
            val drawn = ContourMapService.redraw(applicationContext).await()
            message.setText(if (drawn) R.string.setup_done else R.string.setup_failed)
        }
    }

    /** Leaving before the pause is over must not lose the change. */
    override fun onStop() {
        if (granted(ACCESS_BACKGROUND_LOCATION) && !MapRepository(this).matchesSettings) ContourMapService.redraw(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val ready = granted(ACCESS_BACKGROUND_LOCATION)
        button.visibility = if (ready) View.GONE else View.VISIBLE
        options.visibility = if (ready) View.VISIBLE else View.GONE
        message.setText(if (ready) R.string.setup_drawing else R.string.setup_needed)
        if (ready) {
            CompassService.start(this)
            scope.launch { drawFirstMap() }
        }
    }

    /** Has a map waiting before the face is chosen. */
    private suspend fun drawFirstMap() {
        val repository = MapRepository(applicationContext)
        ContourMapService.startRefresh(repository, gpsWaitMillis = 30_000).await()
        requestMapUpdate(applicationContext)
        message.setText(if (repository.lastImages() != null) R.string.setup_done else R.string.setup_failed)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun askNext() = requestPermissions(
        if (granted(ACCESS_COARSE_LOCATION)) arrayOf(ACCESS_BACKGROUND_LOCATION)
        else arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION),
        0,
    )

    private fun granted(permission: String) = checkSelfPermission(permission) == PERMISSION_GRANTED

    private fun name(layer: Layer) = when (layer) {
        Layer.MAIN_ROADS -> R.string.layer_main_roads
        Layer.SIDE_STREETS -> R.string.layer_side_streets
        Layer.PATHS -> R.string.layer_paths
        Layer.RAILWAYS -> R.string.layer_railways
        Layer.WATER -> R.string.layer_water
        Layer.PARKS -> R.string.layer_parks
        Layer.BUILDINGS -> R.string.layer_buildings
        Layer.CONTOURS -> R.string.layer_contours
    }

    private fun name(brightness: Brightness) = when (brightness) {
        Brightness.FULL -> R.string.brightness_full
        Brightness.DULLED -> R.string.brightness_dulled
        Brightness.DULLER -> R.string.brightness_duller
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}
