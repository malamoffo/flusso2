package com.flusso.app.features.podcasts.playback

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.repository.ArticleContentRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jsoup.Jsoup
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Synthesizes unread RSS articles into cached, seekable RIFF/WAVE files via Android's
 * system [TextToSpeech] engine so they play natively through ExoPlayer on Android Auto
 * with full seekbar, speed control, call auto-resume, and +/-15s steering-wheel skips.
 */
object ArticleTtsAudioHelper {
    private const val CACHE_DIR_NAME = "article_tts"
    private const val MAX_CACHED_FILES = 12
    private const val MAX_CACHE_AGE_MS = 24L * 60L * 60L * 1000L
    private const val MAX_ARTICLE_CHARS = 40_000
    private const val DEFAULT_MAX_CHUNK_CHARS = 3_200
    private const val INIT_TIMEOUT_MS = 12_000L
    private const val CHUNK_TIMEOUT_MS = 45_000L
    private const val COPY_BUFFER_BYTES = 16 * 1024

    private val urlRegex = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("""\s+""")
    private val wordRegex = Regex("""[\p{L}']+""")
    private val markdownDecorRegex = Regex("""[*_~`#>]+""")

    private val italianStopwords = setOf(
        "il", "lo", "la", "gli", "le", "di", "del", "della", "dei", "degli", "delle",
        "che", "non", "per", "con", "sono", "una", "uno", "sul", "sulla", "nel", "nella",
        "anche", "come", "più", "però", "questo", "questa", "questi", "queste", "alla", "dalla",
        "stato", "stata", "essere", "hanno", "aveva", "dopo", "prima", "molto", "tutto", "tutti"
    )
    private val englishStopwords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
        "have", "has", "had", "not", "but", "you", "your", "his", "her", "they",
        "their", "about", "into", "when", "what", "which", "will", "would", "could", "there"
    )

    private val articleLocks = ConcurrentHashMap<String, Mutex>()

    private data class WavChunkInfo(
        val fmtBytes: ByteArray,
        val byteRate: Int,
        val audioFormat: Int,
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataSize: Long
    )

    fun getCachedAudioFile(context: Context, articleId: String): File? {
        val file = cacheFileForId(context.applicationContext, articleId)
        return if (file.exists() && file.length() > 44L) file else null
    }

    fun getWavDurationMs(file: File): Long? {
        return runCatching {
            val info = parseWavInfo(file) ?: return null
            if (info.byteRate <= 0 || info.dataSize <= 0L) return null
            (info.dataSize * 1000L) / info.byteRate.toLong()
        }.getOrNull()
    }

    suspend fun synthesizeArticleWav(
        context: Context,
        article: ArticleEntity,
        feedTitle: String
    ): File {
        val appCtx = context.applicationContext
        val lock = articleLocks.getOrPut(article.id) { Mutex() }
        return lock.withLock {
            val target = cacheFileForId(appCtx, article.id)
            if (target.exists() && target.length() > 44L) {
                target.setLastModified(System.currentTimeMillis())
                pruneCache(appCtx, keepFileName = target.name)
                return@withLock target
            }

            val spokenText = withContext(Dispatchers.IO) {
                buildSpokenText(appCtx, article, feedTitle)
            }
            if (spokenText.isBlank()) {
                throw IOException("Contenuto dell'articolo non disponibile")
            }

            val cacheDir = ensureCacheDir(appCtx)
            val hash = sha256Hex(article.id)
            val tempChunks = mutableListOf<File>()
            val mergedTmp = File(cacheDir, "$hash.wav.tmp")

            var tts: TextToSpeech? = null
            try {
                val initResult = CompletableDeferred<Int>()
                // TextToSpeech must be created on a thread with a Looper.
                tts = withContext(Dispatchers.Main.immediate) {
                    TextToSpeech(appCtx) { status ->
                        initResult.complete(status)
                    }
                }
                val status = withTimeout(INIT_TIMEOUT_MS) { initResult.await() }
                if (status != TextToSpeech.SUCCESS) {
                    throw IOException("Motore di sintesi vocale non disponibile")
                }

                val activeTts = tts
                val chosenLocale = selectBestLocale(activeTts, spokenText)
                if (chosenLocale != null) {
                    runCatching { activeTts.setLanguage(chosenLocale) }
                }

                val maxChunkLen = minOf(
                    DEFAULT_MAX_CHUNK_CHARS,
                    (TextToSpeech.getMaxSpeechInputLength() - 100).coerceAtLeast(400)
                )
                val chunks = splitIntoChunks(spokenText, maxChunkLen)
                if (chunks.isEmpty()) {
                    throw IOException("Nessun testo da leggere per questo articolo")
                }

                val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
                activeTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId != null) {
                            pending.remove(utteranceId)?.complete(Unit)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId != null) {
                            pending.remove(utteranceId)?.completeExceptionally(
                                IOException("Errore durante la sintesi vocale")
                            )
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId != null) {
                            pending.remove(utteranceId)?.completeExceptionally(
                                IOException("Errore sintesi vocale (codice $errorCode)")
                            )
                        }
                    }
                })

                withContext(Dispatchers.IO) {
                    for ((idx, chunk) in chunks.withIndex()) {
                        val utteranceId = "${hash}_$idx"
                        val chunkFile = File(cacheDir, "${utteranceId}.chunk.wav")
                        tempChunks.add(chunkFile)
                        val done = CompletableDeferred<Unit>()
                        pending[utteranceId] = done

                        val enqueueResult = activeTts.synthesizeToFile(
                            chunk,
                            Bundle(),
                            chunkFile,
                            utteranceId
                        )
                        if (enqueueResult != TextToSpeech.SUCCESS) {
                            pending.remove(utteranceId)
                            throw IOException("Impossibile avviare la sintesi vocale")
                        }

                        withTimeout(CHUNK_TIMEOUT_MS) { done.await() }
                        if (!chunkFile.exists() || chunkFile.length() <= 44L) {
                            throw IOException("File audio generato non valido")
                        }
                    }

                    mergeWavFiles(tempChunks, mergedTmp)
                    if (!mergedTmp.exists() || mergedTmp.length() <= 44L) {
                        throw IOException("Impossibile creare il file audio dell'articolo")
                    }
                    if (target.exists()) target.delete()
                    if (!mergedTmp.renameTo(target)) {
                        mergedTmp.copyTo(target, overwrite = true)
                        mergedTmp.delete()
                    }
                    target.setLastModified(System.currentTimeMillis())
                    pruneCache(appCtx, keepFileName = target.name)
                }

                target
            } finally {
                if (tts != null) {
                    runCatching {
                        tts.stop()
                        tts.shutdown()
                    }
                }
                tempChunks.forEach { file ->
                    runCatching { if (file.exists()) file.delete() }
                }
                runCatching { if (mergedTmp.exists()) mergedTmp.delete() }
            }
        }
    }

    private suspend fun buildSpokenText(
        context: Context,
        article: ArticleEntity,
        feedTitle: String
    ): String {
        val db = FlussoDatabase.getInstance(context)
        val contentRepo = ArticleContentRepository(db)
        val fullContent = runCatching {
            contentRepo.getOrFetchArticleContent(article)
        }.getOrNull()

        val rawBody = when {
            !fullContent?.textContent.isNullOrBlank() -> fullContent!!.textContent
            !fullContent?.contentHtml.isNullOrBlank() -> fullContent!!.contentHtml
            !article.contentSnippet.isNullOrBlank() -> article.contentSnippet!!
            !article.content.isNullOrBlank() -> article.content!!
            else -> ""
        }

        val cleanTitle = cleanPlainText(article.title)
        val cleanFeed = cleanPlainText(feedTitle)
        val cleanBody = cleanPlainText(rawBody)

        val header = buildString {
            if (cleanTitle.isNotEmpty()) {
                append(cleanTitle.trimEnd('.'))
                append(". ")
            }
            if (cleanFeed.isNotEmpty()) {
                append("Da ")
                append(cleanFeed.trimEnd('.'))
                append(". ")
            }
        }

        val combined = (header + cleanBody).trim()
        return if (combined.length > MAX_ARTICLE_CHARS) {
            combined.substring(0, MAX_ARTICLE_CHARS).substringBeforeLast(' ').trim()
        } else {
            combined
        }
    }

    private fun cleanPlainText(raw: String): String {
        if (raw.isBlank()) return ""
        val decoded = runCatching { Jsoup.parse(raw).text() }.getOrDefault(raw)
        return decoded
            .replace(urlRegex, " ")
            .replace(markdownDecorRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    private fun selectBestLocale(tts: TextToSpeech, text: String): Locale? {
        val detected = detectPreferredLocale(text)
        val candidates = listOf(detected, Locale.ITALIAN, Locale.ENGLISH, Locale.getDefault())
            .distinctBy { "${it.language}-${it.country}" }
        for (locale in candidates) {
            val availability = runCatching { tts.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (availability >= TextToSpeech.LANG_AVAILABLE) {
                return locale
            }
        }
        return runCatching { tts.defaultVoice?.locale }.getOrNull()
    }

    private fun detectPreferredLocale(text: String): Locale {
        val sample = if (text.length > 1500) text.substring(0, 1500) else text
        var itScore = 0
        var enScore = 0
        for (match in wordRegex.findAll(sample)) {
            val word = match.value.lowercase(Locale.ROOT)
            if (word in italianStopwords) itScore++
            if (word in englishStopwords) enScore++
        }
        return when {
            itScore > enScore -> Locale.ITALIAN
            enScore > itScore -> Locale.ENGLISH
            else -> Locale.getDefault()
        }
    }

    private fun splitIntoChunks(text: String, maxLen: Int): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.length <= maxLen) return listOf(trimmed)

        val chunks = mutableListOf<String>()
        var start = 0
        val total = trimmed.length
        while (start < total) {
            var end = (start + maxLen).coerceAtMost(total)
            if (end < total) {
                val sentenceCut = findLastSentenceBreak(trimmed, start, end)
                if (sentenceCut > start + (maxLen / 3)) {
                    end = sentenceCut
                } else {
                    val spaceCut = trimmed.lastIndexOf(' ', end)
                    if (spaceCut > start + (maxLen / 4)) {
                        end = spaceCut
                    }
                }
            }
            val piece = trimmed.substring(start, end).trim()
            if (piece.isNotEmpty()) {
                chunks.add(piece)
            }
            start = end
            while (start < total && trimmed[start].isWhitespace()) start++
        }
        return chunks
    }

    private fun findLastSentenceBreak(text: String, start: Int, end: Int): Int {
        for (i in (end - 1) downTo start) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?' || c == ';' || c == '\n') {
                if (i + 1 >= text.length || text[i + 1].isWhitespace()) {
                    return i + 1
                }
            }
        }
        return -1
    }

    private fun parseWavInfo(file: File): WavChunkInfo? {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 44L) return null

            val header = ByteArray(12)
            raf.readFully(header)
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val wave = String(header, 8, 4, Charsets.US_ASCII)
            if (riff != "RIFF" || wave != "WAVE") return null

            var fmtBytes: ByteArray? = null
            var audioFormat = 0
            var channels = 0
            var sampleRate = 0
            var byteRate = 0
            var bitsPerSample = 0
            var dataOffset = -1L
            var dataSize = -1L

            var offset = 12L
            val chunkHeader = ByteArray(8)
            while (offset + 8L <= fileLen) {
                raf.seek(offset)
                raf.readFully(chunkHeader)
                val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .int
                    .toLong() and 0xFFFF_FFFFL

                val payloadStart = offset + 8L
                if (payloadStart > fileLen) break
                val clampedSize = chunkSize.coerceAtMost(fileLen - payloadStart)

                when (chunkId) {
                    "fmt " -> {
                        if (clampedSize >= 16L) {
                            val bytes = ByteArray(clampedSize.toInt())
                            raf.seek(payloadStart)
                            raf.readFully(bytes)
                            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                            audioFormat = bb.getShort(0).toInt() and 0xFFFF
                            channels = bb.getShort(2).toInt() and 0xFFFF
                            sampleRate = bb.getInt(4)
                            byteRate = bb.getInt(8)
                            bitsPerSample = bb.getShort(14).toInt() and 0xFFFF
                            fmtBytes = bytes
                        }
                    }
                    "data" -> {
                        dataOffset = payloadStart
                        dataSize = clampedSize
                    }
                }

                if (fmtBytes != null && dataOffset >= 0L) {
                    break
                }
                val padded = chunkSize + (chunkSize and 1L)
                offset = payloadStart + padded
            }

            val resolvedFmt = fmtBytes ?: return null
            if (dataOffset < 0L || dataSize <= 0L) return null
            return WavChunkInfo(
                fmtBytes = resolvedFmt,
                byteRate = byteRate,
                audioFormat = audioFormat,
                channels = channels,
                sampleRate = sampleRate,
                bitsPerSample = bitsPerSample,
                dataOffset = dataOffset,
                dataSize = dataSize
            )
        }
    }

    private fun mergeWavFiles(sources: List<File>, output: File) {
        if (sources.isEmpty()) throw IOException("Nessun frammento audio da unire")

        val infos = sources.map { src ->
            src to (parseWavInfo(src) ?: throw IOException("Intestazione WAV non valida"))
        }

        val firstFmt = infos.first().second
        val compatibleInfos = infos.filter { (_, info) ->
            info.audioFormat == firstFmt.audioFormat &&
                info.channels == firstFmt.channels &&
                info.sampleRate == firstFmt.sampleRate &&
                info.bitsPerSample == firstFmt.bitsPerSample
        }
        val totalDataBytes = compatibleInfos.sumOf { it.second.dataSize }
        if (totalDataBytes <= 0L) {
            throw IOException("Dati audio vuoti")
        }

        val fmtPaddedSize = firstFmt.fmtBytes.size + (firstFmt.fmtBytes.size and 1)
        val dataPadByte = if ((totalDataBytes and 1L) == 1L) 1L else 0L
        val riffPayloadSize = (4L + 8L + fmtPaddedSize.toLong() + 8L + totalDataBytes + dataPadByte)
            .coerceAtMost(0xFFFF_FFFFL)

        BufferedOutputStream(FileOutputStream(output), COPY_BUFFER_BYTES).use { out ->
            val header = ByteBuffer.allocate(12 + 8 + fmtPaddedSize + 8)
                .order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(riffPayloadSize.toInt())
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(firstFmt.fmtBytes.size)
            header.put(firstFmt.fmtBytes)
            if ((firstFmt.fmtBytes.size and 1) == 1) {
                header.put(0.toByte())
            }
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(totalDataBytes.coerceAtMost(0xFFFF_FFFFL).toInt())
            out.write(header.array())

            val buffer = ByteArray(COPY_BUFFER_BYTES)
            for ((src, info) in compatibleInfos) {
                RandomAccessFile(src, "r").use { raf ->
                    raf.seek(info.dataOffset)
                    var remaining = info.dataSize
                    while (remaining > 0L) {
                        val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                        val read = raf.read(buffer, 0, toRead)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        remaining -= read.toLong()
                    }
                }
            }
            if (dataPadByte == 1L) {
                out.write(0)
            }
        }
    }

    private fun ensureCacheDir(context: Context): File {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun cacheFileForId(context: Context, articleId: String): File {
        return File(ensureCacheDir(context), "${sha256Hex(articleId)}.wav")
    }

    private fun pruneCache(context: Context, keepFileName: String) {
        val dir = ensureCacheDir(context)
        val now = System.currentTimeMillis()
        val wavFiles = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".wav") && !file.name.endsWith(".chunk.wav")
        }?.toList().orEmpty()

        for (file in wavFiles) {
            if (file.name != keepFileName && (now - file.lastModified()) > MAX_CACHE_AGE_MS) {
                runCatching { file.delete() }
            }
        }

        val remaining = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".wav") && !file.name.endsWith(".chunk.wav")
        }?.sortedByDescending { it.lastModified() }.orEmpty()

        if (remaining.size > MAX_CACHED_FILES) {
            remaining.drop(MAX_CACHED_FILES).forEach { file ->
                if (file.name != keepFileName) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b))
        }
        return sb.toString()
    }
}
