package com.almothafar.simplebatterynotifier.ui;

import com.almothafar.simplebatterynotifier.model.BatteryHealthGrade;

import java.util.concurrent.TimeUnit;

/**
 * What decides whether now is a good moment to ask for a review (#172): the user has had time to know the app, Battery insights shows them good news, and the
 * last ask is long past. Everyone is judged the same way and nobody is asked for an opinion first, which Google's rules for the card forbid.
 *
 * @param grade              the battery health grade on screen
 * @param readingTrusted     whether the app trusts the reading behind that grade (#94)
 * @param level              the battery level, in percent
 * @param warningLevel       the level the low-battery alerts start at, in percent
 * @param temperatureAlertOn whether a high-temperature alert is on
 * @param daysInUse          how many days the app has been in use
 * @param lastAskedAt        when the last ask was, in epoch milliseconds, or 0 when there was none
 */
record ReviewMoment(
		BatteryHealthGrade grade,
		boolean readingTrusted,
		int level,
		int warningLevel,
		boolean temperatureAlertOn,
		int daysInUse,
		long lastAskedAt) {

	/** Days of use before the first ask: enough to have seen a few charges and alerts. */
	static final int MIN_DAYS_IN_USE = 14;

	/** Days between two asks. Google limits how often the card shows as well, but asks apps to keep a limit of their own. */
	static final int DAYS_BETWEEN_ASKS = 120;

	/**
	 * Whether to ask now. At or below the warning level, or while a high-temperature alert is on, the answer is no: the user may have just come from an alert.
	 *
	 * @param now the time now, in epoch milliseconds
	 *
	 * @return true when every condition holds
	 */
	boolean isGood(long now) {
		return isGoodNews()
				&& level > warningLevel
				&& !temperatureAlertOn
				&& daysInUse >= MIN_DAYS_IN_USE
				&& now - lastAskedAt >= TimeUnit.DAYS.toMillis(DAYS_BETWEEN_ASKS);
	}

	private boolean isGoodNews() {
		return readingTrusted && (grade == BatteryHealthGrade.EXCELLENT || grade == BatteryHealthGrade.GOOD);
	}
}
