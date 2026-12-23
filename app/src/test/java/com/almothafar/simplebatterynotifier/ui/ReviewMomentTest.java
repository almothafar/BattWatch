package com.almothafar.simplebatterynotifier.ui;

import com.almothafar.simplebatterynotifier.model.BatteryHealthGrade;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * When the app asks for a review on Google Play (#172). Each test spoils one condition of a moment that is good otherwise.
 */
public class ReviewMomentTest {

	private static final long NOW = 1_800_000_000_000L;
	private static final long NEVER_ASKED = 0;

	@Test
	public void aHealthyBattery_twoWeeksIn_neverAsked_isAGoodMoment() {
		assertTrue(new ReviewMoment(BatteryHealthGrade.EXCELLENT, true, 41, 40, 14, NEVER_ASKED).isGood(NOW));
	}

	@Test
	public void onlyAnExcellentOrGoodBattery_isGoodNews() {
		for (final BatteryHealthGrade grade : BatteryHealthGrade.values()) {
			final boolean goodNews = grade == BatteryHealthGrade.EXCELLENT || grade == BatteryHealthGrade.GOOD;
			assertEquals(grade.name(), goodNews, new ReviewMoment(grade, true, 80, 40, 30, NEVER_ASKED).isGood(NOW));
		}
	}

	@Test
	public void aReadingTheAppDoesNotTrust_isNoGoodNews() {
		assertFalse(new ReviewMoment(BatteryHealthGrade.EXCELLENT, false, 80, 40, 30, NEVER_ASKED).isGood(NOW));
	}

	@Test
	public void atTheWarningLevel_itStaysQuiet() {
		assertFalse(new ReviewMoment(BatteryHealthGrade.EXCELLENT, true, 40, 40, 30, NEVER_ASKED).isGood(NOW));
	}

	@Test
	public void beforeTwoWeeksOfUse_itStaysQuiet() {
		assertFalse(new ReviewMoment(BatteryHealthGrade.EXCELLENT, true, 80, 40, 13, NEVER_ASKED).isGood(NOW));
	}

	@Test
	public void itAsksAgain_onlyOnceFourMonthsHavePassed() {
		final long askedAt = NOW - TimeUnit.DAYS.toMillis(120);

		assertFalse(new ReviewMoment(BatteryHealthGrade.EXCELLENT, true, 80, 40, 200, askedAt + 1).isGood(NOW));
		assertTrue(new ReviewMoment(BatteryHealthGrade.EXCELLENT, true, 80, 40, 200, askedAt).isGood(NOW));
	}
}
