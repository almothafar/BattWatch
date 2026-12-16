package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

import com.almothafar.simplebatterynotifier.R;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * The sound a sound setting holds: Silent, one of the app's own sounds, the phone's default, or one sound from the phone's own list (#431).
 * <p>
 * A setting stores its sound as a string, and only this class and {@link SoundBucket}, which stores it, know how that string reads: empty is Silent, anything
 * else is a URI. Everything else gets a {@code SoundPick}, so nothing can take Silent for a missing value, or parse it into a {@link Uri} that plays nothing
 * only by accident (#286).
 */
public final class SoundPick {

	/** Stored as the empty string, which is how Silent has always been stored, so a Silent picked before this class existed still reads as Silent. */
	private static final SoundPick SILENT = new SoundPick("");
	private static final String TAG = "SoundPick";

	private final String stored;

	private SoundPick(String stored) {
		this.stored = stored;
	}

	/**
	 * The user chose Silent.
	 *
	 * @return the Silent pick
	 */
	public static SoundPick silent() {
		return SILENT;
	}

	/**
	 * The phone's default notification sound, which follows whatever the phone is set to.
	 *
	 * @return the Phone default pick
	 */
	public static SoundPick phoneDefault() {
		return of(Settings.System.DEFAULT_NOTIFICATION_URI);
	}

	/**
	 * A sound by its URI, as a bundled sound names itself or the phone's sound list answers.
	 *
	 * @param uri the sound's URI, or null, which is how the phone's sound list answers Silent
	 *
	 * @return the pick
	 */
	public static SoundPick of(Uri uri) {
		return isNull(uri) ? SILENT : new SoundPick(uri.toString());
	}

	/**
	 * The kind of sound this is.
	 *
	 * @param context any context of this app
	 *
	 * @return its kind
	 */
	public Kind kind(Context context) {
		if (stored.isEmpty()) {
			return Kind.SILENT;
		}
		if (nonNull(BundledSound.fromUri(context, stored))) {
			return Kind.BUNDLED;
		}
		return equals(phoneDefault()) ? Kind.PHONE_DEFAULT : Kind.PHONE_SOUND;
	}

	/**
	 * The sound as the user would name it.
	 *
	 * @param context any context of this app
	 *
	 * @return Silent, a bundled sound's name, Phone default, or the phone sound's own title
	 */
	public String name(Context context) {
		return switch (kind(context)) {
			case SILENT -> context.getString(R.string.pref_ringtone_silent);
			case BUNDLED -> context.getString(BundledSound.fromUri(context, stored).nameRes());
			case PHONE_DEFAULT -> context.getString(R.string.sound_choice_phone_default);
			case PHONE_SOUND -> phoneSoundTitle(context);
		};
	}

	/**
	 * The sound to play.
	 *
	 * @return its URI, or null for Silent, which a channel takes as {@code setSound(null, …)} and {@link AlertSounds} as nothing to play
	 */
	public Uri uri() {
		return stored.isEmpty() ? null : Uri.parse(stored);
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof SoundPick pick && stored.equals(pick.stored);
	}

	@Override
	public int hashCode() {
		return stored.hashCode();
	}

	@Override
	public String toString() {
		return stored.isEmpty() ? "SoundPick[silent]" : "SoundPick[" + stored + "]";
	}

	/**
	 * A pick as a sound setting stored it.
	 *
	 * @param stored the stored value
	 *
	 * @return the pick
	 */
	static SoundPick fromStored(String stored) {
		return new SoundPick(stored);
	}

	/**
	 * The value a sound setting stores this pick as.
	 *
	 * @return the stored value: empty for Silent, otherwise the sound's URI
	 */
	String stored() {
		return stored;
	}

	/**
	 * A phone sound's own title, as the phone's list shows it.
	 *
	 * @param context any context of this app
	 *
	 * @return the title, or a generic name when it cannot be read
	 */
	private String phoneSoundTitle(Context context) {
		try {
			final Ringtone ringtone = RingtoneManager.getRingtone(context, uri());
			if (nonNull(ringtone)) {
				return ringtone.getTitle(context);
			}
		} catch (RuntimeException e) {
			// Reading a phone sound's title can fail, e.g. SecurityException on a media URI whose permission was revoked. The row still needs a name.
			Log.w(TAG, "Could not read the title of " + stored, e);
		}
		return context.getString(R.string.sound_choice_phone_sound);
	}

	/** The four kinds of sound a setting can hold, which the sound rows, the sound list and the move to bundled sounds tell apart. */
	public enum Kind {
		/** The user chose Silent. */
		SILENT,
		/** One of the app's own sounds, a {@link BundledSound}. */
		BUNDLED,
		/** The phone's default notification sound. */
		PHONE_DEFAULT,
		/** One sound from the phone's own list: one that came with the phone, or a file the user added. */
		PHONE_SOUND
	}
}
