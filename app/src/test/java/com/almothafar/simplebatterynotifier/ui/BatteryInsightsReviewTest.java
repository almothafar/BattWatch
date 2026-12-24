package com.almothafar.simplebatterynotifier.ui;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
import android.os.Looper;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.model.BatteryHealthGrade;
import com.almothafar.simplebatterynotifier.receiver.BatteryLevelReceiver;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.robolectric.Shadows.shadowOf;

/**
 * Battery insights asks for a review (#172) once the user has had time to read it, and only in a good moment. The rules of a good moment are
 * {@link ReviewMomentTest}'s; here each condition is changed where the app keeps it, to show that the screen passes it on. {@code ReviewCard} is replaced, so
 * this holds in both builds.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BatteryInsightsReviewTest {

	/** The key {@code BatteryHealthTracker} keeps the first-use date under; it only ever writes the current time there itself. */
	private static final String FIRST_USE_KEY = "_battery_health_first_use_date";

	private static final Duration UNTIL_ASKED = Duration.ofSeconds(3);

	/** Well short of that: opening the screen moves the test clock by some 30 ms of its own. */
	private static final Duration NOT_YET = Duration.ofMillis(2_500);

	private final Application application = ApplicationProvider.getApplicationContext();
	private MockedStatic<ReviewCard> card;

	@Before
	public void setUp() {
		card = mockStatic(ReviewCard.class);
		publishBattery(80);
		inUseFor(30);
	}

	@After
	public void tearDown() {
		card.close();
	}

	@Test
	public void aHealthyBattery_isAskedAbout_onceTheScreenHasBeenReadForAWhile() {
		try (ActivityController<BatteryInsightsActivity> insights = open()) {
			wait(NOT_YET);
			assertNotAsked();

			wait(UNTIL_ASKED.minus(NOT_YET));
			card.verify(() -> ReviewCard.show(insights.get()));
		}
	}

	@Test
	public void leavingBeforeThat_takesTheAskAlong() {
		try (ActivityController<BatteryInsightsActivity> insights = open()) {
			wait(NOT_YET);
			insights.pause();

			wait(UNTIL_ASKED);
			assertNotAsked();
		}
	}

	@Test
	public void aNewUser_isNotAsked() {
		inUseFor(13);

		assertNotAskedOnAVisit();
	}

	@Test
	public void aRecentAsk_isNotRepeated() {
		AppPrefs.setReviewAskedAt(application, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(100));

		assertNotAskedOnAVisit();
	}

	@Test
	public void aLowBattery_isNoTimeToAsk() {
		publishBattery(AppPrefs.warningLevel(application));

		assertNotAskedOnAVisit();
	}

	@Test
	public void aHotBattery_isNoTimeToAsk_untilItHasCooled() {
		monitoringSees(50);
		assertNotAskedOnAVisit();

		monitoringSees(30);
		try (ActivityController<BatteryInsightsActivity> insights = open()) {
			wait(UNTIL_ASKED);
			card.verify(() -> ReviewCard.show(insights.get()));
		}
	}

	@Test
	public void aWornBattery_isNoTimeToAsk() {
		BatteryHealthTracker.addTestChargeCycles(application, 600);

		assertNotAskedOnAVisit();
	}

	@Test
	public void aReadingFlaggedAsUnreliable_isNoTimeToAsk() {
		// 4421 mAh measured against 3500 entered is over 115%, too much to be believed (#94), yet it reads as an excellent battery.
		final BatteryManager batteryManager = (BatteryManager) application.getSystemService(Context.BATTERY_SERVICE);
		shadowOf(batteryManager).setIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER, 3_536_800);
		shadowOf(batteryManager).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 80);
		BatteryHealthTracker.setDesignCapacity(application, 3_500);
		assertTrue("premise: the reading is flagged", BatteryHealthTracker.isBatteryReadingUnreliable(application, 4421));
		assertEquals("premise: and still reads as good news", BatteryHealthGrade.EXCELLENT,
		             BatteryHealthTracker.gradeForPercentage(BatteryHealthTracker.getMeasuredHealthPercentage(application, 4421)));

		assertNotAskedOnAVisit();
	}

	private void assertNotAskedOnAVisit() {
		try (ActivityController<BatteryInsightsActivity> insights = open()) {
			wait(UNTIL_ASKED);
			assertNotAsked();
		}
	}

	private void assertNotAsked() {
		card.verify(() -> ReviewCard.show(any()), never());
	}

	private ActivityController<BatteryInsightsActivity> open() {
		return Robolectric.buildActivity(BatteryInsightsActivity.class).setup();
	}

	private void wait(Duration duration) {
		shadowOf(Looper.getMainLooper()).idleFor(duration);
	}

	private void inUseFor(int days) {
		PreferenceManager.getDefaultSharedPreferences(application).edit()
		                 .putLong(FIRST_USE_KEY, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days))
		                 .commit();
		assertEquals("premise: the tracker reads this date", days, BatteryHealthTracker.getDaysSinceFirstUse(application));
	}

	private void publishBattery(int level) {
		application.sendStickyBroadcast(battery(level));
		shadowOf(Looper.getMainLooper()).idle();
	}

	/** Hand the monitoring a reading at this temperature, in °C, so that it raises or ends the high-temperature alert (45 °C by default) itself. */
	private void monitoringSees(int celsius) {
		new BatteryLevelReceiver().onReceive(application, battery(80).putExtra(BatteryManager.EXTRA_TEMPERATURE, celsius * 10));
	}

	private static Intent battery(int level) {
		return new Intent(Intent.ACTION_BATTERY_CHANGED)
				.putExtra(BatteryManager.EXTRA_LEVEL, level)
				.putExtra(BatteryManager.EXTRA_SCALE, 100)
				.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
	}
}
