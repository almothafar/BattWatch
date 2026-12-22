package com.almothafar.simplebatterynotifier.ui;

import android.os.Bundle;
import android.view.MenuItem;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.SeverityBucket;
import com.almothafar.simplebatterynotifier.ui.fragment.AlertSoundPickerFragment;
import com.almothafar.simplebatterynotifier.ui.fragment.CardPreferenceFragment;
import com.almothafar.simplebatterynotifier.ui.fragment.GenericPreferenceFragment;
import com.almothafar.simplebatterynotifier.ui.fragment.NotificationDetailsFragment;
import com.almothafar.simplebatterynotifier.ui.fragment.VibrationPatternPickerFragment;

import java.util.Set;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * Modern Settings Activity using AndroidX Preferences
 * Provides hierarchical settings navigation with preference fragments
 * <p>
 * Each screen titles the toolbar itself, from its own string resource, whenever it comes on top. Nothing here keeps a title as text: one kept from before an
 * in-app language switch would come back in the old language after the recreation, and again on every Back to that screen.
 */
public class SettingsActivity extends BaseActivity implements PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

	/**
	 * Handle support navigation up action
	 *
	 * @return True if navigation was handled
	 */
	@Override
	public boolean onSupportNavigateUp() {
		if (getSupportFragmentManager().popBackStackImmediate()) {
			return true;
		}
		return super.onSupportNavigateUp();
	}

	/**
	 * Handle options menu item selection
	 *
	 * @param item The selected menu item
	 * @return True if item was handled
	 */
	@Override
	public boolean onOptionsItemSelected(final MenuItem item) {
		if (item.getItemId() == android.R.id.home) {
			getOnBackPressedDispatcher().onBackPressed();
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	/**
	 * Handle preference fragment navigation
	 * <p>
	 * Constructs {@link GenericPreferenceFragment} directly rather than resolving {@code pref.getFragment()} through
	 * {@link androidx.fragment.app.FragmentFactory} (#294). All but one header in {@code pref_headers_root.xml} names that one class — which screen you get
	 * is decided by the {@code category} extra, not by the class — so the lookup bought nothing, and it cost the class its only reference: R8 cannot see a
	 * name that exists solely as XML attribute text, so it shrank the fragment out of every release build and each sub-screen died on
	 * {@code Fragment.InstantiationException}. A direct {@code new} is a reference R8 can see.
	 * <p>
	 * The {@code android:fragment} attribute still has to stay in the XML: {@code PreferenceFragmentCompat} only
	 * routes a click here when {@code getFragment()} is non-null. Its value is no longer read.
	 * <p>
	 * The rows that open something else are told apart by their key, for the same reason: Status Notification, which opens the notification-details picker
	 * (#357, #384), and on Notification behaviour the three sound rows, which open the sound list for their bucket (#427), and the three vibration rows, which
	 * open its pattern list (#449).
	 * <p>
	 * The title is not set here: the screen sets its own when it resumes (see the class doc).
	 *
	 * @param caller The calling preference fragment
	 * @param pref   The preference that was clicked
	 * @return True if fragment navigation was handled
	 */
	@Override
	public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, Preference pref) {
		// Replace the existing Fragment with the new Fragment
		getSupportFragmentManager().beginTransaction().replace(R.id.settings_container, fragmentFor(pref)).addToBackStack(null).commit();
		return true;
	}

	/**
	 * Initialize the settings activity
	 *
	 * @param savedInstanceState Saved state bundle
	 */
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		setContentView(R.layout.activity_settings);

		// Set up the toolbar with back button
		final Toolbar toolbar = findViewById(R.id.toolbar);
		setupToolbar(toolbar, true);

		// Keep the (potentially long) preference list clear of the system navigation bar.
		applyBottomSystemBarInset(findViewById(R.id.settings_container));

		// setStatusBarColor()/setNavigationBarColor() removed (deprecated in API 35).
		// Edge-to-edge is enforced by the platform on Android 15+; system-bar insets are handled
		// in BaseActivity. System bar colors should be set via themes (values/themes.xml).

		// Load root preferences if this is the first creation
		if (isNull(savedInstanceState)) {
			getSupportFragmentManager()
					.beginTransaction()
					.replace(R.id.settings_container, new HeaderFragment())
					.commit();
		}
	}

	/**
	 * The screen a settings row opens.
	 *
	 * @param pref the row that was clicked
	 *
	 * @return a sound row's sound list, a vibration row's pattern list, the notification-details picker, or the preference screen the row's category extra
	 * names
	 */
	private Fragment fragmentFor(Preference pref) {
		final SeverityBucket soundBucket = SeverityBucket.forSoundKey(this, pref.getKey());
		if (nonNull(soundBucket)) {
			return AlertSoundPickerFragment.forBucket(soundBucket);
		}
		final SeverityBucket vibrationBucket = SeverityBucket.forVibrationKey(this, pref.getKey());
		if (nonNull(vibrationBucket)) {
			return VibrationPatternPickerFragment.forBucket(vibrationBucket);
		}
		final Fragment fragment = getString(R.string._pref_key_status_notification).equals(pref.getKey())
		                          ? new NotificationDetailsFragment()
		                          : new GenericPreferenceFragment();
		// For a GenericPreferenceFragment, the category extra picks which preference screen it loads.
		fragment.setArguments(pref.getExtras());
		return fragment;
	}

	/**
	 * Root settings fragment showing preference categories
	 */
	public static class HeaderFragment extends CardPreferenceFragment {
		/**
		 * The About/Version footer shares the root screen's parent with the nav entries, so force it
		 * onto its own card instead of joining their group (#222).
		 *
		 * @return the About footer key, so it starts its own card
		 */
		@Override
		protected Set<String> cardBreakKeys() {
			return Set.of(getString(R.string._pref_key_about));
		}

		/**
		 * Create the preference hierarchy from XML
		 *
		 * @param savedInstanceState Saved state bundle
		 * @param rootKey            The root key for preferences
		 */
		@Override
		public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
			setPreferencesFromResource(R.xml.pref_headers_root, rootKey);

			// Version footer (#113): show the running app version at the bottom of the root
			// screen; tapping it opens the shared About dialog (same one as the main menu, #136).
			final Preference about = findPreference(getString(R.string._pref_key_about));
			if (nonNull(about)) {
				about.setTitle(getString(R.string.about_version, AboutDialog.appVersionName(requireContext())));
				about.setOnPreferenceClickListener(pref -> {
					AboutDialog.show(requireActivity());
					return true;
				});
			}
		}

		/**
		 * Title the toolbar for the root screen whenever it comes on top: when Settings opens, and on every Back to it.
		 * <p>
		 * From the app's (locale-aware) resources. Left alone, the toolbar shows the manifest android:label, which the framework resolves in the SYSTEM
		 * locale — an English "Settings" under an Arabic app (#98).
		 */
		@Override
		public void onResume() {
			super.onResume();
			requireActivity().setTitle(R.string.title_activity_settings);
		}
	}
}
