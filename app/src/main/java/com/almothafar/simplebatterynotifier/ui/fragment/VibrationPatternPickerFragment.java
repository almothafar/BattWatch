package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.PreferenceScreen;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.SeverityBucket;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.almothafar.simplebatterynotifier.service.VibrationPattern;

/**
 * The pattern list a vibration row opens (#449): the five vibration patterns, the same for all three rows. A tap plays its pattern once.
 */
public class VibrationPatternPickerFragment extends BucketPickerFragment<VibrationPattern> {

	/**
	 * The list for one vibration row.
	 *
	 * @param bucket the bucket the row sets
	 *
	 * @return the fragment, with its argument set
	 */
	public static VibrationPatternPickerFragment forBucket(SeverityBucket bucket) {
		return pickingFor(new VibrationPatternPickerFragment(), bucket);
	}

	/**
	 * Build the list: one card with a row per pattern. A row is keyed by its pattern's constant name.
	 *
	 * @param savedInstanceState unused
	 * @param rootKey            unused; the list is built in code
	 */
	@Override
	public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
		final Context context = getPreferenceManager().getContext();
		final PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
		setPreferenceScreen(screen);
		for (VibrationPattern pattern : VibrationPattern.values()) {
			final PatternChoice row = new PatternChoice(context, pattern);
			row.setKey(pattern.name());
			row.setTitle(pattern.nameRes());
			if (pattern == bucket().defaultVibration()) {
				row.setSummary(R.string.choice_default);
			}
			screen.addPreference(row);
		}
		showPick();
	}

	/** @return the pattern the bucket vibrates with now: the stored pick, or its default */
	@Override
	VibrationPattern current() {
		return bucket().vibration(requireContext());
	}

	@Override
	String pickKey(Context context) {
		return bucket().vibrationKey(context);
	}

	@Override
	int titleRes() {
		return bucket().vibrationTitleRes();
	}

	@Override
	void stopPreview() {
		SystemService.stopVibration(requireContext());
	}

	/**
	 * Store a pick, mark it, and play it. Tapping the pattern already picked only plays it, so a bucket nobody picked for keeps following its default.
	 *
	 * @param pattern the picked pattern
	 */
	private void choose(VibrationPattern pattern) {
		if (pattern != current()) {
			bucket().storeVibration(requireContext(), pattern);
		}
		showPick();
		SystemService.vibratePhone(requireContext(), pattern);
	}

	/** Tick the row of the pattern the bucket vibrates with now. */
	private void showPick() {
		final VibrationPattern pick = current();
		final PreferenceScreen screen = getPreferenceScreen();
		for (int i = 0; i < screen.getPreferenceCount(); i++) {
			final PatternChoice row = (PatternChoice) screen.getPreference(i);
			row.setChecked(row.pattern == pick);
		}
	}

	/** One pattern in the list. */
	private final class PatternChoice extends ChoiceRow {

		private final VibrationPattern pattern;

		PatternChoice(Context context, VibrationPattern pattern) {
			super(context);
			this.pattern = pattern;
		}

		@Override
		protected void onClick() {
			choose(pattern);
		}
	}
}
