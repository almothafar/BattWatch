package com.almothafar.simplebatterynotifier.ui;

import com.almothafar.simplebatterynotifier.model.BatteryHealthGrade;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * When the app asks for a review on Google Play (#172). The fields hold a good moment, and each test spoils one condition of it.
 */
public class ReviewMomentTest {

	private static final long NOW = 1_800_000_000_000L;

	private BatteryHealthGrade grade = BatteryHealthGrade.EXCELLENT;
	private boolean readingTrusted = true;
	private int level = 41;
	private final int warningLevel = 40;
	private boolean temperatureAlertOn = false;
	private int daysInUse = 14;
	private long lastAskedAt = 0;

	@Test
	public void aHealthyBattery_twoWeeksIn_neverAsked_isAGoodMoment() {
		assertTrue(isGoodMoment());
	}

	@Test
	public void onlyAnExcellentOrGoodBattery_isGoodNews() {
		for (final BatteryHealthGrade each : BatteryHealthGrade.values()) {
			grade = each;
			assertEquals(each.name(), each == BatteryHealthGrade.EXCELLENT || each == BatteryHealthGrade.GOOD, isGoodMoment());
		}
	}

	@Test
	public void aReadingTheAppDoesNotTrust_isNoGoodNews() {
		readingTrusted = false;

		assertFalse(isGoodMoment());
	}

	@Test
	public void atTheWarningLevel_itStaysQuiet() {
		level = warningLevel;

		assertFalse(isGoodMoment());
	}

	@Test
	public void whileATemperatureAlertIsOn_itStaysQuiet() {
		temperatureAlertOn = true;

		assertFalse(isGoodMoment());
	}

	@Test
	public void beforeTwoWeeksOfUse_itStaysQuiet() {
		daysInUse = 13;

		assertFalse(isGoodMoment());
	}

	@Test
	public void itAsksAgain_onlyOnceFourMonthsHavePassed() {
		lastAskedAt = NOW - TimeUnit.DAYS.toMillis(120);
		assertTrue(isGoodMoment());

		lastAskedAt++;
		assertFalse(isGoodMoment());
	}

	private boolean isGoodMoment() {
		final ReviewMoment moment = new ReviewMoment(
				grade,
				readingTrusted,
				level,
				warningLevel,
				temperatureAlertOn,
				daysInUse,
				lastAskedAt);
		return moment.isGood(NOW);
	}
}
