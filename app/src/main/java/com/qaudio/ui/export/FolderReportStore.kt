package com.qaudio.ui.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.ui.BatchScanItem
import com.qaudio.ui.SkippedScanItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedReportMeta(
    val id: String,
    val folderName: String,
    val folderTreeUri: String,
    val savedAtMs: Long,
    val totalTracks: Int,
    val hiResCount: Int,
    val cdCount: Int,
    val flaggedCount: Int,
    val clippedCount: Int,
    val skippedCount: Int,
    val isPartial: Boolean,
    val totalSizeBytes: Long
)

data class SavedFolderReport(
    val id: String,
    val folderName: String,
    val folderTreeUri: String,
    val savedAtMs: Long,
    val isPartial: Boolean,
    val totalDiscovered: Int,
    val items: List<BatchScanItem>,
    val skippedItems: List<SkippedScanItem>
)

object FolderReportStore {
    private const val DIR_NAME = "folder_reports"

    private fun reportsDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun reportFile(context: Context, id: String): File {
        val safeId = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(reportsDir(context), "$safeId.json")
    }

    fun saveReport(context: Context, report: SavedFolderReport): Result<Unit> = runCatching {
        val root = JSONObject().apply {
            put("id", report.id)
            put("folderName", report.folderName)
            put("folderTreeUri", report.folderTreeUri)
            put("savedAtMs", report.savedAtMs)
            put("isPartial", report.isPartial)
            put("totalDiscovered", report.totalDiscovered)

            val itemsArr = JSONArray()
            for (item in report.items) {
                itemsArr.put(
                    JSONObject().apply {
                        put("uri", item.uri.toString())
                        put("fileName", item.fileName)
                        put("relativePath", item.relativePath)
                        put("verdictCode", item.verdict.code)
                        put("codecName", item.codecName)
                        put("sampleRate", item.sampleRate)
                        put("effectiveBits", item.effectiveBits)
                        put("containerBits", item.containerBits)
                        put("detectedCutoffHz", item.detectedCutoffHz.toDouble())
                        put("fileSizeBytes", item.fileSizeBytes)
                        put("integratedLufs", item.integratedLufs.toDouble())
                        put("drScore", item.drScore)
                        put("truePeakDbtp", item.truePeakDbtp.toDouble())
                        put("clippedSamples", item.clippedSamples)
                        put("strictOverSamples", item.strictOverSamples)
                        put("intersampleOvers", item.intersampleOvers)
                        put("loudnessRangeLu", item.loudnessRangeLu.toDouble())
                        put("durationSeconds", item.durationSeconds)
                        put("bitRate", item.bitRate)
                        put("isLosslessCodec", item.isLosslessCodec)
                        put("explanation", item.explanation)
                    }
                )
            }
            put("items", itemsArr)

            val skippedArr = JSONArray()
            for (sk in report.skippedItems) {
                skippedArr.put(
                    JSONObject().apply {
                        put("uri", sk.uri)
                        put("fileName", sk.fileName)
                        put("relativePath", sk.relativePath)
                        put("reason", sk.reason)
                    }
                )
            }
            put("skippedItems", skippedArr)
        }

        val target = reportFile(context, report.id)
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(root.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun listReports(context: Context): List<SavedReportMeta> {
        val dir = reportsDir(context)
        val files = dir.listFiles { f -> f.isFile && f.extension == "json" } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val itemsArr = root.optJSONArray("items") ?: JSONArray()
                val skippedArr = root.optJSONArray("skippedItems") ?: JSONArray()
                var hiRes = 0
                var cd = 0
                var flagged = 0
                var clipped = 0
                var totalBytes = 0L
                for (i in 0 until itemsArr.length()) {
                    val o = itemsArr.getJSONObject(i)
                    val v = ForensicVerdict.fromCode(o.optInt("verdictCode", ForensicVerdict.INCONCLUSIVE.code))
                    when (v) {
                        ForensicVerdict.TRUE_HIRES -> hiRes++
                        ForensicVerdict.CD_QUALITY -> cd++
                        ForensicVerdict.UPSAMPLED_CD,
                        ForensicVerdict.LOSSY_TRANSCODE,
                        ForensicVerdict.FAKE_24BIT -> flagged++
                        ForensicVerdict.INCONCLUSIVE -> Unit
                    }
                    if (o.optInt("clippedSamples", 0) > 0 || o.optDouble("truePeakDbtp", -120.0) > 0.0) {
                        clipped++
                    }
                    totalBytes += o.optLong("fileSizeBytes", 0L)
                }
                SavedReportMeta(
                    id = root.optString("id", file.nameWithoutExtension),
                    folderName = root.optString("folderName", "Folder Audit"),
                    folderTreeUri = root.optString("folderTreeUri", ""),
                    savedAtMs = root.optLong("savedAtMs", file.lastModified()),
                    totalTracks = itemsArr.length(),
                    hiResCount = hiRes,
                    cdCount = cd,
                    flaggedCount = flagged,
                    clippedCount = clipped,
                    skippedCount = skippedArr.length(),
                    isPartial = root.optBoolean("isPartial", false),
                    totalSizeBytes = totalBytes
                )
            }.getOrNull()
        }.sortedByDescending { it.savedAtMs }
    }

    fun loadReport(context: Context, id: String): Result<SavedFolderReport> = runCatching {
        val file = reportFile(context, id)
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val itemsArr = root.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<BatchScanItem>(itemsArr.length())
        for (i in 0 until itemsArr.length()) {
            val o = itemsArr.getJSONObject(i)
            items.add(
                BatchScanItem(
                    uri = Uri.parse(o.optString("uri", "")),
                    fileName = o.optString("fileName", "Audio Track"),
                    relativePath = o.optString("relativePath", ""),
                    verdict = ForensicVerdict.fromCode(o.optInt("verdictCode", ForensicVerdict.INCONCLUSIVE.code)),
                    codecName = o.optString("codecName", ""),
                    sampleRate = o.optInt("sampleRate", 0),
                    effectiveBits = o.optInt("effectiveBits", 0),
                    containerBits = o.optInt("containerBits", 0),
                    detectedCutoffHz = o.optDouble("detectedCutoffHz", 0.0).toFloat(),
                    fileSizeBytes = o.optLong("fileSizeBytes", 0L),
                    integratedLufs = o.optDouble("integratedLufs", -70.0).toFloat(),
                    drScore = o.optInt("drScore", 0),
                    truePeakDbtp = o.optDouble("truePeakDbtp", -120.0).toFloat(),
                    clippedSamples = o.optInt("clippedSamples", 0),
                    strictOverSamples = o.optInt("strictOverSamples", 0),
                    intersampleOvers = o.optInt("intersampleOvers", 0),
                    loudnessRangeLu = o.optDouble("loudnessRangeLu", 0.0).toFloat(),
                    durationSeconds = o.optDouble("durationSeconds", 0.0),
                    bitRate = o.optLong("bitRate", 0L),
                    isLosslessCodec = o.optBoolean("isLosslessCodec", false),
                    explanation = o.optString("explanation", "")
                )
            )
        }
        val skippedArr = root.optJSONArray("skippedItems") ?: JSONArray()
        val skipped = ArrayList<SkippedScanItem>(skippedArr.length())
        for (i in 0 until skippedArr.length()) {
            val o = skippedArr.getJSONObject(i)
            skipped.add(
                SkippedScanItem(
                    uri = o.optString("uri", ""),
                    fileName = o.optString("fileName", "Unknown"),
                    relativePath = o.optString("relativePath", ""),
                    reason = o.optString("reason", "Unreadable")
                )
            )
        }
        SavedFolderReport(
            id = root.optString("id", id),
            folderName = root.optString("folderName", "Folder Audit"),
            folderTreeUri = root.optString("folderTreeUri", ""),
            savedAtMs = root.optLong("savedAtMs", file.lastModified()),
            isPartial = root.optBoolean("isPartial", false),
            totalDiscovered = root.optInt("totalDiscovered", items.size),
            items = items,
            skippedItems = skipped
        )
    }

    fun deleteReport(context: Context, id: String): Boolean {
        return runCatching { reportFile(context, id).delete() }.getOrDefault(false)
    }

    fun exportCsvToDownloads(
        context: Context,
        folderName: String,
        filterLabel: String,
        items: List<BatchScanItem>,
        skipped: List<SkippedScanItem>
    ): Result<String> = runCatching {
        val csv = buildFolderAuditCsv(folderName, items, skipped)
        val safeBase = folderName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(36).ifBlank { "folder" }
        val safeFilter = filterLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").take(16)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "QAudio_Audit_${safeBase}_${safeFilter}_$stamp.csv"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Q-Audio")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create Downloads entry.")
            resolver.openOutputStream(uri)?.use { stream ->
                stream.write(csv.toByteArray(Charsets.UTF_8))
            } ?: error("Failed to open output stream.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Saved Downloads/Q-Audio/$fileName"
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "Q-Audio"
            ).apply { mkdirs() }
            val file = File(dir, fileName)
            FileOutputStream(file).use { stream ->
                stream.write(csv.toByteArray(Charsets.UTF_8))
            }
            "Saved ${file.absolutePath}"
        }
    }
}

fun csvEscape(value: String): String {
    val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
    if (!needsQuotes) return value
    return "\"${value.replace("\"", "\"\"")}\""
}

fun buildFolderAuditCsv(
    folderName: String,
    items: List<BatchScanItem>,
    skipped: List<SkippedScanItem> = emptyList()
): String = buildString {
    appendLine(
        "Folder,Subfolder,File,Verdict,Codec,Lossless,SampleRateHz,EffectiveBits,ContainerBits," +
            "BitRateBps,DurationSec,CutoffHz,FileSizeBytes,IntegratedLUFS,LRA_LU,DR,TruePeak_dBTP," +
            "NearFsClips,StrictOvers,IntersampleOvers,Status,Note"
    )
    for (item in items) {
        val row = listOf(
            folderName,
            item.relativePath,
            item.fileName,
            item.verdict.label,
            item.codecName.uppercase(Locale.US),
            if (item.isLosslessCodec) "true" else "false",
            item.sampleRate.toString(),
            if (item.isLosslessCodec) item.effectiveBits.toString() else "",
            if (item.isLosslessCodec) item.containerBits.toString() else "",
            item.bitRate.toString(),
            String.format(Locale.US, "%.2f", item.durationSeconds),
            String.format(Locale.US, "%.0f", item.detectedCutoffHz),
            item.fileSizeBytes.toString(),
            String.format(Locale.US, "%.2f", item.integratedLufs),
            String.format(Locale.US, "%.2f", item.loudnessRangeLu),
            item.drScore.toString(),
            String.format(Locale.US, "%.2f", item.truePeakDbtp),
            item.clippedSamples.toString(),
            item.strictOverSamples.toString(),
            item.intersampleOvers.toString(),
            "OK",
            item.explanation
        )
        appendLine(row.joinToString(",") { csvEscape(it) })
    }
    for (sk in skipped) {
        val row = listOf(
            folderName,
            sk.relativePath,
            sk.fileName,
            "SKIPPED",
            "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "",
            "SKIPPED",
            sk.reason
        )
        appendLine(row.joinToString(",") { csvEscape(it) })
    }
}

fun buildFolderAuditMarkdown(
    folderName: String,
    filterLabel: String,
    items: List<BatchScanItem>,
    skipped: List<SkippedScanItem> = emptyList()
): String = buildString {
    val hiRes = items.count { it.verdict == ForensicVerdict.TRUE_HIRES }
    val cd = items.count { it.verdict == ForensicVerdict.CD_QUALITY }
    val flagged = items.count {
        it.verdict == ForensicVerdict.UPSAMPLED_CD ||
            it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
            it.verdict == ForensicVerdict.FAKE_24BIT
    }
    val clipped = items.count { it.clippedSamples > 0 || it.truePeakDbtp > 0.0f }
    val avgDr = if (items.isNotEmpty()) items.map { it.drScore }.average() else 0.0
    val avgLufs = if (items.isNotEmpty()) items.map { it.integratedLufs.toDouble() }.average() else -70.0

    appendLine("Q-Audio Folder Audit: $folderName")
    appendLine("Filter: $filterLabel • Tracks: ${items.size}" + if (skipped.isNotEmpty()) " • Skipped: ${skipped.size}" else "")
    appendLine("Summary: Hi-Res $hiRes | CD $cd | Flagged $flagged | Clip $clipped")
    if (items.isNotEmpty()) {
        appendLine(String.format(Locale.US, "Average: %.1f LUFS • DR%.1f", avgLufs, avgDr))
    }
    appendLine("---")
    val cap = 200
    items.take(cap).forEach { item ->
        val folderPrefix = if (item.relativePath.isNotBlank()) "${item.relativePath}/" else ""
        val bitLabel = if (item.isLosslessCodec) "${item.effectiveBits}/${item.containerBits}b" else "Lossy"
        appendLine(
            String.format(
                Locale.US,
                "• [%s] %s%s — %s %.1fk %s | Cut %.1fk | %.1f LUFS | DR%d | %+.2f dBTP%s",
                item.verdict.label,
                folderPrefix,
                item.fileName,
                item.codecName.uppercase(Locale.US),
                item.sampleRate / 1000f,
                bitLabel,
                item.detectedCutoffHz / 1000f,
                item.integratedLufs,
                item.drScore,
                item.truePeakDbtp,
                if (item.clippedSamples > 0) " | ${item.clippedSamples} clips" else ""
            )
        )
    }
    if (items.size > cap) {
        appendLine("… and ${items.size - cap} more tracks (export CSV for the complete list).")
    }
    if (skipped.isNotEmpty()) {
        appendLine()
        appendLine("Skipped (${skipped.size}):")
        skipped.take(50).forEach { sk ->
            val p = if (sk.relativePath.isNotBlank()) "${sk.relativePath}/" else ""
            appendLine("• $p${sk.fileName} — ${sk.reason}")
        }
    }
}
