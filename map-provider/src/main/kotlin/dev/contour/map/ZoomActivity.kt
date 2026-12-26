package dev.contour.map

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.TextView
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Opened by tapping the map: shows the next zoom level and says what it is, then closes. Tapping again goes on
 * to the next. It is an activity, though a see-through one, because Wear OS limits background apps to about one
 * position every ten minutes.
 */
class ZoomActivity : Activity() {
    private val scope = MainScope()
    private var zooming: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.zoom)
        findViewById<View>(android.R.id.content).setOnClickListener { zoom() }
        CompassService.start(this) // in case Android stopped it
        zoom()
    }

    private fun zoom() {
        val busy = findViewById<View>(R.id.busy)
        val scale = findViewById<TextView>(R.id.scale)
        if (busy.visibility == View.VISIBLE) return
        busy.visibility = View.VISIBLE
        zooming?.cancel()
        zooming = scope.launch {
            val repository = MapRepository(applicationContext)
            val zoomed = ContourMapService.startZoom(repository).await()
            val map = repository.lastImages()
            if (zoomed) requestMapUpdate(applicationContext)
            if (map != null) {
                scale.text = if (zoomed) map.scale else getString(R.string.zoom_failed)
                scale.visibility = View.VISIBLE
                busy.visibility = View.INVISIBLE
            }
            // Also a chance to follow the wearer, as they are looking at the map right now.
            val moved = ContourMapService.startRefresh(repository, gpsWaitMillis = 30_000)
            if (map != null) delay(READING_MS) else moved.await()
            updateWhenDone(moved)
            finish()
        }
    }

    /** Outlives this screen, so that the map isn't covered while the position is being found. */
    private fun updateWhenDone(moved: Deferred<Boolean>) {
        val context = applicationContext
        moved.invokeOnCompletion { if (it == null && moved.getCompleted()) requestMapUpdate(context) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val READING_MS = 1_800L
    }
}
