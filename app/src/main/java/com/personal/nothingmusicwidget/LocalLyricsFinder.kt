package com.personal.nothingmusicwidget

import android.media.MediaMetadata
import android.media.session.MediaController
import android.os.Environment
import java.io.File

/**
 * Searches on-device sources for lyrics without using any network/Wi-Fi data:
 * 1) Active MediaController metadata / session extras
 * 2) Readable .lrc / .txt lyric files in common device folders (Music, Lyrics, Download)
 */
object LocalLyricsFinder {

    data class Result(val syncedLrc: String, val plainText: String)

    fun find(controller: MediaController?, artist: String, title: String): Result? {
        // 1. Check MediaMetadata & Bundle extras supplied directly by the playing music app
        val meta = controller?.metadata
        if (meta != null) {
            val candidateKeys = listOf(
                "android.media.metadata.LYRICS",
                "lyrics",
                "synced_lyrics",
                "com.google.android.music.LYRICS"
            )
            for (k in candidateKeys) {
                val raw = try {
                    meta.getString(k)
                } catch (_: Exception) {
                    null
                }
                if (!raw.isNullOrBlank()) {
                    return classify(raw)
                }
            }
            val dispSub = try {
                meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            } catch (_: Exception) {
                null
            }
            if (!dispSub.isNullOrBlank() && dispSub.contains("[0")) {
                return classify(dispSub)
            }
        }

        val extras = try {
            controller?.extras
        } catch (_: Exception) {
            null
        }
        if (extras != null) {
            for (k in listOf("lyrics", "synced_lyrics", "lrc")) {
                val raw = extras.getString(k)
                if (!raw.isNullOrBlank()) {
                    return classify(raw)
                }
            }
        }

        // 2. Scan readable .lrc / .txt files in standard public storage folders
        val cleanTitle = normalize(title)
        val cleanArtist = normalize(artist)
        if (cleanTitle.isEmpty()) return null

        val dirs = linkedSetOf<File>().apply {
            val ext = Environment.getExternalStorageDirectory()
            add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC))
            add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
            add(File(ext, "Lyrics"))
            add(File(ext, "Music/Lyrics"))
            add(File(ext, "EchoMusic"))
            add(File(ext, "EchoMusic/Lyrics"))
        }

        val exactTargets = buildSet {
            add(cleanTitle)
            if (cleanArtist.isNotEmpty()) {
                add("$cleanArtist - $cleanTitle")
                add("$cleanTitle - $cleanArtist")
                add("${cleanArtist}_$cleanTitle")
            }
        }

        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) continue
            val files = dir.listFiles() ?: continue
            // Direct filename match first
            for (f in files) {
                if (!f.isFile || !f.canRead()) continue
                val ext = f.extension.lowercase()
                if (ext != "lrc" && ext != "txt") continue
                val stem = normalize(f.nameWithoutExtension)
                if (stem in exactTargets || (cleanTitle.length >= 4 && stem.contains(cleanTitle))) {
                    val raw = try {
                        f.takeIf { it.length() in 1..256_000 }?.readText()
                    } catch (_: Exception) {
                        null
                    }
                    if (!raw.isNullOrBlank()) {
                        return classify(raw)
                    }
                }
            }
        }
        return null
    }

    private fun classify(raw: String): Result {
        val hasTimestamps = Regex("\\[\\d+:\\d+").containsMatchIn(raw)
        return if (hasTimestamps) {
            Result(syncedLrc = raw, plainText = "")
        } else {
            Result(syncedLrc = "", plainText = raw.trim())
        }
    }

    private fun normalize(input: String): String {
        return input.lowercase()
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("[^a-z0-9\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
