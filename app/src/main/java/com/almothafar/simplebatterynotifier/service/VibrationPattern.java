package com.almothafar.simplebatterynotifier.service;

import androidx.annotation.StringRes;

import com.almothafar.simplebatterynotifier.R;

/**
 * The vibration patterns an alert level can use (#449), in the order the pattern list shows them. The first three are the levels' defaults
 * ({@link SeverityBucket}), so alerts can be told apart by feel; any of the five can be picked for any level.
 * <p>
 * What persists is {@link #storageId()}, never the constant's name, so renaming a constant cannot orphan a stored pick.
 */
public enum VibrationPattern {
	THREE_LONG("three_long", R.string.vibration_name_three_long, 800, 300, 800, 300, 800),
	TAP_THEN_TWO("tap_then_two", R.string.vibration_name_tap_then_two, 150, 500, 150, 150, 150),
	TWO_BUZZES("two_buzzes", R.string.vibration_name_two_buzzes, 500, 250, 500),
	FIVE_TAPS("five_taps", R.string.vibration_name_five_taps, 120, 120, 120, 120, 120, 120, 120, 120, 120),
	HEARTBEAT("heartbeat", R.string.vibration_name_heartbeat, 120, 120, 120, 600, 120, 120, 120);

	private final String storageId;
	@StringRes
	private final int nameRes;
	/** Milliseconds: a buzz, a pause, a buzz, and so on. */
	private final long[] buzzesAndPauses;

	VibrationPattern(String storageId, @StringRes int nameRes, long... buzzesAndPauses) {
		this.storageId = storageId;
		this.nameRes = nameRes;
		this.buzzesAndPauses = buzzesAndPauses;
	}

	/**
	 * The pattern's name, translated, as the vibration rows and the pattern list show it.
	 *
	 * @return the name's string resource
	 */
	@StringRes
	public int nameRes() {
		return nameRes;
	}

	/**
	 * The pattern as Android takes it, for a channel and for the vibrator alike: the wait before the first buzz, which is none, then buzz and pause in turn.
	 *
	 * @return the timings in milliseconds, a fresh copy on every call
	 */
	long[] timings() {
		final long[] timings = new long[buzzesAndPauses.length + 1];
		System.arraycopy(buzzesAndPauses, 0, timings, 1, buzzesAndPauses.length);
		return timings;
	}

	/**
	 * The id a pick of this pattern is stored as.
	 *
	 * @return the storage id
	 */
	String storageId() {
		return storageId;
	}

	/**
	 * The pattern stored under an id.
	 *
	 * @param storageId a stored id, or null when nothing was picked
	 *
	 * @return the matching pattern, or null when the id names none: nothing picked, a newer build's pattern, or a corrupt value
	 */
	static VibrationPattern fromStorageId(String storageId) {
		for (VibrationPattern pattern : values()) {
			if (pattern.storageId.equals(storageId)) {
				return pattern;
			}
		}
		return null;
	}
}
