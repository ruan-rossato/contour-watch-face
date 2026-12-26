package dev.contour.map

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/**
 * Choices for the bottom strip that the Contour face fills in by itself: it can read these values live and
 * without a permission, which this app can't. So all it is given is a word to recognise.
 */
abstract class LiveSource(private val word: String, private val description: Int) : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest) = getPreviewData(request.complicationType)

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        fun text(it: String) = PlainComplicationText.Builder(it).build()
        return ShortTextComplicationData.Builder(text(word), text(getString(description)))
            .setTapAction(zoomOnTap(this)) // as on the rest of the map
            .build()
    }
}

class BatterySource : LiveSource("battery", R.string.battery)
class StepsSource : LiveSource("steps", R.string.steps)
class HeartRateSource : LiveSource("bpm", R.string.heart_rate)
