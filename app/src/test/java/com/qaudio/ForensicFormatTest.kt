package com.qaudio

import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NullTestVerdict
import com.qaudio.nativebridge.formatFriendlyCodec
import com.qaudio.nativebridge.parseReplayGainTagDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
