package dev.contour.map

import android.app.Activity
import android.os.Bundle
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Opened by tapping the map: redraws it, then closes. It is an activity, though a see-through one,
 * because Wear OS limits background apps to about one position every ten minutes.
 */
class RefreshActivity : Activity() {
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.refresh)
        CompassService.start(this) // in case Android stopped it
        scope.launch {
            if (ContourMapService.startRefresh(MapRepository(applicationContext), gpsWaitMillis = 30_000).await()) {
                requestMapUpdate(applicationContext)
            }
            finish()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
