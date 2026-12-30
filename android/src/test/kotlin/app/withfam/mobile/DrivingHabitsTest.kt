package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DrivingHabitsTest {
    @Test
    fun detectsOverspeedingPhoneQuickPickupAndSuddenBrakeWithCooldown() {
        val detector = DrivingHabitDetector()
        val t0 = 1_700_000_000_000L

        // Start at 10 m/s (36 km/h) with screen awake -> flags PHONE_ON_ROAD only.
        val e1 = detector.observe(10_000L, t0, 10.0, 6f, screenInteractive = true)
        assertEquals(listOf(DrivingHabit.PHONE_ON_ROAD), e1.map { it.habit })

        // Jump from 10 m/s to 18 m/s (64.8 km/h) in 2 s (+4 m/s²) -> QUICK_PICKUP + OVERSPEEDING.
        val e2 = detector.observe(12_000L, t0 + 2_000L, 18.0, 6f, screenInteractive = true)
        assertEquals(
            setOf(DrivingHabit.QUICK_PICKUP, DrivingHabit.OVERSPEEDING),
            e2.map { it.habit }.toSet(),
        )

        // Cooldown prevents duplicate firing 5 seconds later.
        val eCooldown = detector.observe(17_000L, t0 + 7_000L, 18.5, 6f, screenInteractive = true)
        assertTrue(eCooldown.isEmpty())

        // Sharp drop from 18.5 m/s to 8 m/s in 2 s (-5.25 m/s²) -> SUDDEN_BRAKE.
        val eBrake = detector.observe(19_000L, t0 + 9_000L, 8.0, 6f, screenInteractive = false)
        assertEquals(listOf(DrivingHabit.SUDDEN_BRAKE), eBrake.map { it.habit })
    }

    @Test
    fun ignoresLowAccuracyFixesAndAggregatesByDay() {
        val detector = DrivingHabitDetector()
        val zone = ZoneId.of("UTC")
        val day = LocalDate.of(2026, 12, 29)
        val ts = day.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000L

        assertTrue(detector.observe(1_000L, ts, 22.0, 45f, screenInteractive = true).isEmpty())

        val counts = aggregateHabitCounts(
            listOf(
                HabitEvent(DrivingHabit.OVERSPEEDING, ts),
                HabitEvent(DrivingHabit.SUDDEN_BRAKE, ts),
                HabitEvent(DrivingHabit.QUICK_PICKUP, Instant.ofEpochMilli(ts).minusSeconds(86_400L * 10).toEpochMilli()),
            ),
            setOf(day),
            zone,
        )
        assertEquals(1, counts.overspeeding)
        assertEquals(1, counts.suddenBrake)
        assertEquals(0, counts.quickPickup)
        assertEquals(0, counts.phoneOnRoad)
    }
}
