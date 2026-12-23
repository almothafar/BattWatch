package com.almothafar.simplebatterynotifier.util;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.preference.PreferenceManager;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.DetailFamily;
import com.almothafar.simplebatterynotifier.model.LevelThresholds;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * Typed facade over the app's default {@link SharedPreferences} (#162): the single owner of each
 * migrated setting's <b>key + default + clamp</b>. Read sites call the typed accessor instead of
 * repeating {@code getInt(getString(R.string._pref_key_…), <inline default>)}, so a default can never
 * silently drift between the alert engine, the receiver and the UI.
 * <p>
 * <b>Migrated so far:</b>
 * <ul>
 *   <li>the critical/warning battery levels — the {@code 20}/{@code 40} literals that previously lived
 *       in {@code NotificationService}, {@code BatteryLevelReceiver}, {@code MainActivity} and the range
 *       slider's helper now derive from {@link #DEFAULT_CRITICAL_LEVEL} / {@link #DEFAULT_WARNING_LEVEL},
 *       and the pair travels as a {@link LevelThresholds};</li>
 *   <li>the shared "high drain" limit — its default, accepted range and clamp ({@link #drainLimitPph}
 *       + {@link #clampDrainLimit}) moved here from {@code BatteryRateTracker}, so "a corrupt stored
 *       value can't defeat the feature" lives in one place;</li>
 *   <li>the "Vibrate" flag ({@link #vibrateEnabled}) — previously re-read with an inline {@code true}
 *       default in three spots (channel creation, the level-alert config and the manual override path),
 *       which meant the alert channels and the silent-mode buzz could drift apart;</li>
 *   <li>the fast-drain timing pair (#109) — the sustained window and the reminder gap ({@link #fastDrainSustainedMs} + {@link #fastDrainReminderGapMs}), whose
 *       six bounds moved here from {@code FastDrainDetector} so they sit beside the {@link #clampMinutesToMs} that enforces them, like every other timing
 *       preference.</li>
 *   <li>the theme choice (#332) — its stored values ({@link #THEME_SYSTEM} / {@link #THEME_LIGHT} / {@link #THEME_DARK}) and the mapping to the
 *       {@code AppCompatDelegate} night modes ({@link #themeMode} + {@link #themeModeOf}), so the picker, {@code BattWatchApplication} and the fallback for a
 *       corrupt value all read the same table.</li>
 *   <li>the quiet switches (#448) — playing alerts in silent mode and Do Not Disturb, quiet hours, and the critical exception to each, whose defaults
 *       changed together and are read by every alert.</li>
 * </ul>
 * The restatements that remain are the defaults the framework instantiates straight from XML and so cannot share a constant with: each slider's in
 * {@code pref_alerts.xml}, the theme picker's in {@code pref_general.xml} and the quiet switches' in {@code pref_behaviour.xml}. A comment ties each pair,
 * and {@code AppPrefsTest} asserts they stay equal.
 * Remaining settings migrate incrementally; new ones (the
 * charge target #263, the unplug reminder #264, the notification details #357) are born here, along with three values that are no setting at all: the pending
 * "match my phone" offer (#333), when a review was last asked for (#172), and whether the app has been opened on this install (#410), which lives in a file of
 * its own ({@link #INSTALL_PREFS_FILE}).
 */
public final class AppPrefs {

	/** Default critical battery level in percent — the single owner of this value (#162). */
	public static final int DEFAULT_CRITICAL_LEVEL = 20;
	/** Default warning battery level in percent — the single owner of this value (#162). */
	public static final int DEFAULT_WARNING_LEVEL = 40;

	/**
	 * Default charge target in percent — the level the full-battery alert fires at (#263). 90 matches the "unplug before 100%" advice the alert copy itself
	 * gives.
	 */
	public static final int DEFAULT_CHARGE_TARGET = 90;
	/**
	 * Lowest accepted charge target; mirrors the slider's {@code app:min} in pref_alerts.xml.
	 * <p>
	 * {@code app:min}, not {@code android:min}: androidx {@code SeekBarPreference} declares {@code min} in the library namespace, so {@code android:min} is
	 * read by nothing, raises no error and leaves the slider bottoming out at 0.
	 */
	public static final int MIN_CHARGE_TARGET = 80;
	/**
	 * Highest accepted charge target; mirrors the slider's {@code android:max} in pref_alerts.xml. At this value the alert waits for a genuinely complete
	 * charge, which is what the app did before the target existed.
	 */
	public static final int MAX_CHARGE_TARGET = 100;
	/**
	 * How far below the charge target the level must fall before an end-of-charge episode re-arms.
	 * <p>
	 * The full-battery alert fires once per charge session; without a margin it would re-arm on the very tick it fired and then fire again on every percent up
	 * to 100. At the maximum target this is the {@code ≤ 95} band the alert has always re-armed on.
	 */
	public static final int CHARGE_TARGET_REARM_MARGIN = 5;

	/**
	 * Default for the "remind me until I unplug" preference (#264) — <b>off</b>. The full-battery alert fires once per charge; the repeat is deliberately
	 * opt-in, because a notification that keeps coming back is a nag for everyone who did not ask for it.
	 */
	public static final boolean DEFAULT_UNPLUG_REMINDER = false;
	/** Default gap between unplug reminders, in minutes — mirrors the slider's {@code android:defaultValue} in pref_alerts.xml. */
	public static final int DEFAULT_UNPLUG_REMINDER_MINUTES = 15;
	/** Shortest accepted unplug-reminder gap; mirrors the slider's {@code app:min} in pref_alerts.xml. */
	public static final int MIN_UNPLUG_REMINDER_MINUTES = 5;
	/** Longest accepted unplug-reminder gap; mirrors the slider's {@code android:max} in pref_alerts.xml. */
	public static final int MAX_UNPLUG_REMINDER_MINUTES = 60;

	/** Default "high drain" limit in %/h. */
	public static final int DEFAULT_DRAIN_LIMIT_PPH = 20;
	/** Lowest accepted drain limit in %/h; mirrors the slider's {@code app:min} in pref_alerts.xml. */
	public static final int MIN_DRAIN_LIMIT_PPH = 5;
	/** Highest accepted drain limit in %/h; mirrors the slider's {@code android:max} in pref_alerts.xml. */
	public static final int MAX_DRAIN_LIMIT_PPH = 60;

	/**
	 * Default fast-drain window in minutes (#109) — how long the rate must hold at/above the limit before the alert fires. Mirrors the slider's
	 * {@code android:defaultValue} in pref_alerts.xml.
	 */
	public static final int DEFAULT_FAST_DRAIN_SUSTAINED_MINUTES = 5;
	/** Shortest accepted fast-drain window; mirrors the slider's {@code app:min} in pref_alerts.xml. */
	public static final int MIN_FAST_DRAIN_SUSTAINED_MINUTES = 1;
	/** Longest accepted fast-drain window; mirrors the slider's {@code android:max} in pref_alerts.xml. */
	public static final int MAX_FAST_DRAIN_SUSTAINED_MINUTES = 30;

	/** Default gap between fast-drain reminders, in minutes (#109) — mirrors the slider's {@code android:defaultValue} in pref_alerts.xml. */
	public static final int DEFAULT_FAST_DRAIN_REMINDER_MINUTES = 15;
	/** Shortest accepted fast-drain reminder gap; mirrors the slider's {@code app:min} in pref_alerts.xml. */
	public static final int MIN_FAST_DRAIN_REMINDER_MINUTES = 5;
	/** Longest accepted fast-drain reminder gap; mirrors the slider's {@code android:max} in pref_alerts.xml. */
	public static final int MAX_FAST_DRAIN_REMINDER_MINUTES = 60;

	/** Default for the "Vibrate" preference — mirrors the switch's {@code android:defaultValue} in pref_behaviour.xml. */
	public static final boolean DEFAULT_VIBRATE = true;

	/** Default for "Play alerts in silent mode and Do Not Disturb" (#448), mirroring the switch's default in pref_behaviour.xml. */
	public static final boolean DEFAULT_PLAY_ALERTS_WHEN_SILENCED = false;

	/** Default for "Play critical alerts in silent mode and Do Not Disturb" (#448), mirroring the switch's default in pref_behaviour.xml. */
	public static final boolean DEFAULT_PLAY_CRITICAL_WHEN_SILENCED = true;

	/** Default for "Play critical alerts during quiet hours" (#111), mirroring the switch's default in pref_behaviour.xml. */
	public static final boolean DEFAULT_PLAY_CRITICAL_IN_QUIET_HOURS = true;

	/**
	 * Default for quiet hours on a new install (#448) — mirrors the switch's {@code android:defaultValue} in pref_behaviour.xml. An install from before then
	 * keeps them on, see {@link #carryOverQuietHours}.
	 */
	public static final boolean DEFAULT_QUIET_HOURS = false;

	/**
	 * The stored theme values written by the Settings picker (#332) — mirror the {@code theme_values} array in arrays.xml. Constants so the XML, the
	 * {@link #themeModeOf} mapping and its test all name the same three strings.
	 */
	public static final String THEME_SYSTEM = "system";
	/** Stored value for the always-light theme. */
	public static final String THEME_LIGHT = "light";
	/** Stored value for the always-dark theme. */
	public static final String THEME_DARK = "dark";

	/** The notification details a new install shows (#357) — also what the removed show-rate switch showed while on, its default. */
	public static final List<DetailFamily> DEFAULT_NOTIFICATION_DETAILS = List.of(DetailFamily.SPEED, DetailFamily.CURRENT, DetailFamily.TIME);
	/** What the removed show-rate switch showed while off: the temperature alone (#357). */
	private static final List<DetailFamily> RATE_OFF_NOTIFICATION_DETAILS = List.of(DetailFamily.TEMPERATURE);

	/** Joins the storage ids in the persisted notification-details value. */
	private static final String DETAIL_STORAGE_SEPARATOR = ",";

	/** Milliseconds in a minute — the conversion between the minutes every timing slider speaks in and the millis the decision cores measure in. */
	private static final long MS_PER_MINUTE = 60_000L;

	/**
	 * The prefs file for what is true of this install rather than chosen by the user, kept out of cloud backup and device transfer (#410).
	 * <p>
	 * A restored copy would carry another install's history: the "opened before" marker restored onto a new phone, or onto a reinstall, would make its first
	 * launch report an outage of a monitor that had never run. Backup rules exclude whole files, not keys, hence a file of its own: see
	 * {@code res/xml/backup_rules.xml} and {@code res/xml/data_extraction_rules.xml}.
	 */
	static final String INSTALL_PREFS_FILE = "install_state";

	private AppPrefs() {
		// Utility class
	}

	/**
	 * The critical battery level in percent: the level at/below which the critical alert fires and the
	 * home gauge turns red. Falls back to {@link #DEFAULT_CRITICAL_LEVEL} when unset.
	 *
	 * @param context Application context
	 *
	 * @return the configured critical level
	 */
	public static int criticalLevel(Context context) {
		return prefs(context).getInt(context.getString(R.string._pref_key_critical_battery_level), DEFAULT_CRITICAL_LEVEL);
	}

	/**
	 * The warning battery level in percent: the level at/below which the warning alert fires and the
	 * home gauge turns amber. Falls back to {@link #DEFAULT_WARNING_LEVEL} when unset.
	 *
	 * @param context Application context
	 *
	 * @return the configured warning level
	 */
	public static int warningLevel(Context context) {
		return prefs(context).getInt(context.getString(R.string._pref_key_warn_battery_level), DEFAULT_WARNING_LEVEL);
	}

	/**
	 * Both battery-level thresholds as one value, so critical and warning travel together instead of as a
	 * loose (int, int) pair callers must keep in the right order.
	 *
	 * @param context Application context
	 *
	 * @return the configured {@code (critical, warning)} thresholds
	 */
	public static LevelThresholds batteryLevels(Context context) {
		return new LevelThresholds(criticalLevel(context), warningLevel(context));
	}

	/**
	 * Persist both battery-level thresholds together. The settings-screen slider and the home-screen
	 * in-fly slider both write this pair, so the write lives here beside the matching reads.
	 *
	 * @param context Application context
	 * @param levels  the thresholds to store
	 */
	public static void setBatteryLevels(Context context, LevelThresholds levels) {
		prefs(context).edit()
		              .putInt(context.getString(R.string._pref_key_critical_battery_level), levels.critical())
		              .putInt(context.getString(R.string._pref_key_warn_battery_level), levels.warning())
		              .apply();
	}

	/**
	 * The charge target in percent (#263): the level at which the full-battery alert fires while charging, instead of only when the battery reports a completed
	 * charge. Reads {@link #DEFAULT_CHARGE_TARGET} when unset and always {@link #clampChargeTarget clamps} the stored value, so a corrupt preference can't move
	 * the alert somewhere the slider can't reach.
	 *
	 * @param context Application context
	 *
	 * @return the configured charge target in percent
	 */
	public static int chargeTarget(Context context) {
		return clampChargeTarget(prefs(context).getInt(
				context.getString(R.string._pref_key_charge_target), DEFAULT_CHARGE_TARGET));
	}

	/**
	 * Clamps a stored charge target to {@code [MIN_CHARGE_TARGET, MAX_CHARGE_TARGET]}. The bounds mirror the slider's {@code app:min}/{@code android:max} in
	 * {@code pref_alerts.xml}. Pure so it is unit-testable.
	 *
	 * @param stored the raw persisted target in percent
	 *
	 * @return the target clamped to {@code [MIN_CHARGE_TARGET, MAX_CHARGE_TARGET]}
	 */
	public static int clampChargeTarget(int stored) {
		return Math.max(MIN_CHARGE_TARGET, Math.min(MAX_CHARGE_TARGET, stored));
	}

	/**
	 * Whether a charge target means "wait for a genuinely full battery" — the behaviour the app had before the target was configurable, and the one place that
	 * decides which wording the settings and the notification use ("full" vs "almost full", #263).
	 *
	 * @param chargeTarget the configured charge target in percent
	 *
	 * @return true when the target is a complete charge
	 */
	public static boolean targetIsAFullCharge(int chargeTarget) {
		return chargeTarget >= MAX_CHARGE_TARGET;
	}

	/**
	 * The level an end-of-charge episode re-arms at: {@code target − CHARGE_TARGET_REARM_MARGIN}. Shared by the full-battery alert's once-per-charge flag and
	 * the temperature range's per-charge reset (#260/#263), so the two agree on when a charge session has genuinely been left behind. Pure.
	 *
	 * @param chargeTarget the configured charge target in percent
	 *
	 * @return the level at/below which the episode re-arms
	 */
	public static int reArmLevel(int chargeTarget) {
		return chargeTarget - CHARGE_TARGET_REARM_MARGIN;
	}

	/**
	 * Whether the unplug reminder is on (#264): the opt-in repeat of the full-battery alert for as long as the battery stays on the charger at or above the
	 * charge target. Defaults to {@link #DEFAULT_UNPLUG_REMINDER} — the alert is once per charge unless the user asks otherwise.
	 *
	 * @param context Application context
	 *
	 * @return true when the full-battery alert repeats until the charger comes out
	 */
	public static boolean unplugReminderEnabled(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_notify_unplug_reminder), DEFAULT_UNPLUG_REMINDER);
	}

	/**
	 * The minimum gap between unplug reminders, in milliseconds (#264). Reads {@link #DEFAULT_UNPLUG_REMINDER_MINUTES} when unset and always clamps, so a
	 * corrupt preference can't turn the reminder into a notification on every broadcast.
	 * <p>
	 * A <em>minimum</em>, not a period: the reminder rides the battery broadcasts rather than a timer of its own (no alarm, no wakelock — the same design as
	 * the fast-drain reminder), so a device that goes quiet on the charger reminds late rather than on the dot.
	 *
	 * @param context Application context
	 *
	 * @return the configured reminder gap in milliseconds
	 */
	public static long unplugReminderGapMs(Context context) {
		return clampMinutesToMs(
				prefs(context).getInt(context.getString(R.string._pref_key_unplug_reminder_minutes), DEFAULT_UNPLUG_REMINDER_MINUTES),
				MIN_UNPLUG_REMINDER_MINUTES,
				MAX_UNPLUG_REMINDER_MINUTES);
	}

	/**
	 * Clamps a stored minutes preference to its slider range and converts it to milliseconds. The sliders constrain UI input, but a corrupt or out-of-range
	 * stored value (a 0-minute gap, say) would otherwise defeat the very interval it configures. Shared by every timing preference — the fast-drain window and
	 * reminder (#109) and the unplug reminder (#264) — so "the slider range is also the enforced range" is stated once. Pure so it is unit-testable.
	 *
	 * @param storedMinutes the raw persisted value in minutes
	 * @param minMinutes    the slider's minimum
	 * @param maxMinutes    the slider's maximum
	 *
	 * @return the clamped duration in milliseconds
	 */
	public static long clampMinutesToMs(int storedMinutes, int minMinutes, int maxMinutes) {
		return Math.max(minMinutes, Math.min(maxMinutes, storedMinutes)) * MS_PER_MINUTE;
	}

	/**
	 * How long the drain rate must hold at/above the limit before the fast-drain alert fires (#109), in milliseconds. Reads
	 * {@link #DEFAULT_FAST_DRAIN_SUSTAINED_MINUTES} when unset and always clamps, so a corrupt preference (a 0-minute window, say) can't turn a sustained-drain
	 * warning into a spike alarm.
	 *
	 * @param context Application context
	 *
	 * @return the configured window in milliseconds
	 */
	public static long fastDrainSustainedMs(Context context) {
		return clampMinutesToMs(
				prefs(context).getInt(context.getString(R.string._pref_key_fast_drain_sustained_minutes), DEFAULT_FAST_DRAIN_SUSTAINED_MINUTES),
				MIN_FAST_DRAIN_SUSTAINED_MINUTES,
				MAX_FAST_DRAIN_SUSTAINED_MINUTES);
	}

	/**
	 * The minimum gap between fast-drain reminders while the screen is off or locked (#109), in milliseconds. Reads
	 * {@link #DEFAULT_FAST_DRAIN_REMINDER_MINUTES} when unset and always clamps, for the same reason as every other timing preference here.
	 *
	 * @param context Application context
	 *
	 * @return the configured reminder gap in milliseconds
	 */
	public static long fastDrainReminderGapMs(Context context) {
		return clampMinutesToMs(
				prefs(context).getInt(context.getString(R.string._pref_key_fast_drain_reminder_minutes), DEFAULT_FAST_DRAIN_REMINDER_MINUTES),
				MIN_FAST_DRAIN_REMINDER_MINUTES,
				MAX_FAST_DRAIN_REMINDER_MINUTES);
	}

	/**
	 * The user's shared "high drain" limit in %/h — the red line in the details table (#108) and the
	 * fast-drain alert trigger (#109). Reads {@link #DEFAULT_DRAIN_LIMIT_PPH} when unset and always
	 * {@link #clampDrainLimit clamps} the stored value, so a corrupt preference can't skew the red line
	 * or the alert trigger.
	 *
	 * @param context Application context
	 *
	 * @return the configured limit in %/h
	 */
	public static int drainLimitPph(Context context) {
		return clampDrainLimit(prefs(context).getInt(
				context.getString(R.string._pref_key_fast_drain_limit), DEFAULT_DRAIN_LIMIT_PPH));
	}

	/**
	 * Clamps a stored drain limit to {@code [MIN_DRAIN_LIMIT_PPH, MAX_DRAIN_LIMIT_PPH]}. The bounds mirror the slider's {@code app:min}/{@code android:max} in
	 * {@code pref_alerts.xml}. Pure so it is unit-testable.
	 *
	 * @param stored the raw persisted limit in %/h
	 *
	 * @return the limit clamped to {@code [MIN_DRAIN_LIMIT_PPH, MAX_DRAIN_LIMIT_PPH]}
	 */
	public static int clampDrainLimit(int stored) {
		return Math.max(MIN_DRAIN_LIMIT_PPH, Math.min(MAX_DRAIN_LIMIT_PPH, stored));
	}

	/**
	 * Whether the "Vibrate" preference is on (default {@link #DEFAULT_VIBRATE}). It drives both the alert
	 * channels' vibration and the manual silent-mode-override vibration, so those two reads can't disagree
	 * about whether to buzz.
	 *
	 * @param context Application context
	 *
	 * @return true when vibration is enabled
	 */
	public static boolean vibrateEnabled(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_notifications_vibrate), DEFAULT_VIBRATE);
	}

	/**
	 * Whether every alert plays its sound while the phone is in silent mode or Do Not Disturb (#448), default {@link #DEFAULT_PLAY_ALERTS_WHEN_SILENCED}.
	 *
	 * @param context Application context
	 *
	 * @return true when alerts play through a silenced phone
	 */
	public static boolean playAlertsWhenSilenced(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_play_alerts_when_silenced), DEFAULT_PLAY_ALERTS_WHEN_SILENCED);
	}

	/**
	 * Whether the critical alert plays its sound while the phone is in silent mode or Do Not Disturb (#448), default
	 * {@link #DEFAULT_PLAY_CRITICAL_WHEN_SILENCED}. Matters only while {@link #playAlertsWhenSilenced} is off.
	 *
	 * @param context Application context
	 *
	 * @return true when the critical alert plays through a silenced phone
	 */
	public static boolean playCriticalWhenSilenced(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_play_critical_when_silenced), DEFAULT_PLAY_CRITICAL_WHEN_SILENCED);
	}

	/**
	 * Whether the critical alert plays its sound during quiet hours (#111), default {@link #DEFAULT_PLAY_CRITICAL_IN_QUIET_HOURS}: a battery about to die is
	 * worth waking for.
	 *
	 * @param context Application context
	 *
	 * @return true when the critical alert plays through quiet hours
	 */
	public static boolean playCriticalInQuietHours(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_play_critical_in_quiet_hours), DEFAULT_PLAY_CRITICAL_IN_QUIET_HOURS);
	}

	/**
	 * Whether quiet hours are on, default {@link #DEFAULT_QUIET_HOURS}.
	 *
	 * @param context Application context
	 *
	 * @return true when alerts also stay quiet between the set times
	 */
	public static boolean quietHoursOn(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_notifications_time_range), DEFAULT_QUIET_HOURS);
	}

	/**
	 * Whether quiet hours are saved on or off at all (#448). Opening Notification behaviour saves them, so an install that never opened it has nothing saved,
	 * and before #448 that meant on.
	 *
	 * @param context Application context
	 *
	 * @return true once quiet hours have been saved either way
	 */
	public static boolean quietHoursSaved(Context context) {
		return prefs(context).contains(context.getString(R.string._pref_key_notifications_time_range));
	}

	/**
	 * Save quiet hours on or off.
	 *
	 * @param context Application context
	 * @param on      whether alerts also stay quiet between the set times
	 */
	public static void setQuietHours(Context context, boolean on) {
		prefs(context).edit().putBoolean(context.getString(R.string._pref_key_notifications_time_range), on).apply();
	}

	/**
	 * Save quiet hours on the first start that finds them unsaved (#448): off on a new install, and on for an older one, which had them on by the old default.
	 * A change that makes the app louder reaches new installs only (ADR 0008). Settings restored from a backup count as an older install's, whatever the
	 * install times say: the phone is new, but the settings come from the old app. Nothing else saves a setting before this on a new install's first start.
	 *
	 * @param context      Application context
	 * @param freshInstall whether no update has replaced this install yet; asked only when nothing at all is saved, as finding out takes a call to the system
	 */
	public static void carryOverQuietHours(Context context, BooleanSupplier freshInstall) {
		if (quietHoursSaved(context)) {
			return;
		}
		final boolean olderInstall = !prefs(context).getAll().isEmpty() || !freshInstall.getAsBoolean();
		setQuietHours(context, olderInstall);
	}

	/**
	 * Keep the critical alert silent in silent mode and Do Not Disturb for an install that had the old "Mute alerts in silent mode" on (#448). That switch
	 * silenced every alert, the critical one included, so "Play critical alerts in silent mode and Do Not Disturb" is saved off for it. Only while that has
	 * nothing saved, so a choice made on the screen is never overwritten. An install that had the old switch off needs nothing: the default already plays
	 * the critical alert, as it did.
	 *
	 * @param context Application context
	 */
	public static void carryOverOldMute(Context context) {
		final String criticalKey = context.getString(R.string._pref_key_play_critical_when_silenced);
		if (!prefs(context).contains(criticalKey) && legacyMuteOn(context)) {
			prefs(context).edit().putBoolean(criticalKey, false).apply();
		}
	}

	/**
	 * Whether the app has been opened before on this install (#410).
	 * <p>
	 * Tells the first launch of a fresh install, when monitoring has never run, from an outage: on any later launch a service that is not running was stopped
	 * by the system. Versions before #410 never wrote it, so {@code MainActivity} also counts an updated install as opened before.
	 *
	 * @param context Application context
	 *
	 * @return true once {@link #setAppOpened(Context)} has run on this install
	 */
	public static boolean appOpenedBefore(Context context) {
		return installPrefs(context).getBoolean(context.getString(R.string._pref_key_app_opened), false);
	}

	/**
	 * Record that the app has been opened on this install (#410).
	 *
	 * @param context Application context
	 */
	public static void setAppOpened(Context context) {
		installPrefs(context).edit().putBoolean(context.getString(R.string._pref_key_app_opened), true).apply();
	}

	/**
	 * Whether the first-launch tip on keeping monitoring running has gone up on this install (#411).
	 * <p>
	 * Stored rather than read off the first launch, so a tip that never got its turn still comes later: the user can leave while the notification-permission
	 * question it waits for is up, and by then that launch is already recorded.
	 *
	 * @param context Application context
	 *
	 * @return true once {@link #setFirstLaunchTipShown(Context)} has run on this install
	 */
	public static boolean firstLaunchTipShown(Context context) {
		return installPrefs(context).getBoolean(context.getString(R.string._pref_key_first_launch_tip_shown), false);
	}

	/**
	 * Record that the first-launch tip has gone up on this install (#411).
	 *
	 * @param context Application context
	 */
	public static void setFirstLaunchTipShown(Context context) {
		installPrefs(context).edit().putBoolean(context.getString(R.string._pref_key_first_launch_tip_shown), true).apply();
	}

	/**
	 * When the app last asked for a review on Google Play (#172).
	 * <p>
	 * Kept with the settings, so a backup carries it to a new phone: the user is the same one, and has been asked.
	 *
	 * @param context Application context
	 *
	 * @return epoch milliseconds, or 0 when it never asked
	 */
	public static long reviewAskedAt(Context context) {
		return prefs(context).getLong(context.getString(R.string._pref_key_review_asked_at), 0);
	}

	/**
	 * Record that the app asked for a review on Google Play (#172).
	 *
	 * @param context Application context
	 * @param when    the time of the ask, in epoch milliseconds
	 */
	public static void setReviewAskedAt(Context context, long when) {
		prefs(context).edit().putLong(context.getString(R.string._pref_key_review_asked_at), when).apply();
	}

	/**
	 * The user's theme choice as an {@link AppCompatDelegate} night mode, defaulting to following the system.
	 *
	 * @param context Application context
	 *
	 * @return one of the {@code AppCompatDelegate.MODE_NIGHT_*} constants
	 */
	public static int themeMode(Context context) {
		return themeModeOf(themeChoice(context));
	}

	/**
	 * Map a stored theme value to its night mode. Anything unrecognised — an older build's value, or a corrupt one — follows the system rather than forcing
	 * a theme the user never picked.
	 *
	 * @param stored the persisted value, or null when unset
	 *
	 * @return one of the {@code AppCompatDelegate.MODE_NIGHT_*} constants
	 */
	public static int themeModeOf(String stored) {
		return switch (isNull(stored) ? THEME_SYSTEM : stored) {
			case THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO;
			case THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES;
			default -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
		};
	}

	/**
	 * The stored theme choice as written, rather than resolved to a night mode. The gauge toggle (#333) needs the raw value: {@link #THEME_SYSTEM} is the one
	 * state a tap has to announce leaving, and {@link #themeMode} has already flattened it into a mode by the time it returns.
	 *
	 * @param context Application context
	 *
	 * @return one of {@link #THEME_SYSTEM}, {@link #THEME_LIGHT} or {@link #THEME_DARK}
	 */
	public static String themeChoice(Context context) {
		return prefs(context).getString(context.getString(R.string._pref_key_theme), THEME_SYSTEM);
	}

	/**
	 * Persist a theme choice. Writes the same key the Settings picker owns, which is what keeps the gauge toggle and the picker in step without either
	 * knowing about the other — the {@code ListPreference} is persistent and re-reads the value whenever its screen opens.
	 * <p>
	 * Applying the choice is the caller's job: {@code AppCompatDelegate.setDefaultNightMode(themeModeOf(choice))} recreates the visible activity, so it wants
	 * to happen once, after everything else this tap needs to record.
	 *
	 * @param context Application context
	 * @param choice  one of {@link #THEME_SYSTEM}, {@link #THEME_LIGHT} or {@link #THEME_DARK}
	 */
	public static void setThemeChoice(Context context, String choice) {
		prefs(context).edit().putString(context.getString(R.string._pref_key_theme), choice).apply();
	}

	/**
	 * The explicit choice a gauge tap makes, given what is on screen at the time (#333).
	 * <p>
	 * Keyed off the rendered appearance rather than the stored value, because on {@link #THEME_SYSTEM} the stored value describes the rule and says nothing
	 * about the result. The caller reads that appearance from the *activity* configuration — AppCompat applies the night mode when it themes the activity,
	 * so an application context can still be reporting the un-nighted one.
	 *
	 * @param showingDark whether the app is currently rendering dark
	 *
	 * @return {@link #THEME_LIGHT} when dark is showing, {@link #THEME_DARK} otherwise
	 */
	public static String themeChoiceOpposite(boolean showingDark) {
		return showingDark ? THEME_LIGHT : THEME_DARK;
	}

	/**
	 * Whether a gauge tap has taken the user off {@link #THEME_SYSTEM} without the offer to go back having been shown yet (#333).
	 * <p>
	 * A flag rather than a direct call because {@code setDefaultNightMode} recreates the activity: a snackbar raised at tap time dies with the instance that
	 * raised it, so the new one has to pick the message up.
	 *
	 * @param context Application context
	 *
	 * @return true when the offer is still owed
	 */
	public static boolean themeLeftSystem(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_theme_left_system), false);
	}

	/**
	 * Record — or clear — the pending "you are no longer following the system" offer (#333).
	 *
	 * @param context Application context
	 * @param pending true when a tap has just left {@link #THEME_SYSTEM}, false once the offer has been shown
	 */
	public static void setThemeLeftSystem(Context context, boolean pending) {
		prefs(context).edit().putBoolean(context.getString(R.string._pref_key_theme_left_system), pending).apply();
	}

	/**
	 * The families the ongoing notification's collapsed line shows, in the order it shows them (#357). Empty is a real choice — the line then carries nothing.
	 * <p>
	 * Until the user first saves a choice, the answer comes from the show-rate switch this setting replaced: on (its default) maps to
	 * {@link #DEFAULT_NOTIFICATION_DETAILS}, off to {@link #RATE_OFF_NOTIFICATION_DETAILS}. Each reproduces what that switch showed, so an upgrade changes
	 * nobody's line, and reading the mapping here rather than rewriting the old value means there is no migration step to run or to fail.
	 *
	 * @param context Application context
	 *
	 * @return the chosen families, at most {@link DetailFamily#MAX_SELECTED}
	 */
	public static List<DetailFamily> notificationDetails(Context context) {
		final String stored = prefs(context).getString(context.getString(R.string._pref_key_notification_details), null);
		if (nonNull(stored)) {
			return detailFamiliesOf(stored);
		}
		return legacyShowRateOn(context) ? DEFAULT_NOTIFICATION_DETAILS : RATE_OFF_NOTIFICATION_DETAILS;
	}

	/**
	 * Persist the notification details, in order (#357). Drops the show-rate switch's old value in the same edit, since a saved choice supersedes it.
	 *
	 * @param context  Application context
	 * @param families the chosen families, in display order; may be empty
	 */
	public static void setNotificationDetails(Context context, List<DetailFamily> families) {
		final String stored = families.stream().map(DetailFamily::storageId).collect(Collectors.joining(DETAIL_STORAGE_SEPARATOR));
		prefs(context).edit()
		              .putString(context.getString(R.string._pref_key_notification_details), stored)
		              .remove(context.getString(R.string._pref_key_show_rate_in_notification))
		              .apply();
	}

	/**
	 * Parse a persisted notification-details value. Ids this build does not know (a newer build's family, or a corrupt value) and repeats are skipped, and the
	 * result is capped at {@link DetailFamily#MAX_SELECTED}, so a bad value can't overfill the line. Pure so it is unit-testable.
	 *
	 * @param stored the persisted comma-separated storage ids; empty for an empty selection
	 *
	 * @return the families it names, in stored order
	 */
	public static List<DetailFamily> detailFamiliesOf(String stored) {
		return Arrays.stream(stored.split(DETAIL_STORAGE_SEPARATOR))
		             .map(DetailFamily::fromStorageId)
		             .filter(Objects::nonNull)
		             .distinct()
		             .limit(DetailFamily.MAX_SELECTED)
		             .collect(Collectors.toList());
	}

	/**
	 * Whether the show-rate switch #357 removed is still on, as the user left it: true unless they turned it off and have not saved notification details since,
	 * because saving clears it ({@link #setNotificationDetails}).
	 */
	private static boolean legacyShowRateOn(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_show_rate_in_notification), true);
	}

	/** Whether the "Mute alerts in silent mode" switch #448 replaced was on. Nothing writes it any more, and it defaulted to off. */
	private static boolean legacyMuteOn(Context context) {
		return prefs(context).getBoolean(context.getString(R.string._pref_key_notifications_apply_silent_mode), false);
	}

	private static SharedPreferences prefs(Context context) {
		return PreferenceManager.getDefaultSharedPreferences(context);
	}

	private static SharedPreferences installPrefs(Context context) {
		return context.getSharedPreferences(INSTALL_PREFS_FILE, Context.MODE_PRIVATE);
	}
}
