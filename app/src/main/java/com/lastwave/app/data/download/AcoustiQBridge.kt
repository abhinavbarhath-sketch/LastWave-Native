package com.lastwave.app.data.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents one row imported from Clash-Projects/acoustiq (`AcoustiQ_Audit_*.csv`)
 * or handed off via `lastwave://acoustiq-repair`.
 */
data class AcoustiQAuditEntry(
    val title: String,
    val artist: String,
    val album: String = "",
    val formatLabel: String = "FLAC",
    val sampleRateHz: Int = 0,
    val statedBitDepth: Int = 0,
    val effectiveBitDepth: Int = 0,
    val purityScore: Int = 0,
    val verdictKind: AcoustiQVerdictKind = AcoustiQVerdictKind.FAKE,
    val cutoffKhz: Float? = null,
    val scanMode: String = "",
    val audioMd5: String? = null,
    val filePath: String = "",
) {
    val stableKey: String
        get() = filePath.ifBlank { "${artist.trim().lowercase()}_${title.trim().lowercase()}" }

    val isDefaultRepairTarget: Boolean
        get() = verdictKind == AcoustiQVerdictKind.FAKE || verdictKind == AcoustiQVerdictKind.ERROR

    val isSuspicious: Boolean
        get() = verdictKind == AcoustiQVerdictKind.SUSPICIOUS

    val isRepairable: Boolean
        get() = isDefaultRepairTarget || isSuspicious

    fun toStoredFlacCheck(): StoredFlacCheck {
        val mapped = when (verdictKind) {
            AcoustiQVerdictKind.GENUINE -> FlacVerdict.VERIFIED_LOSSLESS
            AcoustiQVerdictKind.FAKE, AcoustiQVerdictKind.SUSPICIOUS -> FlacVerdict.SUSPECTED_FAKE_LOSSLESS
            AcoustiQVerdictKind.UNCLEAR, AcoustiQVerdictKind.ERROR -> FlacVerdict.INCONCLUSIVE
        }
        val detail = buildString {
            append("AcoustiQ ")
            append(verdictKind.name.lowercase().replaceFirstChar { it.uppercase() })
            if (purityScore > 0) append(" · $purityScore%")
            if (cutoffKhz != null) append(" · ~${cutoffKhz} kHz cutoff")
            if (scanMode.isNotBlank()) append(" ($scanMode)")
        }
        return StoredFlacCheck(
            verdict = mapped.name,
            cutoffKhz = cutoffKhz,
            sampleRateHz = sampleRateHz,
            bitsPerSample = effectiveBitDepth.takeIf { it > 0 } ?: statedBitDepth,
            hasValidStreamInfo = sampleRateHz > 0,
            hasMd5 = !audioMd5.isNullOrBlank(),
            fileSha256 = "",
            checkedAtMillis = System.currentTimeMillis(),
            purityScore = purityScore.takeIf { it > 0 },
            verdictDetail = detail,
            isFake24 = statedBitDepth >= 24 && effectiveBitDepth in 1..16,
            audioMd5 = audioMd5,
            acoustiQVerdict = verdictKind.name,
            source = "acoustiq",
        )
    }
}

enum class AcoustiQMatchMethod(val label: String) {
    PATH("Path"),
    MD5("MD5"),
    METADATA("Title"),
}

data class AcoustiQMatchedItem(
    val entry: AcoustiQAuditEntry,
    val matchedTrack: DownloadedTrackEntity?,
    val matchMethod: AcoustiQMatchMethod?,
)

/**
 * Pure-Kotlin RFC-4180 parser for AcoustiQ's exported audit CSV:
 * `Title,Artist,Album,Format,Sample Rate Hz,Bit Depth,True Depth,Score %,Verdict,Cutoff kHz,Scan Mode,Audio MD5,Path`
 */
object AcoustiQCsvParser {

    fun parse(rawCsv: String): List<AcoustiQAuditEntry> {
        val cleaned = rawCsv.removePrefix("\uFEFF")
        val rows = parseRows(cleaned)
        if (rows.isEmpty()) return emptyList()

        val headerIndex = HashMap<String, Int>()
        rows[0].forEachIndexed { idx, col ->
            headerIndex[col.trim().lowercase()] = idx
        }

        fun col(row: List<String>, vararg names: String, fallbackIdx: Int = -1): String {
            for (name in names) {
                val i = headerIndex[name.lowercase()]
                if (i != null && i in row.indices) return row[i].trim()
            }
            return if (fallbackIdx in row.indices) row[fallbackIdx].trim() else ""
        }

        val hasHeader = headerIndex.containsKey("title") || headerIndex.containsKey("verdict")
        val startRow = if (hasHeader) 1 else 0
        val out = ArrayList<AcoustiQAuditEntry>(maxOf(0, rows.size - startRow))

        for (r in startRow until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue

            val title = col(row, "title", fallbackIdx = 0)
            val artist = col(row, "artist", fallbackIdx = 1)
            val path = col(row, "path", "file path", fallbackIdx = 12)
            if (title.isBlank() && path.isBlank()) continue

            val verdictRaw = col(row, "verdict", fallbackIdx = 8).uppercase()
            val verdict = parseVerdict(verdictRaw)
            val sampleRate = col(row, "sample rate hz", "samplerate", fallbackIdx = 4).toIntOrNull() ?: 0
            val statedBits = col(row, "bit depth", "stated bit depth", fallbackIdx = 5).toIntOrNull() ?: 0
            val trueBits = col(row, "true depth", "effective bit depth", fallbackIdx = 6).toIntOrNull() ?: 0
            val score = col(row, "score %", "score", "purity", fallbackIdx = 7)
                .removeSuffix("%")
                .trim()
                .toIntOrNull() ?: 0
            val cutoff = col(row, "cutoff khz", "cutoff", fallbackIdx = 9)
                .removeSuffix("kHz")
                .removeSuffix("khz")
                .trim()
                .toFloatOrNull()
            val md5 = col(row, "audio md5", "md5", fallbackIdx = 11).takeIf { it.isNotBlank() }

            out += AcoustiQAuditEntry(
                title = title.ifBlank { File(path).nameWithoutExtension },
                artist = artist,
                album = col(row, "album", fallbackIdx = 2),
                formatLabel = col(row, "format", fallbackIdx = 3).ifBlank { "FLAC" },
                sampleRateHz = sampleRate,
                statedBitDepth = statedBits,
                effectiveBitDepth = trueBits,
                purityScore = score.coerceIn(0, 100),
                verdictKind = verdict,
                cutoffKhz = cutoff,
                scanMode = col(row, "scan mode", fallbackIdx = 10),
                audioMd5 = md5,
                filePath = path,
            )
        }
        return out
    }

    internal fun parseVerdict(raw: String): AcoustiQVerdictKind = when {
        raw.contains("GENUINE") || raw.contains("LOSSLESS") && !raw.contains("FAKE") && !raw.contains("SUSP") ->
            AcoustiQVerdictKind.GENUINE
        raw.contains("FAKE") || raw.contains("TRANSCODE") || raw.contains("UPSCAL") ->
            AcoustiQVerdictKind.FAKE
        raw.contains("SUSP") ->
            AcoustiQVerdictKind.SUSPICIOUS
        raw.contains("ERROR") ->
            AcoustiQVerdictKind.ERROR
        else -> AcoustiQVerdictKind.UNCLEAR
    }

    private fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == ',' -> {
                    currentRow += field.toString()
                    field.setLength(0)
                }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    currentRow += field.toString()
                    field.setLength(0)
                    if (currentRow.any { it.isNotBlank() }) rows += currentRow
                    currentRow = mutableListOf()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += field.toString()
            if (currentRow.any { it.isNotBlank() }) rows += currentRow
        }
        return rows
    }
}

/**
 * Matches AcoustiQ entries against LastWave's downloaded library in strict priority order:
 * 1. Exact file path (or matching non-blank filename if directory prefix differs)
 * 2. FLAC STREAMINFO MD5 hash (from [FlacQualityCheckStore])
 * 3. Normalized artist + title (matching AcoustiQ's DuplicateDetector rules)
 */
object AcoustiQMatcher {

    private val NOISE_TAG_REGEX = Regex(
        """[\(\[\{](official\s*(audio|video|lyric\s*video)?|audio|remastered|remaster)[\)\]\}]""",
    )
    private val FEAT_REGEX = Regex("""\b(feat\.?|ft\.?)\b.*""")
    private val PUNCT_REGEX = Regex("""[^\w\s]""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun normalize(text: String): String {
        if (text.isEmpty()) return ""
        var t = text.lowercase().trim()
        t = NOISE_TAG_REGEX.replace(t, "")
        t = FEAT_REGEX.replace(t, "")
        t = PUNCT_REGEX.replace(t, "")
        return MULTI_SPACE_REGEX.replace(t, " ").trim()
    }

    fun matchEntries(
        entries: List<AcoustiQAuditEntry>,
        downloads: List<DownloadedTrackEntity>,
        storedChecks: Map<String, StoredFlacCheck>,
    ): List<AcoustiQMatchedItem> {
        val byPath = HashMap<String, DownloadedTrackEntity>(downloads.size)
        val byMd5 = HashMap<String, DownloadedTrackEntity>()
        val byMeta = HashMap<String, DownloadedTrackEntity>(downloads.size)

        for (track in downloads) {
            if (track.filePath.isNotBlank()) {
                byPath[track.filePath.trim()] = track
            }
            val md5 = storedChecks[track.trackKey]?.audioMd5?.lowercase()?.takeIf { it.length == 32 }
            if (md5 != null) {
                byMd5.putIfAbsent(md5, track)
            }
            val metaKey = metadataKey(track.artist, track.title)
            if (metaKey.isNotBlank()) {
                byMeta.putIfAbsent(metaKey, track)
            }
        }

        return entries.map { entry ->
            val pathMatch = entry.filePath.trim().takeIf { it.isNotBlank() }?.let { byPath[it] }
            if (pathMatch != null) {
                return@map AcoustiQMatchedItem(entry, pathMatch, AcoustiQMatchMethod.PATH)
            }
            val md5Match = entry.audioMd5?.lowercase()?.takeIf { it.length == 32 }?.let { byMd5[it] }
            if (md5Match != null) {
                return@map AcoustiQMatchedItem(entry, md5Match, AcoustiQMatchMethod.MD5)
            }
            val metaMatch = metadataKey(entry.artist, entry.title).takeIf { it.isNotBlank() }?.let { byMeta[it] }
            if (metaMatch != null) {
                return@map AcoustiQMatchedItem(entry, metaMatch, AcoustiQMatchMethod.METADATA)
            }
            AcoustiQMatchedItem(entry, null, null)
        }
    }

    fun defaultSelectedKeys(
        items: List<AcoustiQMatchedItem>,
        includeSuspicious: Boolean = false,
    ): Set<String> = items.asSequence()
        .filter { item ->
            item.entry.isDefaultRepairTarget || (includeSuspicious && item.entry.isSuspicious)
        }
        .map { it.entry.stableKey }
        .toSet()

    private fun metadataKey(artist: String, title: String): String {
        val normTitle = normalize(title)
        if (normTitle.isEmpty()) return ""
        val normArtist = normalize(artist)
        return if (normArtist.isEmpty() || normArtist == "unknown artist") normTitle else "$normArtist - $normTitle"
    }
}

/**
 * Companion-app helper for Clash-Projects/acoustiq (`com.clashprojects.acoustiq`).
 */
object AcoustiQBridge {

    const val ACOUSTIQ_PACKAGE = "com.clashprojects.acoustiq"
    const val ACOUSTIQ_GITHUB_URL = "https://github.com/Clash-Projects/acoustiq/releases/latest"
    const val DEEP_LINK_SCHEME = "lastwave"
    const val DEEP_LINK_HOST = "acoustiq-repair"

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getLaunchIntentForPackage(ACOUSTIQ_PACKAGE) != null
    }.getOrDefault(false)

    fun launchAcoustiQ(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(ACOUSTIQ_PACKAGE) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    /** Finds exported `AcoustiQ_Audit_*.csv` reports saved in `Downloads/AcoustiQ/`. */
    fun findExportedReports(): List<File> = runCatching {
        @Suppress("DEPRECATION")
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val acoustiqDir = File(downloadsDir, "AcoustiQ")
        val candidates = mutableListOf<File>()
        if (acoustiqDir.isDirectory) {
            acoustiqDir.listFiles { f -> f.isFile && f.name.endsWith(".csv", ignoreCase = true) }
                ?.let(candidates::addAll)
        }
        downloadsDir.listFiles { f ->
            f.isFile && f.name.startsWith("AcoustiQ_Audit_", ignoreCase = true) && f.name.endsWith(".csv", ignoreCase = true)
        }?.let(candidates::addAll)
        candidates.distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
    }.getOrDefault(emptyList())

    fun isAcoustiQDeepLink(uri: Uri?): Boolean =
        uri != null &&
            uri.scheme.equals(DEEP_LINK_SCHEME, ignoreCase = true) &&
            uri.host.equals(DEEP_LINK_HOST, ignoreCase = true)

    /**
     * Parses `lastwave://acoustiq-repair?title=...&artist=...&path=...&md5=...&cutoff=...&score=...&verdict=FAKE`
     * for direct one-tap handoff from AcoustiQ.
     */
    fun parseDeepLinkEntry(uri: Uri): AcoustiQAuditEntry? {
        val title = uri.getQueryParameter("title").orEmpty().trim()
        val path = uri.getQueryParameter("path").orEmpty().trim()
        if (title.isBlank() && path.isBlank()) return null
        return AcoustiQAuditEntry(
            title = title.ifBlank { File(path).nameWithoutExtension },
            artist = uri.getQueryParameter("artist").orEmpty().trim(),
            album = uri.getQueryParameter("album").orEmpty().trim(),
            formatLabel = uri.getQueryParameter("format").orEmpty().ifBlank { "FLAC" },
            sampleRateHz = uri.getQueryParameter("sampleRate")?.toIntOrNull() ?: 0,
            statedBitDepth = uri.getQueryParameter("bitDepth")?.toIntOrNull() ?: 0,
            effectiveBitDepth = uri.getQueryParameter("trueDepth")?.toIntOrNull() ?: 0,
            purityScore = uri.getQueryParameter("score")?.toIntOrNull() ?: 0,
            verdictKind = AcoustiQCsvParser.parseVerdict(
                uri.getQueryParameter("verdict").orEmpty().uppercase().ifBlank { "FAKE" },
            ),
            cutoffKhz = uri.getQueryParameter("cutoff")?.toFloatOrNull(),
            scanMode = uri.getQueryParameter("mode").orEmpty(),
            audioMd5 = uri.getQueryParameter("md5")?.takeIf { it.isNotBlank() },
            filePath = path,
        )
    }

    fun isCsvIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action
        if (action != Intent.ACTION_VIEW && action != Intent.ACTION_SEND) return false
        val mime = intent.type?.lowercase().orEmpty()
        if (mime == "text/csv" || mime == "text/comma-separated-values" || mime == "application/csv") {
            return true
        }
        val uri = extractIntentUri(intent) ?: return false
        val path = uri.lastPathSegment.orEmpty().lowercase()
        return path.endsWith(".csv")
    }

    fun extractIntentUri(intent: Intent?): Uri? {
        if (intent == null) return null
        intent.data?.let { return it }
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (stream != null) return stream
        return intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }
}

sealed interface PendingAcoustiQImport {
    data class FromUri(val uri: Uri, val label: String) : PendingAcoustiQImport
    data class FromEntries(val entries: List<AcoustiQAuditEntry>, val label: String) : PendingAcoustiQImport
}

/**
 * Process-scoped handoff queue between `MainShellActivity` intents (CSV Share/Open With,
 * `lastwave://acoustiq-repair`) and `DownloadsScreen`.
 */
@Singleton
class AcoustiQRepairBus @Inject constructor() {
    private val _pending = MutableStateFlow<PendingAcoustiQImport?>(null)
    val pending: StateFlow<PendingAcoustiQImport?> = _pending.asStateFlow()

    fun post(import: PendingAcoustiQImport) {
        _pending.value = import
    }

    fun consume(): PendingAcoustiQImport? {
        val current = _pending.value
        _pending.value = null
        return current
    }
}
