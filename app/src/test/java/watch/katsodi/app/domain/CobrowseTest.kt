package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CobrowseTest {
    private val presenter = "AAAA0000-0000-0000-0000-000000000001"
    private val me = "bbbb0000-0000-0000-0000-000000000002"

    private fun control(json: String, sender: String = presenter) =
        Cobrowse.grantsControl(Json.parseToJsonElement(json), sender, presenter, me)

    @Test
    fun `control is trusted only from the presenter`() {
        assertEquals(true, control("""{"t":"control","all":false,"ids":["BBBB0000-0000-0000-0000-000000000002"]}"""))
        assertEquals(true, control("""{"t":"control","all":true,"ids":[]}"""))
        assertEquals(false, control("""{"t":"control","all":false,"ids":["someone"]}"""))
        assertNull(control("""{"t":"control","all":true,"ids":[]}""", sender = me), "another member cannot grant control")
        assertNull(control("""{"t":"control","all":"yes","ids":[]}"""))
        assertNull(control("""{"t":"input","all":true,"ids":[]}"""))
    }

    @Test
    fun `touches map to the contained picture`() {
        // A 16:9 picture in a square box: bars above and below.
        assertNull(Cobrowse.pictureFraction(160f, 160f, 1600, 900, 80f, 10f))
        val (x, y) = Cobrowse.pictureFraction(160f, 160f, 1600, 900, 80f, 80f)!!
        assertEquals(0.5, x, 1e-6)
        assertEquals(0.5, y, 1e-6)
        assertEquals(0.0 to 0.0, Cobrowse.pictureFraction(160f, 90f, 0, 0, 0f, 0f))
    }

    @Test
    fun `keys follow the website's rules`() {
        val enter = Cobrowse.key("Enter")
        assertEquals(listOf("down", "up"), enter.map { (it as Cobrowse.Input.Key).action })
        assertEquals("\r", (enter[0] as Cobrowse.Input.Key).text)
        assertEquals(37, (Cobrowse.key("ArrowLeft", ctrl = true)[0] as Cobrowse.Input.Key).vk)
        assertEquals(2, (Cobrowse.key("ArrowLeft", ctrl = true)[0] as Cobrowse.Input.Key).modifiers)
        assertEquals("KeyA", (Cobrowse.key("a", ctrl = true)[0] as Cobrowse.Input.Key).code)
        assertTrue(Cobrowse.key("w", ctrl = true).isEmpty(), "Ctrl+W would close the presenter's tab")
        assertTrue(Cobrowse.key("a").isEmpty(), "letters travel as text")
        assertEquals(listOf(Cobrowse.Input.Text("Привет")), Cobrowse.text("При\u0007вет"))
        assertEquals(3, Cobrowse.text("x".repeat(1200)).size)
    }

    @Test
    fun `messages carry t input and stay small`() {
        val json = Json.parseToJsonElement(String(Cobrowse.encode(Cobrowse.click(0.5, 0.25)[0])!!)).jsonObject
        assertEquals("input", json["t"]!!.jsonPrimitive.content)
        assertEquals("mouse", json["type"]!!.jsonPrimitive.content)
        assertEquals("left", json["button"]!!.jsonPrimitive.content)
        assertTrue(Cobrowse.Input.Mouse("move", 0.1, 0.1).lossy)
        assertFalse(Cobrowse.click(0.1, 0.1)[0].lossy)
        assertNull(Cobrowse.encode(Cobrowse.Input.Text("я".repeat(3000))), "over 4 KiB")
    }

    @Test
    fun `at most 80 messages a second`() {
        val limit = Cobrowse.RateLimit()
        assertEquals(80, (0 until 100).count { limit.allow(1_000L + it) })
        assertTrue(limit.allow(2_001))
    }
}
