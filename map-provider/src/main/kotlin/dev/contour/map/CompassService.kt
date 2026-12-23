package dev.contour.map

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.contour.terrain.headingDegrees
import dev.contour.terrain.nearestTurn
import kotlin.math.abs

/**
 * Tells the face which way the wearer is looking. Faces can't read the compass themselves, so this stays
 * running, asleep, and reads it only while the screen is on.
 */
class CompassService : Service(), SensorEventListener {
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val rotation = FloatArray(9)
    private var sentAt = 0L

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) =
            if (intent.action == Intent.ACTION_SCREEN_ON) lookUp() else lookAway()
    }

    override fun onCreate() {
        super.onCreate()
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.compass_running), NotificationManager.IMPORTANCE_MIN),
        )
        startForeground(
            1,
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_contour)
                .setContentTitle(getString(R.string.compass_running))
                .build(),
        )
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (getSystemService(PowerManager::class.java).isInteractive) lookUp()
        return START_STICKY
    }

    private fun lookUp() {
        val repository = MapRepository(this)
        if (reading || !repository.faceInUse) return
        reading = true
        sentAt = 0
        declination = repository.lastPosition()?.let { (lat, lon) ->
            GeomagneticField(lat.toFloat(), lon.toFloat(), 0f, System.currentTimeMillis()).declination
        } ?: 0f
        val compass = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (compass == null) Log.w(TAG, "no compass") else sensors.registerListener(this, compass, SAMPLE_US)
    }

    private fun lookAway() {
        reading = false
        sensors.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        val now = nearestTurn(heading, headingDegrees(rotation) + declination)
        val elapsed = SystemClock.elapsedRealtime()
        if (elapsed - sentAt < SEND_EVERY_MS || abs(now - heading) < SMALLEST_TURN) return
        sentAt = elapsed
        heading = now
        Log.d(TAG, "send ${now.toInt()}")
        requestMapUpdate(this)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        Log.d(TAG, "accuracy $accuracy")
    }

    override fun onDestroy() {
        lookAway()
        unregisterReceiver(screen)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ContourCompass"
        private const val CHANNEL = "compass"
        private const val SAMPLE_US = 100_000
        private const val SEND_EVERY_MS = 500L
        private const val SMALLEST_TURN = 3.0

        /** Degrees clockwise from true north; keeps counting past 360 so the face always turns the short way. */
        @Volatile
        var heading = 0.0
            private set
        private var declination = 0f

        /** True while the screen is on and the compass is being read. */
        @Volatile
        var reading = false
            private set

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, CompassService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "not allowed to start now: ${e.javaClass.simpleName}")
            } catch (e: SecurityException) {
                Log.w(TAG, "location permission missing")
            }
        }
    }
}

/** Starts the compass after the watch restarts or the app is updated. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = CompassService.start(context)
}
