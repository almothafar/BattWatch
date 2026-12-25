package com.almothafar.simplebatterynotifier.ui;

import android.app.Activity;

/**
 * The foss build's stand-in for Google Play's in-app review card (#172): it carries no closed-source Google library, so there is no card to show (ADR 0011).
 * "Rate on Google Play" in the Send feedback menu is in both builds.
 */
final class ReviewCard {

	private ReviewCard() {
	}

	/**
	 * Do nothing.
	 *
	 * @param activity the screen the play build would show the card over
	 */
	static void show(Activity activity) {
		// Nothing to show in this build.
	}
}
