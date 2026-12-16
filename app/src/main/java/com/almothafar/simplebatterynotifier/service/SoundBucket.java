package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.StringRes;
import androidx.preference.PreferenceManager;

import com.almothafar.simplebatterynotifier.R;

import static java.util.Objects.isNull;

/**
 * The three sound settings. Each sets the sound for a whole severity's worth of alerts (#286, #307), and each plays one of the bundled sounds until the
 * user picks another (#223).
 * <p>
 * Nothing is stored until the user picks, so an unpicked setting follows whatever this build's default is.
 */
public enum SoundBucket {
	/** Critical battery and high temperature. */
	CRITICAL(R.string._pref_key_notifications_alert_sound_ringtone, R.string.notifications_alert_sound_ringtone, BundledSound.FALLING_ZAPS),
	/** Low battery, fast drain and slow charging. */
	WARNING(R.string._pref_key_notifications_warning_sound_ringtone, R.string.notifications_warning_sound_ringtone, BundledSound.LOW_QUESTION),
	/** Full charge, the plug-in ding, and any alert without a sound of its own. */
	DEFAULT(R.string._pref_key_notifications_full_sound_ringtone, R.string.notifications_default_sound_ringtone, BundledSound.CONFIRM_RISE);

	@StringRes
	private final int keyRes;
	@StringRes
	private final int titleRes;
	private final BundledSound defaultSound;

	SoundBucket(@StringRes int keyRes, @StringRes int titleRes, BundledSound defaultSound) {
		this.keyRes = keyRes;
		this.titleRes = titleRes;
		this.defaultSound = defaultSound;
	}

	/**
	 * The preference this bucket's pick is stored under.
	 *
	 * @param context any context of this app
	 *
	 * @return the preference key
	 */
	public String key(Context context) {
		return context.getString(keyRes);
	}

	/**
	 * The bucket's name, as its sound row and its sound list are titled.
	 *
	 * @return the title's string resource
	 */
	@StringRes
	public int titleRes() {
		return titleRes;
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
		final String stored = prefs(context).getString(key(context), null);
		return isNull(stored) ? SoundPick.of(defaultSound.uri(context)) : SoundPick.fromStored(stored);
	}

	/**
	 * Store the user's pick.
	 *
	 * @param context any context of this app
	 * @param sound   the picked sound
	 */
	public void storeSound(Context context, SoundPick sound) {
		prefs(context).edit().putString(key(context), sound.stored()).apply();
	}

	/**
	 * Forget the user's pick if it is Phone default, so the bucket plays its bundled default instead (#426).
	 *
	 * @param context any context of this app
	 */
	void forgetPhoneDefault(Context context) {
		// An unpicked bucket reads as its bundled default, never as the phone's, so only a stored Phone default matches.
		if (SoundPick.phoneDefault().equals(sound(context))) {
			prefs(context).edit().remove(key(context)).apply();
		}
	}

	/**
	 * The bucket a preference key belongs to.
	 *
	 * @param context any context of this app
	 * @param key     a preference key, possibly null
	 *
	 * @return the bucket stored under that key, or null when the key is not a sound setting
	 */
	public static SoundBucket forKey(Context context, String key) {
		if (isNull(key)) {
			return null;
		}
		for (SoundBucket bucket : values()) {
			if (key.equals(bucket.key(context))) {
				return bucket;
			}
		}
		return null;
	}

	private static SharedPreferences prefs(Context context) {
		return PreferenceManager.getDefaultSharedPreferences(context);
	}
}
