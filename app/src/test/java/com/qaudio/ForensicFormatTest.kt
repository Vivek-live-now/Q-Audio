package com.qaudio

import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NullTestVerdict
import com.qaudio.nativebridge.formatFriendlyCodec
import com.qaudio.nativebridge.parseReplayGainTagDb
import com.qaudio.ui.components.computeLiveBandEnergy
import com.qaudio.ui.components.cutoffFraction
import com.qaudio.ui.components.formatBandDb
import com.qaudio.ui.components.formatEtaMs
import com.qaudio.ui.components.verdictSeverityRank
import com.qaudio.ui.export.csvEscape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForensicFormatTest {
    @Test
    fun verdictCodeMapping() {
        assertEquals(ForensicVerdict.TRUE_HIRES, ForensicVerdict.fromCode(0))
        assertEquals(ForensicVerdict.UPSAMPLED_CD, ForensicVerdict.fromCode(2))
        assertEquals(ForensicVerdict.LOSSY_TRANSCODE, ForensicVerdict.fromCode(3))
        assertEquals(ForensicVerdict.FAKE_24BIT, ForensicVerdict.fromCode(4))
        assertEquals(ForensicVerdict.INCONCLUSIVE, ForensicVerdict.fromCode(999))
    }

    @Test
    fun nullTestVerdictMapping() {
        assertEquals(NullTestVerdict.BIT_IDENTICAL, NullTestVerdict.fromCode(0))
        assertEquals(NullTestVerdict.NEAR_IDENTICAL, NullTestVerdict.fromCode(1))
        assertEquals(NullTestVerdict.LOSSY_ARTIFACTS, NullTestVerdict.fromCode(2))
        assertEquals(NullTestVerdict.DIFFERENT_MASTER, NullTestVerdict.fromCode(3))
        assertEquals(NullTestVerdict.INCONCLUSIVE, NullTestVerdict.fromCode(999))
    }

    @Test
    fun friendlyCodecLabels() {
        assertEquals("MP3 · Lossy", formatFriendlyCodec("mp3float", false))
        assertEquals("FLAC · Lossless", formatFriendlyCodec("flac", true))
        assertEquals("DSD · Lossless", formatFriendlyCodec("dsd_lsbf_planar", true))
    }

    @Test
    fun replayGainTagParsing() {
        assertEquals(-11.42f, parseReplayGainTagDb(listOf("REPLAYGAIN_TRACK_GAIN" to "-11.42 dB")) ?: 0f, 0.001f)
        assertEquals(4.0f, parseReplayGainTagDb(listOf("R128_TRACK_GAIN" to "-256")) ?: 0f, 0.001f)
        assertNull(parseReplayGainTagDb(listOf("ARTIST" to "KK")))
    }

    @Test
    fun csvEscapeHandlesQuotesAndCommas() {
        assertEquals("plain", csvEscape("plain"))
        assertEquals("\"Song, \"\"Live\"\"\"", csvEscape("Song, \"Live\""))
        assertEquals("\"Line1\nLine2\"", csvEscape("Line1\nLine2"))
    }

    @Test
    fun batchHelpersRankCutoffAndEta() {
        assertTrue(verdictSeverityRank(ForensicVerdict.LOSSY_TRANSCODE) < verdictSeverityRank(ForensicVerdict.FAKE_24BIT))
        assertTrue(verdictSeverityRank(ForensicVerdict.FAKE_24BIT) < verdictSeverityRank(ForensicVerdict.UPSAMPLED_CD))
        assertTrue(verdictSeverityRank(ForensicVerdict.UPSAMPLED_CD) < verdictSeverityRank(ForensicVerdict.CD_QUALITY))
        assertTrue(verdictSeverityRank(ForensicVerdict.CD_QUALITY) < verdictSeverityRank(ForensicVerdict.TRUE_HIRES))

        assertEquals(0.5f, cutoffFraction(22050f, 88200), 0.001f)
        assertEquals(1.0f, cutoffFraction(50000f, 44100), 0.001f)
        assertEquals(0.0f, cutoffFraction(-10f, 44100), 0.001f)

        assertEquals("~2m 5s left", formatEtaMs(avgMsPerTrack = 5000L, remainingCount = 25))
        assertEquals("~1h 1m left", formatEtaMs(avgMsPerTrack = 3660_000L, remainingCount = 1))
        assertEquals("", formatEtaMs(avgMsPerTrack = 0L, remainingCount = 10))
    }

    @Test
    fun liveBandEnergySingleBandDominance() {
        val bins = 1001
        val spec = FloatArray(bins) { -120f }
        spec[100] = -10f // 1000 Hz -> Mid band (250..4000 Hz)
        val dummy = NativeAnalysisResult(
            error = "", codecName = "flac", containerFormat = "flac", encoderTag = "",
            sampleRate = 20000, channels = 2, containerBits = 16, durationSeconds = 10.0,
            bitRate = 0L, isLosslessCodec = true, verdictCode = 1, effectiveBits = 16,
            isFake24Bit = false, bitActivity = FloatArray(32), timeColumns = 1, freqBins = bins,
            maxFreqHz = 10000f, detectedCutoffHz = 10000f, confidence = 1f, explanation = "",
            spectrogramDb = spec, meanSpectrumDb = spec, peakSpectrumDb = spec,
            integratedLufs = -10f, maxShortTermLufs = -10f, loudnessRangeLu = 2f,
            truePeakDbtp = -1f, samplePeakDbfs = -1f, rmsDbfs = -10f, crestFactorDb = 9f,
            drScore = 9, clippedSamples = 0, stereoCorrelation = 1f, minStereoCorrelation = 1f,
            midSideRatioDb = 0f, stereoBalanceDb = 0f, isFakeStereo = false,
            isPhaseInverted = false, stereoStatusLabel = "OK", vectorscopePoints = FloatArray(0)
        )
        val bands = computeLiveBandEnergy(dummy, progress = 0f, dbFloor = -120f)
        assertNotNull(bands)
        assertEquals(0.0f, bands!![2], 0.01f)
        assertEquals(-120.0f, bands[0], 0.01f)
        assertEquals(-120.0f, bands[1], 0.01f)
        assertEquals(-120.0f, bands[3], 0.01f)
        assertEquals("0.0 dB", formatBandDb(-0.02f, decimals = 1))
        assertEquals("0", formatBandDb(-0.2f, decimals = 0))
        assertEquals("—", formatBandDb(-120f, decimals = 1))
    }
}
