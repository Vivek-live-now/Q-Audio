package com.qaudio.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

class DiffAudioPlayer(private val scope: CoroutineScope) {
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _boostDb = MutableStateFlow(20f)
    val boostDb: StateFlow<Float> = _boostDb.asStateFlow()

    private var file: File? = null
    private var sampleRate: Int = 44100
    private var totalFrames: Long = 0L
    @Volatile private var currentFrame: Long = 0L
    @Volatile private var seekGeneration: Long = 0L
    private var playJob: Job? = null

    fun load(pcmFloatFile: File?, sampleRateHz: Int) {
        stop()
        file = pcmFloatFile?.takeIf { it.exists() && it.length() >= 4L }
        sampleRate = sampleRateHz.coerceIn(8000, 192000)
        totalFrames = (file?.length() ?: 0L) / 4L
        currentFrame = 0L
        _progress.value = 0f
    }

    fun setBoostDb(db: Float) {
        _boostDb.value = db.coerceIn(0f, 40f)
    }

    fun seekFraction(fraction: Float) {
        if (totalFrames <= 0L) return
        val clamped = fraction.coerceIn(0f, 1f)
        currentFrame = (totalFrames * clamped).toLong().coerceIn(0L, totalFrames - 1L)
        seekGeneration++
        _progress.value = clamped
    }

    fun togglePlayPause() {
        if (_isPlaying.value) {
            pause()
        } else {
            play()
        }
    }

    fun pause() {
        _isPlaying.value = false
        playJob?.cancel()
        playJob = null
    }

    fun play() {
        val targetFile = file ?: return
        if (totalFrames <= 0L) return
        if (currentFrame >= totalFrames - 1L) {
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
                RandomAccessFile(targetFile, "r").use { raf ->
                    val chunkFloats = 2048
                    val rawBytes = ByteArray(chunkFloats * 4)
                    val outFloats = FloatArray(chunkFloats)
                    val byteBuf = ByteBuffer.wrap(rawBytes).order(ByteOrder.nativeOrder())

                    while (isActive && _isPlaying.value) {
                        val genAtRead = seekGeneration
                        val pos = currentFrame
                        if (pos >= totalFrames) {
                            currentFrame = 0L
                            _progress.value = 0f
                            _isPlaying.value = false
                            break
                        }
                        raf.seek(pos * 4L)
                        val bytesRead = raf.read(rawBytes)
                        if (bytesRead <= 0) {
                            currentFrame = 0L
                            _progress.value = 0f
                            _isPlaying.value = false
                            break
                        }

                        val framesRead = bytesRead / 4
                        byteBuf.clear()
                        byteBuf.limit(framesRead * 4)
                        val gain = 10f.pow(_boostDb.value / 20f)
                        for (i in 0 until framesRead) {
                            val s = byteBuf.float * gain
                            // Safety peak clamp so amplified residuals never exceed speaker headroom
                            outFloats[i] = s.coerceIn(-0.90f, 0.90f)
                        }

                        track.write(outFloats, 0, framesRead, AudioTrack.WRITE_BLOCKING)
                        if (genAtRead != seekGeneration) {
                            // Flush stale audio frames so playback jumps immediately to new seek target
                            track.pause()
                            track.flush()
                            track.play()
                        } else {
                            currentFrame = (pos + framesRead).coerceAtMost(totalFrames)
                            _progress.value = (currentFrame.toFloat() / totalFrames.toFloat()).coerceIn(0f, 1f)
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

    fun stop() {
        pause()
        currentFrame = 0L
        _progress.value = 0f
    }

    fun releaseFile() {
        stop()
        file?.delete()
        file = null
        totalFrames = 0L
    }
}
