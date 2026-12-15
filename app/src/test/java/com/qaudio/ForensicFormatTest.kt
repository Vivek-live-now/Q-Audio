package com.qaudio

import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NullTestVerdict
import org.junit.Assert.assertEquals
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
}
