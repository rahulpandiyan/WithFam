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
    @Test fun alertsOnlyWhenEnteringANewBand() {
        val ok=SharedPower(21,false)
        val low=SharedPower(20,false)
        val critical=SharedPower(10,false)
        val charging=SharedPower(9,true)
        assertEquals("BATTERY_LOW",low.alertAfter(ok))
        assertNull(SharedPower(19,false).alertAfter(low))
        assertEquals("BATTERY_CRITICAL",critical.alertAfter(low))
        assertNull(low.alertAfter(critical))
        // Charging is shown as status inside the app only — never sends an alert.
        assertNull(charging.alertAfter(critical))
        assertNull(charging.alertAfter(null))
        assertNull(SharedPower(20,true).alertAfter(charging))
        assertNull(ok.alertAfter(charging))
    }
    @Test fun memberBatteryRespectsPrivacyAndChargingPriority() {
        val p=Pin("peer",0.0,0.0,5.0,java.time.Instant.EPOCH)
        assertNull(p.powerText())
        assertEquals("Charging · 8%",p.copy(battery=8,charging=true).powerText())
        assertEquals("Very low · 8%",p.copy(battery=8,charging=false).powerText())
        assertEquals("Low battery · 20%",p.copy(battery=20).powerText())
    }
}
