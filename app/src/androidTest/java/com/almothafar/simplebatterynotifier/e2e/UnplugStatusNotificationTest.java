package com.almothafar.simplebatterynotifier.e2e;

import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static org.junit.Assert.assertTrue;

import androidx.annotation.StringRes;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.DetailFamily;
import com.almothafar.simplebatterynotifier.service.OngoingStatusContent;
import com.almothafar.simplebatterynotifier.ui.MainActivity;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.TemperatureUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.List;

/**
 * Unplugging, end to end (#446): the charger comes out while monitoring runs, and the status notification in the shade says so in the details the user chose.
 */
@RunWith(AndroidJUnit4.class)
public class UnplugStatusNotificationTest {

	private ActivityScenario<MainActivity> home;

	@Before
	public void openTheApp() throws IOException {
		Emulator.setUp();
		Emulator.holdBattery();
		Emulator.plugIn();
		// Neither the default choice nor the picker's own order, and both always have a reading: the default's speed and time take a while to settle.
		AppPrefs.setNotificationDetails(Emulator.app(), List.of(DetailFamily.POWER_SOURCE, DetailFamily.TEMPERATURE));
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
	public void unplugging_movesTheChosenDetailsToTheBattery() throws IOException {
		final String plugged = lineOn(R.string.notification_status_source_ac);
		assertTrue("on the charger, the shade shows: " + plugged, Emulator.shadeShows(plugged));

		Emulator.unplugAt(80);

		final String unplugged = lineOn(R.string.notification_status_source_battery);
		assertTrue("off the charger, the shade shows: " + unplugged, Emulator.shadeShows(unplugged));
	}

	/** The status notification's line for the chosen details, on a power source. */
	private static String lineOn(@StringRes int powerSource) {
		final String temperature = TemperatureUtils.format(Emulator.app(), Emulator.HELD_TEMPERATURE);
		return isolate(Emulator.app().getString(powerSource)) + OngoingStatusContent.DETAIL_SEPARATOR + isolate(temperature);
	}
}
