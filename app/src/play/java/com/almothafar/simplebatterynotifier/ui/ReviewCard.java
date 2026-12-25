package com.almothafar.simplebatterynotifier.ui;

import android.app.Activity;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.google.android.play.core.review.ReviewManager;
import com.google.android.play.core.review.ReviewManagerFactory;

/**
 * Google Play's in-app review card (#172). This is the play build's version; the foss build has one of the same name that does nothing (ADR 0011).
 * Google's library is closed source; the License section of README.md has the GPL exception that allows it.
 */
final class ReviewCard {

	private static final String TAG = "ReviewCard";

	private ReviewCard() {
	}

	/**
	 * Ask Google Play to show its review card over a screen. Play decides whether it shows, and never says: it limits how often a user sees one, and skips a
	 * user who has already reviewed the app.
	 *
	 * @param activity the screen to show it over
	 */
	static void show(Activity activity) {
		show(activity, ReviewManagerFactory.create(activity));
	}

	@VisibleForTesting
	static void show(Activity activity, ReviewManager reviews) {
		reviews.requestReviewFlow().addOnCompleteListener(request -> {
			if (!request.isSuccessful()) {
				// Expected on a phone without Google Play. Nothing was shown, so the ask isn't recorded and a later visit tries again.
				Log.w(TAG, "Google Play has no review card to show: " + request.getException());
				return;
			}
			// Play took a moment to answer. By now the user may have left the screen or opened a dialog, and the card must not land on top of that.
			if (!activity.hasWindowFocus()) {
				return;
			}
			AppPrefs.setReviewAskedAt(activity, System.currentTimeMillis());
			// The outcome isn't read: Play reports neither whether the card showed nor whether a review was left.
			reviews.launchReviewFlow(activity, request.getResult());
		});
	}
}
