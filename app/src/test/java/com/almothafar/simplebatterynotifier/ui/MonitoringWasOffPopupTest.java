package com.almothafar.simplebatterynotifier.ui;

import android.Manifest;
import android.app.Application;
import android.app.SearchManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.PowerConnectionService;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.shadows.ShadowToast;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The "monitoring was off" popup on the real {@link MainActivity} (#410): when it shows, what it says, and where its buttons go.
 * <p>
 * Each test sets the install times itself rather than trusting Robolectric's defaults, because "fresh install" is one of the three inputs and a default that
 * changed under the tests would flip it silently. Monitoring is "on" only through a real {@link PowerConnectionService} created here, since
 * {@code MainActivity}'s own start is only recorded by Robolectric, never run.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MonitoringWasOffPopupTest {

	private static final long INSTALLED_AT = 1_000_000L;

	private final Application application = ApplicationProvider.getApplicationContext();
	private ServiceController<PowerConnectionService> service;

	@Before
	public void setUp() {
		// Granted so the activity asks for no permission: the request would land in the same started-activity queue the button tests read.
		shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
		// Robolectric keeps an app's statics between tests, so a service another test left alive would read as monitoring on here.
		assertFalse("premise: no monitoring service survives from an earlier test", PowerConnectionService.isRunning());
	}

	@After
	public void tearDown() {
		if (nonNull(service)) {
			service.destroy();
		}
	}

	@Test
	public void theFirstLaunchOfAFreshInstall_showsNoPopup() {
		installedAt(INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
			assertNull("monitoring has never run, so nothing was missed", popupOf(controller.setup().get()));
		}
	}

	@Test
	public void theFirstLaunch_isRecorded_soTheNextOneReportsAnOutage() {
		installedAt(INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> first = Robolectric.buildActivity(MainActivity.class)) {
			assertNull(popupOf(first.setup().get()));
		}
		// Nothing is monitoring as the app opens again, as after a kill: Robolectric only records the first launch's start of the service.
		try (ActivityController<MainActivity> second = Robolectric.buildActivity(MainActivity.class)) {
			assertNotNull("the second launch has to know the first one happened", popupOf(second.setup().get()));
		}
	}

	@Test
	public void aLaterLaunch_withMonitoringOff_showsThePopup_withTheSiteAsALink() {
		installedAt(INSTALLED_AT, INSTALLED_AT);
		AppPrefs.setAppOpened(application);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
			final AlertDialog dialog = dialogOf(controller.setup().get());

			final TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
			assertNotNull(title);
			assertEquals(application.getString(R.string.monitoring_off_title), title.getText().toString());

			final TextView message = dialog.findViewById(android.R.id.message);
			assertNotNull(message);
			final Spanned text = (Spanned) message.getText();
			final URLSpan[] links = text.getSpans(0, text.length(), URLSpan.class);
			assertEquals("exactly one link, on the site name", 1, links.length);
			assertEquals("https://dontkillmyapp.com", links[0].getURL());
			assertEquals("dontkillmyapp.com", text.subSequence(text.getSpanStart(links[0]), text.getSpanEnd(links[0])).toString());
		}
	}

	@Test
	public void anUpdatedInstall_neverOpenedOnThisVersion_showsThePopup() {
		// The versions before #410 never recorded a launch; the update itself is what the install times show.
		installedAt(INSTALLED_AT, INSTALLED_AT + 1);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
			assertNotNull("the outage the update caused has to be reported", popupOf(controller.setup().get()));
		}
	}

	@Test
	public void aLaunchWithMonitoringRunning_showsNoPopup() {
		installedAt(INSTALLED_AT, INSTALLED_AT);
		AppPrefs.setAppOpened(application);
		service = Robolectric.buildService(PowerConnectionService.class).create();

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
			assertNull("nothing was missed while monitoring ran", popupOf(controller.setup().get()));
		}
	}

	@Test
	public void thePopupSurvivesARotation_andARecreateAddsNoSecondOne() {
		installedAt(INSTALLED_AT, INSTALLED_AT);
		AppPrefs.setAppOpened(application);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class)) {
			controller.setup();
			assertEquals(1, popupCount(controller.get()));

			controller.recreate();
			assertEquals("the popup comes back with the new instance, and only once", 1, popupCount(controller.get()));
		}
	}

	@Test
	public void searchHow_opensTheDefaultSearchApp_onThePhonesMakerAndModel() {
		ShadowBuild.setManufacturer("HUAWEI");
		ShadowBuild.setModel("BLA-L29");
		final MainActivity activity = launchWithMonitoringOff();
		drainStartedActivities();

		tap(dialogOf(activity).getButton(DialogInterface.BUTTON_POSITIVE));

		final Intent search = shadowOf(application).getNextStartedActivity();
		assertNotNull("the button has to start something", search);
		assertEquals(Intent.ACTION_WEB_SEARCH, search.getAction());
		assertEquals("HUAWEI BLA-L29 keep app running in background", search.getStringExtra(SearchManager.QUERY));
	}

	@Test
	public void searchHow_withNoSearchApp_saysSo() {
		final MainActivity activity = launchWithMonitoringOff();
		shadowOf(application).checkActivities(true);

		tap(dialogOf(activity).getButton(DialogInterface.BUTTON_POSITIVE));

		assertEquals(application.getString(R.string.no_search_app), ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void batterySettings_opensTheOptimizationList_whileTheAppIsOptimized() {
		final MainActivity activity = launchWithMonitoringOff();
		drainStartedActivities();

		final View button = dialogOf(activity).getButton(DialogInterface.BUTTON_NEUTRAL);
		assertEquals("offered while battery optimization is on", View.VISIBLE, button.getVisibility());
		tap(button);

		final Intent settings = shadowOf(application).getNextStartedActivity();
		assertNotNull(settings);
		assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, settings.getAction());
	}

	@Test
	public void batterySettings_isNotOffered_onceTheAppIsExempt() {
		shadowOf((PowerManager) application.getSystemService(Context.POWER_SERVICE)).setIgnoringBatteryOptimizations(application.getPackageName(), true);

		final View button = dialogOf(launchWithMonitoringOff()).getButton(DialogInterface.BUTTON_NEUTRAL);

		assertTrue("the advice has been taken, so the button is gone", isNull(button) || button.getVisibility() != View.VISIBLE);
	}

	/** A launch that owes the popup: an earlier one was recorded and nothing is monitoring. The activity is left running for the test to drive. */
	private MainActivity launchWithMonitoringOff() {
		installedAt(INSTALLED_AT, INSTALLED_AT);
		AppPrefs.setAppOpened(application);
		return Robolectric.buildActivity(MainActivity.class).setup().get();
	}

	/** Tap a dialog button. The dialog hands the tap to its listener through the main looper, so the looper has to run before anything can be read. */
	private static void tap(View button) {
		button.performClick();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void installedAt(long firstInstall, long lastUpdate) {
		final PackageInfo info = shadowOf(application.getPackageManager()).getInternalMutablePackageInfo(application.getPackageName());
		info.firstInstallTime = firstInstall;
		info.lastUpdateTime = lastUpdate;
	}

	private void drainStartedActivities() {
		while (nonNull(shadowOf(application).getNextStartedActivity())) {
			// Discard what the launch itself started, so the next read is the button's.
		}
	}

	/** The popup, once the fragment transaction that adds it has run, or null when none was shown. */
	private static KeepMonitoringDialog popupOf(MainActivity activity) {
		shadowOf(Looper.getMainLooper()).idle();
		return (KeepMonitoringDialog) activity.getSupportFragmentManager().findFragmentByTag(KeepMonitoringDialog.FRAGMENT_TAG);
	}

	private static AlertDialog dialogOf(MainActivity activity) {
		final KeepMonitoringDialog popup = popupOf(activity);
		assertNotNull("no popup was shown", popup);
		return (AlertDialog) popup.requireDialog();
	}

	private static long popupCount(MainActivity activity) {
		shadowOf(Looper.getMainLooper()).idle();
		return activity.getSupportFragmentManager().getFragments().stream().filter(KeepMonitoringDialog.class::isInstance).count();
	}
}
