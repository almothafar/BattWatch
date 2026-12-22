package com.almothafar.simplebatterynotifier.ui.fragment;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.BattWatchApplication;

/**
 * The alert channels as the system holds them, and the app starting again, for the tests of the two lists that change them: the sound list (#427) and the
 * vibration pattern list (#449).
 */
final class AlertChannelsTestSupport {

	/** Restated rather than read from {@code NotificationChannels}, which is package-private to the service package. */
	private static final String CRITICAL_BASE_ID = "battery_critical";

	private AlertChannelsTestSupport() {
	}

	/**
	 * The critical alert's channel as the system currently holds it, found by ID prefix rather than by rebuilding the version suffix.
	 *
	 * @param context the test's application context
	 *
	 * @return the live critical alert channel
	 */
	static NotificationChannel liveCriticalChannel(Context context) {
		for (NotificationChannel channel : context.getSystemService(NotificationManager.class).getNotificationChannels()) {
			if (channel.getId().equals(CRITICAL_BASE_ID) || channel.getId().startsWith(CRITICAL_BASE_ID + "_v")) {
				return channel;
			}
		}
		throw new AssertionError("there is no critical alert channel");
	}

	/**
	 * How many times the alert channels have been re-created, as stored: it goes up by one each time.
	 *
	 * @param context the test's application context
	 *
	 * @return the stored version
	 */
	static int channelVersion(Context context) {
		return PreferenceManager.getDefaultSharedPreferences(context).getInt("alert_channel_version", 1);
	}

	/** Start the app again, as after it died: its start runs, and no screen left open was ever paused (#457). */
	static void startTheAppAgain() {
		ApplicationProvider.<BattWatchApplication>getApplicationContext().onCreate();
	}
}
