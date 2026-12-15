package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;

import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.ui.SettingsActivity;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The sound rows on Notification behaviour with the bundled sounds (#426): an unpicked row names its bundled default and stores nothing, and a bundled
 * pick is shown by its name rather than its file name.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = AlertSoundDefaultsTest.RingtoneTitleFromFileName.class)
public class AlertSoundDefaultsTest {

	private static final String KNOCK_KNOCK = "android.resource://com.almothafar.simplebatterynotifier/raw/sound_knock_knock";

	private final Context context = ApplicationProvider.getApplicationContext();
	private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
	private ActivityController<SettingsActivity> controller;

	@After
	public void tearDown() {
		controller.close();
	}

	/**
	 * Until #426 the first showing of this screen stored the phone's default in all three settings, where it read as a pick: no later default could reach
	 * anyone who had ever opened the screen.
	 */
	@Test
	public void openingTheScreen_storesNoSound() {
		showBehaviourScreen();

		assertFalse(prefs.contains(context.getString(R.string._pref_key_notifications_alert_sound_ringtone)));
		assertFalse(prefs.contains(context.getString(R.string._pref_key_notifications_warning_sound_ringtone)));
		assertFalse(prefs.contains(context.getString(R.string._pref_key_notifications_full_sound_ringtone)));
	}

	@Test
	public void unpickedRows_nameTheirBundledDefault() {
		showBehaviourScreen();

		assertSummaryNames(R.string._pref_key_notifications_alert_sound_ringtone, R.string.sound_name_clashing_strikes);
		assertSummaryNames(R.string._pref_key_notifications_warning_sound_ringtone, R.string.sound_name_knock_knock);
		assertSummaryNames(R.string._pref_key_notifications_full_sound_ringtone, R.string.sound_name_ding_dong_up);
	}

	/**
	 * Any bundled sound can sit on any row. The screen used to rewrite each row's summary on resume from the phone's ringtone lookup, which names an app
	 * sound by its file name and drops the alerts the row drives.
	 */
	@Test
	public void aBundledPick_showsItsName_andTheAlertsItDrives() {
		prefs.edit().putString(context.getString(R.string._pref_key_notifications_alert_sound_ringtone), KNOCK_KNOCK).commit();

		showBehaviourScreen();

		final String summary = summaryOf(R.string._pref_key_notifications_alert_sound_ringtone);
		assertTrue(summary, summary.contains(context.getString(R.string.sound_name_knock_knock)));
		assertTrue(summary, summary.contains(context.getString(R.string.notifications_critical_sound_bucket)));
		assertFalse(summary, summary.contains("sound_knock_knock"));
	}

	private void assertSummaryNames(int keyRes, int nameRes) {
		final String summary = summaryOf(keyRes);
		assertTrue(summary, summary.contains(context.getString(nameRes)));
	}

	private String summaryOf(int keyRes) {
		final Preference row = SettingsScreen.current(controller).findPreference(context.getString(keyRes));
		assertNotNull("the sound row is missing from Notification behaviour", row);
		assertNotNull("the sound row has no summary", row.getSummary());
		return row.getSummary().toString();
	}

	private void showBehaviourScreen() {
		controller = Robolectric.buildActivity(SettingsActivity.class).setup();
		SettingsScreen.show(controller, R.string.pref_category_behaviour);
	}

	/**
	 * The phone's ringtone lookup as a phone runs it: an app sound has no title of its own, so it is named by its URI's last segment, the file name.
	 * Robolectric resolves no ringtone at all, which would hide any code that names a bundled sound through that lookup.
	 */
	@Implements(RingtoneManager.class)
	public static class RingtoneTitleFromFileName {

		@Implementation
		protected static Ringtone getRingtone(Context context, Uri uri) {
			final Ringtone ringtone = mock(Ringtone.class);
			when(ringtone.getTitle(any())).thenReturn(uri.getLastPathSegment());
			return ringtone;
		}
	}
}
