package com.almothafar.simplebatterynotifier.service;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;

import androidx.annotation.RawRes;
import androidx.annotation.StringRes;

import com.almothafar.simplebatterynotifier.R;

/**
 * The alert sounds that ship with the app (#223), made by {@code tools/sounds/make_sounds.py}: five for each severity, critical first. Any of them can be
 * picked for any alert.
 * <p>
 * A pick is stored as an {@code android.resource} URI that names the raw file, so renaming a file would silently break every stored pick of it.
 */
public enum BundledSound {
	CLASHING_STRIKES(Group.CRITICAL, R.raw.sound_clashing_strikes, R.string.sound_name_clashing_strikes),
	ERROR_BLIPS(Group.CRITICAL, R.raw.sound_error_blips, R.string.sound_name_error_blips),
	HI_LO_ALARM(Group.CRITICAL, R.raw.sound_hi_lo_alarm, R.string.sound_name_hi_lo_alarm),
	FALLING_ZAPS(Group.CRITICAL, R.raw.sound_falling_zaps, R.string.sound_name_falling_zaps),
	THREE_TONE_ZAP(Group.CRITICAL, R.raw.sound_three_tone_zap, R.string.sound_name_three_tone_zap),
	KNOCK_KNOCK(Group.WARNING, R.raw.sound_knock_knock, R.string.sound_name_knock_knock),
	GLASS_CLINKS(Group.WARNING, R.raw.sound_glass_clinks, R.string.sound_name_glass_clinks),
	LOW_QUESTION(Group.WARNING, R.raw.sound_low_question, R.string.sound_name_low_question),
	PIZZICATO_FALL(Group.WARNING, R.raw.sound_pizzicato_fall, R.string.sound_name_pizzicato_fall),
	DOUBLE_POP(Group.WARNING, R.raw.sound_double_pop, R.string.sound_name_double_pop),
	DING_DONG_UP(Group.POSITIVE, R.raw.sound_ding_dong_up, R.string.sound_name_ding_dong_up),
	SPARKLE(Group.POSITIVE, R.raw.sound_sparkle, R.string.sound_name_sparkle),
	CONFIRM_RISE(Group.POSITIVE, R.raw.sound_confirm_rise, R.string.sound_name_confirm_rise),
	CONFIRM_CHIME(Group.POSITIVE, R.raw.sound_confirm_chime, R.string.sound_name_confirm_chime),
	PIZZICATO_CLIMB(Group.POSITIVE, R.raw.sound_pizzicato_climb, R.string.sound_name_pizzicato_climb);

	private final Group group;
	@RawRes
	private final int rawRes;
	@StringRes
	private final int nameRes;

	BundledSound(Group group, @RawRes int rawRes, @StringRes int nameRes) {
		this.group = group;
		this.rawRes = rawRes;
		this.nameRes = nameRes;
	}

	/**
	 * The kind of alert the sound was made for, which the sound list shows it under (#427).
	 *
	 * @return the sound's group
	 */
	public Group group() {
		return group;
	}

	/**
	 * The sound's name, translated, as the sound rows show it.
	 *
	 * @return the name's string resource
	 */
	@StringRes
	public int nameRes() {
		return nameRes;
	}

	/**
	 * The URI a channel plays this sound from and a pick of it is stored as. Built from the file's name rather than its resource ID, which changes between
	 * builds and would break stored picks on the next update.
	 *
	 * @param context any context of this app
	 *
	 * @return {@code android.resource://<package>/raw/<file name>}
	 */
	public Uri uri(Context context) {
		final Resources resources = context.getResources();
		return new Uri.Builder()
				.scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
				.authority(context.getPackageName())
				.appendPath(resources.getResourceTypeName(rawRes))
				.appendPath(resources.getResourceEntryName(rawRes))
				.build();
	}

	/**
	 * The bundled sound a stored URI names.
	 *
	 * @param context any context of this app
	 * @param uri     a stored sound URI, possibly empty or null
	 *
	 * @return that sound, or null when the URI names anything else, such as one of the phone's own sounds
	 */
	public static BundledSound fromUri(Context context, String uri) {
		for (BundledSound sound : values()) {
			if (sound.uri(context).toString().equals(uri)) {
				return sound;
			}
		}
		return null;
	}

	/** The kinds of alert the sounds were made for, in the order the sound list shows them. */
	public enum Group {
		CRITICAL(R.string.sound_group_critical),
		WARNING(R.string.sound_group_warning),
		POSITIVE(R.string.sound_group_positive);

		@StringRes
		private final int titleRes;

		Group(@StringRes int titleRes) {
			this.titleRes = titleRes;
		}

		/**
		 * The group's heading in the sound list.
		 *
		 * @return the heading's string resource
		 */
		@StringRes
		public int titleRes() {
			return titleRes;
		}
	}
}
