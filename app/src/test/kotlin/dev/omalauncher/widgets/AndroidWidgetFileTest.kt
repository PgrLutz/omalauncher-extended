package dev.omalauncher.widgets

import dev.omalauncher.theme.Toml
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidWidgetFileTest {
    @Test fun androidWidgetRoundTripsInLayoutToml() {
        val layout =
            HomeLayout(
                columns = 6,
                pages =
                    listOf(
                        TilePage(
                            listOf(
                                AndroidWidgetTile("com.example/.ClockWidget", 42, Cell(0, 0, 4, 2)),
                            ),
                        ),
                    ),
            )
        val text = Toml.write(HomeFile.encode(emptyMap(), layout))
        val decoded = HomeFile.decode(Toml.parse(text), 6)
        assertEquals(emptyList<String>(), decoded.problems)
        assertEquals(layout, decoded.layout)
    }
}
