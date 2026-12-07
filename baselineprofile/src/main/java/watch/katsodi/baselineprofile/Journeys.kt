package watch.katsodi.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

const val PACKAGE = "watch.katsodi.app"

/**
 * Flings the screen's scrollable list. Screens re-render when network data
 * arrives (Open now, charts), so the list is found again for every gesture
 * and a stale one is retried.
 */
private fun MacrobenchmarkScope.fling(direction: Direction) {
    repeat(3) {
        try {
            val list = device.findObject(By.scrollable(true)) ?: return
            list.setGestureMargin(device.displayWidth / 5)
            list.fling(direction)
            device.waitForIdle()
            return
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
}

/** A bottom-navigation tab by its label in either language. */
private fun MacrobenchmarkScope.openTab(english: String, russian: String) {
    repeat(3) {
        try {
            device.findObject(By.text(Pattern.compile("$english|$russian")))?.click()
            device.waitForIdle()
            return
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
}

/** Home: the bundled content and the open rooms scroll. */
fun MacrobenchmarkScope.scrollHome() {
    device.wait(Until.hasObject(By.scrollable(true)), 5_000)
    fling(Direction.DOWN)
    fling(Direction.UP)
}

/**
 * The journeys a new person takes first: Home, the fandom catalogue, the
 * music shelves and Mine (bundled data or public reads; nothing is written).
 */
fun MacrobenchmarkScope.browseTabs() {
    scrollHome()
    openTab("Fandoms", "Фандомы")
    fling(Direction.DOWN)
    openTab("Music", "Музыка")
    fling(Direction.DOWN)
    openTab("Mine", "Моё")
    openTab("Home", "Главная")
}
