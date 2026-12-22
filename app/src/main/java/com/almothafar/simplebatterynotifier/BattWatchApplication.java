package com.almothafar.simplebatterynotifier;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

/**
 * Applies the stored theme choice (#332) as the process starts, carries two quiet settings over from older versions (#448), and applies a sound or vibration
 * pick the app died on (#457).
 * <p>
 * This exists because the theme and the app language persist differently. {@code setApplicationLocales} is stored for us by AndroidX, so the language picker
 * can be a non-persistent preference that only reflects it. {@link AppCompatDelegate#setDefaultNightMode} writes to a static instead, which dies with the
 * process — so the theme is a normal persisted preference and something has to re-apply it on every start. Here is the only place early enough: the process
 * can be started by the monitoring service or a receiver rather than by an activity, and the mode must be set before the first one inflates or it would open
 * in the wrong theme and then visibly recreate itself.
 * <p>
 * The quiet settings and the pick need the same early place for another reason: every alert depends on them, and the first alert can come from a receiver.
 */
public class BattWatchApplication extends Application {

	@Override
	public void onCreate() {
		super.onCreate();
		AppCompatDelegate.setDefaultNightMode(AppPrefs.themeMode(this));
		// The quiet settings an older version leaves behind (#448). A change that makes the app louder reaches new installs only (ADR 0008), so an older
		// install keeps quiet hours on, as the old default had them, and one that had "Mute alerts in silent mode" on keeps its critical alert silent in silent
		// mode and Do Not Disturb. Each step acts once.
		AppPrefs.carryOverQuietHours(this, () -> SystemService.isFreshInstall(this));
		AppPrefs.carryOverOldMute(this);

		// Before anything can alert, so the first alert already has the sound and pattern the settings show (#457).
		NotificationService.applyPickLeftBehind(this);
	}
}
