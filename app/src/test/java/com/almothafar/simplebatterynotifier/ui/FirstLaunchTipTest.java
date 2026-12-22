package com.almothafar.simplebatterynotifier.ui;

import android.Manifest;
import android.app.Application;
import android.app.SearchManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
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
import org.robolectric.shadows.ShadowActivity.PermissionsRequest;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.dialogOf;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.drainStartedActivities;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.installedAt;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.outagePopupOf;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.popupCount;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.popupOf;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.recordAnEarlierLaunch;
import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.tap;
import static com.almothafar.simplebatterynotifier.ui.WaitingBarTestSupport.collectWhileABarWaits;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The tip on keeping monitoring running, shown once on the first launch of a fresh install (#411), on the real {@link MainActivity}. The question about
 * notifications and the bar a denial brings are covered here too, since the tip waits for the one and holds back the other.
 * <p>
 * Monitoring is "on" through a real {@link PowerConnectionService} wherever a test opens the app a second time or recreates it, because {@code MainActivity}'s
 * own start of the service is only recorded by Robolectric, never run, and a launch that finds it off reports an outage instead (#410).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FirstLaunchTipTest {

	private static final long INSTALLED_AT = 1_000_000L;

	/** How many rounds {@link #awaitBar} gives the bar before reading it as absent. */
	private static final int AWAIT_ROUNDS = 20;

	/** How far each of those rounds advances the clock. */
	private static final long AWAIT_ROUND_MS = 25;

	/** How long the user takes over the notification-permission question; see {@link #answer}. */
	private static final Duration USER_READS_THE_QUESTION = Duration.ofSeconds(1);

	private final Application application = ApplicationProvider.getApplicationContext();
	private ServiceController<PowerConnectionService> service;

	@Before
	public void setUp() {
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
	public void theFirstLaunchOfAFreshInstall_showsTheTip_withoutTheOutageOrBatterySettings() {
		allowNotifications();
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final AlertDialog dialog = dialogOf(controller.get());

			final TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
			assertNotNull(title);
			assertEquals(application.getString(R.string.keep_monitoring_title), title.getText().toString());

			final TextView message = dialog.findViewById(android.R.id.message);
			assertNotNull(message);
			final Spanned text = (Spanned) message.getText();
			assertEquals("the advice alone, with no outage to report",
			             application.getString(R.string.keep_monitoring_message, "dontkillmyapp.com"), text.toString());
			final URLSpan[] links = text.getSpans(0, text.length(), URLSpan.class);
			assertEquals(1, links.length);
			assertEquals("https://dontkillmyapp.com", links[0].getURL());

			assertEquals(application.getString(R.string.keep_monitoring_got_it), dialog.getButton(DialogInterface.BUTTON_NEGATIVE).getText().toString());
			final View batterySettings = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
			assertTrue("the tip offers no Battery settings button", isNull(batterySettings) || batterySettings.getVisibility() != View.VISIBLE);
		}
	}

	@Test
	public void theTipShowsOnce_theNextLaunchShowsNone() {
		allowNotifications();
		installedAt(application, INSTALLED_AT, INSTALLED_AT);
		try (ActivityController<MainActivity> first = Robolectric.buildActivity(MainActivity.class).setup()) {
			assertTip(first.get());
		}

		service = Robolectric.buildService(PowerConnectionService.class).create();
		try (ActivityController<MainActivity> second = Robolectric.buildActivity(MainActivity.class).setup()) {
			assertNull("the tip is for the first launch only", popupOf(second.get()));
		}
	}

	@Test
	public void anUpdatedInstall_neverShowsTheTip() {
		allowNotifications();
		// Existing users updating from an earlier version never had a launch recorded; the install times are what show the update.
		installedAt(application, INSTALLED_AT, INSTALLED_AT + 1);
		service = Robolectric.buildService(PowerConnectionService.class).create();

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			assertNull(popupOf(controller.get()));
		}
	}

	@Test
	public void theTipSurvivesARotation_andARecreateAddsNoSecondOne() {
		allowNotifications();
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			assertTip(controller.get());

			service = Robolectric.buildService(PowerConnectionService.class).create();
			controller.recreate();

			assertEquals("the tip comes back with the new instance, and only once", 1, popupCount(controller.get()));
			assertTip(controller.get());
		}
	}

	@Test
	public void theTipWaitsForTheNotificationQuestion_thenShows() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final PermissionsRequest question = questionOf(controller.get());
			assertNull("the two would stack", popupOf(controller.get()));

			answer(controller.get(), question, true);

			assertTip(controller.get());
		}
	}

	@Test
	public void aDenial_holdsItsBarBack_untilTheTipCloses() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final MainActivity activity = controller.get();
			answer(activity, questionOf(activity), false);
			assertTip(activity);
			assertNull("the bar would run out its time beneath the tip", awaitBar(activity));

			tap(dialogOf(activity).getButton(DialogInterface.BUTTON_NEGATIVE));

			final TextView bar = awaitBar(activity);
			assertNotNull("closing the tip has to bring the bar it held back", bar);
			assertEquals(application.getString(R.string.notifications_permission_rationale), bar.getText().toString());
		}
	}

	@Test
	public void aGrant_bringsNoBar_whenTheTipCloses() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final MainActivity activity = controller.get();
			answer(activity, questionOf(activity), true);

			tap(dialogOf(activity).getButton(DialogInterface.BUTTON_NEGATIVE));

			assertNull("notifications are allowed, so there is nothing to point at", awaitBar(activity));
		}
	}

	@Test
	public void aDenial_withNoTipOwed_showsTheBarAtOnce() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);
		recordAnEarlierLaunch(application);
		service = Robolectric.buildService(PowerConnectionService.class).create();

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final MainActivity activity = controller.get();
			answer(activity, questionOf(activity), false);

			assertNull("the tip was spent on an earlier launch", popupOf(activity));
			assertNotNull("with no tip to wait for, the bar comes with the denial", awaitBar(activity));
		}
	}

	@Test
	public void aRotationWhileTheQuestionIsUp_asksNoSecondTime_andTheTipStillWaitsForTheAnswer() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final PermissionsRequest question = questionOf(controller.get());

			service = Robolectric.buildService(PowerConnectionService.class).create();
			controller.recreate();
			final MainActivity rotated = controller.get();

			assertNull("asking again would have Android cancel it at once, as a denial", shadowOf(rotated).getLastRequestedPermission());
			assertNull("the question is still up, so the tip still waits", popupOf(rotated));

			answer(rotated, question, true);

			assertTip(rotated);
		}
	}

	@Test
	public void leavingDuringTheQuestion_leavesTheTipForTheNextLaunch() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);
		try (ActivityController<MainActivity> first = Robolectric.buildActivity(MainActivity.class).setup()) {
			questionOf(first.get());
		}

		// Swiped away from Recents with the question unanswered. That launch is recorded, and monitoring, a foreground service, keeps running.
		service = Robolectric.buildService(PowerConnectionService.class).create();
		try (ActivityController<MainActivity> second = Robolectric.buildActivity(MainActivity.class).setup()) {
			final PermissionsRequest askedAgain = questionOf(second.get());
			assertNull(popupOf(second.get()));

			answer(second.get(), askedAgain, true);

			assertTip(second.get());
		}
	}

	@Test
	public void anOutagePopupRestoredDuringTheQuestion_spendsTheTip_ratherThanStackingIt() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);
		final Bundle savedState = new Bundle();
		final PermissionsRequest question;
		try (ActivityController<MainActivity> before = Robolectric.buildActivity(MainActivity.class).setup()) {
			question = questionOf(before.get());
			before.saveInstanceState(savedState);
		}

		// The system kills the app while the question is up, monitoring with it, and rebuilds the screen from its saved state, which reports the outage.
		try (ActivityController<MainActivity> after = Robolectric.buildActivity(MainActivity.class).setup(savedState)) {
			assertNotNull("premise: the outage popup is up", outagePopupOf(after.get()));

			answer(after.get(), question, true);

			assertEquals("the tip would stack a second popup over the outage one", 1, popupCount(after.get()));
			assertNotNull(outagePopupOf(after.get()));
		}

		service = Robolectric.buildService(PowerConnectionService.class).create();
		try (ActivityController<MainActivity> later = Robolectric.buildActivity(MainActivity.class).setup()) {
			assertNull("the outage popup gave the same advice, so the tip was spent on it", popupOf(later.get()));
		}
	}

	@Test
	public void searchHow_holdsTheBar_untilTheUserComesBack() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final MainActivity activity = controller.get();
			answer(activity, questionOf(activity), false);

			tap(dialogOf(activity).getButton(DialogInterface.BUTTON_POSITIVE));
			assertNull("the bar would run out its time behind the search app", awaitBar(activity));

			controller.pause().stop().restart().resume();

			final TextView bar = awaitBar(activity);
			assertNotNull("back from the search, the held bar has to come", bar);
			assertEquals(application.getString(R.string.notifications_permission_rationale), bar.getText().toString());
		}
	}

	@Test
	public void searchHow_thenARecreateWhileAway_stillBringsTheBarBack() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			answer(controller.get(), questionOf(controller.get()), false);
			tap(dialogOf(controller.get()).getButton(DialogInterface.BUTTON_POSITIVE));

			// The screen is rebuilt while the user is in the search app, as a theme or language change there would.
			service = Robolectric.buildService(PowerConnectionService.class).create();
			controller.pause().stop();
			controller.recreate();

			assertNotNull("the held bar is kept for the rebuilt screen", awaitBar(controller.get()));
		}
	}

	@Test
	public void searchHow_withNoSearchApp_showsTheBarAtOnce() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final MainActivity activity = controller.get();
			answer(activity, questionOf(activity), false);
			shadowOf(application).checkActivities(true);

			tap(dialogOf(activity).getButton(DialogInterface.BUTTON_POSITIVE));

			assertNotNull("the user never left the app, so there is no return to wait for", awaitBar(activity));
		}
	}

	@Test
	public void searchHow_onTheTip_opensTheDefaultSearchApp() {
		allowNotifications();
		installedAt(application, INSTALLED_AT, INSTALLED_AT);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			drainStartedActivities(application);

			tap(dialogOf(controller.get()).getButton(DialogInterface.BUTTON_POSITIVE));

			final Intent search = shadowOf(application).getNextStartedActivity();
			assertNotNull("the button has to start something", search);
			assertEquals(Intent.ACTION_WEB_SEARCH, search.getAction());
			assertNotNull(search.getStringExtra(SearchManager.QUERY));
		}
	}

	/**
	 * A denial while the theme offer is up: the denial bar has to wait until the offer has left, and {@code SnackbarManager} holds a waiting bar only weakly.
	 * A garbage collection in that moment used to take it, and no bar came (#455).
	 */
	@Test
	public void aDenialBarWaitingForAnotherToLeave_survivesAGarbageCollection() {
		installedAt(application, INSTALLED_AT, INSTALLED_AT);
		recordAnEarlierLaunch(application);
		service = Robolectric.buildService(PowerConnectionService.class).create();
		AppPrefs.setThemeLeftSystem(application, true);

		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			final MainActivity activity = controller.get();
			deliverAnswer(activity, questionOf(activity), false);
			// Asked after the denial, because reading the question takes most of the offer's time: once the offer has gone, nothing has to wait.
			final TextView offer = barText(activity);
			assertNotNull("premise: the theme offer is still up", offer);
			assertEquals(application.getString(R.string.theme_staying_light), offer.getText().toString());
			final AtomicBoolean collected = collectWhileABarWaits();

			shadowOf(Looper.getMainLooper()).idle();
			assertTrue("premise: the collection ran", collected.get());
			final TextView bar = awaitBar(activity);
			assertNotNull("the denial bar was lost while it waited", bar);
			assertEquals(application.getString(R.string.notifications_permission_rationale), bar.getText().toString());
		}
	}

	/** Grant notifications up front, so the launch asks no question and the tip has nothing to wait for. */
	private void allowNotifications() {
		shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
	}

	private static void assertTip(MainActivity activity) {
		final KeepMonitoringDialog popup = popupOf(activity);
		assertNotNull("no popup was shown", popup);
		assertTrue("the popup up is the outage one, not the tip", popup.isFirstLaunchTip());
	}

	/** The notification-permission question the activity asked. */
	private static PermissionsRequest questionOf(MainActivity activity) {
		final PermissionsRequest question = shadowOf(activity).getLastRequestedPermission();
		assertNotNull("premise: the launch asked for the notification permission", question);
		return question;
	}

	/**
	 * Answer the notification-permission question, as the system would when the user taps Allow or Don't allow.
	 * <p>
	 * The answer comes a moment after the launch, as it does from a user reading the question. A bar shown in the same instant as the launch comes and goes
	 * within one {@code idle()}, which plays the launch's animations to their end and moves the clock almost 5 s. A bar shown at the denial would then be
	 * invisible to this test, which is exactly the mistake it guards against.
	 *
	 * @param activity the activity the answer goes to, which after a recreate is not the one that asked
	 * @param question the question being answered
	 * @param granted  whether the user allowed notifications
	 */
	private void answer(MainActivity activity, PermissionsRequest question, boolean granted) {
		deliverAnswer(activity, question, granted);
		shadowOf(Looper.getMainLooper()).idle();
	}

	/** {@link #answer}, stopping short of what the app has queued on the main thread in response. */
	private void deliverAnswer(MainActivity activity, PermissionsRequest question, boolean granted) {
		shadowOf(Looper.getMainLooper()).idleFor(USER_READS_THE_QUESTION);
		if (granted) {
			allowNotifications();
		}
		final int result = granted ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED;
		activity.onRequestPermissionsResult(question.requestCode, question.requestedPermissions, new int[]{result});
	}

	/**
	 * The snackbar's text once it is on screen, or null when none arrives in time.
	 * <p>
	 * {@code SnackbarManager} shows one bar at a time through the main looper, so how many rounds a bar needs to attach is not fixed; see
	 * {@code GaugeThemeToggleTest.awaitOffer}.
	 */
	private static TextView awaitBar(MainActivity activity) {
		for (int round = 0; round < AWAIT_ROUNDS && isNull(barText(activity)); round++) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AWAIT_ROUND_MS));
		}
		return barText(activity);
	}

	private static TextView barText(MainActivity activity) {
		return activity.findViewById(com.google.android.material.R.id.snackbar_text);
	}
}
