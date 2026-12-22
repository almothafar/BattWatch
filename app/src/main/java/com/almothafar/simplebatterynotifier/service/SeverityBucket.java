package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.StringRes;
import androidx.preference.PreferenceManager;

import com.almothafar.simplebatterynotifier.R;

import java.util.function.Function;

import static java.util.Objects.isNull;

/**
 * The three severities the alerts fall into. Each has a sound setting and a vibration setting that cover a whole severity's worth of alerts (#286, #307,
 * #449), and each uses its bundled sound (#223) and its own vibration pattern until the user picks another.
 * <p>
 * Nothing is stored until the user picks, so an unpicked setting follows whatever this build's default is.
 */
public enum SeverityBucket {
	/** Critical battery and high temperature. */
	CRITICAL(
			R.string._pref_key_notifications_alert_sound_ringtone,
			R.string.notifications_alert_sound_ringtone,
			BundledSound.FALLING_ZAPS,
			R.string._pref_key_critical_vibration,
			R.string.notifications_critical_vibration,
			VibrationPattern.THREE_LONG),
	/** Low battery, fast drain and slow charging. */
	WARNING(
			R.string._pref_key_notifications_warning_sound_ringtone,
			R.string.notifications_warning_sound_ringtone,
			BundledSound.LOW_QUESTION,
			R.string._pref_key_warning_vibration,
			R.string.notifications_warning_vibration,
			VibrationPattern.TAP_THEN_TWO),
	/** Full charge, the plug-in ding, and any alert the other two don't cover. */
	DEFAULT(
			R.string._pref_key_notifications_full_sound_ringtone,
			R.string.notifications_default_sound_ringtone,
			BundledSound.CONFIRM_RISE,
			R.string._pref_key_default_vibration,
			R.string.notifications_default_vibration,
			VibrationPattern.TWO_BUZZES);

	@StringRes
	private final int soundKeyRes;
	@StringRes
	private final int soundTitleRes;
	private final BundledSound defaultSound;
	@StringRes
	private final int vibrationKeyRes;
	@StringRes
	private final int vibrationTitleRes;
	private final VibrationPattern defaultVibration;

	SeverityBucket(
			@StringRes int soundKeyRes,
			@StringRes int soundTitleRes,
			BundledSound defaultSound,
			@StringRes int vibrationKeyRes,
			@StringRes int vibrationTitleRes,
			VibrationPattern defaultVibration) {
		this.soundKeyRes = soundKeyRes;
		this.soundTitleRes = soundTitleRes;
		this.defaultSound = defaultSound;
		this.vibrationKeyRes = vibrationKeyRes;
		this.vibrationTitleRes = vibrationTitleRes;
		this.defaultVibration = defaultVibration;
	}

	/**
	 * The preference this bucket's sound pick is stored under.
	 *
	 * @param context any context of this app
	 *
	 * @return the preference key
	 */
	public String soundKey(Context context) {
		return context.getString(soundKeyRes);
	}

	/**
	 * The name of the bucket's sound setting, as its row and its sound list are titled.
	 *
	 * @return the title's string resource
	 */
	@StringRes
	public int soundTitleRes() {
		return soundTitleRes;
	}

	/**
	 * The sound this bucket plays until the user picks one.
	 *
	 * @return the bundled default
	 */
	public BundledSound defaultSound() {
		return defaultSound;
	}

	/**
	 * The sound this bucket plays now.
	 *
	 * @param context any context of this app
	 *
	 * @return the user's pick, or the default sound when nothing was picked
	 */
	public SoundPick sound(Context context) {
		final String stored = prefs(context).getString(soundKey(context), null);
		return isNull(stored) ? SoundPick.of(defaultSound.uri(context)) : SoundPick.fromStored(stored);
	}

	/**
	 * Store the user's sound pick, and note that the alert channels don't have it yet ({@link NotificationChannels#storePick}).
	 *
	 * @param context any context of this app
	 * @param sound   the picked sound
	 */
	public void storeSound(Context context, SoundPick sound) {
		NotificationChannels.storePick(context, soundKey(context), sound.stored());
	}

	/**
	 * Forget the user's sound pick if it is Phone default, so the bucket plays its bundled default instead (#426).
	 *
	 * @param context any context of this app
	 */
	void forgetPhoneDefault(Context context) {
		// An unpicked bucket reads as its bundled default, never as the phone's, so only a stored Phone default matches.
		if (SoundPick.phoneDefault().equals(sound(context))) {
			prefs(context).edit().remove(soundKey(context)).apply();
		}
	}

	/**
	 * The preference this bucket's vibration pick is stored under.
	 *
	 * @param context any context of this app
	 *
	 * @return the preference key
	 */
	public String vibrationKey(Context context) {
		return context.getString(vibrationKeyRes);
	}

	/**
	 * The name of the bucket's vibration setting, as its row and its pattern list are titled.
	 *
	 * @return the title's string resource
	 */
	@StringRes
	public int vibrationTitleRes() {
		return vibrationTitleRes;
	}

	/**
	 * The pattern this bucket vibrates with until the user picks one.
	 *
	 * @return the default pattern
	 */
	public VibrationPattern defaultVibration() {
		return defaultVibration;
	}

	/**
	 * The pattern this bucket vibrates with now, whether or not Vibrate is on.
	 *
	 * @param context any context of this app
	 *
	 * @return the user's pick, or the default pattern when nothing this build knows was picked
	 */
	public VibrationPattern vibration(Context context) {
		final VibrationPattern picked = VibrationPattern.fromStorageId(prefs(context).getString(vibrationKey(context), null));
		return isNull(picked) ? defaultVibration : picked;
	}

	/**
	 * Store the user's vibration pick, and note that the alert channels don't have it yet ({@link NotificationChannels#storePick}).
	 *
	 * @param context any context of this app
	 * @param pattern the picked pattern
	 */
	public void storeVibration(Context context, VibrationPattern pattern) {
		NotificationChannels.storePick(context, vibrationKey(context), pattern.storageId());
	}

	/**
	 * The bucket whose sound setting a preference key names.
	 *
	 * @param context any context of this app
	 * @param key     a preference key, possibly null
	 *
	 * @return the bucket whose sound is stored under that key, or null when the key is not a sound setting
	 */
	public static SeverityBucket forSoundKey(Context context, String key) {
		return keyedBy(key, bucket -> bucket.soundKey(context));
	}

	/**
	 * The bucket whose vibration setting a preference key names.
	 *
	 * @param context any context of this app
	 * @param key     a preference key, possibly null
	 *
	 * @return the bucket whose pattern is stored under that key, or null when the key is not a vibration setting
	 */
	public static SeverityBucket forVibrationKey(Context context, String key) {
		return keyedBy(key, bucket -> bucket.vibrationKey(context));
	}

	/**
	 * The bucket that stores one of its settings under a preference key.
	 *
	 * @param key   a preference key, possibly null
	 * @param keyOf the key of the setting to match, for each bucket
	 *
	 * @return the matching bucket, or null when there is none
	 */
	private static SeverityBucket keyedBy(String key, Function<SeverityBucket, String> keyOf) {
		for (SeverityBucket bucket : values()) {
			if (keyOf.apply(bucket).equals(key)) {
				return bucket;
			}
		}
		return null;
	}

	private static SharedPreferences prefs(Context context) {
		return PreferenceManager.getDefaultSharedPreferences(context);
	}
}
