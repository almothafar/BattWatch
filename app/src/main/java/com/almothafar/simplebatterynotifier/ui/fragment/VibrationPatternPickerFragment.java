package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.PreferenceScreen;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.service.SeverityBucket;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.almothafar.simplebatterynotifier.service.VibrationPattern;

/**
 * The pattern list a vibration row opens (#449): the five vibration patterns, the same for all three rows.
 * <p>
 * Works like the sound list ({@link AlertSoundPickerFragment}): a tap stores the pick and plays it once, and the alert channels are re-created once, when the
 * list is left, rather than on every tap.
 */
public class VibrationPatternPickerFragment extends CardPreferenceFragment {

	/** Fragment argument naming the {@link SeverityBucket} the list picks for. */
	static final String ARG_BUCKET = "bucket";

	private SeverityBucket bucket;
	/** The pattern the alert channels were last built with, so leaving re-creates them only after a change. */
	private VibrationPattern applied;

	/**
	 * The list for one vibration row.
	 *
	 * @param bucket the bucket the row sets
	 *
	 * @return the fragment, with its argument set
	 */
	public static VibrationPatternPickerFragment forBucket(SeverityBucket bucket) {
		final VibrationPatternPickerFragment fragment = new VibrationPatternPickerFragment();
		final Bundle args = new Bundle();
		args.putString(ARG_BUCKET, bucket.name());
		fragment.setArguments(args);
		return fragment;
	}

	/**
	 * Read which bucket this list is for.
	 *
	 * @param savedInstanceState unused; the pick is stored on every tap
	 */
	@Override
	public void onCreate(Bundle savedInstanceState) {
		bucket = SeverityBucket.valueOf(requireArguments().getString(ARG_BUCKET));
		super.onCreate(savedInstanceState);
		applied = current();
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
			if (pattern == bucket.defaultVibration()) {
				row.setSummary(R.string.sound_choice_default);
			}
			screen.addPreference(row);
		}
		showPick();
	}

	/** Title the screen after the row that opened it. */
	@Override
	public void onResume() {
		super.onResume();
		requireActivity().setTitle(bucket.vibrationTitleRes());
	}

	/** Re-create the alert channels if the pick changed, so the next alert vibrates with it. */
	@Override
	public void onPause() {
		super.onPause();
		final VibrationPattern pick = current();
		if (pick != applied) {
			applied = pick;
			final Context context = requireContext();
			NotificationService.refreshAlertChannelsIfAffected(context, bucket.vibrationKey(context));
		}
	}

	/**
	 * Store a pick, mark it, and play it. Tapping the pattern already picked only plays it, so a bucket nobody picked for keeps following its default.
	 *
	 * @param pattern the picked pattern
	 */
	private void choose(VibrationPattern pattern) {
		if (pattern != current()) {
			bucket.storeVibration(requireContext(), pattern);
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

	/** @return the pattern the bucket vibrates with now: the stored pick, or its default */
	private VibrationPattern current() {
		return bucket.vibration(requireContext());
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
