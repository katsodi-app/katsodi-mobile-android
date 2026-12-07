package watch.katsodi.app.media

import android.content.Context
import io.livekit.android.LiveKit
import io.livekit.android.events.DisconnectReason
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.RemoteAudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import watch.katsodi.app.domain.VoiceCall
import watch.katsodi.app.domain.VoiceEngine
import watch.katsodi.app.domain.VoicePeer

/**
 * The voice call over LiveKit. Listen first: the microphone is never turned
 * on here except by [setMicrophone]. Deafened, every remote voice plays at
 * volume 0 (also voices that arrive later).
 */
class LiveKitVoice(private val context: Context, private val scope: CoroutineScope) : VoiceEngine {
    var call: VoiceCall? = null

    private var room: Room? = null
    private var generation = -1L
    private var events: Job? = null
    private var deafened = false

    /** Per-person volume 0..1 by LiveKit identity, kept for the whole app session (spec §8.2). */
    private val volumes = mutableMapOf<String, Double>()

    fun volume(identity: String): Double = volumes[identity] ?: 1.0

    fun setVolume(identity: String, value: Double) {
        volumes[identity] = value.coerceIn(0.0, 1.0)
        applyVolumes()
    }

    /** Every remote voice at its own volume, or silent while deafened. */
    private fun applyVolumes() {
        val current = room ?: return
        for (participant in current.remoteParticipants.values) {
            val level = if (deafened) 0.0 else volume(participant.identity?.value.orEmpty())
            for (publication in participant.audioTrackPublications) {
                (publication.second as? RemoteAudioTrack)?.setVolume(level)
            }
        }
    }

    /** LiveKit's audio routing (speaker, earpiece, wired headset, Bluetooth). */
    private val audio = io.livekit.android.audio.AudioSwitchHandler(context.applicationContext)

    fun outputs(): List<String> = audio.availableAudioDevices.map { it.name }

    fun selectedOutput(): String? = audio.selectedAudioDevice?.name

    fun selectOutput(name: String) {
        audio.availableAudioDevices.firstOrNull { it.name == name }?.let { audio.selectDevice(it) }
    }

    override fun connect(generation: Long, url: String, token: String) {
        disconnect()
        this.generation = generation
        val next = LiveKit.create(
            context.applicationContext,
            overrides = io.livekit.android.LiveKitOverrides(
                audioOptions = io.livekit.android.AudioOptions(audioHandler = audio),
            ),
        )
        room = next
        events = scope.launch {
            next.events.collect { event -> onEvent(generation, next, event) }
        }
        scope.launch {
            try {
                next.connect(url, token)
                if (this@LiveKitVoice.generation != generation) return@launch
                // Listen first: connected with the microphone off.
                next.localParticipant.setMicrophoneEnabled(false)
                call?.onConnected(generation)
                publishPeers(generation, next)
            } catch (_: Exception) {
                if (this@LiveKitVoice.generation == generation) call?.onConnectFailed(generation)
            }
        }
    }

    private fun onEvent(gen: Long, room: Room, event: RoomEvent) {
        if (gen != generation) return
        when (event) {
            is RoomEvent.Reconnecting -> call?.onReconnecting(gen)
            is RoomEvent.Reconnected -> {
                // After any reconnect the microphone is off again.
                scope.launch {
                    room.localParticipant.setMicrophoneEnabled(false)
                    call?.onMicrophone(false)
                }
                call?.onReconnected(gen)
            }
            is RoomEvent.Disconnected -> {
                val network = event.reason !in setOf(
                    DisconnectReason.CLIENT_INITIATED,
                    DisconnectReason.PARTICIPANT_REMOVED,
                    DisconnectReason.ROOM_DELETED,
                    DisconnectReason.DUPLICATE_IDENTITY,
                )
                call?.onEnded(gen, network)
            }
            is RoomEvent.TrackSubscribed -> {
                (event.track as? RemoteAudioTrack)?.setVolume(if (deafened) 0.0 else volume(event.participant.identity?.value.orEmpty()))
                publishPeers(gen, room)
            }
            is RoomEvent.ActiveSpeakersChanged,
            is RoomEvent.ParticipantConnected,
            is RoomEvent.ParticipantDisconnected,
            is RoomEvent.TrackMuted,
            is RoomEvent.TrackUnmuted,
            -> publishPeers(gen, room)
            else -> Unit
        }
    }

    private fun publishPeers(gen: Long, room: Room) {
        fun peer(p: Participant, local: Boolean) = VoicePeer(
            identity = p.identity?.value.orEmpty(),
            local = local,
            microphone = p.isMicrophoneEnabled(),
            speaking = p.isSpeaking,
        )
        val peers = listOf(peer(room.localParticipant, true)) + room.remoteParticipants.values.map { peer(it, false) }
        call?.onPeers(gen, peers)
    }

    override fun disconnect() {
        generation = -1
        events?.cancel()
        events = null
        room?.let {
            it.disconnect()
            it.release()
        }
        room = null
        deafened = false
    }

    override fun setMicrophone(on: Boolean) {
        val current = room ?: return
        scope.launch {
            val ok = try {
                current.localParticipant.setMicrophoneEnabled(on)
                true
            } catch (_: Exception) {
                false
            }
            if (!ok && on) call?.onMicrophoneFailed() else call?.onMicrophone(on && ok)
            if (generation >= 0) publishPeers(generation, current)
        }
    }

    override fun setDeafened(on: Boolean) {
        deafened = on
        applyVolumes()
    }
}
