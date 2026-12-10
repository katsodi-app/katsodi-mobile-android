package watch.katsodi.app.media

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import io.livekit.android.LiveKit
import io.livekit.android.audio.AudioBufferCallback
import io.livekit.android.audio.ScreenAudioCapturer
import io.livekit.android.events.DisconnectReason
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.AudioTrackPublishOptions
import io.livekit.android.room.participant.VideoTrackPublishOptions
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.LocalAudioTrackOptions
import io.livekit.android.room.track.LocalScreencastVideoTrack
import io.livekit.android.room.track.LocalVideoTrackOptions
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoCaptureParameter
import io.livekit.android.room.track.VideoEncoding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import livekit.org.webrtc.RtpParameters
import livekit.org.webrtc.ScreenCapturerAndroid
import watch.katsodi.app.MainActivity
import watch.katsodi.app.R
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.prefs.Preferences
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.ScreenShare
import java.nio.ByteBuffer
import javax.inject.Inject

enum class SharePhase { Idle, Starting, Sharing }

data class ShareState(
    val phase: SharePhase = SharePhase.Idle,
    val roomId: String? = null,
    /** The phone's sound is published with the picture. */
    val audio: Boolean = false,
    /** Why sound is not shared although it was asked for (androidDemoAudioUnavailable). */
    val audioKey: String? = null,
    val errorKey: String? = null,
)

/**
 * Sharing this phone's screen with a room (spec §8.6, presenting): the
 * MediaProjection picture as SCREEN_SHARE and, on Android 10+, the sound of
 * other apps as SCREEN_SHARE_AUDIO, in the demo SFU room; a heartbeat every
 * 20 s; a host's pause stops the frames. It lives for the app session, so
 * leaving the room screen keeps sharing.
 */
class DemoPresenter(
    private val context: Context,
    private val api: ApiClient,
    private val scope: CoroutineScope,
    private val preferences: Preferences,
    private val bundled: BundledData,
) {
    private val _state = MutableStateFlow(ShareState())
    val state: StateFlow<ShareState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(ScreenShare.Settings())
    val settings: StateFlow<ScreenShare.Settings> = _settings.asStateFlow()

    /** Rooms where this app asked to show something: their live demo starts sharing by itself. */
    private val asked = mutableSetOf<String>()

    private var room: Room? = null
    private var video: LocalScreencastVideoTrack? = null
    private var audio: LocalAudioTrack? = null
    private var audioCapturer: ScreenAudioCapturer? = null
    private var projection: MediaProjection? = null
    private var rotation: DisplayManager.DisplayListener? = null
    private var beat: Job? = null
    private var events: Job? = null
    private var generation = 0L
    private val main = Handler(Looper.getMainLooper())
    private val projectionStopped = object : MediaProjection.Callback() {
        // The system's own "Stop sharing" (Android 14+ chip, notification, lock).
        override fun onStop() {
            scope.launch { if (_state.value.phase != SharePhase.Idle) stop(endDemo = true, errorKey = "screenCaptureFailed") }
        }
    }

    fun setSettings(value: ScreenShare.Settings) {
        _settings.value = value
    }

    fun markAsked(roomId: String, on: Boolean) {
        if (on) asked += roomId else asked -= roomId
    }

    fun wasAsked(roomId: String): Boolean = roomId in asked

    fun lowResource(): Boolean = when (preferences.settings.value.resourceMode) {
        watch.katsodi.app.data.prefs.ResourceMode.Low -> true
        watch.katsodi.app.data.prefs.ResourceMode.Standard -> false
        watch.katsodi.app.data.prefs.ResourceMode.Auto -> MainActivity.autoLowResources(context)
    }

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts sharing with the consent [consent] returned by the system's screen-capture dialog. */
    fun start(roomId: String, consent: Intent, paused: Boolean) {
        if (_state.value.phase != SharePhase.Idle) return
        val gen = ++generation
        asked += roomId
        val wanted = ScreenShare.effective(_settings.value, lowResource())
        _state.value = ShareState(SharePhase.Starting, roomId)
        scope.launch {
            val result = api.post(ApiPath.of("rooms", roomId, "demo", "token"))
            if (gen != generation) return@launch
            val url = (result as? ApiResult.Ok)?.value?.get("url")?.let { (it as? JsonPrimitive)?.content }
            val token = (result as? ApiResult.Ok)?.value?.get("token")?.let { (it as? JsonPrimitive)?.content }
            if (url == null || token == null || !url.startsWith("wss://") || token.length > 8192) {
                val key = if (result is ApiResult.Failed && result.error.code == "not_configured") "screenUnavailable" else "screenShareFailed"
                release()
                _state.value = ShareState(errorKey = key)
                return@launch
            }
            try {
                val next = LiveKit.create(context.applicationContext)
                room = next
                events = scope.launch { next.events.collect { onEvent(gen, it) } }
                next.connect(url, token)
                if (gen != generation) return@launch
                // The whole screen as it is turned now (system bars included): the capture has its exact
                // shape, so viewers get no black bars around it.
                val size = screenSize()
                val plan = ScreenShare.plan(size.x, size.y, wanted)
                val track = next.localParticipant.createScreencastTrack(
                    // "demo-phone": viewers show it in a phone frame.
                    name = "demo-phone",
                    mediaProjectionPermissionResultData = consent,
                    options = LocalVideoTrackOptions(captureParams = VideoCaptureParameter(plan.width, plan.height, plan.fps)),
                )
                video = track
                // Android 14+: the projection service must run before the projection starts; with the
                // microphone type when sound is shared, or Android silences it in the background.
                if (!DemoService.start(context, notification(), wanted.audio && hasAudioPermission())) {
                    error("foreground service")
                }
                // H.264 runs on the phone's hardware encoder (every Android device has one; the
                // website and the Windows app decode it). A screen track otherwise keeps its
                // resolution and drops frames (VP8 in software held a 1080p phone near 5 fps):
                // here the frame rate is kept and the picture gives way instead.
                next.localParticipant.publishVideoTrack(
                    track,
                    VideoTrackPublishOptions(
                        videoEncoding = VideoEncoding(plan.bitrate, plan.fps),
                        simulcast = false,
                        videoCodec = "h264",
                        source = Track.Source.SCREEN_SHARE,
                        degradationPreference = if (plan.fps > 15) {
                            RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
                        } else {
                            RtpParameters.DegradationPreference.BALANCED
                        },
                    ),
                )
                track.startCapture()
                (track.capturer as? ScreenCapturerAndroid)?.let { capturer ->
                    projection = capturer.mediaProjection
                    followRotation(capturer, wanted, size.x > size.y)
                }
                projection?.registerCallback(projectionStopped, main)
                val sound = if (wanted.audio) startAudio(next) else null
                _state.value = ShareState(SharePhase.Sharing, roomId, audio = sound == null && wanted.audio, audioKey = sound)
                setPaused(paused)
                startBeat(roomId, gen)
            } catch (_: Exception) {
                if (gen == generation) {
                    release()
                    _state.value = ShareState(errorKey = "screenShareFailed")
                }
            }
        }
    }

    /**
     * The sound of other apps (Android 10+, needs the microphone permission):
     * LiveKit mixes it into a microphone track, so the microphone's own
     * samples are cleared first and only the phone's playback is sent.
     * Returns why sound is unavailable, or null when it is shared.
     */
    private suspend fun startAudio(room: Room): String? {
        if (Build.VERSION.SDK_INT < 29 || !hasAudioPermission()) return "androidDemoAudioUnavailable"
        val shot = projection ?: return "androidDemoAudioUnavailable"
        return try {
            @Suppress("MissingPermission")
            val capturer = ScreenAudioCapturer(shot)
            val track = room.localParticipant.createAudioTrack(
                "demo-audio",
                LocalAudioTrackOptions(noiseSuppression = false, echoCancellation = false, autoGainControl = false, highPassFilter = false, typingNoiseDetection = false),
            )
            track.setAudioBufferCallback(ScreenOnly(capturer))
            room.localParticipant.publishAudioTrack(track, AudioTrackPublishOptions(source = Track.Source.SCREEN_SHARE_AUDIO, dtx = false, red = false))
            audio = track
            audioCapturer = capturer
            null
        } catch (_: Exception) {
            "androidDemoAudioUnavailable"
        }
    }

    /** Clears the microphone's samples, then lets LiveKit's capturer add the screen's sound. */
    private class ScreenOnly(private val screen: ScreenAudioCapturer) : AudioBufferCallback {
        override fun onBuffer(buffer: ByteBuffer, audioFormat: Int, channelCount: Int, sampleRate: Int, bytesRead: Int, captureTimeNs: Long): Long {
            for (i in 0 until minOf(bytesRead, buffer.capacity())) buffer.put(i, 0)
            return screen.onBuffer(buffer, audioFormat, channelCount, sampleRate, bytesRead, captureTimeNs)
        }
    }

    private fun onEvent(asked: Long, event: RoomEvent) {
        if (asked != generation) return
        if (event is RoomEvent.Disconnected && event.reason != DisconnectReason.CLIENT_INITIATED) {
            scope.launch { stop(endDemo = false, errorKey = "screenShareFailed") }
        }
    }

    /** Confirms the demo every 20 s; a refusal (ended by a host, timed out) stops at once. */
    private fun startBeat(roomId: String, asked: Long) {
        beat?.cancel()
        beat = scope.launch {
            while (isActive && asked == generation) {
                when (val result = api.post(ApiPath.of("rooms", roomId, "demo", "beat"))) {
                    is ApiResult.Ok -> Unit
                    is ApiResult.Failed -> if (result.error.reachedServer && !result.error.retryable) {
                        stop(endDemo = false)
                        return@launch
                    }
                }
                delay(ScreenShare.BEAT_MILLIS)
            }
        }
    }

    /** A host's pause: the track stays published, no frames are sent. */
    fun setPaused(paused: Boolean) {
        val current = room ?: return
        current.localParticipant.getTrackPublication(Track.Source.SCREEN_SHARE)?.muted = paused
        current.localParticipant.getTrackPublication(Track.Source.SCREEN_SHARE_AUDIO)?.muted = paused
    }

    /** Stops sharing; with [endDemo] also ends the room's demo (DELETE demo). */
    fun stop(endDemo: Boolean, errorKey: String? = null) {
        val roomId = _state.value.roomId
        if (_state.value.phase == SharePhase.Idle && errorKey == null) return
        generation++
        // The demo ends on the server whatever happens to the capture here.
        if (endDemo && roomId != null) scope.launch { api.delete(ApiPath.of("rooms", roomId, "demo")) }
        release()
        roomId?.let { asked -= it }
        _state.value = ShareState(errorKey = errorKey)
    }

    /** The self-preview ("This is what others see"). */
    fun attachPreview(view: io.livekit.android.renderer.TextureViewRenderer) {
        room?.initVideoRenderer(view)
        view.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        video?.addRenderer(view)
    }

    fun detachPreview(view: io.livekit.android.renderer.TextureViewRenderer) {
        video?.removeRenderer(view)
        view.release()
    }

    fun clearError() = _state.update { it.copy(errorKey = null) }

    /**
     * The capture keeps the shape of the screen when the phone turns: it was
     * sized once, upright, so a sideways screen reached viewers as a small strip
     * inside an upright frame. The display listener also hears rotations made
     * while another app is in front, which is what is being shared.
     */
    /** The main display's full size as it is turned now. */
    private fun screenSize(): Point {
        val size = Point()
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        display?.getRealSize(size)
        if (size.x <= 0 || size.y <= 0) {
            val metrics = context.resources.displayMetrics
            size.set(metrics.widthPixels, metrics.heightPixels)
        }
        return size
    }

    private fun followRotation(capturer: ScreenCapturerAndroid, wanted: ScreenShare.Settings, wide: Boolean) {
        val displays = context.getSystemService(DisplayManager::class.java) ?: return
        var landscape = wide
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val display = displays.getDisplay(displayId) ?: return
                val size = Point()
                @Suppress("DEPRECATION")
                display.getRealSize(size)
                if (size.x <= 0 || size.y <= 0 || (size.x > size.y) == landscape) return
                landscape = size.x > size.y
                val plan = ScreenShare.plan(size.x, size.y, wanted)
                try {
                    capturer.changeCaptureFormat(plan.width, plan.height, plan.fps)
                } catch (_: Exception) {
                    // The capture is stopping; the share ends on its own.
                }
            }
        }
        displays.registerDisplayListener(listener, main)
        rotation = listener
    }

    private fun release() {
        beat?.cancel()
        beat = null
        events?.cancel()
        events = null
        try {
            projection?.unregisterCallback(projectionStopped)
        } catch (_: Exception) {
        }
        projection = null
        rotation?.let { context.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(it) }
        rotation = null
        audio?.setAudioBufferCallback(null)
        if (Build.VERSION.SDK_INT >= 29) audioCapturer?.releaseAudioResources()
        audioCapturer = null
        // The capture first (it stops the projection); releasing the room disposes it.
        try {
            video?.stop()
        } catch (_: Exception) {
        }
        video = null
        audio = null
        DemoService.stop(context)
        room?.let {
            try {
                it.disconnect()
                it.release()
            } catch (_: Exception) {
            }
        }
        room = null
    }

    private fun string(key: String): String {
        val language = preferences.settings.value.language
            ?: watch.katsodi.app.data.bundled.Language.forSystem(java.util.Locale.getDefault().language)
        return bundled.strings.get(language, key)
    }

    private fun notification(): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, string("demoTitle"), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getBroadcast(
            context, 3, Intent(context, ShareStopReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(string("demoYouShare"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, string("demoStopSharing"), stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "katsodi.share"
    }
}

/** The notification's "Stop sharing": ends the share and the room's demo. */
@AndroidEntryPoint
class ShareStopReceiver : BroadcastReceiver() {
    @Inject lateinit var presenter: DemoPresenter

    override fun onReceive(context: Context, intent: Intent) {
        presenter.stop(endDemo = true)
    }
}
