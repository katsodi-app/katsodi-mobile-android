package watch.katsodi.app.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenShareTest {
    @Test
    fun `capture keeps the shape, caps the short side and never enlarges`() {
        val s = ScreenShare.Settings()
        // The long side stays within 1920 (hardware H.264).
        assertEquals(ScreenShare.Plan(864, 1920, 15, 2_500_000), ScreenShare.plan(1080, 2400, s))
        assertEquals(ScreenShare.Plan(720, 1600, 30, 2_500_000), ScreenShare.plan(1080, 2400, s.copy(quality = 720, fps = 30)))
        assertEquals(ScreenShare.Plan(864, 1920, 30, 4_000_000), ScreenShare.plan(1440, 3200, s.copy(fps = 30)))
        assertEquals(ScreenShare.Plan(720, 1280, 15, 2_500_000), ScreenShare.plan(720, 1280, s), "a small screen is not enlarged")
        val odd = ScreenShare.plan(1081, 2401, s.copy(quality = 720))
        assertEquals(0, odd.width % 4)
        assertEquals(0, odd.height % 4)
    }

    @Test
    fun `low resource mode shares 720p at 8 fps`() {
        val low = ScreenShare.effective(ScreenShare.Settings(1080, 30, true), lowResource = true)
        assertEquals(ScreenShare.Settings(720, 8, true), low)
        assertEquals(1_500_000, ScreenShare.plan(1080, 2400, low).bitrate)
    }

    @Test
    fun `the presenter's own pick outranks low resource mode`() {
        val picked = ScreenShare.Settings(1080, 30, true, picked = true)
        assertEquals(picked, ScreenShare.effective(picked, lowResource = true))
        assertEquals(4_000_000, ScreenShare.plan(1080, 2400, picked).bitrate)
    }

    @Test
    fun `sharing starts by itself only for my live demo I asked for`() {
        val me = "00000000-0000-0000-0000-000000000001"
        val live = Demo(me, null, DemoStatus.Live, null, false)
        assertTrue(ScreenShare.autoStart(live, me, sharing = false, asked = true))
        assertFalse(ScreenShare.autoStart(live, me, sharing = true, asked = true))
        assertFalse(ScreenShare.autoStart(live, me, sharing = false, asked = false))
        assertFalse(ScreenShare.autoStart(live.copy(status = DemoStatus.Pending), me, false, true), "waiting for a host")
        assertFalse(ScreenShare.autoStart(live.copy(userId = "00000000-0000-0000-0000-000000000002"), me, false, true))
        assertFalse(ScreenShare.autoStart(null, me, false, true))
    }
}
