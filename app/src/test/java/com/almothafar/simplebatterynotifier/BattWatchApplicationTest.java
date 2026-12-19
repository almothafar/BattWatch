package com.almothafar.simplebatterynotifier;

import android.app.Application;
import android.content.pm.PackageInfo;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.util.AppPrefs;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static com.almothafar.simplebatterynotifier.util.QuietSettingsTestSupport.saveOldMute;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The half of the theme setting (#332) that {@code AppPrefsTest} cannot reach: the stored choice only survives force-stop and reboot because this class
 * re-applies it, and {@link AppCompatDelegate#setDefaultNightMode} writes to a static that dies with the process. Both the manifest registration and the
 * {@code onCreate} call are load-bearing — drop either and the app opens in the wrong theme, then visibly recreates itself.
 * <p>
 * Also the two quiet settings the process start carries over from older versions (#448): the quiet-hours answer it saves where nothing is saved yet, which
 * tells a new install from an older one by its install times or by settings restored from a backup, and the old "Mute alerts in silent mode"
 * ({@code AppPrefsTest} covers that step's rules).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BattWatchApplicationTest {

	@After
	public void restoreTheDefaultNightMode() {
		AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
	}

	/** Without {@code android:name} on the manifest's application tag the class below never runs, and nothing else would notice. */
	@Test
	public void manifestRegistersTheApplication() {
		assertTrue(ApplicationProvider.getApplicationContext() instanceof BattWatchApplication);
	}

	@Test
	public void appliesTheStoredThemeAsTheProcessStarts() {
		final BattWatchApplication application = ApplicationProvider.getApplicationContext();
		PreferenceManager.getDefaultSharedPreferences(application)
		                 .edit()
		                 .putString(application.getString(R.string._pref_key_theme), AppPrefs.THEME_DARK)
		                 .apply();

		application.onCreate();

		assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode());
	}

	/** Quiet hours start off on a new install (#448), whose first start finds nothing saved at all. */
	@Test
	public void aFreshInstall_startsWithQuietHoursOff() {
		final BattWatchApplication application = ApplicationProvider.getApplicationContext();
		installedAt(application, 1_000L, 1_000L);
		forgetEverySetting(application);

		application.onCreate();

		assertTrue(AppPrefs.quietHoursSaved(application));
		assertFalse(AppPrefs.quietHoursOn(application));
	}

	/**
	 * An install from before #448 that never opened Notification behaviour had quiet hours on by the old default, and keeps them (ADR 0008). With nothing
	 * saved at all, only its install times tell it is older.
	 */
	@Test
	public void anUpdatedInstallWithNothingSaved_keepsQuietHoursOn() {
		final BattWatchApplication application = ApplicationProvider.getApplicationContext();
		installedAt(application, 1_000L, 2_000L);
		forgetEverySetting(application);

		application.onCreate();

		assertTrue(AppPrefs.quietHoursOn(application));
	}

	/**
	 * Settings restored from a backup onto a new phone come from an older install, whatever the new install times say, so quiet hours stay on as the old
	 * default had them (ADR 0008). Here the user had only picked a theme.
	 */
	@Test
	public void settingsRestoredFromABackup_keepQuietHoursOn() {
		final BattWatchApplication application = ApplicationProvider.getApplicationContext();
		installedAt(application, 1_000L, 1_000L);
		forgetEverySetting(application);
		PreferenceManager.getDefaultSharedPreferences(application)
		                 .edit()
		                 .putString(application.getString(R.string._pref_key_theme), AppPrefs.THEME_DARK)
		                 .commit();

		application.onCreate();

		assertTrue(AppPrefs.quietHoursOn(application));
	}

	/**
	 * A saved answer is left alone: the user's own, or the one a new install's first start saved, which its later updates would otherwise take for an old
	 * install's.
	 */
	@Test
	public void anUpdatedInstallWithQuietHoursSavedOff_keepsThemOff() {
		final BattWatchApplication application = ApplicationProvider.getApplicationContext();
		installedAt(application, 1_000L, 2_000L);
		AppPrefs.setQuietHours(application, false);

		application.onCreate();

		assertFalse(AppPrefs.quietHoursOn(application));
	}

	/** The old "Mute alerts in silent mode" silenced the critical alert too, so the process start keeps it silent for an install that had it on (ADR 0008). */
	@Test
	public void anInstallThatHadMuteOn_keepsItsCriticalAlertSilentInSilentMode() {
		final BattWatchApplication application = ApplicationProvider.getApplicationContext();
		saveOldMute(application, true);

		application.onCreate();

		assertFalse(AppPrefs.playCriticalWhenSilenced(application));
	}

	private static void installedAt(Application application, long firstInstall, long lastUpdate) {
		final PackageInfo info = shadowOf(application.getPackageManager()).getInternalMutablePackageInfo(application.getPackageName());
		info.firstInstallTime = firstInstall;
		info.lastUpdateTime = lastUpdate;
	}

	/** Take away every saved setting, the quiet-hours answer this test's own start saved included. */
	private static void forgetEverySetting(Application application) {
		PreferenceManager.getDefaultSharedPreferences(application).edit().clear().commit();
	}
}
