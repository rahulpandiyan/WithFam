package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BatteryHealthTest {
    @Test fun classifiesBandsCorrectly() {
        assertEquals(BatteryBand.CHARGING, BatteryHealth.classify(5, charging = true, powerSaveMode = true))
        assertEquals(BatteryBand.POWER_SAVER, BatteryHealth.classify(60, charging = false, powerSaveMode = true))
        assertEquals(BatteryBand.CRITICAL, BatteryHealth.classify(10, charging = false, powerSaveMode = false))
        assertEquals(BatteryBand.LOW, BatteryHealth.classify(20, charging = false, powerSaveMode = false))
        assertEquals(BatteryBand.NORMAL, BatteryHealth.classify(55, charging = false, powerSaveMode = false))
        assertEquals(BatteryBand.UNKNOWN, BatteryHealth.classify(null, charging = false, powerSaveMode = false))
        assertEquals(BatteryBand.UNKNOWN, BatteryHealth.classify(150, charging = false, powerSaveMode = false))
    }

    @Test fun marksConstrainedStatesProperly() {
        assertTrue(BatteryHealth.snapshot(15, false, false).isConstrained)
        assertTrue(BatteryHealth.snapshot(50, false, true).isConstrained)
        assertFalse(BatteryHealth.snapshot(50, false, false).isConstrained)
        assertFalse(BatteryHealth.snapshot(5, true, false).isConstrained)
    }
}
