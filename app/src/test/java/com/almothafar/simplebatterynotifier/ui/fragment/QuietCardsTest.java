package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;

import androidx.preference.Preference;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.ui.SettingsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The "Silent mode and Do Not Disturb" and "Quiet hours" cards on Notification behaviour (#448): which rows show and grey out as their switches move.
 * Nothing greys out because of quiet hours; the rows under them hide instead.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class QuietCardsTest {

	private final Context context = ApplicationProvider.getApplicationContext();
	private ActivityController<SettingsActivity> controller;

	@Before
	public void showBehaviourScreen() {
		controller = Robolectric.buildActivity(SettingsActivity.class).setup();
		SettingsScreen.show(controller, R.string.pref_category_behaviour);
	}

	@After
	public void tearDown() {
		controller.close();
	}

	@Test
	public void theSilentModeCriticalSwitch_greysOutWhileEveryAlertPlays() {
		final Preference critical = row(R.string._pref_key_play_critical_when_silenced);
		assertTrue("alerts stay silent by default, so the critical exception matters", critical.isEnabled());

		row(R.string._pref_key_play_alerts_when_silenced).performClick();

		assertFalse("every alert plays, so the exception has nothing to add", critical.isEnabled());
	}

	/** The critical switch answers to the switch above it alone: turning quiet hours on neither greys it out nor brings it back. */
	@Test
	public void theSilentModeCriticalSwitch_ignoresQuietHours() {
		final Preference critical = row(R.string._pref_key_play_critical_when_silenced);

		row(R.string._pref_key_notifications_time_range).performClick();
		assertTrue(critical.isEnabled());

		row(R.string._pref_key_play_alerts_when_silenced).performClick();
		assertFalse(critical.isEnabled());
	}

	@Test
	public void theQuietHoursRows_showOnlyWhileQuietHoursAreOn() {
		assertFalse(row(R.string._pref_key_notifications_time_range_end).isVisible());
		assertFalse(row(R.string._pref_key_notifications_time_range_start).isVisible());
		assertFalse(row(R.string._pref_key_play_critical_in_quiet_hours).isVisible());

		row(R.string._pref_key_notifications_time_range).performClick();

		assertTrue(row(R.string._pref_key_notifications_time_range_end).isVisible());
		assertTrue(row(R.string._pref_key_notifications_time_range_start).isVisible());
		assertTrue(row(R.string._pref_key_play_critical_in_quiet_hours).isVisible());
	}

	/** The switch still saves an allowed window, so quiet starts where that window ends. Swapped, the two rows would turn the night inside out. */
	@Test
	public void quietFrom_isWhereTheAllowedWindowEnds() {
		assertEquals(context.getString(R.string.quiet_hours_from), String.valueOf(row(R.string._pref_key_notifications_time_range_end).getTitle()));
		assertEquals(context.getString(R.string.quiet_hours_until), String.valueOf(row(R.string._pref_key_notifications_time_range_start).getTitle()));
	}

	private Preference row(int keyRes) {
		final Preference row = SettingsScreen.current(controller).findPreference(context.getString(keyRes));
		assertNotNull("Notification behaviour has no row " + context.getString(keyRes), row);
		return row;
	}
}
