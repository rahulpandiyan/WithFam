package app.withfam.mobile

import java.time.Instant
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FamilyAccessTest {
    private val home=CirclePlace("h","Home",0.0,0.0,100.0,"a","A")
    private val park=home.copy(id="p",label="Park",lon=.01)
    private val places=listOf(home,park)
    private val first=Pin("a",0.0,0.0,5.0,Instant.EPOCH)
    private val second=first.copy(subject="b",lon=.02)

    @Test fun balancesTheLongestDistance() {
        val result=meetingChoice(places,listOf(first,second),0)!!
        assertEquals(park,result.place)
        assertEquals(1112.0,result.farthest,1.0)
    }

    @Test fun excludesOldAndRepeatedLocations() {
        assertNull(meetingChoice(places,listOf(first,first),0))
        assertNull(meetingChoice(places,listOf(first,second.copy(time=Instant.ofEpochMilli(-120001))),0))
        assertNull(meetingChoice(listOf(home),listOf(first,second),0))
    }

    @Test fun acceptsIndianAndInternationalNumbers() {
        assertEquals("+919876543210",profilePhone("98765 43210"))
        assertEquals("+14155550123",profilePhone("+1 (415) 555-0123"))
        assertNull(profilePhone("+91 98765"))
        assertNull(profilePhone("123*456#789"))
    }
}
