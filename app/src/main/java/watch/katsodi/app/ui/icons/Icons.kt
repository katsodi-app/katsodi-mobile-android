package watch.katsodi.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Phosphor icons by the desktop's names (home, rooms, fandoms, …). */
object KIcons {
    enum class Weight { Regular, Fill }

    private val cache = HashMap<String, ImageVector>()

    fun get(name: String, weight: Weight = Weight.Regular): ImageVector {
        val key = "$name/$weight"
        return cache.getOrPut(key) {
            val table = if (weight == Weight.Fill) PhosphorData.fill else PhosphorData.regular
            val data = table[name] ?: error("no icon $name")
            ImageVector.Builder(name = key, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 256f, viewportHeight = 256f)
                .addPath(pathData = addPathNodes(data), fill = SolidColor(Color.Black))
                .build()
        }
    }
}
