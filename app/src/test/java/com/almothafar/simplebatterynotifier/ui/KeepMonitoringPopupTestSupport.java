package com.almothafar.simplebatterynotifier.ui;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

import com.almothafar.simplebatterynotifier.util.AppPrefs;

import static java.util.Objects.nonNull;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

/**
 * What the tests of {@link KeepMonitoringDialog} on the real {@link MainActivity} share: the outage popup (#410) and the first-launch tip (#411) are the same
 * fragment, so finding it, tapping it, and setting up the install it judges are the same work for both.
 */
final class KeepMonitoringPopupTestSupport {

	private KeepMonitoringPopupTestSupport() {
	}

	/**
	 * Set this app's install times, which decide whether a launch is the first one of a fresh install.
	 *
	 * @param application the app under test
	 * @param firstInstall when it was first installed
	 * @param lastUpdate   when it was last updated; the same as {@code firstInstall} for a fresh install
	 */
	static void installedAt(Application application, long firstInstall, long lastUpdate) {
		final PackageInfo info = shadowOf(application.getPackageManager()).getInternalMutablePackageInfo(application.getPackageName());
		info.firstInstallTime = firstInstall;
		info.lastUpdateTime = lastUpdate;
	}

	/**
	 * Record a launch before the one under test: the app was opened, and the first-launch tip went up then (#411), so neither the tip nor a fresh install's
	 * first launch hides what the test is after.
	 *
	 * @param application the app under test
	 */
	static void recordAnEarlierLaunch(Application application) {
		AppPrefs.setAppOpened(application);
		AppPrefs.setFirstLaunchTipShown(application);
	}

	/** Tap a dialog button. The dialog hands the tap to its listener through the main looper, so the looper has to run before anything can be read. */
	static void tap(View button) {
		button.performClick();
		shadowOf(Looper.getMainLooper()).idle();
	}

	/** Discard what the launch itself started, so the next read is a button's. */
	static void drainStartedActivities(Application application) {
		while (nonNull(shadowOf(application).getNextStartedActivity())) {
			// Nothing to do with it: reading it is what takes it off the queue.
		}
	}

	/** The popup, once the fragment transaction that adds it has run, or null when none was shown. */
	static KeepMonitoringDialog popupOf(MainActivity activity) {
		shadowOf(Looper.getMainLooper()).idle();
		return (KeepMonitoringDialog) activity.getSupportFragmentManager().findFragmentByTag(KeepMonitoringDialog.FRAGMENT_TAG);
	}

	/** The outage popup (#410), or null when none was shown. The first-launch tip (#411) is the same fragment, so it is read as none here. */
	static KeepMonitoringDialog outagePopupOf(MainActivity activity) {
		final KeepMonitoringDialog popup = popupOf(activity);
		return nonNull(popup) && !popup.isFirstLaunchTip() ? popup : null;
	}

	static AlertDialog dialogOf(MainActivity activity) {
		final KeepMonitoringDialog popup = popupOf(activity);
		assertNotNull("no popup was shown", popup);
		return (AlertDialog) popup.requireDialog();
	}

	static long popupCount(MainActivity activity) {
		shadowOf(Looper.getMainLooper()).idle();
		return activity.getSupportFragmentManager().getFragments().stream().filter(KeepMonitoringDialog.class::isInstance).count();
	}
}
