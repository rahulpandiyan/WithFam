package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SafetyFeatureTest {
    @Test fun contactValidation() {
        assertEquals("+919876543210",internationalNumber("+91 98765-43210"))
        assertNull(internationalNumber("9876543210"))
        assertNull(internationalNumber("+9112345678?text=other"))
        assertNull(internationalNumber("+0123456789"))
    }
    @Test fun sustainedSpeedNeedsTwoGoodFixes() {
        val m=DriveMonitor()
        assertFalse(m.observe(10.0,1000,5f)!!.sustained)
        assertTrue(m.observe(8.0,16000,5f)!!.sustained)
        assertEquals(36,m.observe(8.0,31000,5f)!!.peak)
        assertFalse(m.observe(8.0,90000,5f)!!.sustained)
        assertNull(m.observe(8.0,91000,70f))
        assertNull(m.observe(null,92000,5f))
        assertFalse(m.observe(12.0,93000,5f)!!.sustained)
    }
}
