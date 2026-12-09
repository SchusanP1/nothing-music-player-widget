package com.personal.nothingmusicwidget

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Extracts, downloads (when online & missing offline), and persists lyrics into the app's
 * dedicated `NothingMusicLyrics` folder:
 * 1) Active MediaSession metadata (Echo Music `lyricInfo`, standard keys) & notifications
 * 2) Dedicated `NothingMusicLyrics/` folder (.lrc / .txt) & persistent cache
 * 3) Embedded audio tags (ID3v2 USLT/SYLT/TXXX, MP4 ©lyr, FLAC/Ogg VorbisComment LYRICS) via MediaStore/MEDIA_URI
 * 4) Sidecar lyric/subtitle files (.lrc, .srt, .vtt, .ttml, .txt) in public folders and SAF document trees
 * 5) Exact duration-matched LRCLIB online fallback when offline sources have no match and network is connected
 */
object LocalLyricsFinder {

    private const val TAG = "NothingLyrics"
    const val ACTION_LYRICS_UPDATED = "com.personal.nothingmusicwidget.ACTION_LYRICS_UPDATED"
    private val bgExecutor = Executors.newSingleThreadExecutor()
    @Volatile
    private var lastPrefetchKey: String = ""

    data class Result(
        val syncedLrc: String,
        val plainText: String,
        val source: String = "local"
    )

    data class ExtractStats(
        val scannedAudio: Int,
        val scannedSidecar: Int,
        val newlyCached: Int,
        val totalCached: Int
    )

    fun getLyricsFolder(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "NothingMusicLyrics").apply { mkdirs() }
    }

    fun listSavedLyricFiles(context: Context): List<File> {
        val dir = getLyricsFolder(context)
        return dir.listFiles { f -> f.isFile && (f.extension == "lrc" || f.extension == "txt") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Checks offline sources first for every playing track; if already available offline,
     * saves it into the dedicated `NothingMusicLyrics` folder. Only downloads exact lyrics
     * from LRCLIB when missing offline and network is available.
     */
    fun prefetchOfflineAsync(
        context: Context,
        controller: MediaController?,
        artist: String,
        title: String,
        durationMs: Long = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
    ) {
        if (controller == null || title.isBlank() || title == "Unknown Track") return
        val sessionToken = getSessionLyricToken(controller)
        val key = "$artist|$title|$sessionToken"
        if (key == lastPrefetchKey) return
        lastPrefetchKey = key
        val appCtx = context.applicationContext
        bgExecutor.execute {
            val offlineHit = runCatching { find(appCtx, controller, artist, title) }.getOrNull()
            if (offlineHit != null) {
                appCtx.sendBroadcast(android.content.Intent(ACTION_LYRICS_UPDATED))
                return@execute
            }
            if (!WidgetState.isEcoMode(appCtx) && isNetworkAvailable(appCtx)) {
                val onlineHit = runCatching {
                    fetchAndSaveOnline(appCtx, artist, title, durationMs)
                }.getOrNull()
                if (onlineHit != null) {
                    appCtx.sendBroadcast(android.content.Intent(ACTION_LYRICS_UPDATED))
                }
            }
        }
    }

    fun getSessionLyricToken(controller: MediaController?): String {
        val meta = controller?.metadata ?: return ""
        val keys = runCatching { meta.keySet() }.getOrElse { return "" }
        for (k in keys) {
            if (k.contains("lyric", ignoreCase = true) || k.endsWith(".lrc", ignoreCase = true)) {
                val s = safeString(meta, k)
                if (!s.isNullOrBlank()) return "$k:${s.length}:${s.hashCode()}"
            }
        }
        return ""
    }

    fun hasAudioReadPermission(context: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun getCachedTrackCount(context: Context): Int {
        val folderFiles = listSavedLyricFiles(context)
        if (folderFiles.isNotEmpty()) return folderFiles.size
        val dir = File(context.filesDir, "lyrics_cache")
        if (!dir.exists()) return 0
        return dir.listFiles { f -> f.isFile && f.extension == "json" }?.size ?: 0
    }

    fun find(
        context: Context,
        controller: MediaController?,
        artist: String,
        title: String
    ): Result? {
        // 1. Active MediaSession / Notification metadata & extras
        extractFromSession(controller)?.let { hit ->
            saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, hit.source)
            return hit
        }

        // 2. Dedicated `NothingMusicLyrics` folder (.lrc / .txt)
        findInLyricsFolder(context, artist, title)?.let { hit ->
            saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, hit.source)
            return hit
        }

        // 3. On-device persistent cache (auto-mirrors to `NothingMusicLyrics` folder)
        findInCache(context, artist, title)?.let { return it }

        // 4. Direct MEDIA_URI / MEDIA_ID supplied by playing app
        val mediaUriStr = controller?.metadata?.let { meta ->
            safeString(meta, MediaMetadata.METADATA_KEY_MEDIA_URI)
                ?: safeString(meta, MediaMetadata.METADATA_KEY_MEDIA_ID)
        }
        if (!mediaUriStr.isNullOrBlank() &&
            (mediaUriStr.startsWith("content://") || mediaUriStr.startsWith("file://"))
        ) {
            runCatching { Uri.parse(mediaUriStr) }.getOrNull()?.let { uri ->
                extractFromUri(context, uri)?.let { hit ->
                    saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, hit.source)
                    return hit
                }
            }
        }

        // 5. Matched audio file in MediaStore (embedded tags + sibling sidecars)
        findViaMediaStore(context, artist, title)?.let { hit ->
            saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, hit.source)
            return hit
        }

        // 6. Persisted SAF trees & readable public storage folders (.lrc / .srt / .vtt / .ttml / .txt)
        findSidecarByName(context, artist, title)?.let { hit ->
            saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, hit.source)
            return hit
        }

        return null
    }

    /**
     * Downloads exact lyrics for [artist] + [title] (and [durationMs] when known) from LRCLIB
     * and saves them straight into both `NothingMusicLyrics` folder and local cache.
     */
    fun fetchAndSaveOnline(
        context: Context,
        artist: String,
        title: String,
        durationMs: Long = 0L
    ): Result? {
        if (!isNetworkAvailable(context)) return null
        val (_, derivedTitle) = deriveArtistTitle(artist, title, "")
        val queryTitle = stripQueryNoise(derivedTitle.ifBlank { title })
        if (queryTitle.isBlank() || queryTitle.equals("Unknown Track", ignoreCase = true)) return null

        val rawArtist = artist.trim()
        val queryArtist = if (rawArtist.lowercase(Locale.US) in PLACEHOLDER_ARTISTS) {
            ""
        } else {
            rawArtist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty()
        }
        val durationSec = if (durationMs > 1000L) (durationMs / 1000L).toInt() else 0

        // 1. Exact endpoint with artist + track + duration
        if (queryArtist.isNotBlank()) {
            val sb = StringBuilder("https://lrclib.net/api/get?artist_name=")
                .append(URLEncoder.encode(queryArtist, "UTF-8"))
                .append("&track_name=").append(URLEncoder.encode(queryTitle, "UTF-8"))
            if (durationSec > 0) sb.append("&duration=").append(durationSec)

            fetchUrlText(sb.toString())?.let { body ->
                runCatching { JSONObject(body) }.getOrNull()?.let { obj ->
                    extractValidatedResult(obj, artist, title, queryArtist, queryTitle, durationSec)?.let { hit ->
                        saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, "lrclib_exact")
                        return hit
                    }
                }
            }
        }

        // 2. Strict scored search (rejects random covers / wrong durations / mismatches)
        val searchUrl = if (queryArtist.isNotBlank()) {
            "https://lrclib.net/api/search?track_name=${URLEncoder.encode(queryTitle, "UTF-8")}&artist_name=${URLEncoder.encode(queryArtist, "UTF-8")}"
        } else {
            "https://lrclib.net/api/search?q=${URLEncoder.encode(queryTitle, "UTF-8")}"
        }
        fetchUrlText(searchUrl)?.let { body ->
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: return@let
            var bestScore = -1
            var bestObj: JSONObject? = null
            for (i in 0 until arr.length().coerceAtMost(20)) {
                val cand = arr.optJSONObject(i) ?: continue
                val sc = scoreOnlineCandidate(cand, queryArtist, queryTitle, durationSec)
                if (sc > bestScore) {
                    bestScore = sc
                    bestObj = cand
                }
            }
            if (bestObj != null && bestScore >= 100) {
                extractValidatedResult(bestObj, artist, title, queryArtist, queryTitle, durationSec)?.let { hit ->
                    saveToCache(context, artist, title, hit.syncedLrc, hit.plainText, "lrclib_search")
                    return hit
                }
            }
        }

        return null
    }

    private fun extractValidatedResult(
        obj: JSONObject,
        origArtist: String,
        origTitle: String,
        qArtist: String,
        qTitle: String,
        durationSec: Int
    ): Result? {
        if (obj.optBoolean("instrumental", false)) return null
        val candTrack = obj.optString("trackName", "").ifBlank { obj.optString("name", "") }
        val candArtist = obj.optString("artistName", "")
        val candDur = obj.optDouble("duration", 0.0).toInt()
        if (durationSec > 0 && candDur > 0 && abs(candDur - durationSec) > 20) return null
        if (candTrack.isNotBlank() && scoreOnlineTitle(qTitle, candTrack) < 55) return null
        if (qArtist.isNotBlank() && candArtist.isNotBlank() && scoreOnlineArtist(qArtist, candArtist) <= 0 && origArtist != "") {
            // Allow if artist wasn't totally contradicting or still check strict
            if (!cleanArtistName(origArtist).contains(cleanArtistName(candArtist)) &&
                !cleanArtistName(candArtist).contains(cleanArtistName(qArtist))
            ) {
                return null
            }
        }
        val synced = obj.optString("syncedLyrics", "").let { normalizeLyricText(it) }.trim()
        val plain = obj.optString("plainLyrics", "").let { normalizeLyricText(it) }.trim()
        if (synced.isBlank() && plain.isBlank()) return null
        return if (synced.isNotBlank()) {
            classify(synced, "lrclib")
        } else {
            Result(syncedLrc = "", plainText = plain, source = "lrclib")
        }
    }

    private fun scoreOnlineCandidate(
        cand: JSONObject,
        qArtist: String,
        qTitle: String,
        durationSec: Int
    ): Int {
        if (cand.optBoolean("instrumental", false)) return -1
        val synced = cand.optString("syncedLyrics", "")
        val plain = cand.optString("plainLyrics", "")
        if (synced.isBlank() && plain.isBlank()) return -1

        val cTitle = cand.optString("trackName", "").ifBlank { cand.optString("name", "") }
        val cArtist = cand.optString("artistName", "")
        val cDur = cand.optDouble("duration", 0.0).toInt()

        val titleScore = scoreOnlineTitle(qTitle, cTitle)
        if (titleScore < 55) return -1

        val artistScore = if (qArtist.isNotBlank()) scoreOnlineArtist(qArtist, cArtist) else 25
        if (qArtist.isNotBlank() && artistScore <= 0) return -1

        var durScore = 0
        if (durationSec > 0 && cDur > 0) {
            val diff = abs(cDur - durationSec)
            if (diff > 20) return -1
            durScore = when {
                diff <= 3 -> 60
                diff <= 8 -> 30
                diff <= 15 -> 10
                else -> 0
            }
        }
        val syncBonus = if (synced.isNotBlank()) 40 else 0
        return titleScore + artistScore + durScore + syncBonus
    }

    private fun scoreOnlineTitle(qTitle: String, cTitle: String): Int {
        val a = cleanTrackName(qTitle)
        val b = cleanTrackName(cTitle)
        if (a.isBlank() || b.isBlank()) return 0
        return when {
            a == b -> 100
            a.length >= 4 && b.contains(a) -> 70
            b.length >= 4 && a.contains(b) -> 60
            else -> 0
        }
    }

    private fun scoreOnlineArtist(qArtist: String, cArtist: String): Int {
        val qa = cleanArtistName(qArtist)
        val ca = cleanArtistName(cArtist)
        if (qa.isBlank() || ca.isBlank()) return 0
        return when {
            qa == ca -> 80
            ca.contains(qa) || qa.contains(ca) -> 55
            else -> 0
        }
    }

    private fun fetchUrlText(urlStr: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "NothingMusicPlayer/1.0")
            }
            try {
                if (conn.responseCode == 200) {
                    conn.inputStream.bufferedReader().use { it.readText().trim() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun stripQueryNoise(raw: String): String {
        return raw
            .replace(Regex("_[0-9]{9,15}$"), "")
            .replace(Regex("\\s*\\((?:official\\s*)?(?:music\\s*)?(?:lyric|lyrics|audio|video|hd|4k|hq)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*\\[(?:official\\s*)?(?:lyric|lyrics|audio|video|release|ost)[^]]*]", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    fun saveToCache(
        context: Context,
        artist: String,
        title: String,
        syncedLrc: String,
        plainText: String,
        source: String
    ) {
        if (syncedLrc.isBlank() && plainText.isBlank()) return
        val keys = buildCandidateKeys(artist, title)
        if (keys.isEmpty()) return

        val dir = File(context.filesDir, "lyrics_cache").apply { mkdirs() }
        val payload = JSONObject().apply {
            put("artist", artist)
            put("title", title)
            put("synced", syncedLrc)
            put("plain", plainText)
            put("source", source)
            put("updatedAt", System.currentTimeMillis())
        }.toString()

        // Always store canonical key + clean fallback key (skip overly generic short title keys)
        for ((idx, k) in keys.withIndex()) {
            if (idx > 0 && !k.contains("|")) continue
            val file = File(dir, sha256(k) + ".json")
            runCatching { file.writeText(payload, Charsets.UTF_8) }
        }

        // Also save a clean human-readable .lrc / .txt file into the dedicated `NothingMusicLyrics` folder
        saveToLyricsFolder(context, artist, title, syncedLrc, plainText)
    }

    private fun saveToLyricsFolder(
        context: Context,
        artist: String,
        title: String,
        syncedLrc: String,
        plainText: String
    ) {
        val rawBody = syncedLrc.ifBlank { plainText }.trim()
        if (rawBody.isBlank()) return
        val (derivedA, derivedT) = deriveArtistTitle(artist, title, "")
        val safeTitle = sanitizeFileSegment(stripQueryNoise(derivedT.ifBlank { title }))
        if (safeTitle.isBlank() || safeTitle.equals("Unknown Track", ignoreCase = true)) return
        val cleanA = if (derivedA.trim().lowercase(Locale.US) in PLACEHOLDER_ARTISTS) "" else sanitizeFileSegment(derivedA)
        val ext = if (syncedLrc.isNotBlank()) "lrc" else "txt"
        val baseName = if (cleanA.isNotBlank()) "$cleanA - $safeTitle" else safeTitle
        val folder = getLyricsFolder(context)
        val target = File(folder, "$baseName.$ext")
        runCatching {
            if (!target.exists() || target.readText(Charsets.UTF_8) != rawBody) {
                target.writeText(rawBody, Charsets.UTF_8)
            }
        }
    }

    private fun sanitizeFileSegment(input: String): String {
        return input.replace(Regex("[\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
    }

    private fun findInLyricsFolder(context: Context, artist: String, title: String): Result? {
        val cleanTitle = cleanTrackName(title)
        val cleanArtist = cleanArtistName(artist)
        if (cleanTitle.length < 2) return null
        val files = listSavedLyricFiles(context)
        for (f in files) {
            if (f.length() !in 1..512_000) continue
            val (a, t) = deriveArtistTitle("", "", f.name)
            if (scoreMatch(cleanArtist, cleanTitle, a, t, f.name) >= 80) {
                val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()
                if (!raw.isNullOrBlank()) {
                    return parseSidecarContent(f.extension.lowercase(Locale.US), raw, "lyrics_folder")
                }
            }
        }
        return null
    }

    fun extractAllOffline(context: Context): ExtractStats {
        var scannedAudio = 0
        var scannedSidecar = 0
        var newlyCached = 0

        // Mirror any already-cached offline lyrics into the dedicated `NothingMusicLyrics` folder
        val cacheDir = File(context.filesDir, "lyrics_cache")
        if (cacheDir.exists()) {
            cacheDir.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { jf ->
                runCatching {
                    val obj = JSONObject(jf.readText(Charsets.UTF_8))
                    val a = obj.optString("artist", "")
                    val t = obj.optString("title", "")
                    val synced = obj.optString("synced", "")
                    val plain = obj.optString("plain", "")
                    val parsed = if (synced.trimStart().startsWith("{")) {
                        parseCustomLyricPayload(synced, "cache")
                    } else {
                        classify(synced.ifBlank { plain }, "cache")
                    }
                    if (t.isNotBlank()) {
                        saveToLyricsFolder(context, a, t, parsed.syncedLrc, parsed.plainText)
                    }
                }
            }
        }

        if (hasAudioReadPermission(context)) {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DATA
            )
            runCatching {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 15000",
                    null,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val dispCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                    val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

                    while (cursor.moveToNext()) {
                        scannedAudio++
                        val id = cursor.getLong(idCol)
                        val rawTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else ""
                        val rawArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else ""
                        val disp = if (dispCol >= 0) cursor.getString(dispCol).orEmpty() else ""
                        val dataPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""

                        val (trackArtist, trackTitle) = deriveArtistTitle(rawArtist, rawTitle, disp)
                        if (trackTitle.isBlank()) continue
                        if (findInCache(context, trackArtist, trackTitle) != null) continue

                        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        var hit = extractFromUri(context, uri)
                        if (hit == null && dataPath.isNotBlank()) {
                            hit = findSiblingSidecar(File(dataPath))
                        }
                        if (hit != null) {
                            saveToCache(context, trackArtist, trackTitle, hit.syncedLrc, hit.plainText, hit.source)
                            newlyCached++
                        }
                    }
                }
            }
        }

        // Scan SAF folders & readable directories for standalone .lrc/.srt/.vtt/.ttml/.txt files
        for (treePerm in context.contentResolver.persistedUriPermissions) {
            if (!treePerm.isReadPermission) continue
            val rootDocId = DocumentsContract.getTreeDocumentId(treePerm.uri)
            walkSafTree(context, treePerm.uri, rootDocId, 0) { name, docUri ->
                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                if (ext in LYRIC_EXTS) {
                    scannedSidecar++
                    val raw = runCatching {
                        context.contentResolver.openInputStream(docUri)?.use {
                            it.readBytes().takeIf { b -> b.size in 1..512_000 }?.toString(Charsets.UTF_8)
                        }
                    }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        val parsed = parseSidecarContent(ext, raw, "saf_$ext")
                        if (parsed != null) {
                            val (a, t) = deriveArtistTitle("", "", name)
                            if (t.isNotBlank() && findInCache(context, a, t) == null) {
                                saveToCache(context, a, t, parsed.syncedLrc, parsed.plainText, parsed.source)
                                newlyCached++
                            }
                        }
                    }
                }
            }
        }

        for (dir in candidatePublicDirs()) {
            walkReadableFiles(dir, 0) { f ->
                val ext = f.extension.lowercase(Locale.US)
                if (ext in LYRIC_EXTS && f.length() in 1..512_000) {
                    scannedSidecar++
                    val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        val parsed = parseSidecarContent(ext, raw, "file_$ext")
                        if (parsed != null) {
                            val (a, t) = deriveArtistTitle("", "", f.name)
                            if (t.isNotBlank() && findInCache(context, a, t) == null) {
                                saveToCache(context, a, t, parsed.syncedLrc, parsed.plainText, parsed.source)
                                newlyCached++
                            }
                        }
                    }
                }
            }
        }

        return ExtractStats(
            scannedAudio = scannedAudio,
            scannedSidecar = scannedSidecar,
            newlyCached = newlyCached,
            totalCached = getCachedTrackCount(context)
        )
    }

    private fun extractFromSession(controller: MediaController?): Result? {
        if (controller == null) return null
        val pkg = controller.packageName
        val meta = controller.metadata
        if (meta != null) {
            val keys = meta.keySet().sorted()
            Log.d(TAG, "Session pkg=$pkg metaKeys=${keys.joinToString(",")}")

            val priorityKeys = listOf(
                "android.media.metadata.LYRICS",
                "lyrics",
                "synced_lyrics",
                "unsynced_lyrics",
                "com.google.android.music.LYRICS",
                "com.maxmpz.audioplayer.lyrics",
                "LYRICS",
                "SYNCEDLYRICS",
                "UNSYNCEDLYRICS"
            )
            for (k in priorityKeys) {
                safeString(meta, k)?.takeIf { it.isNotBlank() }?.let {
                    return classify(it, "session_meta")
                }
            }

            // Dynamic scan for any custom key containing lyric/lrc
            for (k in keys) {
                if (k.contains("lyric", ignoreCase = true) || k.endsWith(".lrc", ignoreCase = true)) {
                    val strVal = safeString(meta, k)
                    val longVal = if (strVal == null) runCatching { meta.getLong(k) }.getOrNull() else null
                    Log.d(TAG, "Custom meta key=$k strLen=${strVal?.length} longVal=$longVal preview=${strVal?.take(300)}")
                    strVal?.takeIf { it.isNotBlank() }?.let {
                        return parseCustomLyricPayload(it, "session_custom")
                    }
                }
            }

            // Fallback check for multi-line / timestamped lyrics placed inside description/subtitle/writer
            for (k in listOf(
                MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                MediaMetadata.METADATA_KEY_WRITER,
                MediaMetadata.METADATA_KEY_COMPILATION
            )) {
                val raw = safeString(meta, k)
                if (!raw.isNullOrBlank() && looksLikeLyricsPayload(raw)) {
                    return classify(raw, "session_text")
                }
            }
        }

        inspectBundleForLyrics(controller.extras, "controller_extras")?.let { return it }
        inspectBundleForLyrics(controller.playbackState?.extras, "playback_extras")?.let { return it }
        inspectBundleForLyrics(MediaListenerService.getActiveNotificationExtras(pkg), "notif_extras")?.let {
            return it
        }
        return null
    }

    private fun inspectBundleForLyrics(bundle: Bundle?, sourceTag: String): Result? {
        if (bundle == null) return null
        val keys = runCatching { bundle.keySet().toList() }.getOrElse { emptyList() }
        if (keys.isNotEmpty()) {
            Log.d(TAG, "$sourceTag keys=${keys.joinToString(",")}")
        }
        for (k in keys) {
            val v = runCatching { @Suppress("DEPRECATION") bundle.get(k) }.getOrNull() ?: continue
            if (v is Bundle) {
                inspectBundleForLyrics(v, "$sourceTag.$k")?.let { return it }
            } else if (v is CharSequence) {
                val s = v.toString()
                if (k.contains("lyric", ignoreCase = true) && s.isNotBlank()) {
                    return classify(s, sourceTag)
                }
                if ((k == "android.bigText" || k.contains("text", ignoreCase = true)) &&
                    looksLikeLyricsPayload(s)
                ) {
                    return classify(s, sourceTag)
                }
            } else if (v is Array<*> && k == "android.textLines") {
                val joined = v.mapNotNull { it?.toString() }.joinToString("\n")
                if (looksLikeLyricsPayload(joined)) {
                    return classify(joined, sourceTag)
                }
            }
        }
        return null
    }

    private fun findInCache(context: Context, artist: String, title: String): Result? {
        val dir = File(context.filesDir, "lyrics_cache")
        if (!dir.exists()) return null
        for (k in buildCandidateKeys(artist, title)) {
            val f = File(dir, sha256(k) + ".json")
            if (!f.exists() || !f.isFile) continue
            val obj = runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrNull() ?: continue
            val synced = obj.optString("synced", "")
            val plain = obj.optString("plain", "")
            val source = obj.optString("source", "cache")
            if (synced.isNotBlank() || plain.isNotBlank()) {
                val res = if (synced.trimStart().startsWith("{")) {
                    parseCustomLyricPayload(synced, source)
                } else {
                    classify(synced.ifBlank { plain }, source)
                }
                // Auto-heal older raw-JSON / escaped-\n cache entries & ensure mirrored into NothingMusicLyrics folder
                saveToLyricsFolder(context, artist, title, res.syncedLrc, res.plainText)
                if (synced.trimStart().startsWith("{") || synced.contains("\\n") || plain.contains("\\n")) {
                    saveToCache(context, artist, title, res.syncedLrc, res.plainText, source)
                }
                return res.copy(source = "cache:$source")
            }
        }
        return null
    }

    private fun findViaMediaStore(context: Context, artist: String, title: String): Result? {
        if (!hasAudioReadPermission(context)) return null
        val cleanTitle = cleanTrackName(title)
        val cleanArtist = cleanArtistName(artist)
        if (cleanTitle.length < 2) return null

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA
        )
        data class Candidate(val id: Long, val dataPath: String, val score: Int)
        val candidates = mutableListOf<Candidate>()

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val dispCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

                while (cursor.moveToNext()) {
                    val mTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else ""
                    val mArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else ""
                    val disp = if (dispCol >= 0) cursor.getString(dispCol).orEmpty() else ""
                    val dataPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""

                    val (derivedA, derivedT) = deriveArtistTitle(mArtist, mTitle, disp)
                    val score = scoreMatch(cleanArtist, cleanTitle, derivedA, derivedT, disp)
                    if (score >= 70) {
                        candidates.add(Candidate(cursor.getLong(idCol), dataPath, score))
                    }
                }
            }
        }

        candidates.sortByDescending { it.score }
        for (c in candidates.take(4)) {
            val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.id)
            extractFromUri(context, uri)?.let { return it }
            if (c.dataPath.isNotBlank()) {
                findSiblingSidecar(File(c.dataPath))?.let { return it }
            }
        }
        return null
    }

    private fun findSiblingSidecar(audioFile: File): Result? {
        val parent = audioFile.parentFile ?: return null
        val base = audioFile.nameWithoutExtension
        for (ext in LYRIC_EXTS) {
            val candidate = File(parent, "$base.$ext")
            if (candidate.exists() && candidate.isFile && candidate.canRead() && candidate.length() in 1..512_000) {
                val raw = runCatching { candidate.readText(Charsets.UTF_8) }.getOrNull() ?: continue
                parseSidecarContent(ext, raw, "sibling_$ext")?.let { return it }
            }
        }
        return null
    }

    private fun findSidecarByName(context: Context, artist: String, title: String): Result? {
        val cleanTitle = cleanTrackName(title)
        val cleanArtist = cleanArtistName(artist)
        if (cleanTitle.length < 2) return null

        // Check user-granted SAF directories first
        for (perm in context.contentResolver.persistedUriPermissions) {
            if (!perm.isReadPermission) continue
            var found: Result? = null
            walkSafTree(context, perm.uri, DocumentsContract.getTreeDocumentId(perm.uri), 0) { name, docUri ->
                if (found != null) return@walkSafTree
                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                if (ext !in LYRIC_EXTS) return@walkSafTree
                val (a, t) = deriveArtistTitle("", "", name)
                if (scoreMatch(cleanArtist, cleanTitle, a, t, name) >= 80) {
                    val raw = runCatching {
                        context.contentResolver.openInputStream(docUri)?.use {
                            it.readBytes().takeIf { b -> b.size in 1..512_000 }?.toString(Charsets.UTF_8)
                        }
                    }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        found = parseSidecarContent(ext, raw, "saf_$ext")
                    }
                }
            }
            if (found != null) return found
        }

        // Check readable public folders
        for (dir in candidatePublicDirs()) {
            var found: Result? = null
            walkReadableFiles(dir, 0) { f ->
                if (found != null) return@walkReadableFiles
                val ext = f.extension.lowercase(Locale.US)
                if (ext !in LYRIC_EXTS || f.length() !in 1..512_000) return@walkReadableFiles
                val (a, t) = deriveArtistTitle("", "", f.name)
                if (scoreMatch(cleanArtist, cleanTitle, a, t, f.name) >= 80) {
                    val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        found = parseSidecarContent(ext, raw, "file_$ext")
                    }
                }
            }
            if (found != null) return found
        }
        return null
    }

    private fun extractFromUri(context: Context, uri: Uri): Result? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { rawStream ->
                extractEmbeddedFromStream(rawStream)
            }
        }.getOrNull()
    }

    /**
     * Pure-Kotlin embedded audio tag extractor:
     * - ID3v2 (.mp3/.aac/.wav): USLT, SYLT, TXXX:LYRICS, ULT
     * - MP4/M4A (ftyp): moov/udta/meta/ilst/©lyr
     * - FLAC (fLaC): VORBIS_COMMENT block (LYRICS/SYNCEDLYRICS/UNSYNCEDLYRICS)
     * - Ogg Vorbis/Opus (OggS): Vorbis/Opus comment packet
     */
    fun extractEmbeddedFromStream(input: InputStream): Result? {
        val stream = if (input is BufferedInputStream) input else BufferedInputStream(input, 32768)
        stream.mark(16)
        val head = ByteArray(12)
        val n = readFullyAtMost(stream, head, 12)
        if (n < 4) return null
        stream.reset()

        return when {
            head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                parseId3v2Lyrics(stream)

            n >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() ->
                parseMp4Lyrics(stream)

            head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
                head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte() ->
                parseFlacLyrics(stream)

            head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
                head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte() ->
                parseOggLyrics(stream)

            else -> null
        }
    }

    private fun parseId3v2Lyrics(stream: InputStream): Result? {
        val header = ByteArray(10)
        if (readFullyAtMost(stream, header, 10) < 10) return null
        val major = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = syncSafeInt(header, 6)
        if (tagSize <= 0 || tagSize > 12 * 1024 * 1024) return null

        val rawTag = ByteArray(tagSize)
        val got = readFullyAtMost(stream, rawTag, tagSize)
        if (got < 10) return null

        val globalUnsync = (flags and 0x80) != 0
        val data = if (globalUnsync && major <= 3) undoUnsync(rawTag, got) else rawTag.copyOf(got)

        var pos = 0
        if ((flags and 0x40) != 0 && data.size > 4) {
            val extLen = if (major >= 4) syncSafeInt(data, 0) else bigEndianInt(data, 0)
            pos += if (major >= 4) extLen else (extLen + 4)
        }

        var bestPlain: String? = null
        while (pos < data.size) {
            if (major == 2) {
                if (pos + 6 > data.size) break
                if (data[pos] == 0.toByte()) break
                val id = String(data, pos, 3, Charsets.ISO_8859_1)
                val fSize = ((data[pos + 3].toInt() and 0xFF) shl 16) or
                    ((data[pos + 4].toInt() and 0xFF) shl 8) or
                    (data[pos + 5].toInt() and 0xFF)
                pos += 6
                if (fSize <= 0 || pos + fSize > data.size) break
                if (id == "ULT") {
                    decodeUsltPayload(data, pos, fSize)?.takeIf { it.isNotBlank() }?.let { text ->
                        val c = classify(text, "id3v2_ult")
                        if (c.syncedLrc.isNotBlank()) return c
                        bestPlain = bestPlain ?: text
                    }
                }
                pos += fSize
            } else {
                if (pos + 10 > data.size) break
                if (data[pos] == 0.toByte()) break
                val id = String(data, pos, 4, Charsets.ISO_8859_1)
                val fSize = if (major >= 4) syncSafeInt(data, pos + 4) else bigEndianInt(data, pos + 4)
                val fFlagsLow = data[pos + 9].toInt() and 0xFF
                pos += 10
                if (fSize <= 0 || pos + fSize > data.size) break

                var frameStart = pos
                var frameLen = fSize
                if (major >= 4) {
                    val hasDataLen = (fFlagsLow and 0x01) != 0
                    val isUnsync = (fFlagsLow and 0x02) != 0
                    if (hasDataLen && frameLen > 4) {
                        frameStart += 4
                        frameLen -= 4
                    }
                    if (isUnsync) {
                        val sub = undoUnsync(data.copyOfRange(frameStart, frameStart + frameLen), frameLen)
                        handleId3v34Frame(id, sub, 0, sub.size)?.let { c ->
                            if (c.syncedLrc.isNotBlank()) return c
                            if (bestPlain == null) bestPlain = c.plainText
                        }
                        pos += fSize
                        continue
                    }
                }
                handleId3v34Frame(id, data, frameStart, frameLen)?.let { c ->
                    if (c.syncedLrc.isNotBlank()) return c
                    if (bestPlain == null) bestPlain = c.plainText
                }
                pos += fSize
            }
        }
        return bestPlain?.takeIf { it.isNotBlank() }?.let { classify(it, "id3v2_uslt") }
    }

    private fun handleId3v34Frame(id: String, buf: ByteArray, start: Int, len: Int): Result? {
        return when (id) {
            "SYLT" -> decodeSyltPayload(buf, start, len)?.let { Result(syncedLrc = it, plainText = "", source = "id3v2_sylt") }
            "USLT" -> decodeUsltPayload(buf, start, len)?.let { classify(it, "id3v2_uslt") }
            "TXXX" -> decodeTxxxLyrics(buf, start, len)?.let { classify(it, "id3v2_txxx") }
            else -> null
        }
    }

    private fun decodeUsltPayload(buf: ByteArray, start: Int, len: Int): String? {
        if (len < 5 || start + len > buf.size) return null
        val enc = buf[start].toInt() and 0xFF
        // skip encoding(1) + language(3)
        var p = start + 4
        val end = start + len
        // skip content descriptor up to null terminator (1 byte for single-byte, 2 bytes for UTF-16)
        p = skipId3NullString(buf, p, end, isDoubleByte = (enc == 1 || enc == 2))
        if (p >= end) return null
        return decodeId3String(buf, p, end - p, enc).trim('\u0000', ' ', '\r', '\n')
    }

    private fun decodeTxxxLyrics(buf: ByteArray, start: Int, len: Int): String? {
        if (len < 3 || start + len > buf.size) return null
        val enc = buf[start].toInt() and 0xFF
        val doubleByte = (enc == 1 || enc == 2)
        val descStart = start + 1
        val valStart = skipId3NullString(buf, descStart, start + len, doubleByte)
        val descLen = (valStart - descStart - if (doubleByte) 2 else 1).coerceAtLeast(0)
        val desc = decodeId3String(buf, descStart, descLen, enc).trim().uppercase(Locale.US)
        if (desc !in setOf("LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS", "SYNCED LYRICS", "LRC")) {
            return null
        }
        if (valStart >= start + len) return null
        return decodeId3String(buf, valStart, start + len - valStart, enc).trim('\u0000', ' ', '\r', '\n')
    }

    private fun decodeSyltPayload(buf: ByteArray, start: Int, len: Int): String? {
        if (len < 8 || start + len > buf.size) return null
        val enc = buf[start].toInt() and 0xFF
        val tsFormat = buf[start + 4].toInt() and 0xFF
        val doubleByte = (enc == 1 || enc == 2)
        var p = skipId3NullString(buf, start + 6, start + len, doubleByte)
        val end = start + len
        val out = StringBuilder()
        while (p < end) {
            val lineStart = p
            val afterNull = skipId3NullString(buf, p, end, doubleByte)
            val strLen = (afterNull - lineStart - if (doubleByte) 2 else 1).coerceAtLeast(0)
            if (afterNull + 4 > end) break
            val line = decodeId3String(buf, lineStart, strLen, enc).replace("\r", "").replace("\n", " ").trim()
            val stamp = bigEndianInt(buf, afterNull).toLong() and 0xFFFFFFFFL
            p = afterNull + 4
            if (tsFormat == 2 || tsFormat == 0) {
                if (line.isNotEmpty()) {
                    out.append(formatLrcTimestamp(stamp)).append(line).append('\n')
                }
            }
        }
        return out.toString().takeIf { it.isNotBlank() }
    }

    private fun parseMp4Lyrics(stream: InputStream): Result? {
        val buf = stream.buffered()
        val hdr = ByteArray(8)
        while (readFullyAtMost(buf, hdr, 8) == 8) {
            val size32 = bigEndianInt(hdr, 0).toLong() and 0xFFFFFFFFL
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
            val boxSize: Long
            val headerLen: Long
            if (size32 == 1L) {
                val ext = ByteArray(8)
                if (readFullyAtMost(buf, ext, 8) < 8) break
                boxSize = ((bigEndianInt(ext, 0).toLong() and 0xFFFFFFFFL) shl 32) or
                    (bigEndianInt(ext, 4).toLong() and 0xFFFFFFFFL)
                headerLen = 16L
            } else {
                boxSize = size32
                headerLen = 8L
            }
            if (boxSize < headerLen) break
            val payloadSize = boxSize - headerLen
            if (type == "moov") {
                if (payloadSize > 4 * 1024 * 1024) return null
                val moov = ByteArray(payloadSize.toInt())
                val got = readFullyAtMost(buf, moov, payloadSize.toInt())
                val raw = findMp4LyricAtom(moov, 0, got)
                return raw?.takeIf { it.isNotBlank() }?.let { classify(it, "mp4_lyr") }
            } else {
                if (!skipExactly(buf, payloadSize)) break
            }
        }
        return null
    }

    private fun findMp4LyricAtom(buf: ByteArray, start: Int, end: Int): String? {
        var p = start
        while (p + 8 <= end) {
            val size = bigEndianInt(buf, p)
            if (size < 8 || p + size > end) break
            val b0 = buf[p + 4].toInt() and 0xFF
            val b1 = buf[p + 5].toInt() and 0xFF
            val b2 = buf[p + 6].toInt() and 0xFF
            val b3 = buf[p + 7].toInt() and 0xFF
            val type = String(buf, p + 4, 4, Charsets.ISO_8859_1)

            // ©lyr (0xA9 'l' 'y' 'r')
            if (b0 == 0xA9 && b1 == 'l'.code && b2 == 'y'.code && b3 == 'r'.code) {
                var sub = p + 8
                val boxEnd = p + size
                while (sub + 8 <= boxEnd) {
                    val subSize = bigEndianInt(buf, sub)
                    if (subSize < 16 || sub + subSize > boxEnd) break
                    val subType = String(buf, sub + 4, 4, Charsets.ISO_8859_1)
                    if (subType == "data") {
                        return String(buf, sub + 16, subSize - 16, Charsets.UTF_8).trim()
                    }
                    sub += subSize
                }
            }
            if (type == "udta" || type == "ilst") {
                findMp4LyricAtom(buf, p + 8, p + size)?.let { return it }
            } else if (type == "meta" && p + 12 <= p + size) {
                // FullBox header has 4 extra bytes (version + flags) before child boxes
                findMp4LyricAtom(buf, p + 12, p + size)?.let { return it }
            }
            p += size
        }
        return null
    }

    private fun parseFlacLyrics(stream: InputStream): Result? {
        val sig = ByteArray(4)
        if (readFullyAtMost(stream, sig, 4) < 4) return null
        val hdr = ByteArray(4)
        while (readFullyAtMost(stream, hdr, 4) == 4) {
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val blockType = hdr[0].toInt() and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            if (blockType == 4 && len in 8..(2 * 1024 * 1024)) {
                val block = ByteArray(len)
                val got = readFullyAtMost(stream, block, len)
                return parseVorbisCommentTable(block, 0, got, "flac_vorbis")
            } else {
                if (!skipExactly(stream, len.toLong())) break
            }
            if (isLast) break
        }
        return null
    }

    private fun parseOggLyrics(stream: InputStream): Result? {
        val maxRead = 256 * 1024
        val buf = ByteArray(maxRead)
        val got = readFullyAtMost(stream, buf, maxRead)
        if (got < 32) return null

        val opusSig = "OpusTags".toByteArray(Charsets.US_ASCII)
        val vorbisSig = byteArrayOf(3, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte())

        val opusIdx = indexOfBytes(buf, got, opusSig)
        if (opusIdx >= 0) {
            return parseVorbisCommentTable(buf, opusIdx + opusSig.size, got, "ogg_opus")
        }
        val vorbisIdx = indexOfBytes(buf, got, vorbisSig)
        if (vorbisIdx >= 0) {
            return parseVorbisCommentTable(buf, vorbisIdx + vorbisSig.size, got, "ogg_vorbis")
        }
        return null
    }

    private fun parseVorbisCommentTable(buf: ByteArray, start: Int, end: Int, source: String): Result? {
        var p = start
        if (p + 4 > end) return null
        val vendorLen = littleEndianInt(buf, p)
        p += 4
        if (vendorLen < 0 || p + vendorLen + 4 > end) return null
        p += vendorLen
        val count = littleEndianInt(buf, p).coerceAtMost(2000)
        p += 4
        var synced: String? = null
        var plain: String? = null
        for (i in 0 until count) {
            if (p + 4 > end) break
            val len = littleEndianInt(buf, p)
            p += 4
            if (len < 0 || p + len > end) break
            val entry = String(buf, p, len, Charsets.UTF_8)
            p += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).trim().uppercase(Locale.US)
                val valStr = entry.substring(eq + 1).trim()
                if (valStr.isNotEmpty() && key in setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "LYRIC")) {
                    val c = classify(valStr, source)
                    if (c.syncedLrc.isNotBlank()) synced = synced ?: c.syncedLrc
                    if (c.plainText.isNotBlank()) plain = plain ?: c.plainText
                }
            }
        }
        if (!synced.isNullOrBlank() || !plain.isNullOrBlank()) {
            return Result(syncedLrc = synced.orEmpty(), plainText = plain.orEmpty(), source = source)
        }
        return null
    }

    private fun parseSidecarContent(ext: String, raw: String, source: String): Result? {
        val converted = when (ext) {
            "srt", "vtt" -> srtOrVttToLrc(raw)
            "ttml" -> ttmlToLrc(raw)
            else -> raw
        }
        return converted.takeIf { it.isNotBlank() }?.let { classify(it, source) }
    }

    private fun srtOrVttToLrc(raw: String): String {
        val timeRegex = Regex("(?:(\\d+):)?(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->")
        val out = StringBuilder()
        var currentStamp = ""
        val blockLines = mutableListOf<String>()
        fun flushBlock() {
            if (currentStamp.isNotEmpty() && blockLines.isNotEmpty()) {
                out.append(currentStamp).append(blockLines.joinToString(" ")).append('\n')
            }
            currentStamp = ""
            blockLines.clear()
        }
        for (line in raw.lines()) {
            val t = line.trim()
            if (t.isEmpty()) {
                flushBlock()
                continue
            }
            val m = timeRegex.find(t)
            if (m != null) {
                flushBlock()
                val h = m.groupValues[1].toLongOrNull() ?: 0L
                val min = m.groupValues[2].toLongOrNull() ?: 0L
                val sec = m.groupValues[3].toLongOrNull() ?: 0L
                val ms = m.groupValues[4].toLongOrNull() ?: 0L
                val totalMs = ((h * 60L + min) * 60L + sec) * 1000L + ms
                currentStamp = formatLrcTimestamp(totalMs)
            } else if (currentStamp.isNotEmpty()) {
                blockLines.add(t.replace(Regex("<[^>]+>"), ""))
            }
        }
        flushBlock()
        return out.toString()
    }

    private fun ttmlToLrc(raw: String): String {
        val pRegex = Regex("<p\\b[^>]*begin=\"([^\"]+)\"[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val out = StringBuilder()
        for (m in pRegex.findAll(raw)) {
            val ms = parseTtmlTimeMs(m.groupValues[1]) ?: continue
            val text = m.groupValues[2]
                .replace(Regex("<[^>]+>"), " ")
                .replace("&amp;", "&")
                .replace("&apos;", "'")
                .replace("&quot;", "\"")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isNotEmpty()) {
                out.append(formatLrcTimestamp(ms)).append(text).append('\n')
            }
        }
        return out.toString()
    }

    private fun parseTtmlTimeMs(expr: String): Long? {
        val s = expr.trim()
        if (s.endsWith("s")) {
            val secs = s.removeSuffix("s").toDoubleOrNull() ?: return null
            return (secs * 1000.0).toLong()
        }
        val parts = s.split(":")
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: 0L
                val m = parts[1].toLongOrNull() ?: 0L
                val sec = parts[2].toDoubleOrNull() ?: 0.0
                ((h * 3600L + m * 60L) * 1000L) + (sec * 1000.0).toLong()
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: 0L
                val sec = parts[1].toDoubleOrNull() ?: 0.0
                (m * 60_000L) + (sec * 1000.0).toLong()
            }
            else -> null
        }
    }

    private fun buildCandidateKeys(artist: String, title: String): List<String> {
        val (derivedA, derivedT) = deriveArtistTitle(artist, title, "")
        val a = cleanArtistName(derivedA)
        val t = cleanTrackName(derivedT)
        if (t.isBlank()) return emptyList()

        val out = linkedSetOf<String>()
        if (a.isNotBlank()) {
            out.add("$a|$t")
            val primaryArtist = a.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty()
            if (primaryArtist.isNotBlank() && primaryArtist != a) {
                out.add("$primaryArtist|$t")
            }
        }
        if (t.length >= 3) {
            out.add("|$t")
        }
        return out.toList()
    }

    private fun deriveArtistTitle(rawArtist: String, rawTitle: String, filename: String): Pair<String, String> {
        val baseTitle = if (rawTitle.isNotBlank()) rawTitle else filename.substringBeforeLast('.')
        var artist = rawArtist
        var title = baseTitle

        val lowerArtist = artist.trim().lowercase(Locale.US)
        if (lowerArtist.isBlank() || lowerArtist in PLACEHOLDER_ARTISTS) {
            artist = ""
        }
        // Parse "Artist - Song Name" from YouTube/downloaded filenames when artist missing
        if (artist.isBlank() && title.contains(" - ")) {
            val parts = title.split(" - ", limit = 2)
            if (parts[0].trim().length in 2..40 && parts[1].trim().length >= 2) {
                artist = parts[0].trim()
                title = parts[1].trim()
            }
        }
        return artist to title
    }

    private fun scoreMatch(
        targetArtist: String,
        targetTitle: String,
        candArtist: String,
        candTitle: String,
        rawDisplayName: String
    ): Int {
        val nt = cleanTrackName(targetTitle)
        val ct = cleanTrackName(candTitle)
        val na = cleanArtistName(targetArtist)
        val ca = cleanArtistName(candArtist)
        val nd = cleanTrackName(rawDisplayName.substringBeforeLast('.'))

        if (nt.isBlank()) return 0
        var score = when {
            ct == nt -> 85
            nd == nt -> 82
            nt.length >= 4 && ct.contains(nt) -> 72
            nt.length >= 4 && nd.contains(nt) -> 70
            ct.length >= 4 && nt.contains(ct) -> 65
            else -> 0
        }
        if (score == 0) return 0
        if (na.isNotBlank() && ca.isNotBlank()) {
            val firstTargetA = na.split(",", "&").first().trim()
            val firstCandA = ca.split(",", "&").first().trim()
            if (ca == na || firstCandA == firstTargetA || ca.contains(firstTargetA) || na.contains(firstCandA)) {
                score += 15
            }
        } else if (na.isNotBlank() && nd.contains(na)) {
            score += 10
        }
        return score
    }

    private fun cleanTrackName(input: String): String {
        return input.lowercase(Locale.US)
            .replace(Regex("_[0-9]{9,15}$"), "")
            .replace(Regex("\\s*\\((?:official\\s*)?(?:music\\s*)?(?:lyric|lyrics|audio|video|hd|4k|hq)[^)]*\\)"), " ")
            .replace(Regex("\\s*\\[(?:official\\s*)?(?:lyric|lyrics|audio|video|release|ost)[^]]*]"), " ")
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun cleanArtistName(input: String): String {
        val low = input.trim().lowercase(Locale.US)
        if (low in PLACEHOLDER_ARTISTS) return ""
        return low.replace(Regex("[^\\p{L}\\p{N}\\s,&-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun parseCustomLyricPayload(raw: String, source: String): Result {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            runCatching {
                val obj = JSONObject(trimmed)
                val synced = listOf("syncedLyrics", "synced", "lrc", "syncLyrics")
                    .firstNotNullOfOrNull { k -> obj.optString(k, "").takeIf { it.isNotBlank() } }
                if (!synced.isNullOrBlank()) return classify(synced, source)
                val plain = listOf("plainLyrics", "plain", "lyrics", "text", "lyric")
                    .firstNotNullOfOrNull { k -> obj.optString(k, "").takeIf { it.isNotBlank() } }
                if (!plain.isNullOrBlank()) return classify(plain, source)
            }
        }
        return classify(raw, source)
    }

    private fun classify(raw: String, source: String = "local"): Result {
        val cleaned = normalizeLyricText(raw)
        val hasTimestamps = Regex("\\[\\d+:\\d+").containsMatchIn(cleaned)
        return if (hasTimestamps) {
            Result(syncedLrc = cleaned, plainText = "", source = source)
        } else {
            Result(syncedLrc = "", plainText = cleaned.trim(), source = source)
        }
    }

    fun normalizeLyricText(raw: String): String {
        var text = raw
            .replace("\\r\\n", "\n")
            .replace("\\n", "\n")
            .replace("\\r", "\n")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\\t", " ")
            .replace("\\/", "/")
            .replace("<br>", "\n", ignoreCase = true)
            .replace("<br/>", "\n", ignoreCase = true)
            .replace("<br />", "\n", ignoreCase = true)
            .replace("&amp;", "&")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace(Regex("<\\d+:\\d+(?:[.:]\\d+)?>"), "")
            .replace(Regex("</?(?:p|div|span|i|b|u|em|strong|ruby|rt|rp)[^>]*>", RegexOption.IGNORE_CASE), "")

        // Heal common Echo/TTML syllable-join splits while preserving initial capitalization
        for ((pattern, merged) in SYLLABLE_REPAIRS) {
            text = pattern.replace(text) { m ->
                val firstChar = m.value.firstOrNull()
                if (firstChar != null && firstChar.isUpperCase()) {
                    merged.replaceFirstChar { it.uppercaseChar() }
                } else {
                    merged
                }
            }
        }
        return text
    }

    private val SYLLABLE_REPAIRS: List<Pair<Regex, String>> = listOf(
        Regex("\\bdev\\s+il\\b", RegexOption.IGNORE_CASE) to "devil",
        Regex("\\bsur\\s+prise\\b", RegexOption.IGNORE_CASE) to "surprise",
        Regex("\\bsur\\s+prised\\b", RegexOption.IGNORE_CASE) to "surprised",
        Regex("\\bpossibi\\s+lities\\b", RegexOption.IGNORE_CASE) to "possibilities",
        Regex("\\bpossibi\\s+lity\\b", RegexOption.IGNORE_CASE) to "possibility",
        Regex("\\bwan\\s+na\\b", RegexOption.IGNORE_CASE) to "wanna",
        Regex("\\bgon\\s+na\\b", RegexOption.IGNORE_CASE) to "gonna",
        Regex("\\bgot\\s+ta\\b", RegexOption.IGNORE_CASE) to "gotta",
        Regex("\\bbe\\s+cause\\b", RegexOption.IGNORE_CASE) to "because",
        Regex("\\bev\\s+er\\b", RegexOption.IGNORE_CASE) to "ever",
        Regex("\\bev\\s+ery\\b", RegexOption.IGNORE_CASE) to "every",
        Regex("\\bnev\\s+er\\b", RegexOption.IGNORE_CASE) to "never",
        Regex("\\bforev\\s+er\\b", RegexOption.IGNORE_CASE) to "forever",
        Regex("\\btogeth\\s+er\\b", RegexOption.IGNORE_CASE) to "together",
        Regex("\\bremem\\s+ber\\b", RegexOption.IGNORE_CASE) to "remember",
        Regex("\\bsome\\s+thing\\b", RegexOption.IGNORE_CASE) to "something",
        Regex("\\bany\\s+thing\\b", RegexOption.IGNORE_CASE) to "anything",
        Regex("\\bevery\\s+thing\\b", RegexOption.IGNORE_CASE) to "everything",
        Regex("\\bno\\s+thing\\b", RegexOption.IGNORE_CASE) to "nothing",
        Regex("\\bbeautif\\s+ul\\b", RegexOption.IGNORE_CASE) to "beautiful"
    )

    private fun looksLikeLyricsPayload(raw: String): Boolean {
        if (Regex("\\[\\d+:\\d+").containsMatchIn(raw)) return true
        val lines = raw.lines().count { it.trim().length >= 3 }
        return lines >= 4 && raw.length >= 60
    }

    private fun candidatePublicDirs(): List<File> {
        val ext = Environment.getExternalStorageDirectory()
        return listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            File(ext, "Lyrics"),
            File(ext, "Music/Lyrics"),
            File(ext, "Download/MusicDownload"),
            File(ext, "EchoMusic"),
            File(ext, "EchoMusic/Lyrics"),
            File(ext, "Echo")
        ).distinct()
    }

    private fun walkReadableFiles(dir: File, depth: Int, onFile: (File) -> Unit) {
        if (depth > 3 || !dir.exists() || !dir.isDirectory || !dir.canRead()) return
        val children = dir.listFiles() ?: return
        for (c in children) {
            if (c.isFile && c.canRead()) {
                onFile(c)
            } else if (c.isDirectory && !c.name.startsWith(".")) {
                walkReadableFiles(c, depth + 1, onFile)
            }
        }
    }

    private fun walkSafTree(
        context: Context,
        treeUri: Uri,
        docId: String,
        depth: Int,
        onDoc: (String, Uri) -> Unit
    ) {
        if (depth > 4) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (c.moveToNext()) {
                    val childId = c.getString(idIdx)
                    val name = c.getString(nameIdx).orEmpty()
                    val mime = c.getString(mimeIdx).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walkSafTree(context, treeUri, childId, depth + 1, onDoc)
                    } else {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        onDoc(name, docUri)
                    }
                }
            }
        }
    }

    private fun safeString(meta: MediaMetadata, key: String): String? {
        return try {
            meta.getString(key) ?: meta.getText(key)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun formatLrcTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val min = clamped / 60_000L
        val sec = (clamped % 60_000L) / 1000L
        val cs = (clamped % 1000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", min, sec, cs)
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun readFullyAtMost(stream: InputStream, buf: ByteArray, len: Int): Int {
        var offset = 0
        while (offset < len) {
            val r = stream.read(buf, offset, len - offset)
            if (r <= 0) break
            offset += r
        }
        return offset
    }

    private fun skipExactly(stream: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val read = stream.read(scratch, 0, remaining.coerceAtMost(scratch.size.toLong()).toInt())
                if (read < 0) return false
                remaining -= read
            }
        }
        return true
    }

    private fun bigEndianInt(b: ByteArray, off: Int): Int {
        return ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)
    }

    private fun littleEndianInt(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
    }

    private fun syncSafeInt(b: ByteArray, off: Int): Int {
        return ((b[off].toInt() and 0x7F) shl 21) or
            ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or
            (b[off + 3].toInt() and 0x7F)
    }

    private fun undoUnsync(src: ByteArray, len: Int): ByteArray {
        val out = ByteArrayOutputStream(len)
        var i = 0
        while (i < len) {
            out.write(src[i].toInt())
            if (src[i] == 0xFF.toByte() && i + 1 < len && src[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.toByteArray()
    }

    private fun skipId3NullString(buf: ByteArray, start: Int, end: Int, isDoubleByte: Boolean): Int {
        var p = start
        if (isDoubleByte) {
            while (p + 1 < end) {
                if (buf[p] == 0.toByte() && buf[p + 1] == 0.toByte()) return p + 2
                p += 2
            }
            return end
        }
        while (p < end) {
            if (buf[p] == 0.toByte()) return p + 1
            p++
        }
        return end
    }

    private fun decodeId3String(buf: ByteArray, start: Int, len: Int, enc: Int): String {
        if (len <= 0 || start + len > buf.size) return ""
        return when (enc) {
            0 -> String(buf, start, len, Charsets.ISO_8859_1)
            1 -> String(buf, start, len, Charset.forName("UTF-16"))
            2 -> String(buf, start, len, Charsets.UTF_16BE)
            3 -> String(buf, start, len, Charsets.UTF_8)
            else -> String(buf, start, len, Charsets.UTF_8)
        }
    }

    private fun indexOfBytes(haystack: ByteArray, limit: Int, needle: ByteArray): Int {
        if (needle.isEmpty() || limit < needle.size) return -1
        outer@ for (i in 0..(limit - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private val LYRIC_EXTS = setOf("lrc", "srt", "vtt", "ttml", "txt")
    private val PLACEHOLDER_ARTISTS = setOf("<unknown>", "unknown", "unknown artist", "equilibrium music")
}
