package watch.katsodi.app.media

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The foreground service a screen share runs in (instead of LiveKit's own,
 * which is declared for the projection only). Android silences every
 * recording of an app in the background unless its foreground service is
 * of the microphone type, the capture of other apps' sound included: with
 * the projection type alone the phone's sound stopped as soon as the
 * presenter switched to the app they were showing. The microphone type is
 * asked only when the sound is shared and the permission is granted; the
 * microphone's own samples are still cleared (DemoPresenter.ScreenOnly).
 */
class DemoService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = pending
        if (notification == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val sound = intent?.getBooleanExtra(EXTRA_SOUND, false) == true
        val ok = foreground(notification, sound) || (sound && foreground(notification, false))
        started?.complete(ok)
        if (!ok) stopSelf()
        return START_NOT_STICKY
    }

    private fun foreground(notification: Notification, sound: Boolean): Boolean = try {
        var types = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (sound && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        const val NOTIFICATION_ID = 4120
        private const val EXTRA_SOUND = "sound"
        private const val START_TIMEOUT_MILLIS = 5_000L

        @Volatile private var pending: Notification? = null
        @Volatile private var started: CompletableDeferred<Boolean>? = null

        /** Starts the service in the foreground; true once it is (the projection needs it first). */
        suspend fun start(context: Context, notification: Notification, sound: Boolean): Boolean {
            val signal = CompletableDeferred<Boolean>()
            pending = notification
            started = signal
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DemoService::class.java).putExtra(EXTRA_SOUND, sound),
                )
                withTimeoutOrNull(START_TIMEOUT_MILLIS) { signal.await() } == true
            } catch (_: Exception) {
                false
            }
        }

        fun stop(context: Context) {
            pending = null
            context.stopService(Intent(context, DemoService::class.java))
        }
    }
}
