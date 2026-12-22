package com.almothafar.simplebatterynotifier.e2e;

import static org.junit.Assert.assertFalse;

import static java.util.Objects.isNull;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.UiAutomation;
import android.content.Context;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import com.almothafar.simplebatterynotifier.ui.MainActivity;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

import java.io.IOException;

/**
 * What the on-device tests (#446) do around the app: ready the emulator, fake the battery, and watch the notifications reach the shade.
 * <p>
 * The battery is faked through {@code dumpsys battery}, which sends the same {@code ACTION_BATTERY_CHANGED} broadcasts a real battery does, so the app's
 * monitoring takes them as it would on a phone. {@link #putBack} hands the battery back to the emulator.
 */
final class Emulator {

	/** The temperature {@link #holdBattery()} holds the battery at, 30.0 °C, in the tenths of a degree that {@code BatteryManager} reports. */
	static final int HELD_TEMPERATURE = 300;

	/**
	 * How long a notification gets to show: a post goes through the system's notification service before the shade draws it. Long, because an emulator that has
	 * only just booted for the first time can take over 10 s.
	 */
	private static final long NOTIFICATION_TIMEOUT_MS = 30_000;

	/** The package that draws the notification shade. */
	private static final String SYSTEM_UI = "com.android.systemui";

	private Emulator() {
	}

	/**
	 * The app under test.
	 *
	 * @return the application context
	 */
	static Context app() {
		return ApplicationProvider.getApplicationContext();
	}

	/**
	 * Ready the emulator and the app before the app opens: allow its notifications and mark the first-launch tip shown, so the first launch asks nothing, and
	 * turn off heads-up pop-ups and animations. A pop-up from one test, such as the charger notification its battery reset posts, would otherwise sit over the
	 * next test's toolbar and catch its taps. The home screen's gauge keeps moving, so with animations on the tests wait for a screen that is rarely idle, and
	 * a run can stall for minutes.
	 * <p>
	 * It also posts a notification to sit above the app's silent status notification. The shade expands whichever comes first, and the expanded status
	 * notification lists every detail in place of the line of chosen ones the tests read.
	 *
	 * @throws IOException when the emulator's shell cannot be reached
	 */
	static void setUp() throws IOException {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			final UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
			automation.grantRuntimePermission(app().getPackageName(), Manifest.permission.POST_NOTIFICATIONS);
		}
		AppPrefs.setFirstLaunchTipShown(app());
		final UiDevice device = device();
		device.executeShellCommand("settings put global heads_up_notifications_enabled 0");
		for (final String scale : new String[] {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"}) {
			device.executeShellCommand("settings put global " + scale + " 0");
		}
		device.executeShellCommand("cmd notification post e2e above-the-status-notification");
		dismissNotRespondingDialog(device);
	}

	/**
	 * Put the battery on an AC charger, charging.
	 *
	 * @throws IOException when the emulator's shell cannot be reached
	 */
	static void plugIn() throws IOException {
		fakeBattery("set ac 1");
		fakeBattery("set status " + BatteryManager.BATTERY_STATUS_CHARGING);
	}

	/**
	 * Pull the charger out and run the battery down to a level.
	 *
	 * @param level the battery level, in percent
	 * @throws IOException when the emulator's shell cannot be reached
	 */
	static void unplugAt(int level) throws IOException {
		fakeBattery("unplug");
		fakeBattery("set status " + BatteryManager.BATTERY_STATUS_DISCHARGING);
		fakeBattery("set level " + level);
	}

	/**
	 * Hold the battery still, at {@link #HELD_TEMPERATURE}: once anything is faked, the emulator stops reporting changes of its own, so no battery broadcast
	 * redraws the status notification while a test watches what else does.
	 *
	 * @throws IOException when the emulator's shell cannot be reached
	 */
	static void holdBattery() throws IOException {
		fakeBattery("set temp " + HELD_TEMPERATURE);
	}

	/**
	 * Pull the notification shade down and wait for a notification text in it. Only the shade is searched: the app's own screen stays behind it, and its
	 * details table can show the very text a test looks for.
	 * <p>
	 * When the text doesn't come, the shade is saved to {@code /data/local/tmp/e2e-shade.png} for CI to collect: a failure report shows the app's views, never
	 * the system's shade.
	 *
	 * @param text the whole text of one line, as drawn
	 * @return true when the shade shows it in time
	 * @throws IOException when the emulator's shell cannot be reached
	 */
	static boolean shadeShows(String text) throws IOException {
		final UiDevice device = device();
		device.openNotification();
		final boolean shown = device.wait(Until.hasObject(By.pkg(SYSTEM_UI).text(text)), NOTIFICATION_TIMEOUT_MS);
		if (!shown) {
			device.executeShellCommand("screencap -p /data/local/tmp/e2e-shade.png");
		}
		return shown;
	}

	/**
	 * Wait until the status notification is up. It reaches the system a moment after monitoring starts, and a redraw before then finds nothing to replace.
	 *
	 * @return true when it is up in time
	 */
	static boolean awaitStatusNotification() {
		final NotificationManager notifications = app().getSystemService(NotificationManager.class);
		final long deadline = SystemClock.uptimeMillis() + NOTIFICATION_TIMEOUT_MS;
		while (SystemClock.uptimeMillis() < deadline) {
			for (final StatusBarNotification posted : notifications.getActiveNotifications()) {
				if ((posted.getNotification().flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) {
					return true;
				}
			}
			SystemClock.sleep(100);
		}
		return false;
	}

	/**
	 * Put the emulator and the app back after a test that faked the battery: leave for the home screen, which also closes the shade, give the battery back,
	 * return to the default notification details, and close the app.
	 *
	 * @param home the test's home screen
	 * @throws IOException when the emulator's shell cannot be reached
	 */
	static void putBack(ActivityScenario<MainActivity> home) throws IOException {
		device().pressHome();
		fakeBattery("reset");
		AppPrefs.setNotificationDetails(app(), AppPrefs.DEFAULT_NOTIFICATION_DETAILS);
		home.close();
	}

	/**
	 * Press Wait when a "System UI isn't responding" dialog is up, or one for another part of the system. On a slow machine the emulator can boot into one, and
	 * it stays over the app and takes the tests' taps until someone answers it. The app's own dialog is a fault to report, so it fails the test instead.
	 */
	private static void dismissNotRespondingDialog(UiDevice device) throws IOException {
		final UiObject2 wait = device.findObject(By.res("android:id/aerr_wait"));
		if (isNull(wait)) {
			return;
		}
		// The window is named after the process that froze, whatever language the dialog is in.
		final String windows = device.executeShellCommand("dumpsys window windows");
		assertFalse("the app isn't responding", windows.contains("Application Not Responding: " + app().getPackageName()));
		wait.click();
	}

	private static void fakeBattery(String setting) throws IOException {
		device().executeShellCommand("dumpsys battery " + setting);
	}

	private static UiDevice device() {
		return UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
	}
}
