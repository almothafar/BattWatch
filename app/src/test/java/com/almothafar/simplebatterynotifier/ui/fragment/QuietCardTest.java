package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;

import androidx.preference.Preference;
import androidx.preference.TwoStatePreference;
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
 * The "When alerts stay quiet" card on Notification behaviour (#448): which of its rows show, grey out and change their wording as its switches move.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class QuietCardTest {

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
	public void theTimes_showOnlyWhileQuietHoursAreOn() {
		assertFalse(row(R.string._pref_key_notifications_time_range_end).isVisible());
		assertFalse(row(R.string._pref_key_notifications_time_range_start).isVisible());

		row(R.string._pref_key_notifications_time_range).performClick();

		assertTrue(row(R.string._pref_key_notifications_time_range_end).isVisible());
		assertTrue(row(R.string._pref_key_notifications_time_range_start).isVisible());
	}

	/** The switch still saves an allowed window, so quiet starts where that window ends. Swapped, the two rows would turn the night inside out. */
	@Test
	public void quietFrom_isWhereTheAllowedWindowEnds() {
		assertEquals(context.getString(R.string.quiet_hours_from), String.valueOf(row(R.string._pref_key_notifications_time_range_end).getTitle()));
		assertEquals(context.getString(R.string.quiet_hours_until), String.valueOf(row(R.string._pref_key_notifications_time_range_start).getTitle()));
	}

	@Test
	public void theCriticalSwitch_greysOutOnlyWhileMuteAndQuietHoursAreBothOff() {
		final Preference critical = row(R.string._pref_key_critical_alerts_sound);
		assertTrue("muting is on by default, so there is something to get through", critical.isEnabled());

		row(R.string._pref_key_notifications_mute_when_silenced).performClick();
		assertFalse("every alert already sounds, so the switch has nothing to do", critical.isEnabled());

		row(R.string._pref_key_notifications_time_range).performClick();
		assertTrue("quiet hours are something to get through", critical.isEnabled());
	}

	@Test
	public void muteOnLine_namesTheCriticalExceptionOnlyWhileTheCriticalSwitchIsOn() {
		final TwoStatePreference mute = (TwoStatePreference) row(R.string._pref_key_notifications_mute_when_silenced);
		assertEquals(context.getString(R.string.mute_alerts_in_silent_mode_summary_on_except_critical), String.valueOf(mute.getSummaryOn()));

		row(R.string._pref_key_critical_alerts_sound).performClick();

		assertEquals(context.getString(R.string.mute_alerts_in_silent_mode_summary_on), String.valueOf(mute.getSummaryOn()));
	}

	private Preference row(int keyRes) {
		final Preference row = SettingsScreen.current(controller).findPreference(context.getString(keyRes));
		assertNotNull("Notification behaviour has no row " + context.getString(keyRes), row);
		return row;
	}
}
