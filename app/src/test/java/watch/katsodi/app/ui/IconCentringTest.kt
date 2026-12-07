package watch.katsodi.app.ui

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.addPathNodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import watch.katsodi.app.ui.icons.PhosphorData

/**
 * The play triangle must sit on the centre of its disc by its visual weight
 * (area centroid), not by its bounding box, which reads off-centre to the
 * right. Phosphor's glyph is drawn that way; this keeps it so when the icon
 * data is regenerated.
 */
class IconCentringTest {
    /** The outline's points (end points of every segment), for the area centroid. One branch per path command. */
    @Suppress("CyclomaticComplexMethod")
    private fun outline(data: String): List<Pair<Float, Float>> {
        val points = mutableListOf<Pair<Float, Float>>()
        var x = 0f
        var y = 0f
        var startX = 0f
        var startY = 0f
        for (node in addPathNodes(data)) {
            when (node) {
                is PathNode.MoveTo -> { x = node.x; y = node.y; startX = x; startY = y; if (points.isNotEmpty()) return points }
                is PathNode.RelativeMoveTo -> { x += node.dx; y += node.dy; startX = x; startY = y; if (points.isNotEmpty()) return points }
                is PathNode.LineTo -> { x = node.x; y = node.y }
                is PathNode.RelativeLineTo -> { x += node.dx; y += node.dy }
                is PathNode.HorizontalTo -> x = node.x
                is PathNode.RelativeHorizontalTo -> x += node.dx
                is PathNode.VerticalTo -> y = node.y
                is PathNode.RelativeVerticalTo -> y += node.dy
                is PathNode.CurveTo -> { x = node.x3; y = node.y3 }
                is PathNode.RelativeCurveTo -> { x += node.dx3; y += node.dy3 }
                is PathNode.ArcTo -> { x = node.arcStartX; y = node.arcStartY }
                is PathNode.RelativeArcTo -> { x += node.arcStartDx; y += node.arcStartDy }
                is PathNode.Close -> { x = startX; y = startY }
                else -> Unit
            }
            points += x to y
        }
        return points
    }

    private fun centroidX(points: List<Pair<Float, Float>>): Double {
        var area = 0.0
        var cx = 0.0
        for (i in points.indices) {
            val (x0, y0) = points[i]
            val (x1, y1) = points[(i + 1) % points.size]
            val f = x0.toDouble() * y1 - x1.toDouble() * y0
            area += f
            cx += (x0 + x1) * f
        }
        return cx / (3 * area)
    }

    @Test
    fun `the filled play triangle is centred by its area`() {
        val cx = centroidX(outline(PhosphorData.fill.getValue("play")))
        // 256-unit viewport: within 2 units (under 0.2 dp in a 24 dp icon) of the centre.
        assertEquals(128.0, cx, 2.0)
    }
}
