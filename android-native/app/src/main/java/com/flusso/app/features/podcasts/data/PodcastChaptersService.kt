package com.flusso.app.features.podcasts.data

import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object PodcastChaptersService {
    private val TIMESTAMP_LINE_REGEX = Regex(
        """^\s*(?:[-*•]\s*)?[\[\(]?((?:\d{1,2}:)?\d{1,2}:\d{2})[\]\)]?\s*(?:[-–—:|]\s*)?(.{2,140}?)\s*$"""
    )

    fun formatTimecode(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val h = safe / 3600
        val m = (safe % 3600) / 60
        val s = safe % 60
        return if (h > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", m, s)
        }
    }

    fun parseTimecodeToSeconds(raw: String?): Int? {
        val cleaned = raw?.trim()?.replace(',', '.') ?: return null
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split(":").map { p ->
            p.trim().toDoubleOrNull() ?: return null
        }
        val total = when (parts.size) {
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            2 -> parts[0] * 60.0 + parts[1]
            1 -> parts[0]
            else -> return null
        }
        return if (total.isFinite() && total >= 0.0) total.toInt() else null
    }

    fun parseChaptersFromShowNotes(htmlOrText: String?, durationSec: Int?): List<PodcastChapter> {
        if (htmlOrText.isNullOrBlank()) return emptyList()
        val normalized = htmlOrText
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|li|div|h[1-6])>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace(Regex("(&#8211;|&ndash;|&#8212;|&mdash;)"), "-")

        val parsed = ArrayList<PodcastChapter>()
        val seen = HashSet<Int>()
        for (line in normalized.lineSequence()) {
            val match = TIMESTAMP_LINE_REGEX.matchEntire(line) ?: continue
            val start = parseTimecodeToSeconds(match.groupValues[1]) ?: continue
            val title = match.groupValues[2].replace(Regex("\\s+"), " ").trim()
            if (title.isEmpty()) continue
            if (durationSec != null && durationSec > 0 && start > durationSec + 5) continue
            if (!seen.add(start)) continue
            parsed.add(PodcastChapter(startTimeSec = start, title = title))
        }
        if (parsed.size < 2) return emptyList()
        return parsed.sortedBy { it.startTimeSec }
    }

    fun stripChapterLinesFromShowNotes(
        htmlOrText: String?,
        chapters: List<PodcastChapter>
    ): String {
        if (htmlOrText.isNullOrBlank() || chapters.isEmpty()) return htmlOrText.orEmpty()
        val chapterStarts = chapters.map { it.startTimeSec }.toSet()

        val chapterHeadingRe = Regex(
            """(?i)^\s*(?:capitoli|chapters?|timestamps?|indice(?:\s+dei\s+capitoli)?|scaletta|chapter\s+list)\s*[:\-–—]?\s*$"""
        )
        var strippedAnyChapterLine = false

        fun shouldStrip(rawLine: String): Boolean {
            val plain = rawLine
                .replace(Regex("<[^>]+>"), " ")
                .replace("&nbsp;", " ", ignoreCase = true)
                .replace(Regex("\\s+"), " ")
                .trim()
            if (plain.isEmpty()) return false
            val match = TIMESTAMP_LINE_REGEX.matchEntire(plain) ?: return false
            val sec = parseTimecodeToSeconds(match.groupValues[1]) ?: return false
            if (sec in chapterStarts || (plain.length <= 160 && plain.contains(' '))) {
                strippedAnyChapterLine = true
                return true
            }
            return false
        }

        var cleaned = htmlOrText
            .replace(Regex("(?is)<li\\b[^>]*>(.*?)</li>")) { mr ->
                if (shouldStrip(mr.groupValues[1])) "" else mr.value
            }
            .replace(Regex("(?is)<(ul|ol)\\b[^>]*>\\s*</\\1>"), "")
            .replace(Regex("(?is)<p\\b[^>]*>(.*?)</p>")) { mr ->
                val parts = mr.groupValues[1].split(Regex("(?i)<br\\s*/?>"))
                val kept = parts.filter { !shouldStrip(it) }.map { it.trim() }.filter { it.isNotEmpty() }
                if (kept.size == parts.size) {
                    mr.value
                } else {
                    val joined = kept.joinToString("<br>")
                    val plainCheck = joined.replace(Regex("<[^>]+>"), " ").trim()
                    if (plainCheck.isEmpty()) "" else "<p>$joined</p>"
                }
            }
            .split(Regex("(?i)<br\\s*/?>|\\r?\\n"))
            .filter { !shouldStrip(it) }
            .joinToString("<br>")

        if (strippedAnyChapterLine) {
            cleaned = cleaned
                .replace(Regex("(?is)<(h[1-6]|p|div|strong|b)\\b[^>]*>(.*?)</\\1>")) { mr ->
                    val plain = mr.groupValues[2].replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ", ignoreCase = true).trim()
                    if (chapterHeadingRe.matches(plain)) "" else mr.value
                }
                .split(Regex("(?i)<br\\s*/?>|\\r?\\n"))
                .filter { line ->
                    val plain = line.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ", ignoreCase = true).trim()
                    !chapterHeadingRe.matches(plain)
                }
                .joinToString("<br>")
        }

        return cleaned
            .replace(Regex("(?i)(?:<br\\s*/?>\\s*){3,}"), "<br><br>")
            .replace(Regex("(?i)^(?:\\s*<br\\s*/?>)+|(?:\\s*<br\\s*/?>)+$"), "")
            .trim()
    }

    fun serialize(chapters: List<PodcastChapter>): String {
        val arr = JSONArray()
        for (ch in chapters.sortedBy { it.startTimeSec }) {
            val obj = JSONObject()
                .put("startTime", ch.startTimeSec)
                .put("title", ch.title)
            if (!ch.url.isNullOrBlank()) obj.put("url", ch.url)
            if (!ch.imageUrl.isNullOrBlank()) obj.put("img", ch.imageUrl)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun deserialize(json: String?): List<PodcastChapter> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            val out = ArrayList<PodcastChapter>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val start = obj.optDouble("startTime", Double.NaN)
                val title = obj.optString("title").trim()
                if (!start.isFinite() || start < 0.0 || title.isEmpty()) continue
                val url = obj.optString("url").trim().takeIf { it.startsWith("http", true) }
                val img = obj.optString("img").trim().takeIf { it.startsWith("http", true) }
                out.add(
                    PodcastChapter(
                        startTimeSec = start.toInt(),
                        title = title,
                        url = url,
                        imageUrl = img
                    )
                )
            }
            out.sortedBy { it.startTimeSec }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchChaptersJson(chaptersUrl: String): List<PodcastChapter> = withContext(Dispatchers.IO) {
        if (!chaptersUrl.startsWith("http", true)) return@withContext emptyList()
        runCatching {
            val req = Request.Builder()
                .url(chaptersUrl)
                .header("Accept", "application/json+chapters, application/json, text/plain;q=0.5")
                .header("User-Agent", "Flusso2/1.2 (Android Podcast Chapters)")
                .build()
            FlussoHttpClient.okHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("chapters") ?: return@withContext emptyList()
                val out = ArrayList<PodcastChapter>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val start = obj.optDouble("startTime", Double.NaN)
                    val title = obj.optString("title").trim()
                    if (!start.isFinite() || start < 0.0 || title.isEmpty()) continue
                    val url = obj.optString("url").trim().takeIf { it.startsWith("http", true) }
                    val img = obj.optString("img").trim().takeIf { it.startsWith("http", true) }
                    out.add(
                        PodcastChapter(
                            startTimeSec = start.toInt(),
                            title = title,
                            url = url,
                            imageUrl = img
                        )
                    )
                }
                out.sortedBy { it.startTimeSec }
            }
        }.getOrDefault(emptyList())
    }
}
