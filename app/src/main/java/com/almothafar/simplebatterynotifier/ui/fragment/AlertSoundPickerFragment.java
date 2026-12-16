package com.almothafar.simplebatterynotifier.ui.fragment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.StringRes;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BundledSound;
import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.service.SoundBucket;
import com.almothafar.simplebatterynotifier.service.SoundPick;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * The sound list a sound row opens (#427): the bundled sounds under the kind of alert each was made for, then Phone default, Silent, the phone sound in use
 * if there is one, and Choose from phone…, which opens the phone's own list so a downloaded sound still works. The same list serves all three rows; which
 * sound plays for which alerts is the user's choice.
 * <p>
 * A tap stores the pick and plays it. The alert channels are re-created once, when the list is left, rather than on every tap: Android only takes a
 * channel's sound when the channel is created, and every re-creation adds one more deleted channel to the count the system shows for the app.
 */
public class AlertSoundPickerFragment extends CardPreferenceFragment {

	/** Fragment argument naming the {@link SoundBucket} the list picks for. */
	static final String ARG_BUCKET = "bucket";

	// The rows that are not bundled sounds. A bundled sound's row is keyed by its constant's name.
	static final String KEY_PHONE_DEFAULT = "phone_default";
	static final String KEY_SILENT = "silent";
	static final String KEY_PHONE_SOUND = "phone_sound";
	static final String KEY_CHOOSE_FROM_PHONE = "choose_from_phone";

	private SoundBucket bucket;
	private ActivityResultLauncher<Intent> phoneList;
	/** The last card: Phone default, Silent, the phone sound in use, and Choose from phone…. */
	private PreferenceCategory other;
	/** The sound the alert channels were last built with, so leaving re-creates them only after a change. */
	private SoundPick applied;
	private Ringtone preview;

	/**
	 * The list for one sound row.
	 *
	 * @param bucket the bucket the row sets
	 *
	 * @return the fragment, with its argument set
	 */
	public static AlertSoundPickerFragment forBucket(SoundBucket bucket) {
		final AlertSoundPickerFragment fragment = new AlertSoundPickerFragment();
		final Bundle args = new Bundle();
		args.putString(ARG_BUCKET, bucket.name());
		fragment.setArguments(args);
		return fragment;
	}

	/**
	 * Read which bucket this list is for, and register for the phone list's answer. Registered here so an answer that arrives after the screen was rebuilt
	 * still finds it (#305).
	 *
	 * @param savedInstanceState unused; the pick is stored on every tap
	 */
	@Override
	public void onCreate(Bundle savedInstanceState) {
		bucket = SoundBucket.valueOf(requireArguments().getString(ARG_BUCKET));
		super.onCreate(savedInstanceState);
		applied = current();
		phoneList = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onPhoneListAnswer);
	}

	/**
	 * Build the list: a card per group of bundled sounds, then one for the other choices.
	 *
	 * @param savedInstanceState unused
	 * @param rootKey            unused; the list is built in code
	 */
	@Override
	public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
		final Context context = getPreferenceManager().getContext();
		final PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
		setPreferenceScreen(screen);
		for (BundledSound.Group group : BundledSound.Group.values()) {
			final PreferenceCategory category = addCategory(screen, group.titleRes());
			for (BundledSound sound : BundledSound.values()) {
				if (sound.group() == group) {
					final SoundChoice row = addChoice(category, sound.name(), SoundPick.of(sound.uri(context)), getString(sound.nameRes()));
					if (sound == bucket.defaultSound()) {
						row.setSummary(R.string.sound_choice_default);
					}
				}
			}
		}
		other = addCategory(screen, R.string.sound_group_other);
		addChoice(other, KEY_PHONE_DEFAULT, SoundPick.phoneDefault(), getString(R.string.sound_choice_phone_default)).setOrder(0);
		addChoice(other, KEY_SILENT, SoundPick.SILENT, getString(R.string.pref_ringtone_silent)).setOrder(1);
		// Order 2 is left for the phone sound in use; see showPick.
		final Preference fromPhone = new Preference(context);
		fromPhone.setKey(KEY_CHOOSE_FROM_PHONE);
		fromPhone.setTitle(R.string.sound_choice_from_phone);
		fromPhone.setPersistent(false);
		fromPhone.setIconSpaceReserved(false);
		fromPhone.setOrder(3);
		fromPhone.setOnPreferenceClickListener(row -> openPhoneList());
		other.addPreference(fromPhone);
		showPick();
	}

	/** Title the screen after the row that opened it, and mark the pick, which the phone list may have changed while this screen was behind it. */
	@Override
	public void onResume() {
		super.onResume();
		requireActivity().setTitle(bucket.titleRes());
		showPick();
	}

	/** Stop the preview, and re-create the alert channels if the pick changed, so the next alert plays it. */
	@Override
	public void onPause() {
		super.onPause();
		stopPreview();
		final SoundPick pick = current();
		if (!pick.equals(applied)) {
			applied = pick;
			final Context context = requireContext();
			NotificationService.refreshAlertChannelsIfAffected(context, bucket.key(context));
		}
	}

	/**
	 * Store a pick, mark it, and play it. Tapping the sound already picked only plays it, so a bucket nobody picked for keeps following its default.
	 *
	 * @param pick the picked sound
	 * @param play whether to play it; not after the phone list, which has just played it
	 */
	private void choose(SoundPick pick, boolean play) {
		if (!pick.equals(current())) {
			bucket.storeSound(requireContext(), pick);
		}
		showPick();
		if (play) {
			playPreview(pick);
		}
	}

	/** Tick the row of the sound the bucket plays now, adding a row for it first when it is a phone sound. */
	private void showPick() {
		final SoundPick pick = current();
		if (pick.kind(requireContext()) == SoundPick.Kind.PHONE_SOUND) {
			showPhoneSound(pick);
		}
		final PreferenceScreen screen = getPreferenceScreen();
		for (int i = 0; i < screen.getPreferenceCount(); i++) {
			final PreferenceCategory category = (PreferenceCategory) screen.getPreference(i);
			for (int j = 0; j < category.getPreferenceCount(); j++) {
				if (category.getPreference(j) instanceof final SoundChoice row) {
					row.setChecked(row.pick.equals(pick));
				}
			}
		}
	}

	/**
	 * Show a phone sound as a row of its own, above Choose from phone…. The row stays for the visit after another sound is picked, so the user can go back to
	 * it.
	 *
	 * @param pick the phone sound
	 */
	private void showPhoneSound(SoundPick pick) {
		final String title = pick.name(requireContext());
		final SoundChoice row = findPreference(KEY_PHONE_SOUND);
		if (nonNull(row)) {
			row.pick = pick;
			row.setTitle(title);
			return;
		}
		addChoice(other, KEY_PHONE_SOUND, pick, title).setOrder(2);
	}

	/**
	 * Open the phone's own sound list, on the sound the bucket plays now.
	 *
	 * @return true: the click is handled
	 */
	private boolean openPhoneList() {
		final Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(bucket.titleRes()));
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);
		final Uri currentUri = current().uri();
		// Silent has no URI, so the extra is left out rather than sent as null, which a phone maker's own list might read differently.
		if (nonNull(currentUri)) {
			intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri);
		}
		stopPreview();
		phoneList.launch(intent);
		return true;
	}

	/**
	 * Take the phone list's answer as a pick. It arrives before this screen resumes, and leaving the screen applies it like any other pick.
	 *
	 * @param result the phone list's result
	 */
	private void onPhoneListAnswer(ActivityResult result) {
		final Intent data = result.getData();
		if (result.getResultCode() != Activity.RESULT_OK || isNull(data)) {
			return;
		}
		choose(SoundPick.of(pickedUri(data)), false);
	}

	/**
	 * The sound the phone list answered with, read with the typed call from API 33 and the deprecated one before it (minSdk is 26).
	 *
	 * @param data the phone list's result
	 *
	 * @return the picked sound, or null for Silent
	 */
	private static Uri pickedUri(Intent data) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			return data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri.class);
		}
		@SuppressWarnings("deprecation")
		final Uri picked = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
		return picked;
	}

	/**
	 * Play a sound the way an alert would sound it: on the notification stream, at the notification volume.
	 *
	 * @param pick the sound; Silent only stops what was playing
	 */
	private void playPreview(SoundPick pick) {
		stopPreview();
		final Uri uri = pick.uri();
		if (isNull(uri)) {
			return;
		}
		preview = RingtoneManager.getRingtone(requireContext(), uri);
		if (nonNull(preview)) {
			final AudioAttributes attributes = new AudioAttributes.Builder()
					.setUsage(AudioAttributes.USAGE_NOTIFICATION)
					.setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
					.build();
			preview.setAudioAttributes(attributes);
			preview.play();
		}
	}

	private void stopPreview() {
		if (nonNull(preview)) {
			preview.stop();
			preview = null;
		}
	}

	/** @return the sound the bucket plays now: the stored pick, or its default */
	private SoundPick current() {
		return bucket.sound(requireContext());
	}

	private PreferenceCategory addCategory(PreferenceScreen screen, @StringRes int titleRes) {
		final PreferenceCategory category = new PreferenceCategory(screen.getContext());
		category.setTitle(titleRes);
		category.setIconSpaceReserved(false);
		screen.addPreference(category);
		return category;
	}

	private SoundChoice addChoice(PreferenceCategory category, String key, SoundPick pick, String title) {
		final SoundChoice row = new SoundChoice(category.getContext(), pick);
		row.setKey(key);
		row.setTitle(title);
		category.addPreference(row);
		return row;
	}

	/**
	 * One choice in the list: a radio row whose tap is the pick, in place of the toggle the checkbox row it is built on would make.
	 * <p>
	 * Built on the checkbox row on purpose, the way Android's own Settings app builds its radio rows ({@code SelectorWithWidgetPreference}): the checkbox
	 * row keeps the ticked state, draws it into the widget, and, when accessibility is on, updates the tapped row's widget straight after the tap.
	 */
	final class SoundChoice extends CheckBoxPreference {

		/** The sound this row picks; the phone sound's row changes it when the phone list answers with another. */
		private SoundPick pick;

		SoundChoice(Context context, SoundPick pick) {
			super(context);
			this.pick = pick;
			setWidgetLayoutResource(R.layout.preference_widget_sound_choice);
			setPersistent(false);
			setIconSpaceReserved(false);
		}

		@Override
		protected void onClick() {
			choose(pick, true);
		}
	}
}
