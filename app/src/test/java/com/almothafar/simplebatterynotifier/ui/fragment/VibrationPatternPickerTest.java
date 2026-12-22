package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.content.SharedPreferences;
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

import static com.almothafar.simplebatterynotifier.ui.fragment.AlertChannelsTestSupport.channelVersion;
import static com.almothafar.simplebatterynotifier.ui.fragment.AlertChannelsTestSupport.liveCriticalChannel;
import static com.almothafar.simplebatterynotifier.ui.fragment.AlertChannelsTestSupport.startTheAppAgain;
import static com.almothafar.simplebatterynotifier.ui.fragment.SettingsScreen.idle;
import static com.almothafar.simplebatterynotifier.ui.fragment.SettingsScreen.leave;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The vibration rows on Notification behaviour and the pattern list they open (#449): what the list holds, what a tap stores and plays, and that a pick
 * reaches the live channel once the list is left, or when the app starts again after dying with the list open (#457).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class VibrationPatternPickerTest {

	private static final String CRITICAL_KEY = "key_critical_vibration";
	private static final String WARNING_KEY = "key_warning_vibration";
	private static final String DEFAULT_KEY = "key_default_vibration";
	private static final long[] THREE_LONG = {0, 800, 300, 800, 300, 800};
	private static final long[] HEARTBEAT = {0, 120, 120, 120, 600, 120, 120, 120};

	private final Context context = ApplicationProvider.getApplicationContext();
	private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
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
	public void eachRow_namesItsPattern_thenTheAlertsItCovers() {
		assertEquals("Three long buzzes · Critical battery, high temperature", summaryOf(CRITICAL_KEY));
		assertEquals("One tap, then two quick taps · Low battery, fast-drain, slow-charging", summaryOf(WARNING_KEY));
		assertEquals("Two buzzes · Full charge, and alerts without a vibration of their own", summaryOf(DEFAULT_KEY));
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
		final String channelBefore = liveCriticalChannel(context).getId();
		assertArrayEquals(THREE_LONG, liveCriticalChannel(context).getVibrationPattern());

		row(list, VibrationPattern.HEARTBEAT).performClick();

		assertEquals("heartbeat", prefs.getString(CRITICAL_KEY, null));
		assertArrayEquals(HEARTBEAT, shadowOf(context.getSystemService(Vibrator.class)).getPattern());
		assertEquals("the pattern has to play once, not over and over", -1, shadowOf(context.getSystemService(Vibrator.class)).getRepeat());
		assertEquals(List.of(VibrationPattern.HEARTBEAT.name()), tickedKeys(list));
		assertEquals("the channels were re-created on a tap, not on leaving", channelBefore, liveCriticalChannel(context).getId());

		leave(controller);

		assertNotEquals(channelBefore, liveCriticalChannel(context).getId());
		assertArrayEquals(HEARTBEAT, liveCriticalChannel(context).getVibrationPattern());
		assertEquals("Heartbeat · Critical battery, high temperature", summaryOf(CRITICAL_KEY));
	}

	/** The longest pattern runs for three seconds, so without this it would go on buzzing over the screen behind the list. */
	@Test
	public void leaving_stopsThePatternStillPlaying() {
		final VibrationPatternPickerFragment list = openList(WARNING_KEY);

		row(list, VibrationPattern.THREE_LONG).performClick();
		assertFalse("the pattern was stopped before the list was left", shadowOf(context.getSystemService(Vibrator.class)).isCancelled());
		leave(controller);

		assertTrue("the pattern goes on after the list is left", shadowOf(context.getSystemService(Vibrator.class)).isCancelled());
	}

	/** Each re-creation leaves a deleted channel in the count Android shows for the app, so trying patterns out must not add one per tap. */
	@Test
	public void severalTaps_reCreateTheChannelsOnce() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion(context);

		row(list, VibrationPattern.FIVE_TAPS).performClick();
		row(list, VibrationPattern.TWO_BUZZES).performClick();
		row(list, VibrationPattern.HEARTBEAT).performClick();
		leave(controller);

		assertEquals(versionBefore + 1, channelVersion(context));
	}

	@Test
	public void leavingWithoutAChange_leavesTheChannelsAlone() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion(context);

		row(list, VibrationPattern.THREE_LONG).performClick();
		leave(controller);

		assertEquals(versionBefore, channelVersion(context));
		assertFalse("tapping the default stored it, so a later default would not reach this level", prefs.contains(CRITICAL_KEY));
	}

	/** The app can die with the list open, so it never gets to re-create the channels on leaving. Its next start does it instead (#457), once. */
	@Test
	public void aPickTheAppDiedOn_reachesTheChannelWhenTheAppStartsAgain() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion(context);
		row(list, VibrationPattern.HEARTBEAT).performClick();
		assertArrayEquals("the channel had the pick already, so this test proves nothing", THREE_LONG, liveCriticalChannel(context).getVibrationPattern());

		startTheAppAgain();
		startTheAppAgain();

		assertArrayEquals(HEARTBEAT, liveCriticalChannel(context).getVibrationPattern());
		assertEquals(versionBefore + 1, channelVersion(context));
	}

	@Test
	public void aPickAppliedOnLeaving_isNotAppliedAgainWhenTheAppStarts() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		row(list, VibrationPattern.HEARTBEAT).performClick();
		leave(controller);
		final int versionBefore = channelVersion(context);

		startTheAppAgain();

		assertEquals(versionBefore, channelVersion(context));
	}

	/** Trying patterns out and going back to the first one changes nothing, now or when the app next starts. */
	@Test
	public void endingOnTheFirstPattern_leavesTheChannelsAlone() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion(context);

		row(list, VibrationPattern.HEARTBEAT).performClick();
		row(list, VibrationPattern.THREE_LONG).performClick();
		leave(controller);
		startTheAppAgain();

		assertEquals(versionBefore, channelVersion(context));
	}

	/**
	 * The status notification is rebuilt on every battery change, so one can come between two taps. It must not re-create the channels for the first, nor lose
	 * the pick for the app's next start.
	 */
	@Test
	public void aBatteryChangeWhileTheListIsOpen_leavesTheChannelsAlone_andKeepsThePick() {
		final VibrationPatternPickerFragment list = openList(CRITICAL_KEY);
		final int versionBefore = channelVersion(context);

		row(list, VibrationPattern.HEARTBEAT).performClick();
		NotificationService.buildOngoingNotification(context, null);

		assertEquals(versionBefore, channelVersion(context));
		startTheAppAgain();
		assertArrayEquals(HEARTBEAT, liveCriticalChannel(context).getVibrationPattern());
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
		assertEquals(context.getString(R.string.choice_default), row(list, defaultPattern).getSummary().toString());
		leave(controller);
	}

	private VibrationPatternPickerFragment openList(String key) {
		settingsRow(key).performClick();
		idle();
		final Fragment shown = controller.get().getSupportFragmentManager().findFragmentById(R.id.settings_container);
		assertTrue("the vibration row did not open the pattern list", shown instanceof VibrationPatternPickerFragment);
		return (VibrationPatternPickerFragment) shown;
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
}
