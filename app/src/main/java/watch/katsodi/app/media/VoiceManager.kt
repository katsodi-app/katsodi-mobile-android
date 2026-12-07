package watch.katsodi.app.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import watch.katsodi.app.MainActivity
import watch.katsodi.app.R
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.prefs.Preferences
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.VoiceCall
import watch.katsodi.app.domain.VoiceState
import watch.katsodi.app.domain.VoiceToken
import watch.katsodi.app.domain.VoiceUi
import javax.inject.Inject

/** The app's one voice call (spec §8.2): the rules, the LiveKit engine and the service. */
class VoiceManager(private val context: Context, private val api: ApiClient, scope: CoroutineScope) {
    private val engine = LiveKitVoice(context, scope)

    val call = VoiceCall(engine, scope) { roomId -> token(roomId) }

    val ui: StateFlow<VoiceUi> get() = call.ui

    init {
        engine.call = call
        scope.launch {
            var running = false
            call.ui.collect { ui ->
                // A call (joining, connected or reconnecting) keeps the service and its notification;
                // the service itself follows later changes.
                val active = ui.state != VoiceState.Idle
                if (active && !running) VoiceService.update(context)
                if (!active && running) VoiceService.stop(context)
                running = active
            }
        }
    }

    private suspend fun token(roomId: String): VoiceToken =
        when (val result = api.post(ApiPath.of("rooms", roomId, "voice-token"))) {
            is ApiResult.Ok -> {
                val url = (result.value["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val token = (result.value["token"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (url != null && token != null) VoiceToken.Ok(url, token) else VoiceToken.Network
            }
            is ApiResult.Failed -> when {
                result.error.status in setOf(401, 403, 404) -> VoiceToken.Refused
                result.error.code == "not_configured" -> VoiceToken.NotConfigured
                else -> VoiceToken.Network
            }
        }

    fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Audio outputs (speaker, earpiece, wired, Bluetooth) as LiveKit's audio handler sees them. */
    fun outputs(): List<String> = engine.outputs()

    fun selectedOutput(): String? = engine.selectedOutput()

    fun selectOutput(name: String) = engine.selectOutput(name)

    /** One person's volume 0..1 (this device only). */
    fun volume(identity: String): Double = engine.volume(identity)

    fun setVolume(identity: String, value: Double) = engine.setVolume(identity, value)
}

/**
 * Keeps an active call alive with an ongoing notification (room name, Mute,
 * Leave). Listening only: a media-playback service; with the microphone on:
 * the microphone type (Android 14 rules need the permission for it).
 */
@AndroidEntryPoint
class VoiceService : Service() {
    @Inject lateinit var voice: VoiceManager
    @Inject lateinit var bundled: BundledData
    @Inject lateinit var preferences: Preferences

    private val scope = MainScope()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            // While deafened the action brings sound and microphone back.
            ACTION_MUTE -> if (voice.ui.value.deafened) voice.call.toggleDeafen() else voice.call.toggleMicrophone()
            ACTION_LEAVE -> voice.call.leave()
        }
        show()
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        scope.launch { voice.ui.collect { if (it.state != VoiceState.Idle) show() } }
    }

    private fun strings(key: String): String {
        val language = preferences.settings.value.language
            ?: if (java.util.Locale.getDefault().language == "ru") watch.katsodi.app.data.bundled.Language.Ru else watch.katsodi.app.data.bundled.Language.En
        return bundled.strings.get(language, key)
    }

    private fun show() {
        val ui = voice.ui.value
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, strings("voiceTitle"), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(name: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, VoiceService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val status = strings(
            when (ui.state) {
                VoiceState.Joining -> "voiceJoining"
                VoiceState.Reconnecting -> "voiceReconnecting"
                else -> when {
                    ui.deafened -> "androidVoiceDeafened"
                    ui.microphone -> "voiceConnected"
                    else -> "voiceListening"
                }
            },
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(strings("voiceTitle"))
            .setContentText(status)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .addAction(0, strings(
                    when {
                        ui.deafened -> "voiceUndeafen"
                        ui.microphone -> "voiceMute"
                        else -> "voiceUnmute"
                    },
                ), action(ACTION_MUTE, 1))
            .addAction(0, strings("voiceLeave"), action(ACTION_LEAVE, 2))
            .build()
        val type = if (Build.VERSION.SDK_INT >= 30 && ui.microphone && voice.hasMicrophonePermission()) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (_: Exception) {
            // Not allowed now (e.g. started from the background): the call continues without it.
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "katsodi.voice"
        private const val NOTIFICATION_ID = 41
        const val ACTION_MUTE = "watch.katsodi.voice.MUTE"
        const val ACTION_LEAVE = "watch.katsodi.voice.LEAVE"

        fun update(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, VoiceService::class.java))
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VoiceService::class.java))
        }
    }
}
