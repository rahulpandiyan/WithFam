package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RideEvidenceTest {
    private fun sequence(moving: Boolean=true, interrupted: Boolean=false): RideEvidence {
        val ride=RideEvidence()
        if(moving) ride.fix(1000,11.0,5f)
        ride.fix(16000,11.0,5f)
        ride.sample(17000,36.0,5.0)
        for(i in 1..110) if(!interrupted || i>15) ride.sample(17000+i*20L,9.8,.04)
        return ride
    }
    @Test fun requiresTwoFreshStopsAndDeduplicates() {
        val e=sequence()
        assertFalse(e.fix(25000,.1,5f))
        assertFalse(e.fix(25000,.1,5f))
        assertTrue(e.fix(35000,.1,5f))
        assertFalse(e.fix(45000,.1,5f))
    }
    @Test fun rejectsDropsSensorGapsAndContinuedTravel() {
        for(e in listOf(sequence(false),sequence(interrupted=true))) {
            assertFalse(e.fix(25000,.1,5f))
            assertFalse(e.fix(35000,.1,5f))
        }
        val e=sequence()
        assertFalse(e.fix(25000,8.0,5f))
        assertFalse(e.fix(35000,.1,5f))
        assertFalse(e.fix(45000,.1,5f))
    }
    @Test fun staleOrUnreliableFixesCannotConfirm() {
        val e=sequence()
        assertFalse(e.fix(25000,.1,60f))
        assertFalse(e.fix(35000,.1,5f))
        assertFalse(e.fix(45000,.1,5f))
        val delayed=sequence()
        assertFalse(delayed.fix(57000,.1,5f))
        assertFalse(delayed.fix(67000,.1,5f))
    }
    @Test fun checkNeedsConsentAndExpiredForegroundCountdown() {
        assertEquals(RideAction.WAIT,rideAction(1,true,true,false))
        assertEquals(RideAction.CANCEL,rideAction(0,false,true,false))
        assertEquals(RideAction.CANCEL,rideAction(-6000,true,true,false))
        assertEquals(RideAction.PROMPT_ONLY,rideAction(0,true,false,false))
        assertEquals(RideAction.PROMPT_ONLY,rideAction(0,true,true,true))
        assertEquals(RideAction.ASK_CIRCLE,rideAction(0,true,true,false))
    }
    @Test fun summaryIncludesSignalGapsAndSkipsBadSpeed() {
        val r=RideSummary(1000)
        assertTrue(r.finish(11000).contains("No reliable"))
        r.record(4000,10.0,5f)
        r.record(12000,50.0,60f)
        r.record(31000,9.0,4f)
        assertEquals("0 min 33 s · Peak 36 km/h · 2 reliable speed readings · Longest gap 27 s",r.finish(34000))
        assertTrue(r.finish(101000).endsWith("gap 70 s"))
    }
    @Test fun overlappingVehiclesUseOneLabel() {
        assertEquals("Motorized travel", TravelMode.grouped(listOf(-4.0,-4.0,1.0,1.0,1.0)))
        assertEquals("Cycling",TravelMode.grouped(listOf(0.0,8.0,0.0,0.0,0.0)))
        assertNull(TravelMode.grouped(listOf(0.0,0.0,0.0,0.0,0.0)))
    }
    @Test fun featuresMatchPythonParityFixture() {
        // Window and expected 23 features computed by research/train_v2.py
        // (numpy rFFT) for this exact input. Guards Kotlin DFT parity.
        val window=doubleArrayOf(10.490413654539713,11.437562659329071,11.201647700049401,11.115669010201188,8.570094358369259,8.102056506343347,9.317733848241739,9.70108481987981,11.63328432515677,11.184936779601566,9.077176144019758,8.769662879949504,7.698871659211869,8.806419358733832,11.138291475286133,10.769221512583865,10.825668681915689,9.476077795641036,7.56278206627274,8.95148847628572,9.784750644816572,10.958502942967195,12.205487271005774,10.098593283193571,9.080511775419376,8.778024025608305,8.452995673472884,10.957721946215818,11.656775293167737,10.85061267277982,10.481174567083885,8.105908785497922,8.02403640432716,9.690156842004424,10.071319960605194,11.587916934288668,10.771769033466432,8.48952769064022,8.49924864960438,7.990763043192911,9.343186411747352,11.599643498517668,10.799501488942768,10.427905355970319,9.156430895435147,7.596074909295843,9.42413378699994,10.452390168812439,11.255699494011512,12.02683950246377,9.629586345460304,8.666728921235237,8.85650563997254,8.868815303509514,11.31781903912023,11.672451990844126,10.333661411522927,9.82522452282734,7.773826029060689,8.116351225524104,10.138315358792765,10.385448877106365,11.425070990130902,10.31752350860892,8.01682028176975,8.44626999022866,8.475619323209973,9.931032558576433,11.963527276434391,10.699906783478937,9.989757852370895,8.929410454522312,7.778997042704932,9.95956005682837,11.023779805144924,11.341975974391705,11.651295907091448,9.100431393806106,8.327709020542983,9.037300724709677)
        val expected=doubleArrayOf(0.2508645784788614,0.09382685305363439,1.8479610921177354,0.8739433034208347,0.472102151098305,-0.24755119345238574,-0.7315637820313158,-0.8065735978343721,0.0535837137220644,0.717777385955398,0.3695484483443819,-0.9256552877185835,-0.10201178495225705,0.7999829012458968,-3.8680443897263412,-7.219196547240679,-0.1370317212384349,-6.332285029417608,-2.25715408482752,0.3,0.1614666959275309,0.2911392405063291,0.3738892308871414)
        val actual=TravelMode.features(window)
        assertNotNull(actual)
        assertEquals(23,actual!!.size)
        for (i in expected.indices) assertEquals(expected[i],actual[i],1e-6,"feature $i")
        // Independent forest traversal gives 73.97% walking, below the 80% cutoff.
        assertArrayEquals(doubleArrayOf(.739650869955,.090187969732,.070640337796,.099520822517,0.0),
            TravelMode.probabilities(actual),1e-8)
        assertNull(TravelMode.estimate(window))
        assertNull(TravelMode.classify(actual.apply { this[0]=Double.NaN }))
    }
    @Test fun modeRejectsInvalidOrStillWindows() {
        assertNull(TravelMode.estimate(DoubleArray(80){9.81}))
        assertNull(TravelMode.estimate(DoubleArray(80){Double.NaN}))
        assertNull(TravelMode.estimate(DoubleArray(79)))
    }
}
