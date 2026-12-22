package com.almothafar.simplebatterynotifier.ui.fragment;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.os.Vibrator;

import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.preference.TwoStatePreference;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.service.VibrationPattern;
import com.almothafar.simplebatterynotifier.ui.SettingsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The vibration rows on Notification behaviour and the pattern list they open (#449): what the list holds, what a tap stores and plays, and that a pick
 * reaches the live channel once the list is left.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VibrationPatternPickerTest {

	private static final String CRITICAL_KEY = "key_critical_vibration";
	private static final String WARNING_KEY = "key_warning_vibration";
	private static final String DEFAULT_KEY = "key_default_vibration";
	private static final long[] THREE_LONG = {0, 800, 300, 800, 300, 800};
	private static final long[] HEARTBEAT = {0, 120, 120, 120, 600, 120, 120, 120};
	/** Restated rather than read from {@code NotificationChannels}, which is package-private to the service package. */
	private static final String CRITICAL_BASE_ID = "battery_critical";

	private final Context context = ApplicationProvider.getApplicationContext();
	private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
	private final NotificationManager manager = context.getSystemService(NotificationManager.class);
	private ActivityController<SettingsActivity> controller;

	@Before
	public void setUp() {
		// Build the channels a pick has to replace, so what follows is a pattern changing rather than one appearing.
		NotificationService.refreshAlertChannelsIfAffected(context, CRITICAL_KEY);
		controller = Robolectric.buildActivity(SettingsActivity.class).setup();
		SettingsScreen.show(controller, R.string.pref_category_behaviour);
	}

	@After
	public void tearDown() {
		controller.close();
	}

	@Test
	public void eachRow_namesItsPattern() {
		assertEquals(context.getString(R.string.vibration_name_three_long), summaryOf(CRITICAL_KEY));
		assertEquals(context.getString(R.string.vibration_name_tap_then_two), summaryOf(WARNING_KEY));
		assertEquals(context.getString(R.string.vibration_name_two_buzzes), summaryOf(DEFAULT_KEY));
	}

	@Test
	public void theRows_greyOutWhileVibrateIsOff() {
		final TwoStatePreference vibrate = settingsRow(context.getString(R.string._pref_key_notifications_vibrate));
		for (String key : List.of(CRITICAL_KEY, WARNING_KEY, DEFAULT_KEY)) {
			assertTrue(key + " is greyed out while Vibrate is on", settingsRow(key).isEnabled());
		}

		vibrate.performClick();

		assertFalse("Vibrate did not switch off", vibrate.isChecked());
		for (String key : List.of(CRITICAL_KEY, WARNING_KEY, DEFAULT_KEY)) {
			assertFalse(key + " is not greyed out while Vibrate is off", settingsRow(key).isEnabled());
		}
	}

	@Test
	public void everyRow_opensTheFivePatterns_titledAfterTheRow_withItsDefaultTicked() {
		assertList(CRITICAL_KEY, R.string.notifications_critical_vibration, VibrationPattern.THREE_LONG);
		assertList(WARNING_KEY, R.string.notifications_warning_vibration, VibrationPattern.TAP_THEN_TWO);
		assertList(DEFAULT_KEY, R.string.notifications_default_vibration, VibrationPattern.TWO_BUZZES);
	}

	@Test
	public void aTap_storesAndPlaysThePattern_andLeavingPutsItOnTheChannel() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final String channelBefore = liveCriticalChannel().getId();
		assertArrayEquals(THREE_LONG, liveCriticalChannel().getVibrationPattern());

		row(list, VibrationPattern.HEARTBEAT).performClick();

		assertEquals("heartbeat", prefs.getString(CRITICAL_KEY, null));
		assertArrayEquals(HEARTBEAT, shadowOf(context.getSystemService(Vibrator.class)).getPattern());
		assertEquals("the pattern has to play once, not over and over", -1, shadowOf(context.getSystemService(Vibrator.class)).getRepeat());
		assertEquals(List.of(VibrationPattern.HEARTBEAT.name()), tickedKeys(list));
		assertEquals("the channels were re-created on a tap, not on leaving", channelBefore, liveCriticalChannel().getId());

		leave();

		assertNotEquals(channelBefore, liveCriticalChannel().getId());
		assertArrayEquals(HEARTBEAT, liveCriticalChannel().getVibrationPattern());
		assertEquals(context.getString(R.string.vibration_name_heartbeat), summaryOf(CRITICAL_KEY));
	}

	/** Each re-creation leaves a deleted channel in the count Android shows for the app, so trying patterns out must not add one per tap. */
	@Test
	public void severalTaps_reCreateTheChannelsOnce() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion();

		row(list, VibrationPattern.FIVE_TAPS).performClick();
		row(list, VibrationPattern.TWO_BUZZES).performClick();
		row(list, VibrationPattern.HEARTBEAT).performClick();
		leave();

		assertEquals(versionBefore + 1, channelVersion());
	}

	@Test
	public void leavingWithoutAChange_leavesTheChannelsAlone() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion();

		row(list, VibrationPattern.THREE_LONG).performClick();
		leave();

		assertEquals(versionBefore, channelVersion());
		assertFalse("tapping the default stored it, so a later default would not reach this level", prefs.contains(CRITICAL_KEY));
	}

	/** Open one row's list, check it, and go back. */
	private void assertList(String key, int titleRes, VibrationPattern defaultPattern) {
		final VibrationPatternPickerFragment list = openList(key);

		assertEquals(context.getString(titleRes), controller.get().getTitle().toString());
		final PreferenceScreen screen = list.getPreferenceScreen();
		final VibrationPattern[] patterns = VibrationPattern.values();
		assertEquals(patterns.length, screen.getPreferenceCount());
		for (int i = 0; i < patterns.length; i++) {
			assertEquals(patterns[i].name(), screen.getPreference(i).getKey());
			assertEquals(context.getString(patterns[i].nameRes()), screen.getPreference(i).getTitle().toString());
		}
		assertEquals(List.of(defaultPattern.name()), tickedKeys(list));
		assertEquals(context.getString(R.string.sound_choice_default), row(list, defaultPattern).getSummary().toString());
		leave();
	}

	private VibrationPatternPickerFragment openList(String key) {
		settingsRow(key).performClick();
		idle();
		final Fragment shown = controller.get().getSupportFragmentManager().findFragmentById(R.id.settings_container);
		assertTrue("the vibration row did not open the pattern list", shown instanceof VibrationPatternPickerFragment);
		return (VibrationPatternPickerFragment) shown;
	}

	private void leave() {
		controller.get().getOnBackPressedDispatcher().onBackPressed();
		idle();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private <T extends Preference> T settingsRow(String key) {
		final T row = SettingsScreen.current(controller).findPreference(key);
		assertNotNull(key + " is missing from Notification behaviour", row);
		return row;
	}

	private String summaryOf(String key) {
		return String.valueOf(settingsRow(key).getSummary());
	}

	private static Preference row(VibrationPatternPickerFragment list, VibrationPattern pattern) {
		final Preference row = list.findPreference(pattern.name());
		assertNotNull("the list has no row for " + pattern, row);
		return row;
	}

	private static List<String> tickedKeys(VibrationPatternPickerFragment list) {
		final List<String> ticked = new ArrayList<>();
		final PreferenceScreen screen = list.getPreferenceScreen();
		for (int i = 0; i < screen.getPreferenceCount(); i++) {
			if (screen.getPreference(i) instanceof final TwoStatePreference row && row.isChecked()) {
				ticked.add(row.getKey());
			}
		}
		return ticked;
	}

	private int channelVersion() {
		return prefs.getInt("alert_channel_version", 1);
	}

	/**
	 * The critical alert's channel as the system currently holds it, found by ID prefix rather than by rebuilding the version suffix.
	 *
	 * @return the live critical alert channel
	 */
	private NotificationChannel liveCriticalChannel() {
		for (NotificationChannel channel : manager.getNotificationChannels()) {
			if (channel.getId().equals(CRITICAL_BASE_ID) || channel.getId().startsWith(CRITICAL_BASE_ID + "_v")) {
				return channel;
			}
		}
		throw new AssertionError("there is no critical alert channel");
	}
}
