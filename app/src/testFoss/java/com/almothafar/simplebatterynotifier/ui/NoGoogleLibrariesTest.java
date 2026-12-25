package com.almothafar.simplebatterynotifier.ui;

import org.junit.Test;

import static org.junit.Assert.assertThrows;

/**
 * The foss build carries none of Google's closed-source libraries (ADR 0011): F-Droid (#4) would refuse it otherwise. A dependency of the review card declared
 * for both builds, or brought in by another library, fails here.
 */
public class NoGoogleLibrariesTest {

	@Test
	public void theReviewCardAndPlayServices_areNotInThisBuild() {
		for (final String name : ReviewLibraryClasses.NAMES) {
			assertThrows(name, ClassNotFoundException.class, () -> Class.forName(name));
		}
	}
}
