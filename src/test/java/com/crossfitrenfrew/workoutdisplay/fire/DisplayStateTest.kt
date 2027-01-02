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
        d.handle(Key.ENTER);d.handle(Key.RIGHT)
        d.handle(Key.DOWN,PaneScrollGeometry.fitting(400f,0f,0f,640f,List(20){ it*32f }))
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
            run {
                val classes = MenuGeometry.classes(width)
                val dates = MenuGeometry.dates(width)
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
    @Test fun classShrinkAndSevenSampleClasses() {
        val classes = SampleAttendanceSource().classes("2026-12-31")
        assertEquals(7, classes.size)
        assertEquals("6:30 PM", classes.last().time)
        assertEquals(10, classes.last().members.size)
        assertEquals(5, classes.last().members.count { it.checkedIn })
        for (width in listOf(800f, 1280f, 1920f)) {
            val strip = MenuGeometry.classes(width)
            assertEquals(minOf(1472f, width - 64f) * .95f, strip.width, .001f)
            assertEquals(strip.width, strip.count * strip.tileWidth + (strip.count - 1) * strip.gap, .001f)
        }
        assertEquals(12f, MenuGeometry.CHEVRON_OUTSET - MenuGeometry.CHEVRON_THICKNESS, 0f)
    }

    @Test fun fourFixedClassSlotsAndScroll() {
        for (width in listOf(800f, 1024f, 1280f, 1920f, 3840f)) {
            val strip = MenuGeometry.classes(width)
            assertEquals(4, strip.count)
            assertEquals(strip.width, 4 * strip.tileWidth + 3 * strip.gap, .001f)
            val oldWidth = minOf(1472f, width - 64f)
            val oldGap = 9.2f
            val oldCount = ((oldWidth + oldGap) / (132f * 1.15f + oldGap)).toInt().coerceIn(1,5)
            val oldScale = ((oldWidth - (oldCount - 1) * oldGap) / oldCount / 184f).coerceIn(.8f,1.5f)
            assertEquals(oldScale, strip.scale, .001f)
            for (total in 0..7) {
                val window = MenuGeometry.rowWindow(total, 0, 0, strip.count)
                assertEquals(minOf(total,4),window.count)
                if(total<=4) assertFalse(window.hasPrevious || window.hasNext)
            }
        }
        var first=0
        for(selected in (0..6).toList()+(6 downTo 0).toList()) {
            val window=MenuGeometry.rowWindow(7,selected,first,4)
            assertEquals(4,window.count)
            assertTrue(selected in window.start until window.end)
            assertTrue(kotlin.math.abs(window.start-first)<=1)
            first=window.start
        }
    }

    @Test fun pinnedTitleBodyScrollGeometry() {
        val lines=List(12){ it*50f }
        val scroll=PaneScrollGeometry.fitting(400f,60f,20f,600f,lines)
        assertEquals(80f,scroll.bodyTop,0f)
        assertEquals(320f,scroll.viewport,0f)
        assertEquals(300f,scroll.maximum,0f)
        val noTitle=PaneScrollGeometry.fitting(400f,0f,0f,600f,lines)
        assertEquals(400f,noTitle.viewport,0f)
        assertEquals(200f,noTitle.maximum,0f)
        val shortBody=PaneScrollGeometry.fitting(400f,60f,20f,200f,lines.take(4))
        assertEquals(0f,shortBody.maximum,0f)
        val tallTitle=PaneScrollGeometry.fitting(100f,160f,20f,200f,lines.take(4))
        assertEquals(0f,tallTitle.viewport,0f)
        assertEquals(0f,tallTitle.maximum,0f)
    }

    @Test fun scrollAlwaysStartsAtAFullLine() {
        val lines=List(20){ it*53f }
        val scroll=PaneScrollGeometry.fitting(405f,55f,20f,1060f,lines)
        var position=0f
        repeat(30) {
            position=scroll.moved(position,true)
            assertTrue(position in lines)
        }
        assertEquals(scroll.maximum,position,0f)
        assertTrue(position+scroll.viewport>=scroll.bodyHeight)
        assertTrue(position+scroll.viewport-scroll.bodyHeight<53f)
        repeat(30) {
            position=scroll.moved(position,false)
            assertTrue(position in lines)
        }
        assertEquals(0f,position,0f)
        // Android may return unequal line heights for fallback glyphs.
        val variable=PaneScrollGeometry.fitting(100f,0f,0f,260f,listOf(0f,42f,100f,155f,205f))
        assertEquals(205f,variable.maximum,0f)
        assertEquals(100f,variable.snapped(85f),0f)
        assertEquals(42f,variable.moved(0f,true),0f)
        assertEquals(100f,variable.moved(42f,true),0f)
        // Resnap the prior offset after a font/layout change.
        assertEquals(106f,scroll.snapped(100f),0f)
    }

    @Test fun wholeTrackRowsAndBottomReserve() {
        for (width in listOf(800f, 1280f, 1920f)) {
            for (height in listOf(450f, 720f, 1080f, 2160f)) {
                val dates = MenuGeometry.dates(width)
                for (status in listOf(0f, 60f)) {
                    val rows = MenuGeometry.tracks(dates, height, status)
                    var first = 0
                    for (selected in (0..13).toList() + (13 downTo 0).toList()) {
                        val window = MenuGeometry.rowWindow(14, selected, first, rows.capacity)
                        if (window.count > 0) {
                            assertTrue(selected in window.start until window.end)
                            assertTrue(window.end <= 14)
                            assertTrue(window.hasPrevious == (window.start > 0))
                            assertTrue(window.hasNext == (window.end < 14))
                            val messageGap = if (status > 0) 24f * dates.trackScale else 0f
                            assertTrue(rows.top + rows.height(window.count) +
                                MenuGeometry.CHEVRON_OUTSET + status + messageGap +
                                rows.bottomReserve <= height + .01f)
                            assertTrue(rows.bottomReserve >= rows.rowHeight)
                        }
                        first = window.start
                    }
                }
            }
        }
        val full = MenuGeometry.rowWindow(2, 1, 9, 5)
        assertEquals(0, full.start)
        assertEquals(2, full.count)
        assertFalse(full.hasPrevious || full.hasNext)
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
