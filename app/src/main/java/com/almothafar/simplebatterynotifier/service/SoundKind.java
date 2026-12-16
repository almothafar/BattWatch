package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

import com.almothafar.simplebatterynotifier.R;

import static java.util.Objects.nonNull;

/**
 * The four kinds of sound a sound setting can hold (#427). The sound rows, the sound list and the move to bundled sounds all need to tell them apart, so
 * they do it here.
 */
public enum SoundKind {
	/** The empty value: the user chose Silent. */
	SILENT,
	/** One of the app's own sounds, a {@link BundledSound}. */
	BUNDLED,
	/** The phone's default notification sound, which follows whatever the phone is set to. */
	PHONE_DEFAULT,
	/** One sound from the phone's own list: one that came with the phone, or a file the user added. */
	PHONE_SOUND;

	private static final String TAG = "SoundKind";

	/**
	 * The value Phone default is stored as.
	 *
	 * @return the URI of the phone's default notification sound
	 */
	public static String phoneDefaultUri() {
		return Settings.System.DEFAULT_NOTIFICATION_URI.toString();
	}

	/**
	 * The kind of a stored sound.
	 *
	 * @param context any context of this app
	 * @param uri     a stored sound URI, empty for Silent
	 *
	 * @return its kind
	 */
	public static SoundKind of(Context context, String uri) {
		if (uri.isEmpty()) {
			return SILENT;
		}
		if (nonNull(BundledSound.fromUri(context, uri))) {
			return BUNDLED;
		}
		return phoneDefaultUri().equals(uri) ? PHONE_DEFAULT : PHONE_SOUND;
	}

	/**
	 * A stored sound as the user would name it.
	 *
	 * @param context any context of this app
	 * @param uri     a stored sound URI, empty for Silent
	 *
	 * @return Silent, a bundled sound's name, Phone default, or the phone sound's own title
	 */
	public static String nameOf(Context context, String uri) {
		return switch (of(context, uri)) {
			case SILENT -> context.getString(R.string.pref_ringtone_silent);
			case BUNDLED -> context.getString(BundledSound.fromUri(context, uri).nameRes());
			case PHONE_DEFAULT -> context.getString(R.string.sound_choice_phone_default);
			case PHONE_SOUND -> phoneSoundTitle(context, uri);
		};
	}

	/**
	 * A phone sound's own title, as the phone's list shows it.
	 *
	 * @param context any context of this app
	 * @param uri     the phone sound's URI
	 *
	 * @return the title, or a generic name when it cannot be read
	 */
	private static String phoneSoundTitle(Context context, String uri) {
		try {
			final Ringtone ringtone = RingtoneManager.getRingtone(context, Uri.parse(uri));
			if (nonNull(ringtone)) {
				return ringtone.getTitle(context);
			}
		} catch (RuntimeException e) {
			// Reading a phone sound's title can fail, e.g. SecurityException on a media URI whose permission was revoked. The row still needs a name.
			Log.w(TAG, "Could not read the title of " + uri, e);
		}
		return context.getString(R.string.sound_choice_phone_sound);
	}
}
