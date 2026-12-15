package com.almothafar.simplebatterynotifier.ui.preference;

import android.content.Context;
import android.content.res.TypedArray;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.Log;

import androidx.preference.Preference;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BundledSound;
import com.almothafar.simplebatterynotifier.service.SoundBucket;

import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * One of the three sound rows on Notification behaviour: names the sound its {@link SoundBucket} plays and the alerts the bucket drives. A tap opens the
 * sound list ({@code AlertSoundPickerFragment}, #427), which stores the pick under this row's key.
 * <p>
 * The row stores nothing itself, so a bucket nobody picked for follows its bundled default (#426).
 */
public class AlertSoundPreference extends Preference {
	private static final String TAG = "AlertSoundPreference";

	/** The alerts this row's bucket drives, shown after the sound name — see {@code R.styleable.AlertSoundPreference_bucketSummary} (#307). */
	private String bucketSummary;

	/**
	 * Constructor with all parameters
	 *
	 * @param context      The context
	 * @param attrs        Attribute set
	 * @param defStyleAttr Default style attribute
	 * @param defStyleRes  Default style resource
	 */
	public AlertSoundPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		initialize(attrs);
	}

	/**
	 * Constructor with context, attributes, and style attribute
	 *
	 * @param context      The context
	 * @param attrs        Attribute set
	 * @param defStyleAttr Default style attribute
	 */
	public AlertSoundPreference(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		initialize(attrs);
	}

	/**
	 * Constructor with context and attributes
	 *
	 * @param context The context
	 * @param attrs   Attribute set
	 */
	public AlertSoundPreference(Context context, AttributeSet attrs) {
		super(context, attrs);
		initialize(attrs);
	}

	/**
	 * Constructor with context only
	 *
	 * @param context The context
	 */
	public AlertSoundPreference(Context context) {
		super(context);
		initialize(null);
	}

	/**
	 * A sound as the user would name it.
	 *
	 * @param context any context of this app
	 * @param uri     a stored sound URI, empty for Silent
	 *
	 * @return Silent, a bundled sound's name, Phone default, the phone sound's own title, or a generic name when that title cannot be read
	 */
	public static String soundName(Context context, String uri) {
		if (uri.isEmpty()) {
			return context.getString(R.string.pref_ringtone_silent);
		}
		final BundledSound bundled = BundledSound.fromUri(context, uri);
		if (nonNull(bundled)) {
			return context.getString(bundled.nameRes());
		}
		if (Settings.System.DEFAULT_NOTIFICATION_URI.toString().equals(uri)) {
			return context.getString(R.string.sound_choice_phone_default);
		}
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

	/**
	 * Name the bucket's sound on every attach: the sound list stores a pick while this screen sits behind it, and this same row comes back when it returns.
	 */
	@Override
	public void onAttached() {
		super.onAttached();
		updateSummary();
	}

	/**
	 * Initialize the preference from attributes
	 *
	 * @param attrs Attribute set may be null
	 */
	private void initialize(AttributeSet attrs) {
		if (nonNull(attrs)) {
			// Resolved through a TypedArray rather than read off the AttributeSet: bucketSummary is always a @string reference, and the raw attribute value for
			// one is the unresolved "@2131…" rather than the text. Not try-with-resources — TypedArray only became AutoCloseable in API 31 and minSdk here is 26.
			final TypedArray styled = getContext().obtainStyledAttributes(attrs, R.styleable.AlertSoundPreference);
			try {
				bucketSummary = styled.getString(R.styleable.AlertSoundPreference_bucketSummary);
			} finally {
				styled.recycle();
			}
		}
	}

	/**
	 * Show the bucket's sound, followed by the alerts the bucket drives when the row declares any.
	 */
	private void updateSummary() {
		// An unknown key falls to the default bucket, as an unmapped channel does in the channel registry.
		final SoundBucket bucket = SoundBucket.forKey(getContext(), getKey());
		final String uri = (nonNull(bucket) ? bucket : SoundBucket.DEFAULT).soundUri(getContext(), getSharedPreferences());
		setSummary(withBucketSummary(soundName(getContext(), uri)));
	}

	/**
	 * Append what this row's severity bucket drives to the sound's name, so a row that sets two or three channels says so (#307). A row that declares no
	 * bucket keeps the bare sound name.
	 * <p>
	 * The sound name is bidi-isolated (#275): a phone sound's title is usually Latin, so unisolated it reaches an Arabic reader with its words reordered
	 * against the surrounding prose.
	 *
	 * @param soundName the selected sound's display name
	 *
	 * @return the summary line to show on the preference row
	 */
	private String withBucketSummary(String soundName) {
		if (isNull(bucketSummary)) {
			return soundName;
		}
		return getContext().getString(R.string.pref_ringtone_summary_with_bucket, isolate(soundName), bucketSummary);
	}
}
