package watch.katsodi.app.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class VoiceState { Idle, Joining, Connected, Reconnecting }

/** Someone in the call. [microphone] is their mic as LiveKit reports it. */
data class VoicePeer(val identity: String, val local: Boolean, val microphone: Boolean, val speaking: Boolean)

data class VoiceUi(
    val state: VoiceState = VoiceState.Idle,
    /** voiceAccess, voiceNetwork, voiceDisconnected, voiceUnavailable, voiceMicrophone, voiceJoinRoom… */
    val errorKey: String? = null,
    val microphone: Boolean = false,
    val deafened: Boolean = false,
    val peers: List<VoicePeer> = emptyList(),
    val roomId: String? = null,
)

/** The call transport (LiveKit in the app, a fake in tests). Events come back through [VoiceCall]. */
interface VoiceEngine {
    fun connect(generation: Long, url: String, token: String)
    fun disconnect()
    fun setMicrophone(on: Boolean)
    fun setDeafened(on: Boolean)
}

/** A voice token answer: wss URL and token; or why there is none. */
sealed interface VoiceToken {
    data class Ok(val url: String, val token: String) : VoiceToken
    /** 401/403/404: not a member, closed, revoked — never retried. */
    data object Refused : VoiceToken
    data object NotConfigured : VoiceToken
    data object Network : VoiceToken
}

/**
 * The voice lounge (port of desktop VoiceController, spec §8.2): a fresh
 * token for every attempt; listen first (the microphone is off after joining
 * and after any reconnect); deafen turns the mic off and restores it after;
 * an unexplained drop is retried after 2, 5 and 10 s, a removal or a refused
 * token never. Every late event of an old attempt is dropped by generation.
 */
class VoiceCall(
    private val engine: VoiceEngine,
    private val scope: CoroutineScope,
    private val token: suspend (roomId: String) -> VoiceToken,
) {
    private val _ui = MutableStateFlow(VoiceUi())
    val ui: StateFlow<VoiceUi> = _ui.asStateFlow()

    private var generation = 0L
    private var retries = 0
    private var retryJob: Job? = null
    private var restoreMicrophone = false

    val currentGeneration: Long get() = generation

    private fun set(state: VoiceState, errorKey: String? = null) = _ui.update { it.copy(state = state, errorKey = errorKey) }

    /** Join the call of [roomId]; only for members ([joined]). */
    fun join(roomId: String, joined: Boolean, available: Boolean) {
        if (_ui.value.state != VoiceState.Idle) return
        if (!available) {
            _ui.update { it.copy(errorKey = "voiceUnavailable") }
            return
        }
        if (!joined) {
            _ui.update { it.copy(errorKey = "voiceJoinRoom") }
            return
        }
        retries = 0
        _ui.update { VoiceUi(state = VoiceState.Joining, roomId = roomId) }
        requestToken(retrying = false)
    }

    private fun requestToken(retrying: Boolean) {
        val asked = ++generation
        val room = _ui.value.roomId ?: return
        _ui.update { it.copy(microphone = false, deafened = false) }
        scope.launch {
            val answer = token(room)
            if (asked != generation) return@launch
            when (answer) {
                is VoiceToken.Ok -> {
                    if (!answer.url.startsWith("wss://") || answer.token.isEmpty() || answer.token.length > 8192) {
                        set(VoiceState.Idle, "voiceNetwork")
                        return@launch
                    }
                    engine.connect(asked, answer.url, answer.token)
                }
                VoiceToken.Refused -> {
                    engine.disconnect()
                    endCall("voiceAccess")
                }
                VoiceToken.NotConfigured -> {
                    engine.disconnect()
                    endCall("voiceUnavailable")
                }
                VoiceToken.Network -> if (retrying) {
                    scheduleRetry()
                } else {
                    engine.disconnect()
                    endCall("voiceNetwork")
                }
            }
        }
    }

    private fun scheduleRetry() {
        if (retries >= RETRY_DELAYS.size) {
            engine.disconnect()
            generation++
            endCall("voiceNetwork")
            return
        }
        set(VoiceState.Reconnecting)
        val wait = RETRY_DELAYS[retries++]
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            requestToken(retrying = true)
        }
    }

    private fun endCall(errorKey: String?) {
        _ui.update { VoiceUi(errorKey = errorKey) }
    }

    fun leave() {
        generation++
        retryJob?.cancel()
        engine.disconnect()
        endCall(null)
    }

    fun toggleMicrophone() {
        val ui = _ui.value
        if (ui.state != VoiceState.Connected || ui.deafened) return
        engine.setMicrophone(!ui.microphone)
    }

    fun toggleDeafen() {
        val ui = _ui.value
        if (ui.state != VoiceState.Connected) return
        val next = !ui.deafened
        if (next) {
            restoreMicrophone = ui.microphone
            if (ui.microphone) engine.setMicrophone(false)
        } else if (restoreMicrophone) {
            engine.setMicrophone(true)
        }
        engine.setDeafened(next)
        _ui.update { it.copy(deafened = next) }
    }

    /** The room was left, closed, membership lost or another account: the call ends. */
    fun roomGone() {
        if (_ui.value.state == VoiceState.Idle) return
        leave()
        _ui.update { it.copy(errorKey = "voiceAccess") }
    }

    // --- Engine events -------------------------------------------------------------

    fun onConnected(gen: Long) {
        if (gen != generation) return
        retries = 0
        set(VoiceState.Connected)
    }

    fun onConnectFailed(gen: Long) {
        if (gen != generation) return
        if (_ui.value.state == VoiceState.Reconnecting) {
            scheduleRetry()
        } else {
            engine.disconnect()
            endCall("voiceNetwork")
        }
    }

    fun onReconnecting(gen: Long) {
        if (gen == generation) set(VoiceState.Reconnecting)
    }

    fun onReconnected(gen: Long) {
        if (gen == generation) set(VoiceState.Connected)
    }

    /** The call ended: [network] drops are retried; a removal or the server's refusal is not. */
    fun onEnded(gen: Long, network: Boolean) {
        if (gen != generation) return
        _ui.update { it.copy(peers = emptyList(), microphone = false, deafened = false) }
        if (network) {
            set(VoiceState.Reconnecting)
            scheduleRetry()
            return
        }
        engine.disconnect()
        generation++
        endCall("voiceDisconnected")
    }

    fun onPeers(gen: Long, peers: List<VoicePeer>) {
        if (gen == generation) _ui.update { it.copy(peers = peers) }
    }

    fun onMicrophone(on: Boolean) {
        _ui.update { it.copy(microphone = on) }
    }

    /** The mic could not start (permission refused, no device). */
    fun onMicrophoneFailed() {
        _ui.update { it.copy(microphone = false, errorKey = "androidVoiceMicrophone") }
    }

    companion object {
        val RETRY_DELAYS = longArrayOf(2_000, 5_000, 10_000)
    }
}
