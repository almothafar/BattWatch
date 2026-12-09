package com.almothafar.simplebatterynotifier.ui;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The decision behind the "monitoring was off" popup (#410), over all three inputs: whether the service was running, whether an earlier launch was
 * recorded, and whether the install was ever updated.
 */
public class KeepMonitoringDecisionTest {

	@Test
	public void aRunningService_isNeverAnOutage() {
		assertFalse(KeepMonitoringDialog.monitoringWasOff(true, true, false));
		assertFalse(KeepMonitoringDialog.monitoringWasOff(true, false, true));
	}

	@Test
	public void aStoppedService_afterAnEarlierLaunch_isAnOutage() {
		assertTrue(KeepMonitoringDialog.monitoringWasOff(false, true, true));
		assertTrue(KeepMonitoringDialog.monitoringWasOff(false, true, false));
	}

	@Test
	public void aStoppedService_onTheFirstLaunchOfAFreshInstall_isNot() {
		assertFalse("monitoring has never run, so it cannot have been stopped", KeepMonitoringDialog.monitoringWasOff(false, false, true));
	}

	@Test
	public void aStoppedService_onAnUpdatedInstall_isAnOutage_evenWithNoLaunchRecorded() {
		// Versions before #410 never recorded a launch, and the update that ships it is the one whose outage must not go unreported.
		assertTrue(KeepMonitoringDialog.monitoringWasOff(false, false, false));
	}
}
