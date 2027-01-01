package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LocationPolicyTest {
    @Test fun rejectsStaleAndInaccurateFixes() {
        assertFalse(LocationPolicy.valid(91000, 5f, null, 0f, 0f))
        assertFalse(LocationPolicy.valid(0, 89f, null, 0f, 0f))
        assertFalse(LocationPolicy.valid(0, Float.NaN, null, 0f, 0f))
    }
    @Test fun checksMovementAgainstBothAccuracyRadiiAndTime() {
        assertFalse(LocationPolicy.valid(0, 10f, 1000, 500f, 10f))
        assertTrue(LocationPolicy.valid(0, 10f, 1000, 90f, 10f))
        assertTrue(LocationPolicy.valid(0, 10f, 60000, 500f, 10f))
        assertFalse(LocationPolicy.valid(0, 10f, 0, 0f, 10f))
    }
    @Test fun reducesSamplingAndSuppressesJitter() {
        assertEquals(60000L, LocationPolicy.interval(0,false))
        assertEquals(300000L, LocationPolicy.interval(3,false))
        assertEquals(600000L, LocationPolicy.interval(3,true))
        assertFalse(LocationPolicy.shouldSend(5000, 5f, 15f, 15f, 60000))
        assertTrue(LocationPolicy.shouldSend(5000, 5f, 5f, 15f, 60000))
    }
    @Test fun acceleratesOnlyWhenMovingWithPowerAvailable() {
        assertEquals(5000L,LocationPolicy.interval(0,false,true))
        assertEquals(180000L,LocationPolicy.interval(0,true,true))
    }

    @Test fun smoothsOnlyFreshPlausibleSegments() {
        assertEquals(14850,LocationPolicy.animationMillis(15000,185f,600))
        assertEquals(15000,LocationPolicy.animationMillis(25000,200f,500))
        assertEquals(9850,LocationPolicy.animationMillis(10000,100f,500))
        assertEquals(4850,LocationPolicy.animationMillis(5000,10f,500))
        assertEquals(0,LocationPolicy.animationMillis(10000,1f,500))
        assertEquals(0,LocationPolicy.animationMillis(10000,100f,60000))
        assertEquals(0,LocationPolicy.animationMillis(60000,100f,500))
        assertEquals(0,LocationPolicy.animationMillis(5000,800f,500))
    }
    @Test fun separatesMotionPowerAndTemporaryBoosts() {
        fun period(state: MotionState=MotionState.STILL,low:Boolean=false,pending:Boolean=false,
                   confirming:Boolean=false,near:Boolean=false,sos:Boolean=false) =
            LocationPolicy.sampling(state,if(state==MotionState.STILL) 3 else 0,low,pending,confirming,near,sos)
        assertEquals(300000L,period())
        assertEquals(600000L,period(low=true))
        assertEquals(15000L,period(MotionState.WALKING))
        assertEquals(5000L,period(MotionState.MOVING_FAST))
        assertEquals(15000L,period(MotionState.WALKING,near=true))
        assertEquals(180000L,period(MotionState.MOVING_FAST,low=true))
        assertEquals(30000L,period(pending=true))
        assertEquals(10000L,period(pending=true,confirming=true))
        assertEquals(10000L,period(low=true,sos=true))
    }

    @Test fun acquisitionIsBoundedAndHonorsPowerSaver() {
        assertTrue(LocationPolicy.acquiring(15000,35000,false))
        assertFalse(LocationPolicy.acquiring(35000,35000,false))
        assertFalse(LocationPolicy.acquiring(1000,35000,true))
    }

    @Test fun motionModelRejectsStaticOrInvalidWindows() {
        assertFalse(MotionProbeModel.likelyWalking(DoubleArray(32){1.0}))
        assertFalse(MotionProbeModel.likelyWalking(DoubleArray(32){Double.NaN}))
        assertFalse(MotionProbeModel.likelyWalking(DoubleArray(31){1.0}))
        assertTrue(MotionProbeModel.likelyWalking(DoubleArray(32){1.0 + .21*kotlin.math.sin(it*1.2)}))
    }
}
