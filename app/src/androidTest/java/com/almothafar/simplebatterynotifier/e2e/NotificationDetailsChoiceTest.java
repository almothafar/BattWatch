package com.almothafar.simplebatterynotifier.e2e;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertTrue;

import static java.util.Objects.nonNull;

import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.ui.MainActivity;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

import org.hamcrest.Matcher;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

/**
 * Choosing the notification details, end to end (#446): the user picks them on the Status notification screen, goes back home, and the status notification
 * in the shade carries the line that screen previewed.
 */
@RunWith(AndroidJUnit4.class)
public class NotificationDetailsChoiceTest {

	private ActivityScenario<MainActivity> home;

	@Before
	public void openTheApp() throws IOException {
		Emulator.setUp();
		// Only the choice may redraw the line, not a battery broadcast.
		Emulator.holdBattery();
		// The default choice, whatever an earlier run left: Speed, Current and Time.
		AppPrefs.setNotificationDetails(Emulator.app(), AppPrefs.DEFAULT_NOTIFICATION_DETAILS);
		home = ActivityScenario.launch(MainActivity.class);
	}

	@After
	public void putTheEmulatorBack() throws IOException {
		Emulator.goHome();
		Emulator.restoreBattery();
		AppPrefs.setNotificationDetails(Emulator.app(), AppPrefs.DEFAULT_NOTIFICATION_DETAILS);
		home.close();
	}

	@Test
	public void temperatureAlone_becomesTheCollapsedLine() throws IOException {
		assertTrue("the status notification is up", Emulator.awaitStatusNotification());
		onView(withId(R.id.action_settings)).perform(click());
		onView(withText(R.string.pref_header_status_notification)).perform(click());
		// Untick the three default details, then tick Temperature.
		for (final int family : new int[] {R.string.detail_family_speed, R.string.battery_current, R.string.detail_family_time, R.string.temperature}) {
			onView(allOf(withId(R.id.detail_label), withText(family))).perform(click());
		}
		final String line = textOf(withId(R.id.notification_details_preview_line));
		// Back to the home screen: out of the screen, then out of Settings.
		pressBack();
		pressBack();

		assertTrue("the shade shows the previewed line: " + line, Emulator.shadeShows(line));
	}

	private static String textOf(Matcher<View> view) {
		final StringBuilder text = new StringBuilder();
		onView(view).check((found, missing) -> {
			if (nonNull(missing)) {
				throw missing;
			}
			text.append(((TextView) found).getText());
		});
		return text.toString();
	}
}
