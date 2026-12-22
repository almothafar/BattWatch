package com.almothafar.simplebatterynotifier.service;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.media.AudioManager;
import android.os.Vibrator;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static com.almothafar.simplebatterynotifier.util.QuietSettingsTestSupport.quietTimesAroundNow;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * Which alerts the app plays itself while the phone is silenced (#448), seen from the alerts' own entry points. {@link LevelAlertSilenceTest} pins what a
 * level alert decides; this pins that each caller of {@link AlertSounds#playAlarm} acts on it, for the level alerts and for the alerts on their own channels.
 * Every sound is set to Silent with vibration on, so an alert the app plays shows up as a vibration: a Silent pick still vibrates, as the channel does.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SilencedPlaybackTest {

	/** A battery temperature of 46 °C, in the tenths of a degree the battery reports. */
	private static final int HOT_TENTHS_C = 460;

	private Context context;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
		shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
		for (final SeverityBucket bucket : SeverityBucket.values()) {
			bucket.storeSound(context, SoundPick.SILENT);
		}
		save(R.string._pref_key_notifications_vibrate, true);
		phoneRingerMode(AudioManager.RINGER_MODE_SILENT);
	}

	@Test
	public void aWarning_staysSilentByDefault() throws Exception {
		NotificationService.sendNotification(context, AlertType.WARNING, 15, false);

		assertFalse(appPlayedAnAlert());
	}

	@Test
	public void theCriticalAlert_playsByDefault() throws Exception {
		NotificationService.sendNotification(context, AlertType.CRITICAL, 5, false);

		assertTrue(appPlayedAnAlert());
	}

	/** Quiet hours stand on their own: with its quiet-hours switch off, the critical alert stays silent there, though it may play in silent mode. */
	@Test
	public void duringQuietHours_theCriticalAlertWithItsSwitchOff_staysSilent() throws Exception {
		quietTimesAroundNow(context);
		save(R.string._pref_key_notifications_time_range, true);
		save(R.string._pref_key_play_critical_in_quiet_hours, false);

		NotificationService.sendNotification(context, AlertType.CRITICAL, 5, false);

		assertFalse(appPlayedAnAlert());
	}

	/** High temperature is no critical alert, so the critical switch, on by default, does not let it through. */
	@Test
	public void aHighTemperatureAlert_staysSilentByDefault() throws Exception {
		NotificationService.sendTemperatureNotification(context, HOT_TENTHS_C);

		assertFalse(appPlayedAnAlert());
	}

	@Test
	public void aHighTemperatureAlert_playsWhileEveryAlertPlays() throws Exception {
		save(R.string._pref_key_play_alerts_when_silenced, true);

		NotificationService.sendTemperatureNotification(context, HOT_TENTHS_C);

		assertTrue(appPlayedAnAlert());
	}

	@Test
	public void duringQuietHours_aHighTemperatureAlert_staysSilentEvenWhileEveryAlertPlays() throws Exception {
		quietTimesAroundNow(context);
		save(R.string._pref_key_notifications_time_range, true);
		save(R.string._pref_key_play_alerts_when_silenced, true);

		NotificationService.sendTemperatureNotification(context, HOT_TENTHS_C);

		assertFalse(appPlayedAnAlert());
	}

	/** An alert the app plays itself has to feel like the same alert played by its channel (#449). */
	@Test
	public void theCriticalAlert_vibratesWithItsLevelsPattern() throws Exception {
		NotificationService.sendNotification(context, AlertType.CRITICAL, 5, false);

		assertTrue(appPlayedAnAlert());
		assertArrayEquals(VibrationPattern.THREE_LONG.timings(), patternPlayed());
	}

	@Test
	public void aWarning_vibratesWithThePatternPickedForItsLevel() throws Exception {
		save(R.string._pref_key_play_alerts_when_silenced, true);
		SeverityBucket.WARNING.storeVibration(context, VibrationPattern.HEARTBEAT);

		NotificationService.sendNotification(context, AlertType.WARNING, 15, false);

		assertTrue(appPlayedAnAlert());
		assertArrayEquals(VibrationPattern.HEARTBEAT.timings(), patternPlayed());
	}

	/** High temperature goes out on a path of its own, and shares the critical level's pattern. */
	@Test
	public void aHighTemperatureAlert_vibratesWithTheCriticalLevelsPattern() throws Exception {
		save(R.string._pref_key_play_alerts_when_silenced, true);
		SeverityBucket.CRITICAL.storeVibration(context, VibrationPattern.FIVE_TAPS);

		NotificationService.sendTemperatureNotification(context, HOT_TENTHS_C);

		assertTrue(appPlayedAnAlert());
		assertArrayEquals(VibrationPattern.FIVE_TAPS.timings(), patternPlayed());
	}

	/** Fast drain and slow charge share high temperature's path but not its level, so a path that took the critical level's pattern would fail here. */
	@Test
	public void aFastDrainAlert_vibratesWithTheWarningLevelsPattern() throws Exception {
		save(R.string._pref_key_play_alerts_when_silenced, true);

		NotificationService.sendFastDrainNotification(context, 30, 20, 10);

		assertTrue(appPlayedAnAlert());
		assertArrayEquals(VibrationPattern.TAP_THEN_TWO.timings(), patternPlayed());
	}

	@Test
	public void aSlowChargeWarning_vibratesWithTheWarningLevelsPattern() throws Exception {
		save(R.string._pref_key_play_alerts_when_silenced, true);
		// By default a slow-charge warning is a silent toast; as a notification it plays like any other alert.
		PreferenceManager.getDefaultSharedPreferences(context)
		                 .edit()
		                 .putString(context.getString(R.string._pref_key_charge_notification_style), NotificationService.CHARGE_STYLE_NOTIFICATION)
		                 .commit();

		NotificationService.sendSlowChargeWarning(context, 5);

		assertTrue(appPlayedAnAlert());
		assertArrayEquals(VibrationPattern.TAP_THEN_TWO.timings(), patternPlayed());
	}

	/** With Vibrate off and the sound on Silent, the app has nothing left to play, on either path. */
	@Test
	public void withVibrateOff_nothingVibrates() throws Exception {
		save(R.string._pref_key_play_alerts_when_silenced, true);
		save(R.string._pref_key_notifications_vibrate, false);

		NotificationService.sendNotification(context, AlertType.CRITICAL, 5, false);
		NotificationService.sendTemperatureNotification(context, HOT_TENTHS_C);

		assertFalse(appPlayedAnAlert());
	}

	/** In normal ringer mode the channel plays the alert, so the app's own player stays out of it. */
	@Test
	public void inNormalRingerMode_theChannelPlaysTheAlertInstead() throws Exception {
		phoneRingerMode(AudioManager.RINGER_MODE_NORMAL);

		NotificationService.sendNotification(context, AlertType.CRITICAL, 5, false);

		assertFalse(appPlayedAnAlert());
	}

	/** Whether the app played an alert itself, once every playback it queued has run. */
	private boolean appPlayedAnAlert() throws Exception {
		AlertSounds.awaitQueuedPlayback();
		return shadowOf(context.getSystemService(Vibrator.class)).isVibrating();
	}

	/** The pattern of the last vibration the app played itself. */
	private long[] patternPlayed() {
		return shadowOf(context.getSystemService(Vibrator.class)).getPattern();
	}

	private void phoneRingerMode(int mode) {
		context.getSystemService(AudioManager.class).setRingerMode(mode);
	}

	private void save(int keyRes, boolean value) {
		PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(context.getString(keyRes), value).commit();
	}
}
