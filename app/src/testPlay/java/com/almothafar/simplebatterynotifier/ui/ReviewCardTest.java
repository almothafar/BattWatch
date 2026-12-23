package com.almothafar.simplebatterynotifier.ui;

import android.app.Activity;
import android.os.Looper;

import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.play.core.review.ReviewInfo;
import com.google.android.play.core.review.ReviewManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

/**
 * The play build's review card (#172), with Google Play's side played by the test. Whether the real card shows can only be seen in an install from a Play test
 * track.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ReviewCardTest {

	private final TaskCompletionSource<ReviewInfo> request = new TaskCompletionSource<>();
	private final ReviewManager reviews = mock(ReviewManager.class);
	private final ReviewInfo card = mock(ReviewInfo.class);
	private Activity screen;

	@Before
	public void setUp() {
		when(reviews.requestReviewFlow()).thenReturn(request.getTask());
		screen = spy(Robolectric.buildActivity(Activity.class).setup().get());
		when(screen.hasWindowFocus()).thenReturn(true);
	}

	@Test
	public void theCard_isShownOverTheScreen_andTheAskRecorded() {
		final long before = System.currentTimeMillis();

		ReviewCard.show(screen, reviews);
		playAnswers();

		verify(reviews).launchReviewFlow(screen, card);
		final long askedAt = AppPrefs.reviewAskedAt(screen);
		assertTrue("recorded as asked now, not at " + askedAt, askedAt >= before && askedAt <= System.currentTimeMillis());
	}

	@Test
	public void withoutGooglePlay_nothingIsShown_andALaterVisitMayTryAgain() {
		ReviewCard.show(screen, reviews);
		request.setException(new IllegalStateException("no Google Play"));
		shadowOf(Looper.getMainLooper()).idle();

		assertNothingShownOrRecorded();
	}

	@Test
	public void aDialogOpenedWhilePlayWasAnswering_isNotCovered() {
		ReviewCard.show(screen, reviews);
		when(screen.hasWindowFocus()).thenReturn(false);
		playAnswers();

		assertNothingShownOrRecorded();
	}

	private void playAnswers() {
		request.setResult(card);
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void assertNothingShownOrRecorded() {
		verify(reviews, never()).launchReviewFlow(any(), any());
		assertEquals(0, AppPrefs.reviewAskedAt(screen));
	}
}
