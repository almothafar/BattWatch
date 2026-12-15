package com.almothafar.simplebatterynotifier.ui.preference;

import android.content.Context;
import android.content.Intent;
import android.content.res.TypedArray;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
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
 * Custom RingtonePreference for AndroidX
 * Launches the system ringtone picker when clicked
 */
public class RingtonePreference extends Preference {
	private static final String TAG = "RingtonePreference";

	private int ringtoneType = RingtoneManager.TYPE_NOTIFICATION;
	/** The stored pick, empty for Silent, or null while the user has never picked: the row then plays its bucket's default (#426). */
	private String currentRingtoneUri;

	/** The alerts this picker's severity bucket drives, shown after the sound name — see {@code R.styleable.RingtonePreference_bucketSummary} (#307). */
	private String bucketSummary;

	/**
	 * Constructor with all parameters
	 *
	 * @param context      The context
	 * @param attrs        Attribute set
	 * @param defStyleAttr Default style attribute
	 * @param defStyleRes  Default style resource
	 */
	public RingtonePreference(final Context context,
	                          final AttributeSet attrs,
	                          final int defStyleAttr,
	                          final int defStyleRes) {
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
	public RingtonePreference(final Context context, final AttributeSet attrs, final int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		initialize(attrs);
	}

	/**
	 * Constructor with context and attributes
	 *
	 * @param context The context
	 * @param attrs   Attribute set
	 */
	public RingtonePreference(final Context context, final AttributeSet attrs) {
		super(context, attrs);
		initialize(attrs);
	}

	/**
	 * Constructor with context only
	 *
	 * @param context The context
	 */
	public RingtonePreference(final Context context) {
		super(context);
		initialize(null);
	}

	/**
	 * Create an intent to launch the system ringtone picker
	 *
	 * @return Intent configured for ringtone selection
	 */
	public Intent createRingtonePickerIntent() {
		final Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, ringtoneType);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getTitle());
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);

		// Set the current ringtone
		final String current = effectiveUri();
		if (!current.isEmpty()) {
			intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current));
		}

		return intent;
	}

	/**
	 * Get the ringtone type
	 *
	 * @return Ringtone type constant from RingtoneManager
	 */
	public int getRingtoneType() {
		return ringtoneType;
	}

	/**
	 * Set the ringtone URI and persist it
	 *
	 * @param uri The ringtone URI to set
	 */
	public void setRingtoneUri(final String uri) {
		currentRingtoneUri = uri;
		persistString(uri);
		updateSummary();
	}

	/**
	 * Called when preference is attached to the preference hierarchy
	 * Ensures summary is updated when the preference is displayed
	 */
	@Override
	public void onAttached() {
		super.onAttached();
		// Ensure the summary is updated when a preference is attached
		if (isNull(currentRingtoneUri)) {
			currentRingtoneUri = getPersistedString(null);
		}
		updateSummary();
	}

	/**
	 * Read the stored pick without storing anything. Until #426 this saved a default the first time the screen was shown, which then looked like a pick:
	 * the default the row showed got pinned, and a later change of default never reached anyone who had opened the screen.
	 *
	 * @param defaultValue ignored: an unpicked row's default comes from its {@link SoundBucket}, never from XML
	 */
	@Override
	protected void onSetInitialValue(final Object defaultValue) {
		currentRingtoneUri = getPersistedString(null);
		updateSummary();
	}

	/**
	 * Initialize the preference from attributes
	 *
	 * @param attrs Attribute set may be null
	 */
	private void initialize(final AttributeSet attrs) {
		if (nonNull(attrs)) {
			// Read ringtoneType attribute if present
			final int type = attrs.getAttributeIntValue("http://schemas.android.com/apk/res/android", "ringtoneType", -1);
			if (type != -1) {
				ringtoneType = type;
			}
			// Resolved through a TypedArray rather than read off the AttributeSet like ringtoneType above: bucketSummary is always a @string reference, and the
			// raw attribute value for one is the unresolved "@2131…" rather than the text. Not try-with-resources — TypedArray only became AutoCloseable in
			// API 31 and minSdk here is 26.
			final TypedArray styled = getContext().obtainStyledAttributes(attrs, R.styleable.RingtonePreference);
			try {
				bucketSummary = styled.getString(R.styleable.RingtonePreference_bucketSummary);
			} finally {
				styled.recycle();
			}
		}
	}

	/**
	 * Update the preference summary with the ringtone title, followed by the alerts this picker's bucket drives when it declares any.
	 */
	private void updateSummary() {
		setSummary(withBucketSummary(selectedSoundName()));
	}

	/**
	 * The sound this row plays: the stored pick, or its bucket's bundled default while nothing was picked.
	 *
	 * @return the sound's URI, empty for Silent
	 */
	private String effectiveUri() {
		if (nonNull(currentRingtoneUri)) {
			return currentRingtoneUri;
		}
		// An unknown key falls to the default bucket, as an unmapped channel does in the channel registry.
		final SoundBucket bucket = SoundBucket.forKey(getContext(), getKey());
		return (nonNull(bucket) ? bucket : SoundBucket.DEFAULT).defaultSound().uri(getContext()).toString();
	}

	/**
	 * The selected sound as the user would name it.
	 *
	 * @return a bundled sound's name, the phone sound's title, or the "Silent" label when nothing is selected or it cannot be resolved
	 */
	private String selectedSoundName() {
		final String uri = effectiveUri();
		final BundledSound bundled = BundledSound.fromUri(getContext(), uri);
		if (nonNull(bundled)) {
			return getContext().getString(bundled.nameRes());
		}
		if (!uri.isEmpty()) {
			try {
				final Ringtone ringtone = RingtoneManager.getRingtone(getContext(), Uri.parse(uri));
				if (nonNull(ringtone)) {
					return ringtone.getTitle(getContext());
				}
			} catch (RuntimeException e) {
				// Resolving the ringtone can fail (e.g. SecurityException on a revoked media URI).
				Log.e(TAG, "Error loading ringtone for " + uri, e);
			}
		}
		// Empty or null URI means no ringtone selected — matches the picker's own "Silent" option (#165)
		return getContext().getString(R.string.pref_ringtone_silent);
	}

	/**
	 * Append what this picker's severity bucket drives to the sound's name, so a row that sets two or three channels says so (#307). A picker that declares
	 * no bucket keeps the bare sound name it has always shown.
	 * <p>
	 * The sound name is bidi-isolated (#275): it comes from the device's ringtone list and is usually Latin, so unisolated it reaches an Arabic reader with
	 * its words reordered against the surrounding prose.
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
