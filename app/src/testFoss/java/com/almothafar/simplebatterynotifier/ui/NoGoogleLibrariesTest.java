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
		// The names are the ones the play build's ReviewCard and its test import, so a rename there can't leave this looking for classes nobody ships.
		assertThrows(ClassNotFoundException.class, () -> Class.forName("com.google.android.play.core.review.ReviewManager"));
		assertThrows(ClassNotFoundException.class, () -> Class.forName("com.google.android.gms.tasks.Task"));
	}
}
