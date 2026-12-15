package com.qaudio

import com.qaudio.nativebridge.ForensicVerdict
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
}
