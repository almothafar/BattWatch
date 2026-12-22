package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * {@link VibrationPattern} and the vibration half of {@link SeverityBucket} (#449): the timings chosen by feel on a phone, the pattern each level starts on,
 * and what a stored pick reads back as.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VibrationPatternTest {

	private final Context context = ApplicationProvider.getApplicationContext();
	private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);

	/** Restated from #449's table, behind the leading wait Android expects: without it, every buzz would play as a pause and every pause as a buzz. */
	@Test
	public void everyPattern_playsTheTimingsThatWereChosen() {
		assertArrayEquals(new long[]{0, 800, 300, 800, 300, 800}, VibrationPattern.THREE_LONG.timings());
		assertArrayEquals(new long[]{0, 150, 500, 150, 150, 150}, VibrationPattern.TAP_THEN_TWO.timings());
		assertArrayEquals(new long[]{0, 500, 250, 500}, VibrationPattern.TWO_BUZZES.timings());
		assertArrayEquals(new long[]{0, 120, 120, 120, 120, 120, 120, 120, 120, 120}, VibrationPattern.FIVE_TAPS.timings());
		assertArrayEquals(new long[]{0, 120, 120, 120, 600, 120, 120, 120}, VibrationPattern.HEARTBEAT.timings());
	}

	@Test
	public void everyPattern_hasItsOwnName() {
		final Set<String> names = new HashSet<>();
		for (VibrationPattern pattern : VibrationPattern.values()) {
			assertTrue(pattern + " shares its name with another pattern", names.add(context.getString(pattern.nameRes())));
		}
	}

	@Test
	public void eachBucket_startsOnItsOwnPattern() {
		assertSame(VibrationPattern.THREE_LONG, SeverityBucket.CRITICAL.vibration(context));
		assertSame(VibrationPattern.TAP_THEN_TWO, SeverityBucket.WARNING.vibration(context));
		assertSame(VibrationPattern.TWO_BUZZES, SeverityBucket.DEFAULT.vibration(context));
	}

	/** The stored ids are spelled out: built from the enum, a renamed id would pass here and forget every pick already made with it. */
	@Test
	public void aStoredPick_readsBack() {
		assertStoredAs("three_long", VibrationPattern.THREE_LONG);
		assertStoredAs("tap_then_two", VibrationPattern.TAP_THEN_TWO);
		assertStoredAs("two_buzzes", VibrationPattern.TWO_BUZZES);
		assertStoredAs("five_taps", VibrationPattern.FIVE_TAPS);
		assertStoredAs("heartbeat", VibrationPattern.HEARTBEAT);
	}

	/** Settings restored from a newer version can hold a pattern this one doesn't have. */
	@Test
	public void aPatternThisBuildDoesNotKnow_fallsBackToTheDefault() {
		prefs.edit().putString("key_critical_vibration", "morse_code").commit();

		assertSame(VibrationPattern.THREE_LONG, SeverityBucket.CRITICAL.vibration(context));
	}

	@Test
	public void forVibrationKey_findsEachBucket_andNothingElse() {
		assertSame(SeverityBucket.CRITICAL, SeverityBucket.forVibrationKey(context, "key_critical_vibration"));
		assertSame(SeverityBucket.WARNING, SeverityBucket.forVibrationKey(context, "key_warning_vibration"));
		assertSame(SeverityBucket.DEFAULT, SeverityBucket.forVibrationKey(context, "key_default_vibration"));
		assertNull(SeverityBucket.forVibrationKey(context, context.getString(R.string._pref_key_notifications_vibrate)));
		assertNull(SeverityBucket.forVibrationKey(context, SeverityBucket.CRITICAL.soundKey(context)));
		assertNull(SeverityBucket.forVibrationKey(context, null));
	}

	private void assertStoredAs(String storedId, VibrationPattern pattern) {
		SeverityBucket.WARNING.storeVibration(context, pattern);

		assertEquals(storedId, prefs.getString("key_warning_vibration", null));
		assertSame(pattern, SeverityBucket.WARNING.vibration(context));
	}
}
