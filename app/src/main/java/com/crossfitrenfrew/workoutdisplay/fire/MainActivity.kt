package com.crossfitrenfrew.workoutdisplay.fire

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val timer = Handler(Looper.getMainLooper())
    private lateinit var settings: ConnectionSettings
    private lateinit var cache: DailyCache
    private lateinit var view: TVView
    private val attendance: AttendanceSource = SampleAttendanceSource()
    private var source: ProgrammingSource? = null
    var provider = Provider.LOCAL
        private set
    var screen = Screen.TODAY
        private set
    var today = Dates.key()
        private set
    var classes = emptyList<GymClass>()
        private set
    var classIndex = 0
        private set
    var todayFocus = TodayFocus.CLASSES
        private set
    var dates = Dates.days()
        private set
    var date = dates.first()
        private set
    var tracks = emptyList<WorkoutTrack>()
        private set
    var trackID: String? = null
        private set
    var layoutPosition = Layout.SINGLE.ordinal
        private set
    var settingRow = 0
        private set
    var busy = false
        private set
    var message = ""
        private set
    val display = DisplayState()
    val selectedClass get() = classes.getOrNull(classIndex)
    private var currentTrack: String? = null
    private var currentDate: String? = null
    val workoutDate: String get() = currentDate ?: date

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = ConnectionSettings(this)
        cache = DailyCache(File(cacheDir,"programming-cache-v1.json"))
        provider = settings.provider
        classes = attendance.classes(today)
        if (classes.isEmpty()) todayFocus = TodayFocus.WORKOUT
        view = TVView(this)
        setContentView(view)
        immerse()
        timer.postDelayed(object : Runnable {
            override fun run() {
                updateDay()
                timer.postDelayed(this,15_000)
            }
        },15_000)
    }

    @Suppress("DEPRECATION")
    private fun immerse() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus) immerse()
    }
    override fun onDestroy() {
        timer.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        super.onDestroy()
    }
    private fun redraw() = view.invalidate()

    private fun updateDay() {
        val day = Dates.key()
        if(day != today) {
            today = day; classes = attendance.classes(today); classIndex = 0
            todayFocus = if(classes.isEmpty()) TodayFocus.WORKOUT else TodayFocus.CLASSES
            if(screen == Screen.ROSTER) go(Screen.TODAY)
            updateDates(); redraw()
        }
    }
    private fun updateDates() {
        dates = Dates.days()
        if(date !in dates) date = dates.first()
    }
    private fun go(next: Screen) {
        display.leaveControls()
        if(next == Screen.PROGRAMMING) updateDates()
        if(next == Screen.LAYOUT) layoutPosition = display.layout.ordinal
        screen = next; message = ""
        redraw()
    }
    // Every blocking I/O operation is submitted to this worker; UI remains on main.
    private fun <T> work(action: () -> T, completed: (T) -> Unit) {
        if(busy) return
        busy = true; message = ""; redraw()
        worker.execute {
            val result = runCatching(action)
            runOnUiThread {
                if(isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                result.fold(onSuccess = completed, onFailure = { e ->
                    message = when(e) {
                        is java.net.SocketTimeoutException -> "Google Drive request timed out."
                        is java.net.UnknownHostException -> "Unable to connect. Check your network."
                        else -> e.localizedMessage ?: "Unable to load programming."
                    }
                })
                redraw()
            }
        }
    }
    private fun makeSource(which: Provider): ProgrammingSource = when(which) {
        Provider.LOCAL -> LocalSource(this)
        Provider.GOOGLE -> CachedSource(settings.load() ?: error("Configure Google Drive in Settings first."),cache)
        Provider.BTWB -> error("BTWB is not available yet.")
    }
    private fun emptyCatalog() = if(provider==Provider.GOOGLE)
        "No tracks available. Use Refresh on Today after adding tracks." else "No programming tracks available."
    private fun loadTracks() {
        val old = source
        val selectedProvider = provider
        work({
            val next = old ?: makeSource(selectedProvider)
            next to next.tracks()
        }) { (next, list) ->
            source = next; tracks = list
            if(tracks.none { it.id == trackID }) trackID = tracks.firstOrNull()?.id
            if(tracks.isEmpty()) message = emptyCatalog()
        }
    }
    private fun fetch() {
        val id = trackID
        val via = source
        if(id == null || via == null || tracks.isEmpty()) { loadTracks(); return }
        val requested = date
        val checkCatalog = provider == Provider.GOOGLE
        work({
            val latest = if(checkCatalog) via.tracks() else tracks
            val pages = if(latest.any { it.id == id }) via.pages(id,requested) else null
            latest to pages
        }) { (latest, data) ->
            tracks = latest
            if(data == null) {
                trackID = latest.firstOrNull()?.id
                message = if(latest.isEmpty()) emptyCatalog() else "Track no longer available. Select another track."
            } else {
                if(currentTrack == id && currentDate == requested) display.refresh(data) else display.open(data)
                currentTrack = id; currentDate = requested
                go(Screen.LAYOUT)
            }
        }
    }
    private fun activate(which: Provider, connection: Connection? = null) {
        work({
            val next: ProgrammingSource
            val list: List<WorkoutTrack>
            if(connection != null) {
                list = GoogleSource(connection).tracks() // explicit test bypasses cache
                cache.clear()
                settings.save(connection)
                next = CachedSource(connection,cache).also { it.seed(list) }
            } else {
                next = makeSource(which); list = next.tracks()
            }
            settings.provider = which
            next to list
        }) { (next, list) ->
            provider = which; source = next; tracks = list
            if(tracks.none { it.id == trackID }) trackID = tracks.firstOrNull()?.id
            display.open(emptyList()); currentTrack = null; currentDate = null
            settingRow = if(which==Provider.GOOGLE) 1 else 0
            message = if(list.isEmpty()) "Connected. No tracks found." else "Connected · ${list.size} tracks"
        }
    }
    private fun configure() {
        val saved = runCatching { settings.load() }.getOrNull()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32,12,32,4)
        }
        fun label(value: String) = TextView(this).apply { text = value; setTextColor(Color.LTGRAY); textSize = 16f }
        val endpoint = EditText(this).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            hint="https://script.google.com/macros/s/…/exec"
            setSingleLine(true); setText(saved?.endpoint.orEmpty())
        }
        val secret = EditText(this).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            hint=if(saved==null) "At least 32 characters" else "Leave blank to keep saved secret"
        }
        form.addView(label("Apps Script deployment URL")); form.addView(endpoint)
        form.addView(label("Shared secret")); form.addView(secret)
        val dialog = AlertDialog.Builder(this).setTitle("Google Drive").setView(form)
            .setNegativeButton("Cancel",null).setPositiveButton("Test and activate",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val connection = try {
                    Connection.validated(endpoint.text.toString(),secret.text.toString().ifEmpty { saved?.secret.orEmpty() })
                } catch(e: Exception) { secret.error=e.localizedMessage; return@setOnClickListener }
                dialog.dismiss()
                activate(Provider.GOOGLE,connection)
            }
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }
    private fun enterSettings() {
        settingRow = if(provider==Provider.GOOGLE) 1 else 0
        go(Screen.SETTINGS)
    }
    private fun clearCache() {
        work({ cache.clear() }) {
            if(provider==Provider.GOOGLE) tracks = emptyList()
            todayFocus = if(classes.isEmpty()) TodayFocus.WORKOUT else TodayFocus.CLASSES
            message = "" // no success confirmation
        }
    }

    private fun handle(key: Key) {
        updateDay()
        if(busy) return
        when(screen) {
            Screen.TODAY -> when(key) {
                Key.UP -> todayFocus = when(todayFocus) {
                    TodayFocus.WORKOUT -> if(classes.isEmpty()) TodayFocus.SETTINGS else TodayFocus.CLASSES
                    TodayFocus.CLASSES -> TodayFocus.SETTINGS
                    else -> todayFocus
                }
                Key.DOWN -> todayFocus = when(todayFocus) {
                    TodayFocus.REFRESH, TodayFocus.SETTINGS -> if(classes.isEmpty()) TodayFocus.WORKOUT else TodayFocus.CLASSES
                    TodayFocus.CLASSES -> TodayFocus.WORKOUT
                    else -> todayFocus
                }
                Key.LEFT -> when(todayFocus) {
                    TodayFocus.SETTINGS -> todayFocus = TodayFocus.REFRESH
                    TodayFocus.CLASSES -> classIndex = (classIndex-1).coerceAtLeast(0)
                    else -> Unit
                }
                Key.RIGHT -> when(todayFocus) {
                    TodayFocus.REFRESH -> todayFocus = TodayFocus.SETTINGS
                    TodayFocus.CLASSES -> if(classes.isNotEmpty()) classIndex=(classIndex+1).coerceAtMost(classes.lastIndex)
                    else -> Unit
                }
                Key.ENTER -> when(todayFocus) {
                    TodayFocus.REFRESH -> clearCache()
                    TodayFocus.SETTINGS -> enterSettings()
                    TodayFocus.CLASSES -> if(selectedClass!=null) go(Screen.ROSTER)
                    TodayFocus.WORKOUT -> { go(Screen.PROGRAMMING); if(tracks.isEmpty() || provider==Provider.GOOGLE) loadTracks() }
                }
                Key.BACK -> finish()
            }
            Screen.ROSTER -> if(key==Key.BACK) go(Screen.TODAY)
            Screen.PROGRAMMING -> when(key) {
                Key.UP, Key.DOWN -> if(tracks.isNotEmpty()) {
                    val index = tracks.indexOfFirst { it.id==trackID }.coerceAtLeast(0)
                    trackID = tracks[(index + if(key==Key.DOWN) 1 else -1).coerceIn(0,tracks.lastIndex)].id
                }
                Key.LEFT, Key.RIGHT -> {
                    updateDates()
                    val index=dates.indexOf(date).coerceAtLeast(0)
                    date=dates[(index + if(key==Key.RIGHT) 1 else -1).coerceIn(0,dates.lastIndex)]
                }
                Key.ENTER -> fetch()
                Key.BACK -> { todayFocus=TodayFocus.WORKOUT; go(Screen.TODAY) }
            }
            Screen.LAYOUT -> when(key) {
                Key.UP,Key.DOWN -> {
                    layoutPosition += if(key==Key.DOWN) 1 else -1
                    view.animateWheel(if(key==Key.DOWN) 1 else -1)
                }
                Key.ENTER -> { display.applyLayout(Layout.at(layoutPosition)); go(Screen.DISPLAY) }
                Key.BACK -> go(Screen.PROGRAMMING)
                else -> Unit
            }
            Screen.DISPLAY -> if(key==Key.BACK) go(Screen.LAYOUT) else {
                display.handle(key,view.measureSelectedPane())
            }
            Screen.SETTINGS -> when(key) {
                Key.UP -> settingRow=(settingRow-1).coerceAtLeast(0)
                Key.DOWN -> settingRow=(settingRow+1).coerceAtMost(3)
                Key.ENTER -> when(settingRow) {
                    0 -> activate(Provider.LOCAL)
                    1 -> if(runCatching { settings.load() }.getOrNull()==null) configure() else activate(Provider.GOOGLE)
                    2 -> { message="BTWB integration is reserved for a future update." }
                    else -> configure()
                }
                Key.BACK -> { todayFocus=TodayFocus.SETTINGS; go(Screen.TODAY) }
                else -> Unit
            }
        }
        redraw()
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key=when(event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> Key.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Key.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> Key.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Key.RIGHT
            KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_BUTTON_A -> Key.ENTER
            KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE -> Key.BACK
            else -> return super.dispatchKeyEvent(event)
        }
        if(event.action==KeyEvent.ACTION_DOWN && (event.repeatCount==0 || (key!=Key.ENTER && key!=Key.BACK))) handle(key)
        return true
    }
    @Deprecated("Legacy Android Back callback for Fire OS")
    override fun onBackPressed() { handle(Key.BACK) }
}
