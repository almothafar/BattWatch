package com.almothafar.simplebatterynotifier.service;

import org.junit.Test;
import org.junit.experimental.runners.Enclosed;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collection;

import static org.junit.Assert.assertEquals;

/**
 * Unit tests for the pure quiet-hours / silent-mode policy in {@link QuietHours}: the time-range check,
 * the critical-override gating, the silenced-phone rule and the corrupt-bound fallback.
 * Times are expressed as minutes since midnight (hour * 60 + minute).
 */
@RunWith(Enclosed.class)
public class QuietHoursTest {

	/**
	 * {@link QuietHours#isWithinTimeRange(int, int, int)} across daytime, overnight-wrap and
	 * degenerate windows. The label documents each row's intent.
	 */
	@RunWith(Parameterized.class)
	public static class TimeRange {

		// Daytime window 08:00 (480) – 23:00 (1380)
		private static final int DAY_START = 8 * 60;
		private static final int DAY_END = 23 * 60;

		// Overnight window 22:00 (1320) – 06:00 (360)
		private static final int NIGHT_START = 22 * 60;
		private static final int NIGHT_END = 6 * 60;

		@Parameter(0) public String label;
		@Parameter(1) public int now;
		@Parameter(2) public int start;
		@Parameter(3) public int end;
		@Parameter(4) public boolean expected;

		@Parameters(name = "{0}")
		public static Collection<Object[]> data() {
			return Arrays.asList(new Object[][]{
					{"daytime inside", 10 * 60, DAY_START, DAY_END, true},
					{"daytime before start excluded", 6 * 60 + 40, DAY_START, DAY_END, false},
					{"daytime start is inclusive", DAY_START, DAY_START, DAY_END, true},
					{"daytime end is exclusive", DAY_END, DAY_START, DAY_END, false},
					{"overnight late night inside", 22 * 60 + 30, NIGHT_START, NIGHT_END, true},
					{"overnight early morning inside", 2 * 60, NIGHT_START, NIGHT_END, true},
					{"overnight midday outside", 12 * 60, NIGHT_START, NIGHT_END, false},
					// Overnight window whose start/end share the same hour bucket (22:30 -> 22:00). The old
					// hour-only logic mishandled this; the minute-based logic must not.
					{"same-hour-bucket 23:30 inside", 23 * 60 + 30, 22 * 60 + 30, 22 * 60, true},
					{"same-hour-bucket 22:15 outside", 22 * 60 + 15, 22 * 60 + 30, 22 * 60, false},
					// start == end means the whole day is covered.
					{"equal times means whole day (00:00)", 0, 10 * 60, 10 * 60, true},
					{"equal times means whole day (23:59)", 23 * 60 + 59, 10 * 60, 10 * 60, true},
			});
		}

		@Test
		public void matchesExpected() {
			assertEquals(label, expected, QuietHours.isWithinTimeRange(now, start, end));
		}
	}

	/** {@link QuietHours#alertsAllowedNow(boolean, AlertType, boolean)} — quiet-hours gating with the critical override (issue #111). */
	@RunWith(Parameterized.class)
	public static class AlertsAllowedNow {

		@Parameter(0) public boolean withinWindow;
		@Parameter(1) public AlertType type;
		@Parameter(2) public boolean playCriticalInQuietHours;
		@Parameter(3) public boolean expected;

		@Parameters(name = "within={0} type={1} override={2} -> {3}")
		public static Collection<Object[]> data() {
			return Arrays.asList(new Object[][]{
					{true, AlertType.WARNING, false, true},    // inside window -> always allowed
					{true, AlertType.CRITICAL, false, true},   // inside window -> allowed even without the override
					{false, AlertType.WARNING, true, false},   // outside, non-critical -> silenced
					{false, AlertType.FULL, true, false},      // the full alert is no critical one either
					{false, AlertType.CRITICAL, true, true},   // outside, critical breaks through when enabled
					{false, AlertType.CRITICAL, false, false}, // outside, critical silenced when override off
			});
		}

		@Test
		public void matchesExpected() {
			assertEquals(expected, QuietHours.alertsAllowedNow(withinWindow, type, playCriticalInQuietHours));
		}
	}

	/**
	 * {@link QuietHours#soundsWhileSilenced(boolean, AlertType, boolean)}: alerts follow silent mode and Do Not Disturb unless every alert plays, and the
	 * critical alert plays on its own switch (#448).
	 */
	@RunWith(Parameterized.class)
	public static class SoundsWhileSilenced {

		@Parameter(0) public boolean playAlertsWhenSilenced;
		@Parameter(1) public AlertType type;
		@Parameter(2) public boolean playCriticalWhenSilenced;
		@Parameter(3) public boolean expected;

		@Parameters(name = "playAlerts={0} type={1} playCritical={2} -> {3}")
		public static Collection<Object[]> data() {
			return Arrays.asList(new Object[][]{
					{false, AlertType.WARNING, true, false},   // an ordinary alert follows the phone, whatever the critical switch says
					{false, AlertType.FULL, true, false},      // the full alert too
					{false, AlertType.CRITICAL, true, true},   // the critical alert plays while its switch is on
					{false, AlertType.CRITICAL, false, false}, // and follows the phone once its switch is off
					{true, AlertType.WARNING, false, true},    // every alert plays once the first switch is on
					{true, AlertType.CRITICAL, false, true},   // the critical alert too, whatever its own switch says
			});
		}

		@Test
		public void matchesExpected() {
			assertEquals(expected, QuietHours.soundsWhileSilenced(playAlertsWhenSilenced, type, playCriticalWhenSilenced));
		}
	}

	/**
	 * {@link QuietHours#boundOrDefaultMinutes(String, String)} — a corrupt stored quiet-hours bound
	 * falls back to that bound's default instead of crashing the alert path (issue #154). Runs under
	 * Robolectric because the fallback is logged.
	 */
	@RunWith(RobolectricTestRunner.class)
	@Config(sdk = 34)
	public static class BoundOrDefaultMinutes {

		private static final String DEFAULT_START = "06:30";

		@Test
		public void validStoredBoundWins() {
			assertEquals(22 * 60 + 15, QuietHours.boundOrDefaultMinutes("22:15", DEFAULT_START));
		}

		@Test
		public void malformedStoredBoundFallsBackToDefault() {
			assertEquals(6 * 60 + 30, QuietHours.boundOrDefaultMinutes("ab:cd", DEFAULT_START));
			assertEquals(6 * 60 + 30, QuietHours.boundOrDefaultMinutes(null, DEFAULT_START));
			assertEquals(6 * 60 + 30, QuietHours.boundOrDefaultMinutes("25:99", DEFAULT_START));
		}

		@Test
		public void unparseableDefaultFloorsAtMidnightInsteadOfPropagating() {
			// Can't happen with the real resource constants; the floor just keeps the impossible
			// case inside the valid minutes-of-day range.
			assertEquals(0, QuietHours.boundOrDefaultMinutes("bad", "also bad"));
		}
	}
}
