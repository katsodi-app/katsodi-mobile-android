package watch.katsodi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BotNamesTest {
    @Test
    fun `keys follow the website's camel case`() {
        assertEquals("botNameVechernijChai", BotNames.key("vechernij_chai"))
        assertEquals("botNameKofeIKino", BotNames.key("kofe_i_kino"))
        assertEquals("botNameListovik", BotNames.key("listovik"))
    }
}
