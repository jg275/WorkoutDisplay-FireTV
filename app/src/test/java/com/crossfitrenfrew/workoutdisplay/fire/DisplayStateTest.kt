package com.crossfitrenfrew.workoutdisplay.fire

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DisplayStateTest {
    private val pages=(1..4).map { WorkoutPage("p$it","Page $it","sample") }

    @Test fun independentPanePagesFontAndScroll() {
        val d=DisplayState();d.open(pages);d.applyLayout(Layout.TWO_COLUMNS)
        assertEquals("p1",d.page(0)?.id);assertEquals("p2",d.page(1)?.id)
        d.handle(Key.DOWN)
        assertEquals("p2",d.page(0)?.id);assertEquals("p2",d.page(1)?.id)
        d.handle(Key.ENTER);d.handle(Key.RIGHT);d.handle(Key.DOWN,200f,400f)
        assertEquals(52f,d.panes[0].position.font,0f)
        assertEquals(64f,d.panes[0].position.scroll,0f)
        assertEquals(48f,d.panes[1].position.font,0f)
        assertEquals(0f,d.panes[1].position.scroll,0f)
        d.handle(Key.ENTER);d.handle(Key.RIGHT);d.handle(Key.DOWN)
        assertEquals("p3",d.page(1)?.id)
        d.applyLayout(Layout.SINGLE);d.applyLayout(Layout.TWO_COLUMNS)
        assertEquals("p3",d.page(1)?.id)
        assertEquals(52f,d.panes[0].position.font,0f)
        d.refresh(pages.drop(1))
        assertEquals("p2",d.page(0)?.id)
        assertEquals(52f,d.panes[0].position.font,0f)
    }

    @Test fun sixLayoutWheelAndGrid() {
        assertEquals(Layout.GRID,Layout.at(-1))
        assertEquals(Layout.THREE_ROWS,Layout.at(6))
        assertEquals(6,Layout.values().size)
        for(n in listOf(1,4,5,8,12,16,24,32,64,100,200)) {
            val grid=Grid.fit(n,1792f,850f)
            assertTrue(grid.rows*grid.columns>=n)
            assertTrue(grid.width<=1792.01f)
            assertTrue(grid.height<=850.01f)
            assertTrue(grid.side>0)
        }
    }
    @Test fun dateStripMatchesClassStrip() {
        for(width in listOf(800f, 1024f, 1280f, 1366f, 1920f, 3840f)) {
            for(count in listOf(0, 1, 3, 6, 20)) {
                val classes = MenuGeometry.classes(width, count)
                val dates = MenuGeometry.dates(width, count)
                assertEquals(classes.width, dates.width, .001f)
                assertEquals(classes.top, dates.top, .001f)
                assertEquals(dates.width, 7 * dates.tileWidth + 6 * dates.gap, .001f)
                val oldWidth = minOf(1280f, width - 64f)
                val oldTile = (oldWidth - 48f) / 7f
                val oldHeight = 96f * (oldTile / 108f).coerceIn(.65f, 1.5f)
                assertEquals(oldTile / oldHeight, dates.tileWidth / dates.tileHeight, .001f)
            }
        }
    }
    @Test fun datesUseLocalCalendar() {
        val c=Calendar.getInstance(TimeZone.getTimeZone("America/Halifax")).apply {
            clear(); set(2026,Calendar.DECEMBER,29,23,0,0)
        }
        assertEquals("2026-12-29",Dates.key(c))
        assertEquals(listOf("2026-12-29","2026-12-30","2026-12-31","2027-01-01","2027-01-02","2027-01-03","2027-01-04"),Dates.days(c))
    }
    @Test fun googleEndpointValidation() {
        val key="x".repeat(40)
        assertEquals("https://script.google.com/macros/s/example/exec",
            Connection.validated("https://script.google.com/macros/s/example/exec",key).endpoint)
        assertTrue(runCatching { Connection.validated("http://script.google.com/macros/s/example/exec",key) }.isFailure)
        assertTrue(runCatching { Connection.validated("https://example.org/macros/s/example/exec",key) }.isFailure)
        assertTrue(runCatching { Connection.validated("https://script.google.com/macros/s/example/dev",key) }.isFailure)
        assertTrue(runCatching { Connection.validated("https://script.google.com/macros/s/example/exec","short") }.isFailure)
    }
}
