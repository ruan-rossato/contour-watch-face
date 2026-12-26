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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.contour.terrain.Units
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** One screen that obtains the location permission. Android requires "all the time" to be asked separately. */
class SetupActivity : Activity() {
    private val scope = MainScope()
    private lateinit var message: TextView
    private lateinit var button: Button
    private lateinit var unitsButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        message = TextView(this).apply { gravity = Gravity.CENTER; textSize = 14f }
        button = Button(this).apply { setText(R.string.setup_button); setOnClickListener { askNext() } }
        unitsButton = Button(this).apply { setOnClickListener { switchUnits() } }
        val credits = TextView(this).apply { gravity = Gravity.CENTER; textSize = 12f; setText(R.string.credits) }
        val margin = resources.displayMetrics.widthPixels / 8
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(margin, margin, margin, margin * 3 / 2)
            addView(message)
            addView(button)
            addView(unitsButton)
            addView(credits)
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
    }

    override fun onResume() {
        super.onResume()
        val ready = granted(ACCESS_BACKGROUND_LOCATION)
        button.visibility = if (ready) View.GONE else View.VISIBLE
        unitsButton.visibility = if (ready) View.VISIBLE else View.GONE
        showUnits()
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

    private fun showUnits() =
        unitsButton.setText(if (MapRepository(this).units == Units.METRES) R.string.use_feet else R.string.use_metres)

    private fun switchUnits() {
        val repository = MapRepository(applicationContext)
        repository.units = if (repository.units == Units.METRES) Units.FEET else Units.METRES
        showUnits()
        message.setText(R.string.setup_drawing)
        scope.launch {
            ContourMapService.startRedraw(repository).await()
            requestMapUpdate(applicationContext)
            message.setText(if (repository.lastImages() != null) R.string.setup_done else R.string.setup_failed)
        }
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
}
