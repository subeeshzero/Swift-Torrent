package com.swifttorrent.app.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Maintains a large, fast pool (up to 80 live trackers) of public BitTorrent UDP/HTTP trackers
 * with automatic 24h refresh and strong offline fallback.
 */
class TrackerUpdater(private val context: Context) {

    private val cacheFile: File
        get() = File(context.filesDir, "public_trackers.txt")

    companion object {
        private const val MAX_TRACKERS = 80

        private val REMOTE_SOURCES = listOf(
            "https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_all_udp.txt",
            "https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt",
            "https://cf.trackerslist.com/all_udp.txt",
            "https://cf.trackerslist.com/best.txt"
        )

        val DEFAULT_FAST_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "udp://tracker.dler.org:6969/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://open.tracker.cl:1337/announce",
            "udp://tracker.tiny-vps.com:6969/announce",
            "udp://tracker.moeking.me:6969/announce",
            "udp://explodie.org:6969/announce",
            "udp://tracker1.bt.moack.co.kr:80/announce",
            "udp://p4p.arenabg.com:1337/announce",
            "udp://tracker.bittor.pw:1337/announce",
            "udp://tracker-udp.gbitt.info:80/announce",
            "udp://retracker01-msk-virt.corbina.net:80/announce",
            "udp://opentracker.io:6969/announce",
            "udp://tracker.tryhackx.org:6969/announce",
            "udp://tracker.theoks.net:6969/announce",
            "udp://tracker.filemail.com:6969/announce",
            "udp://tracker.srv00.com:6969/announce",
            "udp://isk.richardsw.club:6969/announce",
            "http://tracker.opentrackr.org:1337/announce",
            "https://tracker.tamersunion.org:443/announce",
            "https://tracker.gbitt.info:443/announce"
        )
    }

    fun getCachedTrackers(customTrackersRaw: String = ""): List<String> {
        val base = if (cacheFile.exists()) {
            cacheFile.readLines()
                .map { it.trim() }
                .filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") }
        } else {
            emptyList()
        }
        val custom = customTrackersRaw.lines()
            .map { it.trim() }
            .filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") }

        return (custom + (base.ifEmpty { DEFAULT_FAST_TRACKERS })).distinct().take(MAX_TRACKERS)
    }

    suspend fun fetchFreshTrackers(): Result<List<String>> = withContext(Dispatchers.IO) {
        val collected = LinkedHashSet<String>()
        for (sourceUrl in REMOTE_SOURCES) {
            try {
                val conn = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "SwiftTorrent/1.1")
                }
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val lines = conn.inputStream.bufferedReader().use { it.readLines() }
                        .map { it.trim() }
                        .filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") }
                    conn.disconnect()
                    collected.addAll(lines)
                    if (collected.size >= MAX_TRACKERS) break
                } else {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                // Try next mirror
            }
        }
        val finalPool = if (collected.isNotEmpty()) {
            (collected + DEFAULT_FAST_TRACKERS).distinct().take(MAX_TRACKERS)
        } else {
            DEFAULT_FAST_TRACKERS
        }
        try {
            cacheFile.writeText(finalPool.joinToString("\n"))
        } catch (_: Exception) {
        }
        Result.success(finalPool)
    }
}
