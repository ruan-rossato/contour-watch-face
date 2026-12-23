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
import android.widget.TextView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** One screen that obtains the location permission. Android requires "all the time" to be asked separately. */
class SetupActivity : Activity() {
    private val scope = MainScope()
    private lateinit var message: TextView
    private lateinit var button: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        message = TextView(this).apply { gravity = Gravity.CENTER; textSize = 14f }
        button = Button(this).apply { setText(R.string.setup_button); setOnClickListener { askNext() } }
        val margin = resources.displayMetrics.widthPixels / 8
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(margin, margin / 2, margin, margin / 2)
            addView(message)
            addView(button)
        })
    }

    override fun onResume() {
        super.onResume()
        val ready = granted(ACCESS_BACKGROUND_LOCATION)
        button.visibility = if (ready) View.GONE else View.VISIBLE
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
}
