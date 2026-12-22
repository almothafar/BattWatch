package com.almothafar.simplebatterynotifier.e2e;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasSibling;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static org.hamcrest.Matchers.allOf;

import android.view.View;
import android.widget.EditText;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.ui.MainActivity;

import org.hamcrest.Matcher;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

/**
 * Entering the design capacity, end to end (#446): the user taps "tap to set" in the details table, enters the value and saves it, and the table shows it.
 */
@RunWith(AndroidJUnit4.class)
public class DesignCapacityEntryTest {

	/** Not a round number, so it can't be mistaken for a capacity the emulator measured or reported itself. */
	private static final String CAPACITY = "4321";

	private ActivityScenario<MainActivity> home;

	@Before
	public void openTheApp() throws IOException {
		Emulator.setUp();
		// Nothing entered, whatever an earlier run left.
		BatteryHealthTracker.setDesignCapacity(Emulator.app(), 0);
		home = ActivityScenario.launch(MainActivity.class);
	}

	@After
	public void forgetTheCapacity() {
		home.close();
		BatteryHealthTracker.setDesignCapacity(Emulator.app(), 0);
	}

	@Test
	public void tapToSet_thenSave_showsTheCapacityInItsRow() {
		onView(designCapacityReading(Emulator.app().getString(R.string.battery_value_tap_to_set))).perform(scrollTo(), click());
		// Not typeText: it brings up the keyboard, which moves the dialog, and a tap already aimed at Save can land outside it and close it.
		onView(isAssignableFrom(EditText.class)).inRoot(isDialog()).perform(replaceText(CAPACITY));
		onView(withText(R.string.save)).inRoot(isDialog()).perform(click());

		final String saved = isolate(Emulator.app().getString(R.string.design_capacity_value, CAPACITY));
		onView(designCapacityReading(saved)).perform(scrollTo()).check(matches(isDisplayed()));
	}

	/** The details table's Design capacity value, when it reads {@code value}. */
	private static Matcher<View> designCapacityReading(String value) {
		return allOf(withText(value), hasSibling(withText(R.string.design_capacity)));
	}
}
