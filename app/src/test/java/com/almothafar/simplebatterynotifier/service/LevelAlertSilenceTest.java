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

	/** Where the "Mute alerts in silent mode" switch #448 replaced was stored. */
	private static final String OLD_MUTE_KEY = "key_notifications_apply_silent_mode";

	private Context context;
	private SharedPreferences prefs;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
		prefs = PreferenceManager.getDefaultSharedPreferences(context);
	}

	@Test
	public void byDefault_onlyTheCriticalAlertPlaysInSilentModeAndDoNotDisturb() {
		assertTrue(alert(AlertType.CRITICAL).soundsWhileSilenced);
		assertFalse(alert(AlertType.WARNING).soundsWhileSilenced);
		assertFalse(alert(AlertType.FULL).soundsWhileSilenced);
	}

	/**
	 * An install that had the old "Mute alerts in silent mode" on has {@code true} saved under the old key. Read as "Play alerts in silent mode and Do Not
	 * Disturb", it would play every alert for exactly the people who had silenced them. Only the start-up step reads it, and only for the critical switch
	 * (BattWatchApplicationTest).
	 */
	@Test
	public void theOldMuteSetting_doesNotDecideTheAlerts() {
		prefs.edit().putBoolean(OLD_MUTE_KEY, true).commit();

		assertFalse(alert(AlertType.WARNING).soundsWhileSilenced);
	}

	@Test
	public void withPlayAlertsOn_everyAlertPlays() {
		save(R.string._pref_key_play_alerts_when_silenced, true);

		assertTrue(alert(AlertType.WARNING).soundsWhileSilenced);
		assertTrue(alert(AlertType.FULL).soundsWhileSilenced);
	}

	@Test
	public void withTheCriticalSwitchOff_theCriticalAlertStaysSilentToo() {
		save(R.string._pref_key_play_critical_when_silenced, false);

		assertFalse(alert(AlertType.CRITICAL).soundsWhileSilenced);
	}

	@Test
	public void duringQuietHours_onlyTheCriticalAlertPlays() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, true);

		assertTrue(alert(AlertType.CRITICAL).alertsAllowed);
		assertFalse(alert(AlertType.WARNING).alertsAllowed);
	}

	@Test
	public void duringQuietHours_theCriticalAlertStaysQuietOnceItsSwitchIsOff() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, true);
		save(R.string._pref_key_play_critical_in_quiet_hours, false);

		assertFalse(alert(AlertType.CRITICAL).alertsAllowed);
	}

	/** Quiet hours stand on their own (#448): playing every alert in silent mode does not open them up. */
	@Test
	public void duringQuietHours_alertsStayQuietEvenWhenEveryAlertPlaysInSilentMode() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, true);
		save(R.string._pref_key_play_alerts_when_silenced, true);

		assertFalse(alert(AlertType.WARNING).alertsAllowed);
	}

	/** Each critical switch decides its own card only. */
	@Test
	public void theSilentModeCriticalSwitch_leavesQuietHoursAlone() {
		quietTimesAroundNow();
		save(R.string._pref_key_notifications_time_range, true);
		save(R.string._pref_key_play_critical_when_silenced, false);

		assertTrue(alert(AlertType.CRITICAL).alertsAllowed);
	}

	@Test
	public void theQuietHoursCriticalSwitch_leavesSilentModeAlone() {
		save(R.string._pref_key_play_critical_in_quiet_hours, false);

		assertTrue(alert(AlertType.CRITICAL).soundsWhileSilenced);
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
