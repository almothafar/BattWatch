package com.almothafar.simplebatterynotifier.ui.fragment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.RingtoneManager;
import android.net.Uri;

import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.preference.TwoStatePreference;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BundledSound;
import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.ui.SettingsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

import java.util.ArrayList;
import java.util.List;

import static com.almothafar.simplebatterynotifier.ui.fragment.AlertChannelsTestSupport.channelVersion;
import static com.almothafar.simplebatterynotifier.ui.fragment.AlertChannelsTestSupport.liveCriticalChannel;
import static com.almothafar.simplebatterynotifier.ui.fragment.AlertChannelsTestSupport.startTheAppAgain;
import static com.almothafar.simplebatterynotifier.ui.fragment.SettingsScreen.idle;
import static com.almothafar.simplebatterynotifier.ui.fragment.SettingsScreen.leave;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The sound list a sound row opens (#427): what it lists, what a tap stores and plays, and that a pick reaches the live channel once the list is left —
 * including one answered by the phone's own list after the screen was rebuilt (#303, #305) — or when the app starts again after dying with it open (#457).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = PhoneRingtones.class)
public class AlertSoundPickerTest {

	private static final String FALLING_ZAPS = "android.resource://com.almothafar.simplebatterynotifier/raw/sound_falling_zaps";
	private static final String GLASS_CLINKS = "android.resource://com.almothafar.simplebatterynotifier/raw/sound_glass_clinks";
	private static final String PHONE_DEFAULT = "content://settings/system/notification_sound";
	/** A phone sound, nothing like any default, so "the pick applied" cannot pass by coincidence. */
	private static final String PHONE_SOUND = "content://media/internal/audio/media/63";
	/** The owner's picks under each heading, in list order (#426). */
	private static final List<BundledSound> CRITICAL_SOUNDS = List.of(
			BundledSound.CLASHING_STRIKES,
			BundledSound.ERROR_BLIPS,
			BundledSound.HI_LO_ALARM,
			BundledSound.FALLING_ZAPS,
			BundledSound.THREE_TONE_ZAP);
	private static final List<BundledSound> WARNING_SOUNDS = List.of(
			BundledSound.KNOCK_KNOCK,
			BundledSound.GLASS_CLINKS,
			BundledSound.LOW_QUESTION,
			BundledSound.PIZZICATO_FALL,
			BundledSound.DOUBLE_POP);
	private static final List<BundledSound> POSITIVE_SOUNDS = List.of(
			BundledSound.DING_DONG_UP,
			BundledSound.SPARKLE,
			BundledSound.CONFIRM_RISE,
			BundledSound.CONFIRM_CHIME,
			BundledSound.PIZZICATO_CLIMB);

	private final Context context = ApplicationProvider.getApplicationContext();
	private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
	private ActivityController<SettingsActivity> controller;

	@Before
	public void setUp() {
		PhoneRingtones.played.clear();
		// Build the channels a pick has to replace, so what follows is a sound changing rather than one appearing.
		NotificationService.refreshAlertChannelsIfAffected(context, criticalKey());
	}

	@After
	public void tearDown() {
		controller.close();
	}

	@Test
	public void aSoundRow_opensEverySound_underItsHeading_withTheDefaultTicked() {
		final AlertSoundPickerFragment list = openCriticalList();

		final PreferenceScreen screen = list.getPreferenceScreen();
		assertEquals(4, screen.getPreferenceCount());
		assertHeading(screen, 0, R.string.sound_group_critical, CRITICAL_SOUNDS);
		assertHeading(screen, 1, R.string.sound_group_warning, WARNING_SOUNDS);
		assertHeading(screen, 2, R.string.sound_group_positive, POSITIVE_SOUNDS);
		assertEquals(context.getString(R.string.sound_group_other), screen.getPreference(3).getTitle().toString());

		assertEquals(List.of(BundledSound.FALLING_ZAPS.name()), tickedKeys(list));
		assertEquals(context.getString(R.string.choice_default), row(list, BundledSound.FALLING_ZAPS.name()).getSummary().toString());
	}

	@Test
	public void aTap_storesAndPlaysTheSound_andLeavingPutsItOnTheChannel() {
		final AlertSoundPickerFragment list = openCriticalList();
		final String channelBefore = liveCriticalChannel(context).getId();

		row(list, BundledSound.GLASS_CLINKS.name()).performClick();

		assertEquals(GLASS_CLINKS, prefs.getString(criticalKey(), null));
		assertEquals(List.of(Uri.parse(GLASS_CLINKS)), PhoneRingtones.played);
		assertEquals(List.of(BundledSound.GLASS_CLINKS.name()), tickedKeys(list));
		assertEquals("the channels were re-created on a tap, not on leaving", channelBefore, liveCriticalChannel(context).getId());

		leave(controller);

		assertNotEquals(channelBefore, liveCriticalChannel(context).getId());
		assertEquals(Uri.parse(GLASS_CLINKS), liveCriticalChannel(context).getSound());
	}

	/** Each re-creation leaves a deleted channel in the count Android shows for the app, so trying sounds out must not add one per tap. */
	@Test
	public void severalTaps_reCreateTheChannelsOnce() {
		final AlertSoundPickerFragment list = openCriticalList();
		final int versionBefore = channelVersion(context);

		row(list, BundledSound.GLASS_CLINKS.name()).performClick();
		row(list, BundledSound.SPARKLE.name()).performClick();
		row(list, BundledSound.ERROR_BLIPS.name()).performClick();
		leave(controller);

		assertEquals(versionBefore + 1, channelVersion(context));
	}

	@Test
	public void leavingWithoutAChange_leavesTheChannelsAlone() {
		final AlertSoundPickerFragment list = openCriticalList();
		final String channelBefore = liveCriticalChannel(context).getId();

		row(list, BundledSound.FALLING_ZAPS.name()).performClick();
		leave(controller);

		assertEquals(channelBefore, liveCriticalChannel(context).getId());
		assertFalse("tapping the default stored it, so a later default would not reach this bucket", prefs.contains(criticalKey()));
	}

	/** The app can die with the list open, so it never gets to re-create the channels on leaving. Its next start does it instead (#457). */
	@Test
	public void aPickTheAppDiedOn_reachesTheChannelWhenTheAppStartsAgain() {
		final AlertSoundPickerFragment list = openCriticalList();
		row(list, BundledSound.GLASS_CLINKS.name()).performClick();
		assertEquals("the channel had the pick already, so this test proves nothing", Uri.parse(FALLING_ZAPS), liveCriticalChannel(context).getSound());

		startTheAppAgain();

		assertEquals(Uri.parse(GLASS_CLINKS), liveCriticalChannel(context).getSound());
	}

	@Test
	public void silent_isStoredEmpty_andTheChannelGoesQuiet() {
		final AlertSoundPickerFragment list = openCriticalList();

		row(list, AlertSoundPickerFragment.KEY_SILENT).performClick();
		leave(controller);

		assertEquals("", prefs.getString(criticalKey(), null));
		assertNull(liveCriticalChannel(context).getSound());
	}

	@Test
	public void phoneDefault_isStoredAsThePhonesDefault() {
		final AlertSoundPickerFragment list = openCriticalList();

		row(list, AlertSoundPickerFragment.KEY_PHONE_DEFAULT).performClick();

		assertEquals(PHONE_DEFAULT, prefs.getString(criticalKey(), null));
	}

	/** A sound picked from the phone has no row of its own in the list, so it gets one, and keeps it for the visit so the user can go back to it. */
	@Test
	public void aPhoneSoundInUse_showsAsItsOwnTickedRow() {
		prefs.edit().putString(criticalKey(), PHONE_SOUND).commit();
		final AlertSoundPickerFragment list = openCriticalList();

		final Preference phoneRow = row(list, AlertSoundPickerFragment.KEY_PHONE_SOUND);
		assertEquals("Phone sound 63", phoneRow.getTitle().toString());
		assertEquals(List.of(AlertSoundPickerFragment.KEY_PHONE_SOUND), tickedKeys(list));

		row(list, BundledSound.SPARKLE.name()).performClick();

		assertNotNull("the phone sound's row went away, so it cannot be picked again", list.findPreference(AlertSoundPickerFragment.KEY_PHONE_SOUND));
		assertEquals(List.of(BundledSound.SPARKLE.name()), tickedKeys(list));
	}

	/** The phone's list is what keeps downloaded sounds (Zedge and the like) usable. Its answer has to reach the channel like a tap does (#303). */
	@Test
	public void chooseFromPhone_opensThePhonesList_andItsAnswerReachesTheChannel() {
		final AlertSoundPickerFragment list = openCriticalList();

		row(list, AlertSoundPickerFragment.KEY_CHOOSE_FROM_PHONE).performClick();

		final ShadowActivity.IntentForResult request = shadowOf(controller.get()).getNextStartedActivityForResult();
		assertNotNull("Choose from phone opened nothing", request);
		assertEquals(RingtoneManager.ACTION_RINGTONE_PICKER, request.intent.getAction());
		assertEquals(Uri.parse(FALLING_ZAPS), request.intent.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.class));

		// As on a phone: the list is behind the phone's list when the answer comes, and comes back to the front after it.
		controller.pause().stop();
		shadowOf(controller.get()).receiveResult(request.intent, Activity.RESULT_OK, answer(PHONE_SOUND));
		controller.start().resume();
		idle();
		leave(controller);

		assertEquals(PHONE_SOUND, prefs.getString(criticalKey(), null));
		assertEquals(Uri.parse(PHONE_SOUND), liveCriticalChannel(context).getSound());
	}

	/** Silent has no URI, so the phone's list opens with no current sound rather than a null one, as it did before #431. */
	@Test
	public void chooseFromPhone_withSilentPicked_sendsNoCurrentSound() {
		prefs.edit().putString(criticalKey(), "").commit();
		final AlertSoundPickerFragment list = openCriticalList();

		row(list, AlertSoundPickerFragment.KEY_CHOOSE_FROM_PHONE).performClick();

		final ShadowActivity.IntentForResult request = shadowOf(controller.get()).getNextStartedActivityForResult();
		assertFalse(request.intent.hasExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI));
	}

	/**
	 * The phone's list is another app's screen, so this one can be rebuilt while it is open: a rotation, a font-size change, or the process being reclaimed.
	 * The answer has to land on the rebuilt list (#305).
	 */
	@Test
	public void thePhonesAnswer_landsAfterTheScreenIsRebuilt() {
		final AlertSoundPickerFragment before = openCriticalList();
		row(before, AlertSoundPickerFragment.KEY_CHOOSE_FROM_PHONE).performClick();
		final int requestCode = shadowOf(controller.get()).getNextStartedActivityForResult().requestCode;

		controller.recreate();
		final Fragment after = controller.get().getSupportFragmentManager().findFragmentById(R.id.settings_container);
		assertTrue("the list did not come back as the list", after instanceof AlertSoundPickerFragment);
		assertNotEquals("the screen was not rebuilt, so this test proves nothing", before, after);

		controller.pause().stop();
		controller.get().getActivityResultRegistry().dispatchResult(requestCode, Activity.RESULT_OK, answer(PHONE_SOUND));
		controller.start().resume();
		idle();
		leave(controller);

		assertEquals(PHONE_SOUND, prefs.getString(criticalKey(), null));
		assertEquals(Uri.parse(PHONE_SOUND), liveCriticalChannel(context).getSound());
	}

	@Test
	public void theSoundRow_namesThePick_afterComingBack() {
		final AlertSoundPickerFragment list = openCriticalList();

		row(list, BundledSound.SPARKLE.name()).performClick();
		leave(controller);

		final Preference soundRow = SettingsScreen.current(controller).findPreference(criticalKey());
		assertNotNull(soundRow);
		assertTrue(String.valueOf(soundRow.getSummary()), soundRow.getSummary().toString().contains(context.getString(R.string.sound_name_sparkle)));
	}

	private AlertSoundPickerFragment openCriticalList() {
		controller = Robolectric.buildActivity(SettingsActivity.class).setup();
		SettingsScreen.show(controller, R.string.pref_category_behaviour);
		final Preference soundRow = SettingsScreen.current(controller).findPreference(criticalKey());
		assertNotNull("the critical sound row is missing from Notification behaviour", soundRow);
		soundRow.performClick();
		idle();
		final Fragment shown = controller.get().getSupportFragmentManager().findFragmentById(R.id.settings_container);
		assertTrue("the sound row did not open the sound list", shown instanceof AlertSoundPickerFragment);
		return (AlertSoundPickerFragment) shown;
	}

	private void assertHeading(PreferenceScreen screen, int index, int titleRes, List<BundledSound> sounds) {
		final PreferenceCategory category = (PreferenceCategory) screen.getPreference(index);
		assertEquals(context.getString(titleRes), category.getTitle().toString());
		assertEquals(sounds.size(), category.getPreferenceCount());
		for (int i = 0; i < sounds.size(); i++) {
			assertEquals(sounds.get(i).name(), category.getPreference(i).getKey());
			assertEquals(context.getString(sounds.get(i).nameRes()), category.getPreference(i).getTitle().toString());
		}
	}

	private static Preference row(AlertSoundPickerFragment list, String key) {
		final Preference row = list.findPreference(key);
		assertNotNull("the list has no row " + key, row);
		return row;
	}

	private static List<String> tickedKeys(AlertSoundPickerFragment list) {
		final List<String> ticked = new ArrayList<>();
		final PreferenceScreen screen = list.getPreferenceScreen();
		for (int i = 0; i < screen.getPreferenceCount(); i++) {
			final PreferenceCategory category = (PreferenceCategory) screen.getPreference(i);
			for (int j = 0; j < category.getPreferenceCount(); j++) {
				if (category.getPreference(j) instanceof final TwoStatePreference row && row.isChecked()) {
					ticked.add(row.getKey());
				}
			}
		}
		return ticked;
	}

	private static Intent answer(String uri) {
		return new Intent().putExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri.parse(uri));
	}

	private String criticalKey() {
		return context.getString(R.string._pref_key_notifications_alert_sound_ringtone);
	}
}
