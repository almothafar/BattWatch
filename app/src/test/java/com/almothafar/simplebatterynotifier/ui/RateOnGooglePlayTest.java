package com.almothafar.simplebatterynotifier.ui;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Looper;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import static com.almothafar.simplebatterynotifier.ui.KeepMonitoringPopupTestSupport.drainStartedActivities;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

/**
 * "Rate on Google Play" in the Send feedback menu (#172), in both builds: the app's Play page, in the Play app or else in a browser. The two items above it
 * are covered beside it, since the three share one list and are told apart by their place in it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RateOnGooglePlayTest {

	private static final String PLAY_PAGE = "https://play.google.com/store/apps/details?id=com.almothafar.simplebatterynotifier";

	private final Application application = ApplicationProvider.getApplicationContext();

	@Before
	public void setUp() {
		shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
	}

	@Test
	public void itOpensThePlayPage_inThePlayApp() {
		final Intent opened = openedBy(R.string.feedback_option_rate);

		assertEquals(Intent.ACTION_VIEW, opened.getAction());
		assertEquals(PLAY_PAGE, opened.getDataString());
		assertEquals("com.android.vending", opened.getPackage());
	}

	@Test
	public void withoutThePlayApp_itOpensThePlayPageInABrowser() {
		shadowOf(application).checkActivities(true);
		installABrowser();

		final Intent opened = openedBy(R.string.feedback_option_rate);

		assertEquals(PLAY_PAGE, opened.getDataString());
		assertNull("any browser will do", opened.getPackage());
	}

	@Test
	public void withoutABrowserEither_itSaysSo() {
		shadowOf(application).checkActivities(true);

		assertNull(openedBy(R.string.feedback_option_rate));
		assertEquals(application.getString(R.string.no_browser_found), ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void theTwoItemsAboveIt_stillOpenGitHubAndEmail() {
		assertEquals(application.getString(R.string.feedback_github_url), openedBy(R.string.feedback_option_github).getDataString());
		assertEquals(Intent.ACTION_SENDTO, openedBy(R.string.feedback_option_email).getAction());
	}

	/** What the item labelled {@code label} in the Send feedback menu opens, or null when it opens nothing. */
	private Intent openedBy(int label) {
		try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
			drainStartedActivities(application);
			shadowOf(controller.get()).clickMenuItem(R.id.action_feedback);
			final ListView items = ((AlertDialog) ShadowDialog.getLatestDialog()).getListView();
			for (int i = 0; i < items.getAdapter().getCount(); i++) {
				if (application.getString(label).contentEquals((CharSequence) items.getAdapter().getItem(i))) {
					items.performItemClick(null, i, i);
					shadowOf(Looper.getMainLooper()).idle();
					return shadowOf(application).getNextStartedActivity();
				}
			}
			throw new AssertionError("no " + application.getString(label) + " item");
		}
	}

	private void installABrowser() {
		final ComponentName browser = new ComponentName("com.example.browser", "com.example.browser.Main");
		final IntentFilter web = new IntentFilter(Intent.ACTION_VIEW);
		web.addDataScheme("https");
		web.addCategory(Intent.CATEGORY_DEFAULT);
		shadowOf(application.getPackageManager()).addActivityIfNotPresent(browser);
		shadowOf(application.getPackageManager()).addIntentFilterForActivity(browser, web);
	}
}
