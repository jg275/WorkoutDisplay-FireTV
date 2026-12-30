package com.crossfitrenfrew.workoutdisplay.fire

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
private fun List<WorkoutTrack>.jsonTracks() = JSONArray().also { array ->
    forEach { array.put(JSONObject().put("id",it.id).put("name",it.name)) }
}
private fun List<WorkoutPage>.jsonPages() = JSONArray().also { array ->
    forEach { array.put(JSONObject().put("id",it.id).put("title",it.title).put("text",it.text)) }
}
private fun decodeTracks(array: JSONArray): List<WorkoutTrack> =
    array.objects().map { WorkoutTrack(it.getString("id"),it.getString("name")) }.also { list ->
        require(list.all { it.id.isNotEmpty() && it.name.isNotEmpty() } && list.map { it.id }.distinct().size == list.size) {
            "Invalid programming tracks."
        }
    }
private fun decodePages(array: JSONArray): List<WorkoutPage> =
    array.objects().map { WorkoutPage(it.getString("id"),it.getString("title"),it.getString("text")) }.also { list ->
        require(list.all { it.id.isNotEmpty() } && list.map { it.id }.distinct().size == list.size) {
            "Invalid programming pages."
        }
    }

class LocalSource(context: Context) : ProgrammingSource {
    private val records = JSONObject(context.assets.open("SampleProgramming.json").bufferedReader().use { it.readText() })
        .getJSONArray("tracks").objects()
    override fun tracks() = records.map { WorkoutTrack(it.getString("id"),it.getString("name")) }
    override fun pages(trackID: String,date: String): List<WorkoutPage> {
        val track = records.firstOrNull { it.getString("id") == trackID } ?: error("Unknown track.")
        val offset = Dates.days().indexOf(date)
        if (offset < 0) return emptyList()
        val day = track.getJSONArray("days").objects().firstOrNull { it.getInt("offset") == offset }
        return day?.let { decodePages(it.getJSONArray("pages")) } ?: emptyList()
    }
}

data class Connection private constructor(val endpoint: String, val secret: String) {
    // Avoid accidental plaintext credential display in logs.
    override fun toString() = "Google Drive connection"
    companion object {
        fun validated(endpoint: String, secret: String): Connection {
            val address = endpoint.trim()
            val u = runCatching { URI(address) }.getOrNull()
            require(u != null && u.scheme == "https" && u.host == "script.google.com" &&
                u.userInfo == null && u.port == -1 && u.query == null && u.fragment == null &&
                Regex("^/(?:macros|a/macros/[A-Za-z0-9.-]+)/s/[A-Za-z0-9_-]+/exec$").matches(u.path ?: "")) {
                "Enter the HTTPS Apps Script deployment URL ending in /exec."
            }
            require(secret.trim().length >= 32) { "Enter a shared secret of at least 32 characters." }
            return Connection(address,secret.trim())
        }
    }
}

class GoogleSource(private val connection: Connection) : ProgrammingSource {
    private fun request(action: String, trackID: String? = null, date: String? = null): JSONObject {
        val body = JSONObject().put("secret", connection.secret).put("action", action)
        if(trackID != null) body.put("trackID",trackID)
        if(date != null) body.put("date",date)
        var url = URI(connection.endpoint).toURL()
        var post = true
        repeat(4) {
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 20_000; conn.readTimeout = 20_000
                conn.useCaches = false
                conn.setRequestProperty("Accept","application/json")
                conn.requestMethod = if(post) "POST" else "GET"
                if(post) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type","application/json; charset=utf-8")
                    val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                }
                val status = conn.responseCode
                if(status in listOf(301,302,303,307,308)) {
                    // Google's content service returns a one-time result URL.
                    // Never forward POST data or credentials to a redirect.
                    val location = conn.getHeaderField("Location") ?: error("Missing Google response URL.")
                    val redirect = runCatching { URI(location) }.getOrNull()
                    require(redirect != null && redirect.scheme == "https" &&
                        redirect.host == "script.googleusercontent.com" && redirect.userInfo == null &&
                        redirect.port == -1) { "Unexpected Google redirect. Check web app deployment access." }
                    url = redirect.toURL(); post = false
                } else {
                    require(status in 200..299) { "Google Drive request failed (HTTP $status)." }
                    val bytes = conn.inputStream.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while(true) {
                            val n = stream.read(buffer)
                            if(n < 0) break
                            require(out.size()+n <= 8*1024*1024) { "Programming response too large." }
                            out.write(buffer,0,n)
                        }
                        out.toByteArray()
                    }
                    val result = runCatching { JSONObject(String(bytes,StandardCharsets.UTF_8)) }.getOrElse {
                        error("Google Drive did not return programming JSON. Check deployment permissions.")
                    }
                    require(result.optBoolean("ok")) { result.optString("error","Google Drive rejected the request.") }
                    return result
                }
            } finally { conn.disconnect() }
        }
        error("Too many Google response redirects.")
    }
    override fun tracks() = decodeTracks(request("tracks").getJSONArray("tracks"))
    override fun pages(trackID: String,date: String) = decodePages(request("pages",trackID,date).getJSONArray("pages"))
}

/** Private, encrypted local connection settings. Key material stays in Android Keystore. */
class ConnectionSettings(context: Context) {
    private val prefs = context.getSharedPreferences("programming_settings",Context.MODE_PRIVATE)
    private val alias = "workout_display_google_connection_v1"
    var provider: Provider
        get() = runCatching { Provider.valueOf(prefs.getString("provider","LOCAL")!!) }.getOrDefault(Provider.LOCAL)
        set(value) { prefs.edit().putString("provider",value.name).apply() }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        check(create) { "Saved Google connection cannot be unlocked. Configure Google Drive again." }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    fun load(): Connection? {
        val blob = prefs.getString("connection",null) ?: return null
        val data = Base64.decode(blob,Base64.NO_WRAP)
        require(data.size > 12) { "Invalid stored connection." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,data.copyOfRange(0,12)))
        val obj = JSONObject(String(cipher.doFinal(data.copyOfRange(12,data.size)),StandardCharsets.UTF_8))
        return Connection.validated(obj.getString("endpoint"),obj.getString("secret"))
    }
    fun save(connection: Connection) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        val raw = JSONObject().put("endpoint",connection.endpoint).put("secret",connection.secret)
            .toString().toByteArray(StandardCharsets.UTF_8)
        require(cipher.iv.size == 12) { "Unsupported secure storage IV." }
        val blob = Base64.encodeToString(cipher.iv+cipher.doFinal(raw),Base64.NO_WRAP)
        check(prefs.edit().putString("connection",blob).commit()) { "Could not save secure connection." }
    }
}

/** Daily, per-connection catalog and track/date cache. All I/O runs on the app's serial worker. */
class DailyCache(file: File, private val today: () -> String = { Dates.key() }) {
    private val disk = AtomicFile(file)
    private var data: JSONObject? = null
    private fun current(scope: String): JSONObject {
        val day = today()
        val old = data ?: runCatching { JSONObject(String(disk.readFully(),StandardCharsets.UTF_8)) }.getOrNull()
        val value = if(old != null && old.optString("scope") == scope && old.optString("day")==day) old
                    else JSONObject().put("scope",scope).put("day",day).put("pages",JSONObject())
        data = value
        return value
    }
    private fun persist() {
        val raw = data ?: return
        // A missing OS cache must not block use of freshly retrieved programming.
        runCatching {
            disk.baseFile.parentFile?.mkdirs()
            val stream = disk.startWrite()
            try {
                stream.write(raw.toString().toByteArray(StandardCharsets.UTF_8))
                disk.finishWrite(stream)
            } catch(e: Exception) { disk.failWrite(stream); throw e }
        }
    }
    @Synchronized fun tracks(scope:String, load:()->List<WorkoutTrack>):List<WorkoutTrack> {
        val value = current(scope)
        value.optJSONArray("tracks")?.let { return decodeTracks(it) }
        return load().also { value.put("tracks",it.jsonTracks()); persist() }
    }
    @Synchronized fun pages(scope:String, track:String,date:String,load:()->List<WorkoutPage>):List<WorkoutPage> {
        val value = current(scope)
        val pages = value.getJSONObject("pages")
        val byDate = pages.optJSONObject(track) ?: JSONObject().also { pages.put(track,it) }
        byDate.optJSONArray(date)?.let { return decodePages(it) }
        return load().also { byDate.put(date,it.jsonPages()); persist() }
    }
    @Synchronized fun seed(scope:String,tracks:List<WorkoutTrack>) {
        current(scope).put("tracks",tracks.jsonTracks()); persist()
    }
    @Synchronized fun clear() {
        data = null; disk.delete()
        check(!disk.baseFile.exists()) { "Could not clear programming cache." }
    }
}
class CachedSource(private val connection: Connection, private val cache: DailyCache) : ProgrammingSource {
    private val remote = GoogleSource(connection)
    private val scope = MessageDigest.getInstance("SHA-256").digest((connection.endpoint+"\n"+connection.secret).toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    override fun tracks() = cache.tracks(scope) { remote.tracks() }
    override fun pages(trackID:String,date:String) = cache.pages(scope,trackID,date) { remote.pages(trackID,date) }
    fun seed(tracks:List<WorkoutTrack>) = cache.seed(scope,tracks)
}
