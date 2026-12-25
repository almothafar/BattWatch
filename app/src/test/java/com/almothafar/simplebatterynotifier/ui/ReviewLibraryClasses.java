package com.almothafar.simplebatterynotifier.ui;

import java.util.List;

/**
 * Classes from the closed-source Google libraries behind the review card (ADR 0011), by name. The foss build's tests check that they are absent, and the play
 * build's that they are there: a name Google has changed is absent from both, and the foss check alone would pass on it without checking anything.
 */
final class ReviewLibraryClasses {

	static final List<String> NAMES = List.of("com.google.android.play.core.review.ReviewManager", "com.google.android.gms.tasks.Task");

	private ReviewLibraryClasses() {
	}
}
