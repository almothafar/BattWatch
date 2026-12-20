package com.almothafar.simplebatterynotifier.e2e;

import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.ui.MainActivity;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

/**
 * The low-battery alert, end to end (#446): the battery runs down under the low threshold while monitoring runs, and the alert reaches the notification
 * shade.
 */
@RunWith(AndroidJUnit4.class)
public class LowBatteryAlertTest {

	private ActivityScenario<MainActivity> home;

	@Before
	public void openTheApp() throws IOException {
		Emulator.setUp();
		// Opening the app is what starts monitoring.
		home = ActivityScenario.launch(MainActivity.class);
	}

	@After
	public void putTheEmulatorBack() throws IOException {
		Emulator.goHome();
		Emulator.restoreBattery();
		home.close();
	}

	@Test
	public void aLevelUnderTheLowThreshold_postsTheAlert() throws IOException {
		Emulator.unplugAt(AppPrefs.DEFAULT_WARNING_LEVEL - 5);

		assertTrue("the low-battery alert in the shade", Emulator.shadeShows(Emulator.app().getString(R.string.notification_warning_title)));
	}
}
