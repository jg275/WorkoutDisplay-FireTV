
package com.crossfitrenfrew.workoutdisplay.fire

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.*

data class WorkoutPage(val id: String, val title: String, val text: String)
data class WorkoutTrack(val id: String, val name: String)
interface ProgrammingSource {
    fun tracks(): List<WorkoutTrack>
    fun pages(trackID: String, date: String): List<WorkoutPage>
}
enum class Provider(val label: String) {
    LOCAL("Local sample data"), GOOGLE("Google Drive"), BTWB("BTWB")
}
enum class Screen { TODAY, ROSTER, PROGRAMMING, LAYOUT, DISPLAY, SETTINGS }
enum class TodayFocus { REFRESH, SETTINGS, CLASSES, WORKOUT }
enum class Key { UP, DOWN, LEFT, RIGHT, ENTER, BACK }
enum class Layout(val rows: Int, val columns: Int) {
    THREE_ROWS(3,1), TWO_ROWS(2,1), SINGLE(1,1), TWO_COLUMNS(1,2), THREE_COLUMNS(1,3), GRID(2,2);
    val count get() = rows * columns
    companion object {
        fun at(position: Int): Layout = values()[Math.floorMod(position, values().size)]
    }
}
data class Position(var font: Float = 48f, var scroll: Float = 0f)
data class Pane(var pageID: String, val positions: MutableMap<String,Position> = mutableMapOf()) {
    val position get() = positions.getOrPut(pageID) { Position() }
}
class DisplayState {
    var pages: List<WorkoutPage> = emptyList()
        private set
    val panes = mutableListOf<Pane>()
    var layout = Layout.SINGLE
        private set
    var selected = 0
        private set
    var adjusting = false
        private set
    fun page(index: Int): WorkoutPage? = panes.getOrNull(index)?.let { pane -> pages.firstOrNull { it.id == pane.pageID } }
    private fun grow() {
        while (panes.size < layout.count) {
            panes.add(Pane(pages.getOrNull(min(panes.size, pages.lastIndex))?.id ?: ""))
        }
    }
    fun open(next: List<WorkoutPage>) {
        pages = next; panes.clear(); selected = 0; adjusting = false; grow()
    }
    fun refresh(next: List<WorkoutPage>) {
        val old = pages
        pages = next
        val ids = next.map { it.id }.toSet()
        for (pane in panes) {
            val index = old.indexOfFirst { it.id == pane.pageID }.coerceAtLeast(0)
            pane.positions.keys.retainAll(ids)
            if (pane.pageID !in ids) pane.pageID = next.getOrNull(min(index,next.lastIndex))?.id ?: ""
        }
        grow(); adjusting = false
    }
    fun applyLayout(next: Layout) {
        layout = next; grow(); selected = selected.coerceAtMost(layout.count - 1); adjusting = false
    }
    fun leaveControls() { adjusting = false }
    fun handle(key: Key, scrollGeometry: PaneScrollGeometry? = null) {
        val pane = panes.getOrNull(selected) ?: return
        if (key == Key.ENTER) { if (pages.isNotEmpty()) adjusting = !adjusting; return }
        if (key == Key.BACK) { adjusting = false; return }
        if (adjusting) {
            when (key) {
                Key.LEFT, Key.RIGHT -> pane.position.font = (pane.position.font + if(key == Key.RIGHT) 4f else -4f).coerceIn(18f,120f)
                Key.UP, Key.DOWN -> scrollGeometry?.let { pane.position.scroll = it.moved(pane.position.scroll, key == Key.DOWN) }
                else -> Unit
            }
        } else {
            when (key) {
                Key.LEFT -> selected = max(0, selected-1)
                Key.RIGHT -> selected = min(layout.count-1, selected+1)
                Key.UP, Key.DOWN -> if (pages.isNotEmpty()) {
                    val index = pages.indexOfFirst { it.id == pane.pageID }.coerceAtLeast(0)
                    pane.pageID = pages[(index + if(key == Key.DOWN) 1 else -1).coerceIn(0,pages.lastIndex)].id
                }
                else -> Unit
            }
        }
    }
}

object Dates {
    fun key(c: Calendar = Calendar.getInstance()): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = c.timeZone
    }.format(c.time)
    fun days(start: Calendar = Calendar.getInstance(), count: Int = 7): List<String> =
        (0 until count).map { i -> key((start.clone() as Calendar).apply { add(Calendar.DATE, i) }) }
    fun parse(key: String): Calendar = Calendar.getInstance().apply {
        time = requireNotNull(SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(key))
    }
    fun label(key: String, pattern: String): String = SimpleDateFormat(pattern, Locale.getDefault()).format(parse(key).time)
}
data class Member(val id: String, val name: String, val checkedIn: Boolean, val avatarURL: String? = null) {
    val firstName get() = name.trim().substringBefore(' ')
}
data class GymClass(val id: String, val name: String, val time: String, val members: List<Member>, val capacity: Int = 20)
interface AttendanceSource { fun classes(day: String): List<GymClass> }
class SampleAttendanceSource : AttendanceSource {
    private val names = listOf("Alex Morgan","Casey Bennett","Jamie Clarke","Taylor Brooks","Riley Fraser","Jordan Ellis","Drew Campbell","Avery Reid","Morgan Lee","Sam Foster","Quinn Parker","Cameron Ross","Charlie Scott","Robin Bell","Jesse Hart","Blake Murray")
    override fun classes(day: String): List<GymClass> {
        val times = listOf("6:00 AM","7:00 AM","9:30 AM","12:00 PM","4:30 PM","5:30 PM","6:30 PM")
        val reserved = listOf(8,5,12,4,16,0,10)
        val checked = listOf(6,3,8,1,7,0,5)
        return times.mapIndexed { i, time ->
            GymClass("$day-$i", if(i == 4) "HYROX" else "CrossFit", time,
                (0 until reserved[i]).map { n -> Member("$day-$i-$n",names[(n+i*3)%names.size],n<checked[i]) })
        }
    }
}
data class Grid(val columns: Int, val rows: Int, val side: Float) {
    val gap get() = side*.06f
    val width get() = columns*side + max(0,columns-1)*gap
    val height get() = rows*side + max(0,rows-1)*gap
    companion object {
        fun fit(count: Int, width: Float, height: Float): Grid {
            if(count <= 0) return Grid(0,0,0f)
            return (1..count).map { columns ->
                val rows = (count+columns-1)/columns
                Grid(columns,rows,min(width/(columns+(columns-1)*.06f),height/(rows+(rows-1)*.06f)))
            }.maxByOrNull { it.side }!!
        }
    }
}

/** Shared geometry for Today and Programming, in the existing 1080p coordinates. */
object MenuGeometry {
    const val EDGE = 32f
    const val CLASS_SHRINK = .95f
    const val CLASS_SLOTS = 4
    const val CHEVRON_OUTSET = 32f
    const val CHEVRON_THICKNESS = 20f
    const val CHEVRON_LENGTH = 84f
    const val TRACK_HEIGHT = 60f
    private const val CLASS_GROWTH = 1.15f
    const val HEADER_HEIGHT = 50f
    const val DATE_FONT_SIZE = 26f
    private const val ROW_SPACING = 24f

    data class ClassStrip(val width: Float, val gap: Float, val tileWidth: Float,
                          val count: Int, val scale: Float) {
        val dateFontSize: Float get() = DATE_FONT_SIZE * scale
        val headerHeight: Float get() = HEADER_HEIGHT * scale
        val top: Float get() = EDGE + headerHeight + ROW_SPACING * scale
    }
    data class DateStrip(val width: Float, val gap: Float, val tileWidth: Float,
                         val top: Float, val scale: Float, val trackScale: Float) {
        val tileHeight: Float get() = 96f * scale
    }

    fun classes(screenWidth: Float): ClassStrip {
        val originalWidth = max(1f, min(1280f * CLASS_GROWTH, screenWidth - 2 * EDGE))
        val originalGap = 8f * CLASS_GROWTH
        // Preserve the previous five-slot vertical scale regardless of count.
        val oldCapacity = max(1, min(5, ((originalWidth + originalGap) / (132f * CLASS_GROWTH + originalGap)).toInt()))
        val oldTile = max(1f, (originalWidth - (oldCapacity - 1) * originalGap) / oldCapacity)
        val scale = (oldTile / (160f * CLASS_GROWTH)).coerceIn(.8f, 1.5f)
        val width = originalWidth * CLASS_SHRINK
        val gap = min(originalGap * CLASS_SHRINK, width / 7f)
        val tile = (width - (CLASS_SLOTS - 1) * gap) / CLASS_SLOTS
        return ClassStrip(width, gap, tile, CLASS_SLOTS, scale)
    }

    data class RowWindow(val start: Int, val count: Int, val total: Int) {
        val end get() = start + count
        val hasPrevious get() = count > 0 && start > 0
        val hasNext get() = count > 0 && end < total
    }

    fun rowWindow(total: Int, selected: Int, previousStart: Int, capacity: Int): RowWindow {
        val count = min(total.coerceAtLeast(0), capacity.coerceAtLeast(0))
        if (count == 0) return RowWindow(0, 0, total)
        val selection = selected.coerceIn(0, total - 1)
        var first = previousStart.coerceIn(0, total - count)
        if (selection < first) first = selection
        if (selection >= first + count) first = selection - count + 1
        return RowWindow(first, count, total)
    }

    data class TrackList(val top: Float, val rowHeight: Float, val gap: Float,
                         val bottomReserve: Float, val capacity: Int) {
        fun height(count: Int): Float = if (count <= 0) 0f else count * rowHeight + (count - 1) * gap
    }
    fun tracks(strip: DateStrip, screenHeight: Float, statusHeight: Float = 0f): TrackList {
        val scale = strip.trackScale
        val top = strip.top + strip.tileHeight + max(36f * scale, 48f)
        val rowHeight = TRACK_HEIGHT * scale
        val gap = 10f * scale
        val bottom = max(EDGE, rowHeight)
        val statusSpace = if (statusHeight > 0) statusHeight + 24f * scale else 0f
        val available = screenHeight - top - bottom - CHEVRON_OUTSET - statusSpace
        val capacity = if (available < rowHeight) 0 else ((available + gap) / (rowHeight + gap)).toInt()
        return TrackList(top, rowHeight, gap, bottom, capacity)
    }

    fun dates(screenWidth: Float): DateStrip {
        val classes = classes(screenWidth)
        val referenceWidth = max(1f, min(1280f, screenWidth - 2 * EDGE))
        val referenceBox = max(1f, (referenceWidth - 6 * 8f) / 7f)
        val enlargement = classes.width / referenceWidth
        val gap = 8f * enlargement
        val box = max(1f, (classes.width - 6 * gap) / 7f)
        val trackScale = (referenceBox / 108f).coerceIn(.65f, 1.5f)
        return DateStrip(classes.width, gap, box, classes.top,
                         trackScale * enlargement, trackScale)
    }
}


// Scroll only to real rendered line boundaries, including wrapped lines.
// Android's layout reports exact line tops, including font spacing and any
// fallback glyph metrics. Round the final position UP to a line boundary.
data class PaneScrollGeometry(
    val bodyTop: Float, val viewport: Float,
    val bodyHeight: Float, val lineTops: List<Float>
) {
    val lastIndex: Int get() {
        if (viewport <= 0f || lineTops.isEmpty() || bodyHeight <= viewport) return 0
        val overflow = bodyHeight - viewport
        return lineTops.indexOfFirst { it >= overflow }.let {
            if (it < 0) lineTops.lastIndex else it
        }
    }
    val maximum: Float get() = lineTops.getOrElse(lastIndex) { 0f }
    fun indexAt(offset: Float): Int {
        if (lineTops.isEmpty()) return 0
        // Search the available offsets, resolving equal distances forward.
        val target = offset.coerceIn(0f, maximum)
        var low = 0
        var high = lastIndex
        while (low < high) {
            val mid = (low + high) / 2
            if (lineTops[mid] < target) low = mid + 1 else high = mid
        }
        return if (low > 0 && target - lineTops[low-1] < lineTops[low] - target) low-1 else low
    }
    fun snapped(offset: Float): Float = lineTops.getOrElse(indexAt(offset)) { 0f }
    fun moved(offset: Float, down: Boolean): Float {
        if (lastIndex == 0) return 0f
        val current = indexAt(offset)
        val lineHeight = if (current < lineTops.lastIndex)
            lineTops[current+1] - lineTops[current]
        else lineTops[current] - lineTops[current-1]
        val step = max(1, (max(48f, viewport*.16f) / max(1f, lineHeight)).roundToInt())
        val next = (current + if (down) step else -step).coerceIn(0,lastIndex)
        return lineTops[next]
    }
    companion object {
        fun fitting(paneHeight: Float, titleHeight: Float, gap: Float,
                    bodyHeight: Float, lineTops: List<Float>): PaneScrollGeometry {
            val height = max(0f, paneHeight)
            val bodyTop = min(height, max(0f,titleHeight) + max(0f,gap))
            return PaneScrollGeometry(bodyTop, max(0f,height-bodyTop), bodyHeight, lineTops)
        }
    }
}
