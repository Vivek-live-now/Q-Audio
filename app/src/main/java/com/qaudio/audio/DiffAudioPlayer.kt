package com.qaudio.audio

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

enum class NullListenMode(val label: String) {
    DIFF("A − B"),
    SOLO_A("Solo A"),
    SOLO_B("Solo B"),
    SUM("A + B"),
    BLIND_X("X")
}

class DiffAudioPlayer(private val scope: CoroutineScope) {
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _boostDb = MutableStateFlow(20f)
    val boostDb: StateFlow<Float> = _boostDb.asStateFlow()

    private val _listenMode = MutableStateFlow(NullListenMode.DIFF)
    val listenMode: StateFlow<NullListenMode> = _listenMode.asStateFlow()

    private val _gainMatchEnabled = MutableStateFlow(false)
    val gainMatchEnabled: StateFlow<Boolean> = _gainMatchEnabled.asStateFlow()

    private val _polarityInverted = MutableStateFlow(false)
    val polarityInverted: StateFlow<Boolean> = _polarityInverted.asStateFlow()

    private val _loopEnabled = MutableStateFlow(false)
    val loopEnabled: StateFlow<Boolean> = _loopEnabled.asStateFlow()

    private val _loopStart = MutableStateFlow(0f)
    val loopStart: StateFlow<Float> = _loopStart.asStateFlow()

    private val _loopEnd = MutableStateFlow(1f)
    val loopEnd: StateFlow<Float> = _loopEnd.asStateFlow()

    private val _abxActive = MutableStateFlow(false)
    val abxActive: StateFlow<Boolean> = _abxActive.asStateFlow()

    private val _abxCorrect = MutableStateFlow(0)
    val abxCorrect: StateFlow<Int> = _abxCorrect.asStateFlow()

    private val _abxAttempts = MutableStateFlow(0)
    val abxAttempts: StateFlow<Int> = _abxAttempts.asStateFlow()

    private val _abxLastFeedback = MutableStateFlow<String?>(null)
    val abxLastFeedback: StateFlow<String?> = _abxLastFeedback.asStateFlow()

    private var fileA: File? = null
    private var fileB: File? = null
    private var sampleRate: Int = 44100
    private var totalFrames: Long = 0L
    @Volatile private var gainMatchRatio: Float = 1f
    @Volatile private var currentFrame: Long = 0L
    @Volatile private var seekGeneration: Long = 0L
    @Volatile private var abxXIsA: Boolean = true
    private var playJob: Job? = null

    fun loadPair(
        basePath: File,
        sampleRateHz: Int,
        defaultGainMatched: Boolean,
        gainDiffDb: Float,
        defaultPolarityInverted: Boolean
    ) {
        stop()
        val a = File("${basePath.absolutePath}.a")
        val b = File("${basePath.absolutePath}.b")
        fileA = a.takeIf { it.exists() && it.length() >= 4L }
        fileB = b.takeIf { it.exists() && it.length() >= 4L }
        sampleRate = sampleRateHz.coerceIn(8000, 192000)
        val framesA = (fileA?.length() ?: 0L) / 4L
        val framesB = (fileB?.length() ?: 0L) / 4L
        totalFrames = minOf(framesA, framesB)
        // gainDiffDb = 20 * log10(rmsB / rmsA), so ratio to match B to A is 10^(-gainDiffDb / 20)
        gainMatchRatio = 10f.pow(-gainDiffDb / 20f).coerceIn(0.05f, 20f)
        _gainMatchEnabled.value = defaultGainMatched
        _polarityInverted.value = defaultPolarityInverted
        _listenMode.value = NullListenMode.DIFF
        _loopEnabled.value = false
        _loopStart.value = 0f
        _loopEnd.value = 1f
        _abxActive.value = false
        _abxCorrect.value = 0
        _abxAttempts.value = 0
        _abxLastFeedback.value = null
        currentFrame = 0L
        _progress.value = 0f
    }

    fun setBoostDb(db: Float) {
        _boostDb.value = db.coerceIn(0f, 40f)
    }

    fun setListenMode(mode: NullListenMode) {
        _listenMode.value = mode
    }

    fun setGainMatchEnabled(enabled: Boolean) {
        _gainMatchEnabled.value = enabled
    }

    fun setPolarityInverted(inverted: Boolean) {
        _polarityInverted.value = inverted
    }

    fun setLoopStartAtCurrent() {
        val cur = _progress.value.coerceIn(0f, 0.98f)
        _loopStart.value = cur
        if (_loopEnd.value <= cur + 0.01f) {
            _loopEnd.value = (cur + 0.08f).coerceAtMost(1f)
        }
        _loopEnabled.value = true
    }

    fun setLoopEndAtCurrent() {
        val cur = _progress.value.coerceIn(0.02f, 1f)
        _loopEnd.value = cur
        if (_loopStart.value >= cur - 0.01f) {
            _loopStart.value = (cur - 0.08f).coerceAtLeast(0f)
        }
        _loopEnabled.value = true
    }

    fun loopAroundTimeSeconds(centerSec: Double, halfWindowSec: Double = 2.0) {
        if (totalFrames <= 0L || sampleRate <= 0) return
        val totalSec = totalFrames.toDouble() / sampleRate.toDouble()
        if (totalSec <= 0.1) return
        val s = ((centerSec - halfWindowSec) / totalSec).toFloat().coerceIn(0f, 0.98f)
        val e = ((centerSec + halfWindowSec) / totalSec).toFloat().coerceIn((s + 0.01f).coerceAtMost(1f), 1f)
        _loopStart.value = s
        _loopEnd.value = e
        _loopEnabled.value = true
        seekFraction(s)
    }

    fun clearLoop() {
        _loopEnabled.value = false
        _loopStart.value = 0f
        _loopEnd.value = 1f
    }

    fun startAbx() {
        abxXIsA = Random.nextBoolean()
        _abxActive.value = true
        _abxCorrect.value = 0
        _abxAttempts.value = 0
        _abxLastFeedback.value = "Listen to A, B, and mystery X — then guess!"
        _listenMode.value = NullListenMode.BLIND_X
    }

    fun stopAbx() {
        _abxActive.value = false
        _abxLastFeedback.value = null
        if (_listenMode.value == NullListenMode.BLIND_X) {
            _listenMode.value = NullListenMode.DIFF
        }
    }

    fun guessAbx(guessIsA: Boolean) {
        if (!_abxActive.value) return
        val correct = (guessIsA == abxXIsA)
        _abxAttempts.value += 1
        if (correct) _abxCorrect.value += 1
        val truth = if (abxXIsA) "A" else "B"
        _abxLastFeedback.value = (if (correct) "Correct! " else "Missed — ") +
            "X was $truth (${_abxCorrect.value}/${_abxAttempts.value}). New trial loaded!"
        abxXIsA = Random.nextBoolean()
    }

    fun seekFraction(fraction: Float) {
        if (totalFrames <= 0L) return
        val clamped = fraction.coerceIn(0f, 1f)
        currentFrame = (totalFrames * clamped).toLong().coerceIn(0L, totalFrames - 1L)
        seekGeneration++
        _progress.value = clamped
    }

    fun togglePlayPause() {
        if (_isPlaying.value) pause() else play()
    }

    fun pause() {
        _isPlaying.value = false
        playJob?.cancel()
        playJob = null
    }

    private fun mixSample(sa: Float, sbRaw: Float): Float {
        val pol = if (_polarityInverted.value) -1f else 1f
        val gm = if (_gainMatchEnabled.value) gainMatchRatio else 1f
        val sb = sbRaw * pol * gm
        return when (_listenMode.value) {
            NullListenMode.DIFF -> {
                val gain = 10f.pow(_boostDb.value / 20f)
                ((sa - sb) * gain).coerceIn(-0.90f, 0.90f)
            }
            NullListenMode.SOLO_A -> sa.coerceIn(-0.98f, 0.98f)
            NullListenMode.SOLO_B -> sb.coerceIn(-0.98f, 0.98f)
            NullListenMode.SUM -> ((sa + sb) * 0.5f).coerceIn(-0.98f, 0.98f)
            NullListenMode.BLIND_X -> (if (abxXIsA) sa else sb).coerceIn(-0.98f, 0.98f)
        }
    }

    fun play() {
        val fA = fileA ?: return
        val fB = fileB ?: return
        if (totalFrames <= 0L) return
        if (_loopEnabled.value) {
            val lStart = (totalFrames * _loopStart.value).toLong().coerceIn(0L, totalFrames - 1L)
            val lEnd = (totalFrames * _loopEnd.value).toLong().coerceIn(lStart + 1L, totalFrames)
            if (currentFrame < lStart || currentFrame >= lEnd) currentFrame = lStart
        } else if (currentFrame >= totalFrames - 1L) {
            currentFrame = 0L
        }
        playJob?.cancel()
        _isPlaying.value = true

        playJob = scope.launch(Dispatchers.IO) {
            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            ).coerceAtLeast(16384)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBufBytes * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            try {
                track.play()
                RandomAccessFile(fA, "r").use { rafA ->
                    RandomAccessFile(fB, "r").use { rafB ->
                        val chunkFloats = 2048
                        val rawBytesA = ByteArray(chunkFloats * 4)
                        val rawBytesB = ByteArray(chunkFloats * 4)
                        val outFloats = FloatArray(chunkFloats)
                        val bufA = ByteBuffer.wrap(rawBytesA).order(ByteOrder.nativeOrder())
                        val bufB = ByteBuffer.wrap(rawBytesB).order(ByteOrder.nativeOrder())

                        while (isActive && _isPlaying.value) {
                            val genAtRead = seekGeneration
                            var pos = currentFrame
                            val loopOn = _loopEnabled.value && _loopEnd.value > _loopStart.value + 0.005f
                            val lStart = if (loopOn) (totalFrames * _loopStart.value).toLong().coerceIn(0L, totalFrames - 1L) else 0L
                            val lEnd = if (loopOn) (totalFrames * _loopEnd.value).toLong().coerceIn(lStart + 1L, totalFrames) else totalFrames

                            if (pos >= lEnd || pos >= totalFrames) {
                                if (loopOn) {
                                    pos = lStart
                                    currentFrame = lStart
                                } else {
                                    currentFrame = 0L
                                    _progress.value = 0f
                                    _isPlaying.value = false
                                    break
                                }
                            }

                            val wantFrames = minOf(chunkFloats.toLong(), lEnd - pos).toInt()
                            val wantBytes = wantFrames * 4
                            rafA.seek(pos * 4L)
                            rafB.seek(pos * 4L)
                            val readA = rafA.read(rawBytesA, 0, wantBytes)
                            val readB = rafB.read(rawBytesB, 0, wantBytes)
                            val bytesRead = minOf(readA, readB)
                            if (bytesRead <= 0) {
                                if (loopOn) {
                                    currentFrame = lStart
                                    continue
                                } else {
                                    currentFrame = 0L
                                    _progress.value = 0f
                                    _isPlaying.value = false
                                    break
                                }
                            }

                            val framesRead = bytesRead / 4
                            bufA.clear()
                            bufA.limit(framesRead * 4)
                            bufB.clear()
                            bufB.limit(framesRead * 4)
                            for (i in 0 until framesRead) {
                                outFloats[i] = mixSample(bufA.float, bufB.float)
                            }

                            track.write(outFloats, 0, framesRead, AudioTrack.WRITE_BLOCKING)
                            if (genAtRead != seekGeneration) {
                                track.pause()
                                track.flush()
                                track.play()
                            } else {
                                var nextFrame = pos + framesRead
                                if (loopOn && nextFrame >= lEnd) {
                                    nextFrame = lStart
                                }
                                currentFrame = nextFrame.coerceAtMost(totalFrames)
                                _progress.value = (currentFrame.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                _isPlaying.value = false
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    suspend fun exportResidualWav(context: Context, labelBase: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fA = fileA ?: error("No aligned audio available.")
            val fB = fileB ?: error("No aligned audio available.")
            val loopOn = _loopEnabled.value && _loopEnd.value > _loopStart.value + 0.005f
            val startFrame = if (loopOn) (totalFrames * _loopStart.value).toLong().coerceIn(0L, totalFrames - 1L) else 0L
            val endFrame = if (loopOn) (totalFrames * _loopEnd.value).toLong().coerceIn(startFrame + 1L, totalFrames) else totalFrames
            val exportFrames = (endFrame - startFrame).coerceAtLeast(1L)
            val dataBytes = exportFrames * 2L // 16-bit mono PCM

            val modeTag = when (_listenMode.value) {
                NullListenMode.DIFF -> "Diff_${_boostDb.value.roundToInt()}dB"
                NullListenMode.SOLO_A -> "SoloA"
                NullListenMode.SOLO_B -> "SoloB"
                NullListenMode.SUM -> "Sum"
                NullListenMode.BLIND_X -> "Clip"
            }
            val safeBase = labelBase.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").take(32).ifBlank { "nulltest" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "QAudio_${safeBase}_${modeTag}_$stamp.wav"

            val writeWav: (OutputStream) -> Unit = { out ->
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                    put("RIFF".toByteArray(Charsets.US_ASCII))
                    putInt((36L + dataBytes).toInt())
                    put("WAVE".toByteArray(Charsets.US_ASCII))
                    put("fmt ".toByteArray(Charsets.US_ASCII))
                    putInt(16) // PCM chunk size
                    putShort(1) // PCM format
                    putShort(1) // mono
                    putInt(sampleRate)
                    putInt(sampleRate * 2) // byte rate
                    putShort(2) // block align
                    putShort(16) // bits per sample
                    put("data".toByteArray(Charsets.US_ASCII))
                    putInt(dataBytes.toInt())
                }.array()
                out.write(header)

                RandomAccessFile(fA, "r").use { rafA ->
                    RandomAccessFile(fB, "r").use { rafB ->
                        rafA.seek(startFrame * 4L)
                        rafB.seek(startFrame * 4L)
                        val chunk = 4096
                        val rawA = ByteArray(chunk * 4)
                        val rawB = ByteArray(chunk * 4)
                        val pcmBytes = ByteArray(chunk * 2)
                        val bufA = ByteBuffer.wrap(rawA).order(ByteOrder.nativeOrder())
                        val bufB = ByteBuffer.wrap(rawB).order(ByteOrder.nativeOrder())
                        val pcmBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

                        var remaining = exportFrames
                        while (remaining > 0L) {
                            val n = minOf(chunk.toLong(), remaining).toInt()
                            val rA = rafA.read(rawA, 0, n * 4)
                            val rB = rafB.read(rawB, 0, n * 4)
                            val got = minOf(rA, rB) / 4
                            if (got <= 0) break
                            bufA.clear(); bufA.limit(got * 4)
                            bufB.clear(); bufB.limit(got * 4)
                            pcmBuf.clear()
                            for (i in 0 until got) {
                                val s = mixSample(bufA.float, bufB.float).coerceIn(-1f, 1f)
                                val i16 = (s * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                                pcmBuf.putShort(i16)
                            }
                            out.write(pcmBytes, 0, got * 2)
                            remaining -= got
                        }
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Q-Audio")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Failed to create Downloads WAV entry.")
                resolver.openOutputStream(uri)?.use(writeWav) ?: error("Failed to open WAV output stream.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Saved Downloads/Q-Audio/$fileName"
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Q-Audio").apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use(writeWav)
                "Saved ${file.absolutePath}"
            }
        }
    }

    fun stop() {
        pause()
        currentFrame = 0L
        _progress.value = 0f
    }

    fun releaseFile() {
        stop()
        fileA?.delete()
        fileB?.delete()
        fileA = null
        fileB = null
        totalFrames = 0L
    }
}
