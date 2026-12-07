package watch.katsodi.app.domain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakeEngine : VoiceEngine {
    val connects = mutableListOf<Pair<Long, String>>()
    var disconnects = 0
    val mic = mutableListOf<Boolean>()
    val deafen = mutableListOf<Boolean>()
    override fun connect(generation: Long, url: String, token: String) {
        connects += generation to token
    }
    override fun disconnect() {
        disconnects++
    }
    override fun setMicrophone(on: Boolean) {
        mic += on
    }
    override fun setDeafened(on: Boolean) {
        deafen += on
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCallTest {
    private val room = "00000000-0000-0000-0000-000000000001"

    private fun TestScope.call(engine: FakeEngine, answers: MutableList<VoiceToken>): VoiceCall {
        var n = 0
        return VoiceCall(engine, this) { answers.removeFirstOrNull() ?: VoiceToken.Ok("wss://lk.example", "t${++n}") }
    }

    @Test
    fun `only members join, and they listen first with a fresh token`() = runTest {
        val engine = FakeEngine()
        val voice = call(engine, mutableListOf())
        voice.join(room, joined = false, available = true)
        assertEquals("voiceJoinRoom", voice.ui.value.errorKey)
        voice.join(room, joined = true, available = true)
        runCurrent()
        assertEquals(VoiceState.Joining, voice.ui.value.state)
        assertEquals(1, engine.connects.size)
        voice.onConnected(engine.connects.last().first)
        assertEquals(VoiceState.Connected, voice.ui.value.state)
        assertFalse(voice.ui.value.microphone, "the microphone is off after joining")
        assertTrue(engine.mic.isEmpty())
    }

    @Test
    fun `network drops retry after 2, 5 and 10 s with fresh tokens, then give up`() = runTest {
        val engine = FakeEngine()
        val voice = call(engine, mutableListOf())
        voice.join(room, true, true)
        runCurrent()
        voice.onConnected(engine.connects.last().first)
        voice.onEnded(engine.connects.last().first, network = true)
        assertEquals(VoiceState.Reconnecting, voice.ui.value.state)
        advanceTimeBy(1_999); runCurrent()
        assertEquals(1, engine.connects.size)
        advanceTimeBy(2); runCurrent()
        assertEquals(2, engine.connects.size)
        assertEquals("t2", engine.connects.last().second)
        voice.onConnectFailed(engine.connects.last().first)
        advanceTimeBy(5_001); runCurrent()
        assertEquals(3, engine.connects.size)
        voice.onConnectFailed(engine.connects.last().first)
        advanceTimeBy(10_001); runCurrent()
        assertEquals(4, engine.connects.size)
        voice.onConnectFailed(engine.connects.last().first)
        assertEquals(VoiceState.Idle, voice.ui.value.state)
        assertEquals("voiceNetwork", voice.ui.value.errorKey)
    }

    @Test
    fun `a removal is never retried`() = runTest {
        val engine = FakeEngine()
        val voice = call(engine, mutableListOf())
        voice.join(room, true, true)
        runCurrent()
        voice.onConnected(engine.connects.last().first)
        voice.onEnded(engine.connects.last().first, network = false)
        advanceTimeBy(20_000); runCurrent()
        assertEquals(1, engine.connects.size)
        assertEquals("voiceDisconnected", voice.ui.value.errorKey)
    }

    @Test
    fun `a refused token stops at once, also while retrying`() = runTest {
        val engine = FakeEngine()
        val answers = mutableListOf<VoiceToken>(VoiceToken.Ok("wss://lk", "t"), VoiceToken.Refused)
        val voice = call(engine, answers)
        voice.join(room, true, true)
        runCurrent()
        voice.onConnected(engine.connects.last().first)
        voice.onEnded(engine.connects.last().first, network = true)
        advanceTimeBy(2_001); runCurrent()
        assertEquals(VoiceState.Idle, voice.ui.value.state)
        assertEquals("voiceAccess", voice.ui.value.errorKey)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(1, engine.connects.size)
    }

    @Test
    fun `deafen turns the microphone off and restores it`() = runTest {
        val engine = FakeEngine()
        val voice = call(engine, mutableListOf())
        voice.join(room, true, true)
        runCurrent()
        voice.onConnected(engine.connects.last().first)
        voice.toggleMicrophone()
        voice.onMicrophone(true)
        voice.toggleDeafen()
        assertEquals(listOf(true, false), engine.mic)
        voice.onMicrophone(false)
        voice.toggleMicrophone() // no microphone while deafened
        assertEquals(2, engine.mic.size)
        voice.toggleDeafen()
        assertEquals(listOf(true, false, true), engine.mic)
        assertEquals(listOf(true, false), engine.deafen)
    }

    @Test
    fun `late events of an old attempt are dropped`() = runTest {
        val engine = FakeEngine()
        val voice = call(engine, mutableListOf())
        voice.join(room, true, true)
        runCurrent()
        val old = engine.connects.last().first
        voice.leave()
        voice.onConnected(old)
        assertEquals(VoiceState.Idle, voice.ui.value.state)
    }

    @Test
    fun `unavailable voice and bad answers`() = runTest {
        val engine = FakeEngine()
        val voice = call(engine, mutableListOf(VoiceToken.Ok("http://insecure", "t")))
        voice.join(room, true, available = false)
        assertEquals("voiceUnavailable", voice.ui.value.errorKey)
        voice.join(room, true, true)
        runCurrent()
        assertEquals("voiceNetwork", voice.ui.value.errorKey)
        assertTrue(engine.connects.isEmpty(), "only wss URLs are used")
    }
}
