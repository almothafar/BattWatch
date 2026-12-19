package com.almothafar.simplebatterynotifier.util;

import android.content.Context;

import androidx.preference.PreferenceManager;

import com.almothafar.simplebatterynotifier.R;

import java.time.LocalTime;
import java.util.Locale;

/**
 * What the tests of the quiet settings (#448) share: the old "Mute alerts in silent mode" saved the way older versions saved it, and quiet times that put now
 * inside quiet hours.
 */
public final class QuietSettingsTestSupport {

	/** Where the "Mute alerts in silent mode" switch #448 replaced was stored. Written out here, as no resource may rename what older versions saved. */
	private static final String OLD_MUTE_KEY = "key_notifications_apply_silent_mode";

	private QuietSettingsTestSupport() {
	}

	/**
	 * Save the "Mute alerts in silent mode" switch #448 replaced, the way older versions did.
	 *
	 * @param context the app under test
	 * @param on      whether the old switch was on
	 */
	public static void saveOldMute(Context context, boolean on) {
		PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(OLD_MUTE_KEY, on).commit();
	}

	/**
	 * Save times whose allowed window is one minute long and starts two minutes from now, so now falls in quiet hours whatever time of day the suite runs at,
	 * without freezing the clock. Quiet hours themselves still have to be switched on.
	 *
	 * @param context the app under test
	 */
	public static void quietTimesAroundNow(Context context) {
		final LocalTime allowedFrom = LocalTime.now().plusMinutes(2);
		PreferenceManager.getDefaultSharedPreferences(context)
		                 .edit()
		                 .putString(context.getString(R.string._pref_key_notifications_time_range_start), asHourMinute(allowedFrom))
		                 .putString(context.getString(R.string._pref_key_notifications_time_range_end), asHourMinute(allowedFrom.plusMinutes(1)))
		                 .commit();
	}

	private static String asHourMinute(LocalTime time) {
		return String.format(Locale.ROOT, "%02d:%02d", time.getHour(), time.getMinute());
	}
}
