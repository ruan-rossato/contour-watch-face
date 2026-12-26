package dev.contour.map

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.SystemClock
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Hands the map to the watch face, which cannot run code of its own. */
class ContourMapService : SuspendingComplicationDataSourceService() {

    /** The face was just selected and has nothing to show yet. */
    override fun onComplicationActivated(complicationInstanceId: Int, type: ComplicationType) {
        justActivated = true
        MapRepository(this).faceInUse = true
        CompassService.start(this)
    }

    /** Another face was selected: no need for the compass. */
    override fun onComplicationDeactivated(complicationInstanceId: Int) {
        MapRepository(this).faceInUse = false
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        if (request.complicationType != ComplicationType.RANGED_VALUE) return null
        val repository = MapRepository(applicationContext)
        val previous = repository.lastImages()
        // While the compass runs, Android keeps this app awake: turn the map at once, move it afterwards.
        if (CompassService.reading && previous != null) {
            refreshIfDue(repository)
            return complication(previous)
        }
        if (justActivated && previous != null) {
            justActivated = false
            requestMapUpdate(applicationContext)
            return complication(previous)
        }
        justActivated = false
        // Android freezes this app soon after it answers, so the drawing has to finish first.
        // The face keeps showing the previous map meanwhile.
        val refresh = startRefresh(repository, GPS_WAIT_MS)
        // Too slow for this answer: be asked again at once, which keeps the app awake to finish.
        if (withTimeoutOrNull(ANSWER_WITHIN_MS) { refresh.await() } == null) requestMapUpdate(applicationContext)
        return repository.lastImages()?.let { complication(it) } ?: NoDataComplicationData()
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        if (type == ComplicationType.RANGED_VALUE) {
            Icon.createWithResource(this, R.drawable.ic_contour).let { complication(it, it) }
        } else null

    private fun complication(images: MapImages) = complication(images.lines.asIcon(), images.areas.asIcon())

    private fun ByteArray.asIcon() = Icon.createWithData(this, 0, size)

    /**
     * RANGED_VALUE is the type that carries both pictures and a number, here how far to turn them.
     * The place meant for an always-on picture holds the water, parks and buildings; the face knows.
     */
    private fun complication(lines: Icon, areas: Icon): ComplicationData {
        val refreshOnTap = PendingIntent.getActivity(
            this, 0, Intent(this, RefreshActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return RangedValueComplicationData.Builder(
            value = -CompassService.heading.toFloat(), min = -MOST_TURNING, max = MOST_TURNING,
            contentDescription = PlainComplicationText.Builder(getString(R.string.map_description)).build(),
        )
            .setMonochromaticImage(MonochromaticImage.Builder(lines).setAmbientImage(areas).build())
            .setTapAction(refreshOnTap)
            .build()
    }

    companion object {
        private const val ANSWER_WITHIN_MS = 18_000L // Wear OS gives up after 20 s
        private const val MOST_TURNING = 1e6f // degrees either way; the range is required but unused
        private const val CHECK_EVERY_MS = 300_000L
        private const val GPS_WAIT_MS = 9_000L
        private var justActivated = false
        private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var running: Deferred<Boolean>? = null

        private var checkedAt = 0L

        /** Looks for a new position at most every [CHECK_EVERY_MS] and has the face show the new map, if any. */
        private fun ContourMapService.refreshIfDue(repository: MapRepository) {
            val now = SystemClock.elapsedRealtime()
            if (checkedAt != 0L && now - checkedAt < CHECK_EVERY_MS) return
            checkedAt = now
            val context = applicationContext
            background.launch { if (startRefresh(repository, GPS_WAIT_MS).await()) requestMapUpdate(context) }
        }

        /** Draws the map with the settings just chosen, also if the wearer leaves the app meanwhile. */
        fun redraw(context: Context): Deferred<Boolean> {
            val repository = MapRepository(context.applicationContext)
            return background.async {
                // The first may be a drawing that had already begun with the old settings.
                repeat(2) { if (!repository.matchesSettings) startRefresh(repository, GPS_WAIT_MS).await() }
                requestMapUpdate(context.applicationContext)
                repository.matchesSettings
            }
        }

        /** Joins a refresh already in progress instead of starting a second one. */
        @Synchronized
        fun startRefresh(repository: MapRepository, gpsWaitMillis: Long): Deferred<Boolean> =
            running?.takeIf { it.isActive } ?: background.async { repository.refresh(gpsWaitMillis) }.also { running = it }
    }
}

fun requestMapUpdate(context: Context) = ComplicationDataSourceUpdateRequester
    .create(context, ComponentName(context, ContourMapService::class.java))
    .requestUpdateAll()
