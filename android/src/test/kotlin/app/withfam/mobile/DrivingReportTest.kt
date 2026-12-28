package app.withfam.mobile

import java.time.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DrivingReportTest {
    private val today = LocalDate.of(2026, 1, 1)

    @Test fun weeksCrossYearBoundary() {
        assertEquals("2025-12-29", reportDays(today, 0).first().toString())
        assertEquals("2025-12-28", reportDays(today, 1).last().toString())
    }

    @Test fun localMidnightSeparatesTrips() {
        val midnight = Instant.parse("2025-12-28T18:30:00Z").toEpochMilli()
        fun trip(time: Long) = AutoTrip(id=time.toString(),startedAt=time,
            startLat=0.0,startLon=0.0,endLat=0.0,endLon=0.0)
        val rides = listOf(trip(midnight-1), trip(midnight))
        val zone = ZoneId.of("Asia/Kolkata")
        assertEquals(listOf(1,0,0,0,0,0,0), reportTrips(rides, reportDays(today,0), zone).map { it.size })
        assertEquals(listOf(rides.first()), reportTrips(rides, reportDays(today,1), zone).flatten())
    }
}
