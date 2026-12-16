package com.almothafar.simplebatterynotifier.ui.preference;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;

import androidx.preference.Preference;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.SoundBucket;
import com.almothafar.simplebatterynotifier.service.SoundKind;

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
			// Resolved through a TypedArray, not read off the AttributeSet: bucketSummary is always a @string reference, whose raw attribute value is the
			// unresolved "@2131…" rather than the text. Not try-with-resources: TypedArray only became AutoCloseable in API 31, and minSdk here is 26.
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
		final Context context = getContext();
		// Only the three sound settings use this row, so the key always names a bucket.
		final String uri = SoundBucket.forKey(context, getKey()).soundUri(context, getSharedPreferences());
		setSummary(withBucketSummary(SoundKind.nameOf(context, uri)));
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
