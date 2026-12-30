package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TravelAnimationTest {
    @Test
    fun mapsActiveTravelModesTo3dTransportAssets() {
        assertEquals(R.drawable.mode_3d_walk, travelAnimationRes(Travel.WALK))
        assertEquals(R.drawable.mode_3d_walk, travelAnimationRes(Travel.RUN))
        assertEquals(R.drawable.mode_3d_cycle, travelAnimationRes(Travel.CYCLE))
        assertEquals(R.drawable.mode_3d_bike, travelAnimationRes(Travel.MOTO))
        assertEquals(R.drawable.mode_3d_bike, travelAnimationRes(Travel.RIDE))
        assertEquals(R.drawable.mode_3d_auto, travelAnimationRes(Travel.AUTO))
        assertEquals(R.drawable.mode_3d_car, travelAnimationRes(Travel.CAR))
        assertEquals(R.drawable.mode_3d_transit, travelAnimationRes(Travel.BUS))
        assertEquals(R.drawable.mode_3d_transit, travelAnimationRes(Travel.RAIL))
        assertNull(travelAnimationRes(Travel.STILL))
        assertNull(travelAnimationRes(Travel.MOVING))
        assertNull(travelAnimationRes(null))
    }

    @Test
    fun mapsStoredModeBadgesTo3dTransportAssets() {
        assertEquals(R.drawable.mode_3d_car, travelAnimationResForBadge("Car"))
        assertEquals(R.drawable.mode_3d_bike, travelAnimationResForBadge("Motorbike"))
        assertEquals(R.drawable.mode_3d_auto, travelAnimationResForBadge("Auto"))
        assertEquals(R.drawable.mode_3d_transit, travelAnimationResForBadge("Bus"))
        assertEquals(R.drawable.mode_3d_transit, travelAnimationResForBadge("Train"))
        assertEquals(R.drawable.mode_3d_cycle, travelAnimationResForBadge("Cycling"))
        assertNull(travelAnimationResForBadge("Stopped"))
        assertNull(travelAnimationResForBadge(null))
    }

    @Test
    fun mapsActiveTravelModesToAnimatedWebpAssets() {
        assertEquals(R.drawable.anim_mode_walk, travelAnimatedWebpRes(Travel.WALK))
        assertEquals(R.drawable.anim_mode_walk, travelAnimatedWebpRes(Travel.RUN))
        assertEquals(R.drawable.anim_mode_cycle, travelAnimatedWebpRes(Travel.CYCLE))
        assertEquals(R.drawable.anim_mode_bike, travelAnimatedWebpRes(Travel.MOTO))
        assertEquals(R.drawable.anim_mode_bike, travelAnimatedWebpRes(Travel.RIDE))
        assertEquals(R.drawable.anim_mode_auto, travelAnimatedWebpRes(Travel.AUTO))
        assertEquals(R.drawable.anim_mode_car, travelAnimatedWebpRes(Travel.CAR))
        assertEquals(R.drawable.anim_mode_transit, travelAnimatedWebpRes(Travel.BUS))
        assertEquals(R.drawable.anim_mode_transit, travelAnimatedWebpRes(Travel.RAIL))
        assertEquals(R.drawable.anim_mode_walk, travelAnimatedWebpResForBadge("Walking"))
        assertEquals(R.drawable.anim_mode_bike, travelAnimatedWebpResForBadge("Riding"))
        assertNull(travelAnimatedWebpRes(Travel.STILL))
        assertNull(travelAnimatedWebpRes(Travel.MOVING))
        assertNull(travelAnimatedWebpRes(null))
    }
}
