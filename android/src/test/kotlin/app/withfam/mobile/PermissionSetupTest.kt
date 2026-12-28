package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PermissionSetupTest {
    @Test fun olderPhonesSkipSeparateBackgroundAndActivitySteps() {
        assertEquals(listOf(AccessStep.Location,AccessStep.Alerts,AccessStep.Battery),setupSteps(28))
    }
    @Test fun locationPrecedesBackgroundAndBatteryIsLast() {
        for (version in listOf(29,30,33,35,36)) {
            val steps=setupSteps(version)
            assertEquals(AccessStep.Location,steps.first())
            assertEquals(AccessStep.Background,steps[1])
            assertTrue(AccessStep.Alerts in steps && AccessStep.Motion in steps)
            assertEquals(AccessStep.Battery,steps.last())
            assertEquals(5,steps.distinct().size)
        }
    }

    @Test fun deviceSwitchAndAppPermissionAreSeparate() {
        assertEquals(AccessDestination.DeviceLocation,destination(AccessStep.Location,false,false))
        assertEquals(AccessDestination.DeviceLocation,destination(AccessStep.Location,false,true))
        assertEquals(AccessDestination.Request,destination(AccessStep.Location,true,true))
        assertEquals(AccessDestination.LocationAccess,destination(AccessStep.Location,true,false))
    }
    @Test fun useDedicatedSettingsWhenAvailable() {
        assertEquals(AccessDestination.Request,destination(AccessStep.Background,true,true))
        assertEquals(AccessDestination.AppGuide,destination(AccessStep.Motion,true,false))
        assertEquals(AccessDestination.Notifications,destination(AccessStep.Alerts,true,false))
    }
    @Test fun requestBatteryExemptionOnlyWhenOptimized() {
        for (locationOn in listOf(false,true)) {
            assertEquals(AccessDestination.BatteryRequest,destination(AccessStep.Battery,locationOn,false,batteryExempt=false))
            assertEquals(AccessDestination.Battery,destination(AccessStep.Battery,locationOn,false,batteryExempt=true))
        }
    }

    @Test fun locationNeverFallsThroughToAppInfo() {
        for (step in listOf(AccessStep.Location,AccessStep.Background)) {
            assertEquals(AccessDestination.DeviceLocation,destination(step,false,false))
            assertEquals(AccessDestination.LocationAccess,destination(step,true,false))
            assertEquals(AccessDestination.Request,destination(step,true,true))
        }
    }
    @Test fun motionAndAlertsCanUseNativePrompts() {
        assertEquals(AccessDestination.Request,destination(AccessStep.Motion,true,true))
        assertEquals(AccessDestination.Request,destination(AccessStep.Alerts,true,true))
    }
}
