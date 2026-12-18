package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.LocalTime;
import java.util.Locale;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Which level alerts sound through a silenced phone and through quiet hours, read from the settings the way a level alert reads them (#448). The rules are
 * {@link QuietHoursTest}'s; this pins the keys and defaults they are fed, which is where a wrong default would hide.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LevelAlertSilenceTest {

	/** The mute switch's key before #448, where opening Notification behaviour stored the old default. */
	private static final String OLD_MUTE_KEY = "key_notifications_apply_silent_mode";

	private Context context;
	private SharedPreferences prefs;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
		prefs = PreferenceManager.getDefaultSharedPreferences(context);
	}

	@Test
	public void byDefault_onlyTheCriticalAlertSoundsThroughSilentModeAndDoNotDisturb() {
		assertTrue(alert(AlertType.CRITICAL).soundsWhileSilenced);
		assertFalse(alert(AlertType.WARNING).soundsWhileSilenced);
		assertFalse(alert(AlertType.FULL).soundsWhileSilenced);
	}

	/** Most installs have the old default saved under the old key. Read, it would take the new default away from all of them. */
	@Test
	public void theOldMuteSetting_isLeftUnread() {
		prefs.edit().putBoolean(OLD_MUTE_KEY, false).commit();

		assertFalse(alert(AlertType.WARNING).soundsWhileSilenced);
	}

	@Test
	public void withMutingOff_everyAlertSoundsThrough() {
		save(R.string._pref_key_notifications_mute_when_silenced, false);

		assertTrue(alert(AlertType.WARNING).soundsWhileSilenced);
		assertTrue(alert(AlertType.FULL).soundsWhileSilenced);
	}

	@Test
	public void withTheCriticalSwitchOff_theCriticalAlertFollowsThePhoneToo() {
		save(R.string._pref_key_critical_alerts_sound, false);

		assertFalse(alert(AlertType.CRITICAL).soundsWhileSilenced);
	}

	@Test
	public void duringQuietHours_onlyTheCriticalAlertSounds() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, true);

		assertTrue(alert(AlertType.CRITICAL).alertsAllowed);
		assertFalse(alert(AlertType.WARNING).alertsAllowed);
	}

	@Test
	public void duringQuietHours_theCriticalAlertStaysQuietOnceItsSwitchIsOff() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, true);
		save(R.string._pref_key_critical_alerts_sound, false);

		assertFalse(alert(AlertType.CRITICAL).alertsAllowed);
	}

	@Test
	public void withQuietHoursOff_theQuietTimesDoNothing() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, false);

		assertTrue(alert(AlertType.WARNING).alertsAllowed);
	}

	private NotificationConfig alert(AlertType type) {
		return new NotificationConfig(context, prefs, type, 50);
	}

	private void save(int keyRes, boolean value) {
		prefs.edit().putBoolean(context.getString(keyRes), value).commit();
	}

	/**
	 * Saved times whose allowed window is one minute long and starts two minutes from now, so now falls in the quiet part whatever time of day the suite runs
	 * at, without freezing the clock.
	 */
	private void quietTimesAroundNow() {
		final LocalTime allowedFrom = LocalTime.now().plusMinutes(2);
		prefs.edit()
		     .putString(context.getString(R.string._pref_key_notifications_time_range_start), asHourMinute(allowedFrom))
		     .putString(context.getString(R.string._pref_key_notifications_time_range_end), asHourMinute(allowedFrom.plusMinutes(1)))
		     .commit();
	}

	private static String asHourMinute(LocalTime time) {
		return String.format(Locale.ROOT, "%02d:%02d", time.getHour(), time.getMinute());
	}
}
