package com.murat.abiiptv

import android.util.Xml
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.xmlpull.v1.XmlPullParser
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.GZIPInputStream

data class Programme(val start: Long, val stop: Long, val title: String)

private fun open(address: String, agent: String): HttpURLConnection {
    val c = URL(address).openConnection() as HttpURLConnection
    c.connectTimeout = 20000
    c.readTimeout = 30000
    c.setRequestProperty("User-Agent", agent)
    if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
    return c
}

fun loadEpg(address: String, ids: Set<String>): Map<String, List<Programme>> {
    val raw = BufferedInputStream(open(address, "IPTVSmartersPlayer").inputStream)
    raw.mark(2)
    val gzip = raw.read() == 0x1f && raw.read() == 0x8b
    raw.reset()
    val result = HashMap<String, MutableList<Programme>>()
    val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    val now = System.currentTimeMillis()
    fun time(v: String?) = v?.let { runCatching { format.parse(if (it.length > 14) it else "$it +0000")?.time }.getOrNull() }
    (if (gzip) GZIPInputStream(raw) else raw).use { input ->
        val p = Xml.newPullParser()
        p.setInput(input, null)
        var id = ""
        var start: Long? = null
        var stop: Long? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            if (p.name == "programme") {
                id = p.getAttributeValue(null, "channel").orEmpty().lowercase(Locale.ROOT)
                start = time(p.getAttributeValue(null, "start"))
                stop = time(p.getAttributeValue(null, "stop"))
            } else if (p.name == "title" && id in ids) {
                val a = start
                val b = stop
                if (a != null && b != null && b > now - 3 * 86400000L && a < now + 2 * 86400000L)
                    result.getOrPut(id) { mutableListOf() }.add(Programme(a, b, p.nextText()))
                id = ""
            }
        }
    }
    return result
}

private val xtream = Regex("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\\d+)(?:\\.(?:ts|m3u8))?$")

fun catchupUrl(c: Channel, p: Programme): String? {
    if (c.catchup.isBlank() && c.days == 0) return null
    val start = p.start / 1000
    val end = p.stop / 1000
    val now = System.currentTimeMillis() / 1000
    if (c.source.isNotBlank()) {
        var u = if (c.catchup == "append") c.url + c.source else c.source
        mapOf("utc" to start, "start" to start, "utcend" to end, "end" to end, "lutc" to now, "timestamp" to now, "duration" to end - start)
            .forEach { (k, v) -> u = u.replace("\${$k}", "$v").replace("{$k}", "$v") }
        return u
    }
    val m = xtream.find(c.url)
    if (m != null && c.catchup != "shift") {
        val (host, user, pass, id) = m.destructured
        val date = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).format(Date(p.start))
        return "$host/timeshift/$user/$pass/${(end - start) / 60}/$date/$id.ts"
    }
    return c.url + (if ('?' in c.url) "&" else "?") + "utc=$start&lutc=$now"
}

suspend fun record(address: String, agent: String, file: File) = withContext(Dispatchers.IO) {
    val buffer = ByteArray(65536)
    fun room() = (file.parentFile?.usableSpace ?: 0L) > 500_000_000L
    FileOutputStream(file).use { out ->
        suspend fun copy(input: InputStream) {
            input.use {
                while (isActive && room()) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
            }
        }
        var url = address
        var input = BufferedInputStream(open(url, agent).inputStream)
        input.mark(8)
        val head = ByteArray(7)
        val got = input.read(head)
        input.reset()
        if (got < 7 || String(head) != "#EXTM3U") {
            copy(input)
            return@use
        }
        var text = input.bufferedReader().use { it.readText() }
        if ("#EXT-X-STREAM-INF" in text) {
            url = URL(URL(url), text.lines().first { it.isNotBlank() && !it.startsWith("#") }.trim()).toString()
            text = open(url, agent).inputStream.bufferedReader().use { it.readText() }
        }
        val seen = LinkedHashSet<String>()
        while (isActive && room()) {
            if (text.lines().any { it.startsWith("#EXT-X-KEY") && "METHOD=NONE" !in it }) error("Şifreli yayın kaydedilemez")
            text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach {
                val part = URL(URL(url), it.trim()).toString()
                if (isActive && seen.add(part)) copy(open(part, agent).inputStream)
            }
            if ("#EXT-X-ENDLIST" in text) break
            delay(3000)
            text = open(url, agent).inputStream.bufferedReader().use { it.readText() }
        }
    }
}

@Composable
fun PinDialog(title: String, onDismiss: () -> Unit, onPin: (String) -> Unit) {
    var pin by remember(title) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("● ".repeat(pin.length).ifEmpty { "4 rakam girin" }, color = Color.White)
                listOf("123", "456", "789", "0").forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { d ->
                            Button({
                                pin += d
                                if (pin.length == 4) { val done = pin; pin = ""; onPin(done) }
                            }) { Text("$d") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Vazgeç") } }
    )
}
