package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.os.BatteryManager;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.BatteryDO;
import com.almothafar.simplebatterynotifier.model.ChargeSpeed;
import com.almothafar.simplebatterynotifier.model.DetailFamily;
import com.almothafar.simplebatterynotifier.model.PowerSource;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.BatteryPercentFormatter;
import com.almothafar.simplebatterynotifier.util.TemperatureUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;

import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * Builds the text of the persistent (ongoing) battery-status notification (issue #166): its stable
 * title, the collapsed detail line and the expanded (BigText) breakdown, plus the small icon that
 * reflects the current battery state.
 * <p>
 * Split out of {@code NotificationService} — which now only wires this text into a {@code Notification} —
 * so the AccuBattery-style status layout (#194) lives in one place and stays directly unit-testable
 * ({@code OngoingStatusContentTest}). The RTL bidi-isolation this file introduced for #194 now lives in
 * {@link com.almothafar.simplebatterynotifier.util.BidiText}, shared with the alert copy that needs it too (#275).
 */
public final class OngoingStatusContent {

	/** Joins the ongoing notification's detail segments (rate/power · current · time), and the family names that summarise a choice of them. */
	public static final String DETAIL_SEPARATOR = " · ";

	/**
	 * How long a personality message stays up (#360), on the collapsed line and at the end of the expanded view alike (#469). The slots follow the wall clock,
	 * and no timer runs: a message changes at the first rebuild after a slot ends, which on a quiet phone can come minutes late, and the first message after
	 * the choice is emptied may stay for less than a slot. Changing it with every rebuild was rejected, since the battery broadcast that rebuilds the
	 * notification can come seconds apart and change it while it is read.
	 */
	static final long PERSONALITY_ROTATION_MS = TimeUnit.MINUTES.toMillis(5);

	/**
	 * One rung of a level→icon ladder: the lowest battery level that {@code iconRes} covers. The two
	 * ladders below are the single source of truth for the band boundaries (#235) — nothing else, in code
	 * or in the drawables' own comments, restates them.
	 *
	 * @param minLevel the lowest level, in percent, that this icon covers
	 * @param iconRes  the small-icon drawable for that band
	 */
	private record IconBand(int minLevel, int iconRes) {
	}

	/**
	 * Discharging: Material's {@code battery_0_bar}…{@code battery_6_bar} plus {@code battery_full}, in
	 * even ~14-point bands so each bar covers a comparable slice. Only a true 100% reaches the solid full
	 * battery, so "nearly full" never reads as "done".
	 */
	private static final List<IconBand> DISCHARGING_LADDER = List.of(
			new IconBand(100, R.drawable.ic_stat_battery_full),
			new IconBand(85, R.drawable.ic_stat_battery_6_bar),
			new IconBand(70, R.drawable.ic_stat_battery_5_bar),
			new IconBand(55, R.drawable.ic_stat_battery_4_bar),
			new IconBand(40, R.drawable.ic_stat_battery_3_bar),
			new IconBand(25, R.drawable.ic_stat_battery_2_bar),
			new IconBand(10, R.drawable.ic_stat_battery_1_bar),
			new IconBand(0, R.drawable.ic_stat_battery_0_bar));

	/**
	 * Charging: Material's {@code battery_charging_20/30/50/60/80/90} plus {@code battery_charging_full}.
	 * The numbers in those names are Material's own labels for how full the <em>artwork</em> looks, not
	 * thresholds — the floors here are chosen for how each icon reads, so e.g. {@code charging_60} starts
	 * at 55% and {@code charging_90} at 88% (#235).
	 */
	private static final List<IconBand> CHARGING_LADDER = List.of(
			new IconBand(98, R.drawable.ic_stat_battery_charging_full),
			new IconBand(88, R.drawable.ic_stat_battery_charging_90),
			new IconBand(73, R.drawable.ic_stat_battery_charging_80),
			new IconBand(55, R.drawable.ic_stat_battery_charging_60),
			new IconBand(40, R.drawable.ic_stat_battery_charging_50),
			new IconBand(25, R.drawable.ic_stat_battery_charging_30),
			new IconBand(0, R.drawable.ic_stat_battery_charging_20));

	private OngoingStatusContent() {
		// Utility class - prevent instantiation
	}

	/**
	 * Build the title line of the ongoing status notification: the stable headline "85% · Discharging".
	 * <p>
	 * The title carries the two most stable, always-available metrics — the live percentage and the
	 * plain charge state — not the app name (Android already prints that in the header) and not the
	 * volatile rate/time (those live in the detail line, so the title and body never repeat each other).
	 * The percentage is the same live value the home gauge shows: two decimals when the device genuinely
	 * resolves below one percent, whole otherwise (#158).
	 *
	 * @param context   The application context
	 * @param batteryDO Current battery snapshot, or null if unavailable
	 * @return Formatted title text
	 */
	static String statusTitle(Context context, BatteryDO batteryDO) {
		// Isolated like every other Latin value here, though this one is defensive rather than load-bearing: the percentage opens the string, so no strong
		// character precedes it and the algorithm never retypes its digits — deleting the call changes nothing on screen today (#275). It earns its keep the
		// moment the title grows a word in front of the number, which is the shape every other surface in this class already has.
		final String percentage = isolate(BatteryPercentFormatter.formatLive(batteryDO));
		final String statusLabel = SystemService.getStatusLabel(context, isNull(batteryDO) ? -1 : batteryDO.getStatus());
		return context.getString(R.string.notification_status_title, percentage, statusLabel);
	}

	/**
	 * The collapsed content line — the volatile numbers under the stable title: the user's chosen notification details (#357), in their order, joined by
	 * "{@value #DETAIL_SEPARATOR}". The default is "9%/h · Using 250 mA · ~9h 27m remaining" while discharging and "~18 W · Charging 1500 mA · ~45m to full"
	 * while charging (#194, #207).
	 *
	 * @param context   The application context
	 * @param batteryDO Current battery snapshot, or null if unavailable
	 * @param rate      The precomputed charge/drain rate, or null if unavailable
	 * @param now       the wall-clock time in milliseconds, which picks the personality message
	 * @return Formatted collapsed text (empty when there's no snapshot at all)
	 */
	static String statusDetail(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate, long now) {
		if (isNull(batteryDO)) {
			return "";
		}
		final BatteryRateTracker.BatteryRate rateOrEmpty = orEmpty(rate, batteryDO);
		return detailLine(
				context,
				AppPrefs.notificationDetails(context),
				family -> detailSegment(context, family, batteryDO, rateOrEmpty),
				family -> isUnavailable(family, batteryDO, rateOrEmpty),
				now);
	}

	/**
	 * The collapsed line a choice makes from its families' segments — the one rule the notification and the picker's preview (#358) both render by.
	 * <p>
	 * A family with nothing to show yet drops out silently. When a non-empty choice shows nothing at all, the line does not go blank: "Not available" when
	 * none of it is coming, which tells the user to choose another, otherwise a {@link #personalityMessage} until a value arrives (#443), the same one an empty
	 * choice carries (#360). No family stands in, since any of them is one the user can choose, and showing it unbidden would override a choice that left it
	 * out (#359).
	 *
	 * @param context     the context to word the line in
	 * @param selection   the chosen families, in the order the line shows them
	 * @param segmentOf   each family's segment, or null when it has nothing to show yet
	 * @param unavailable whether a family with no segment has none coming ({@link #isUnavailable})
	 * @param now         the wall-clock time in milliseconds, which picks the personality message
	 * @return the line
	 */
	public static String detailLine(
			Context context,
			List<DetailFamily> selection,
			Function<DetailFamily, String> segmentOf,
			Predicate<DetailFamily> unavailable,
			long now) {
		if (selection.isEmpty()) {
			return personalityMessage(context, now);
		}
		final List<String> parts = new ArrayList<>(selection.size());
		for (final DetailFamily family : selection) {
			addIfPresent(parts, segmentOf.apply(family));
		}
		if (parts.isEmpty()) {
			final boolean noneComing = selection.stream().allMatch(unavailable);
			return noneComing ? context.getString(R.string.notification_status_unavailable) : personalityMessage(context, now);
		}
		return String.join(DETAIL_SEPARATOR, parts);
	}

	/**
	 * The personality message at {@code now}: warm, personal, or a battery tip (#360). Each message holds a slot of {@link #PERSONALITY_ROTATION_MS}, and the
	 * next takes over at the first rebuild after the slot ends. The time alone picks it, so nothing is stored, and the collapsed line, the expanded view and
	 * the picker's preview show the same message.
	 *
	 * @param context the context to word the message in
	 * @param now     the wall-clock time in milliseconds
	 * @return the message
	 */
	static String personalityMessage(Context context, long now) {
		final String[] messages = context.getResources().getStringArray(R.array.personality_messages);
		return messages[personalityIndex(now, messages.length)];
	}

	/**
	 * Which of {@code count} messages is up at {@code now}, wrapping round to the first after the last. Floor-modulo keeps the index in range for every
	 * {@code now}, even one before 1970, which a phone with a bad clock can report.
	 *
	 * @param now   the wall-clock time in milliseconds
	 * @param count how many messages there are; positive
	 * @return an index from 0 to {@code count - 1}
	 */
	static int personalityIndex(long now, int count) {
		// The (long, int) overloads are API 31 on Android; the (long, long) pair runs on the whole of minSdk 26.
		return (int) Math.floorMod(Math.floorDiv(now, PERSONALITY_ROTATION_MS), (long) count);
	}

	/**
	 * One family's segment of the collapsed line, in the form the charge direction calls for (#356). Each is worded to read on its own, because any of them can
	 * end up alone on the line (#207). The picker's live-value column shows the same segments, through {@link NotificationService#liveStatus}.
	 *
	 * @param context   The application context
	 * @param family    The family to render
	 * @param batteryDO Current battery snapshot
	 * @param rate      The precomputed charge/drain rate
	 * @return the segment, bidi-isolated where it carries a Latin value; null when the family has nothing to show yet
	 */
	static String detailSegment(Context context, DetailFamily family, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		return switch (family) {
			case SPEED -> rateOrPowerSegment(context, batteryDO, rate);
			case CURRENT -> collapsedCurrentSegment(context, rate);
			case TIME -> collapsedTimeSegment(context, batteryDO, rate);
			case TEMPERATURE -> temperatureSegment(context, batteryDO);
			case POWER_SOURCE -> isolate(powerSourceSegment(context, batteryDO));
		};
	}

	/**
	 * Whether a family with nothing to show is unavailable rather than late: its value is not coming, so the picker's live-value column and the expanded view's
	 * line read "—" for it (#361), and a collapsed line of nothing else "Not available" (#359), rather than the personality message of a wait (#443). The
	 * details table splits Time the same way (#216); its Current row never learned the flag below, so it keeps "calculating" there. Asked only of a family
	 * whose {@link #detailSegment} is null.
	 * <p>
	 * A held battery has none of them coming: full, or parked at a charge cap, its level no longer moves, so no rate settles, and nothing is left to time.
	 * Telling that apart from a warm-up is what keeps a phone left on the charger from waiting all night for a value that never comes.
	 *
	 * @param family    The family with nothing to show
	 * @param batteryDO Current battery snapshot
	 * @param rate      The precomputed charge/drain rate
	 * @return true when nothing is coming until the battery's state changes
	 */
	static boolean isUnavailable(DetailFamily family, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		final boolean held = isLevelHeld(batteryDO);
		return switch (family) {
			case CURRENT -> held || rate.currentAvailability() == BatteryRateTracker.CurrentAvailability.UNAVAILABLE;
			// With a rate in, a missing estimate means there is no time left to estimate: the battery is empty, or one rounding step from it.
			case TIME -> held || rate.hasEstimateRate();
			// Speed goes missing wherever the level stops moving, and short of a held battery nothing tells that apart from a rate still settling.
			case SPEED -> held;
			// Both always have a reading, so neither is ever asked.
			case TEMPERATURE, POWER_SOURCE -> false;
		};
	}

	/**
	 * Whether the level is held where it is. The battery is full: reported so, or still charging at 100%, as some phones report before they say full; many
	 * also keep reporting full for a while after the cable comes out (see {@code BatteryLevelReceiver}), when the level has not moved yet either. Or a charger
	 * holds it at a charge cap, which reports NOT_CHARGING with the cable in (Samsung "Protect battery" and the like). NOT_CHARGING with no cable stays out:
	 * some phones report it on battery, where the level does drop.
	 */
	private static boolean isLevelHeld(BatteryDO batteryDO) {
		final int status = batteryDO.getStatus();
		return status == BatteryManager.BATTERY_STATUS_FULL
				|| (status == BatteryManager.BATTERY_STATUS_CHARGING && batteryDO.getBatteryPercentageInt() >= 100)
				|| (status == BatteryManager.BATTERY_STATUS_NOT_CHARGING && PowerSource.fromPlugged(batteryDO.getPlugged()) != PowerSource.BATTERY);
	}

	/**
	 * The expanded content (BigText): every family on its own labelled line, the chosen ones first in the user's order and the rest after them in the
	 * picker's order (#361). Ordering, yes; hiding, no. This is the everything view, which is what makes the collapsed line's silent drop-outs acceptable
	 * (docs/adr/0003), so neither the choice nor the show-rate switch #357 removed takes a line out of it, though that switch used to hide its rate lines.
	 * <p>
	 * Every line stays put, as the details table's rows do (#216): a figure still on its way reads "Calculating…", and one that is not coming reads "—". On
	 * battery the screen-on and screen-off drain (#193) follow the Current line wherever it goes, the overall figure and then its split by screen state, in
	 * the details table's order.
	 * <p>
	 * A {@link #personalityMessage} closes it, whether or not the figures are in (#469): the collapsed line almost never shows one to a user who keeps some
	 * details chosen. It comes last, so where a small screen or large text cuts the view short, it goes before any figure does. No empty line sets it apart,
	 * because Android 16 drops empty lines from a notification's text.
	 *
	 * @param context   The application context
	 * @param batteryDO Current battery snapshot, or null if unavailable
	 * @param rate      The precomputed charge/drain rate, or null if unavailable
	 * @param now       the wall-clock time in milliseconds, which picks the personality message
	 * @return newline-joined expanded text, empty only when there is no snapshot at all
	 */
	static String statusDetailExpanded(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate, long now) {
		if (isNull(batteryDO)) {
			return "";
		}
		final BatteryRateTracker.BatteryRate rateOrEmpty = orEmpty(rate, batteryDO);
		final List<String> lines = new ArrayList<>(8);
		for (final DetailFamily family : expandedOrder(AppPrefs.notificationDetails(context))) {
			lines.addAll(familyLines(context, family, batteryDO, rateOrEmpty));
		}
		lines.add(personalityMessage(context, now));
		return String.join("\n", lines);
	}

	/**
	 * The order the expanded view lists the families in: the chosen ones first, in the user's order, then every other family in the picker's order.
	 *
	 * @param selection the chosen families, in the order the collapsed line shows them
	 * @return every family, each once
	 */
	static List<DetailFamily> expandedOrder(List<DetailFamily> selection) {
		final List<DetailFamily> order = new ArrayList<>(selection);
		for (final DetailFamily family : DetailFamily.values()) {
			if (!order.contains(family)) {
				order.add(family);
			}
		}
		return order;
	}

	/**
	 * Choose a small icon for the ongoing notification that mirrors the charge level, like the system
	 * battery icon (#235): a bolt-bearing battery while actively charging, a plain filling battery
	 * otherwise. (A charged-but-still-plugged battery reads as full, without a bolt.)
	 * <p>
	 * Granularity earns its keep here and only here — the persistent notification sits in the shade long
	 * enough to read as a live gauge. The transient alerts stay <em>semantic</em> (alert / low / full /
	 * error), because a level gauge says nothing about why they fired.
	 * <p>
	 * With no snapshot at all the icon says so ({@code battery_unknown}, a "?" badge) rather than picking
	 * a level it cannot know — the old fallback drew a <em>full</em> battery, which read as a confident
	 * 100% at the one moment the app has nothing to report.
	 *
	 * @param batteryDO Current battery snapshot, or null if unavailable
	 * @return Drawable resource id
	 */
	static int ongoingIconRes(BatteryDO batteryDO) {
		if (isNull(batteryDO)) {
			return R.drawable.ic_stat_battery_unknown;
		}
		final List<IconBand> ladder = batteryDO.getStatus() == BatteryManager.BATTERY_STATUS_CHARGING
		                              ? CHARGING_LADDER
		                              : DISCHARGING_LADDER;
		return iconForLevel(ladder, batteryDO.getBatteryPercentageInt());
	}

	/**
	 * The icon for the first band the level reaches. Ladders run highest floor first and end at a zero
	 * floor, so any real level (0–100) matches inside the loop; the trailing return is the floor icon,
	 * reached only by a nonsensical negative level.
	 *
	 * @param ladder the level→icon bands, highest floor first
	 * @param level  the battery level in percent
	 * @return Drawable resource id
	 */
	private static int iconForLevel(List<IconBand> ladder, int level) {
		for (IconBand band : ladder) {
			if (level >= band.minLevel()) {
				return band.iconRes();
			}
		}
		return ladder.get(ladder.size() - 1).iconRes();
	}

	private static void addIfPresent(List<String> parts, String value) {
		if (nonNull(value)) {
			parts.add(value);
		}
	}

	/** The rate to render by: the one given, or with none an empty one in the battery's own direction, so a charging phone keeps its charging labels. */
	private static BatteryRateTracker.BatteryRate orEmpty(BatteryRateTracker.BatteryRate rate, BatteryDO batteryDO) {
		return nonNull(rate) ? rate : BatteryRateTracker.BatteryRate.empty(BatteryRateTracker.isChargingDirection(batteryDO.getStatus()));
	}

	/**
	 * One family's lines in the expanded view (#361). Each family has one line, except that Current brings the screen-on and screen-off drain after it.
	 * Temperature and Power source always have a reading, so their lines carry the collapsed segment as it is; the other three word their figures for a
	 * label of their own.
	 *
	 * @param context   The application context
	 * @param family    The family to render
	 * @param batteryDO Current battery snapshot
	 * @param rate      The precomputed charge/drain rate
	 * @return the family's lines, in the order they show
	 */
	private static List<String> familyLines(Context context, DetailFamily family, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		return switch (family) {
			case SPEED -> List.of(speedLine(context, batteryDO, rate));
			case CURRENT -> currentLines(context, batteryDO, rate);
			case TIME -> List.of(timeLine(context, batteryDO, rate));
			case TEMPERATURE -> List.of(expandedLine(context, R.string.temperature, detailSegment(context, family, batteryDO, rate)));
			case POWER_SOURCE -> List.of(expandedLine(context, R.string.power_source, detailSegment(context, family, batteryDO, rate)));
		};
	}

	/**
	 * The Speed line, with the figure the family's collapsed segment picks: the charge power while charging, otherwise the charge or drain rate. The label
	 * names whichever figure it shows. With no figure at all it names the one the line leads with, so a phone on the charger reads "Charge power".
	 */
	private static String speedLine(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		if (rate.charging()) {
			final String power = powerSegment(context, batteryDO);
			if (nonNull(power)) {
				return expandedLine(context, R.string.notification_label_charge_power, isolate(power));
			}
		}
		if (rate.hasRate()) {
			final String value = isolate(BatteryRateTracker.formatRateValue(context, rate.percentPerHour()));
			return expandedLine(context, rate.charging() ? R.string.charge_rate : R.string.drain_rate, value);
		}
		final String missing = missingValue(context, DetailFamily.SPEED, batteryDO, rate);
		return expandedLine(context, rate.charging() ? R.string.notification_label_charge_power : R.string.drain_rate, missing);
	}

	/**
	 * The Current line, the instantaneous current with the windowed average after it, and on battery the screen-on and screen-off drain under it (#193).
	 * The current carries its sign here, where the collapsed segment words the direction instead (#207).
	 */
	private static List<String> currentLines(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		final List<String> lines = new ArrayList<>(3);
		lines.add(expandedLine(context, R.string.battery_current, currentValue(context, batteryDO, rate)));
		// By the plug alone, as the details table's rows: the split starts at the unplug, though many phones go on reporting full, and so charging, a while.
		if (ScreenDrainTracker.appliesTo(batteryDO)) {
			final int level = batteryDO.getBatteryPercentageInt();
			lines.add(screenLine(context, R.string.screen_on_drain, rate.screenSplit().on(), level));
			lines.add(screenLine(context, R.string.screen_off_drain, rate.screenSplit().off(), level));
		}
		return lines;
	}

	/** The Current line's value: "−250 mA · avg: −230 mA", the average left off until its window fills. */
	private static String currentValue(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		if (!rate.hasCurrent()) {
			return missingValue(context, DetailFamily.CURRENT, batteryDO, rate);
		}
		final String current = isolate(BatteryRateTracker.formatCurrentValue(context, rate.currentMilliAmps()));
		if (!rate.hasAvgCurrent()) {
			return current;
		}
		final String average = isolate(BatteryRateTracker.formatCurrentValue(context, rate.avgCurrentMilliAmps()));
		return current + DETAIL_SEPARATOR + context.getString(R.string.battery_current_avg_line, average);
	}

	/** One screen state's line: its drain since the last unplug, or "Calculating…" until that state has run long enough, as in the details table. */
	private static String screenLine(Context context, int labelRes, ScreenDrainTracker.ScreenDrain drain, int level) {
		final String value = ScreenDrainTracker.formatValue(context, drain, level);
		return expandedLine(context, labelRes, nonNull(value) ? isolate(value) : context.getString(R.string.notification_status_calculating));
	}

	/** The Time line: "Time remaining" or "Time to full" with the bare duration (#194). */
	private static String timeLine(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		final int minutes = rate.estimatedMinutes(batteryDO.getBatteryPercentageInt());
		final String value = minutes > 0
		                     ? isolate(BatteryRateTracker.formatDuration(context, minutes))
		                     : missingValue(context, DetailFamily.TIME, batteryDO, rate);
		return expandedLine(context, rate.charging() ? R.string.time_to_full : R.string.time_remaining, value);
	}

	/** What a line with no figure reads (#361): "—" when none is coming ({@link #isUnavailable}), as in the details table, otherwise "Calculating…". */
	private static String missingValue(Context context, DetailFamily family, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		return context.getString(isUnavailable(family, batteryDO, rate) ? R.string.battery_value_pending : R.string.notification_status_calculating);
	}

	/**
	 * An expanded "label: value" line (#194). The value arrives bidi-safe: its Latin figures isolated so they cannot reorder in an RTL line, and its words left
	 * to flow in the line's own direction.
	 */
	private static String expandedLine(Context context, int labelRes, String value) {
		return context.getString(R.string.notification_detail_line, context.getString(labelRes), value);
	}

	/**
	 * The collapsed rate/power segment (bidi-isolated): the drain rate "%/h" while discharging, or the
	 * charge power "~18 W" while charging (falling back to the charge %/h when the wattage is unknown).
	 * The raw current is <em>not</em> a fallback here — the collapsed line carries the current in its own
	 * segment, so this never duplicates it. Returns null when no rate/power is available.
	 */
	private static String rateOrPowerSegment(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		if (rate.charging()) {
			final String power = powerSegment(context, batteryDO);
			if (nonNull(power)) {
				return isolate(power);
			}
		}
		return rate.hasRate() ? isolate(BatteryRateTracker.formatRateValue(context, rate.percentPerHour())) : null;
	}

	/**
	 * The collapsed current segment, worded so it reads clearly even when it's the only surviving segment
	 * (#207): "Using 199 mA" while discharging, "Charging 1500 mA" while charging. The verb carries the
	 * direction, so the value is shown unsigned; the (Latin) magnitude is bidi-isolated inside the worded
	 * phrase (like the time segment) so it can't reorder in an RTL line. Null when no trustworthy current is
	 * available. The expanded Current line keeps the precise signed value.
	 */
	private static String collapsedCurrentSegment(Context context, BatteryRateTracker.BatteryRate rate) {
		if (!rate.hasCurrent()) {
			return null;
		}
		final String magnitude = isolate(context.getString(R.string.battery_current_value,
				String.valueOf(Math.abs(rate.currentMilliAmps()))));
		return context.getString(rate.charging()
				? R.string.notification_status_current_charging
				: R.string.notification_status_current_using, magnitude);
	}

	/**
	 * The collapsed time segment: "~9h 27m remaining" / "~45m to full", with the duration bidi-isolated so
	 * it doesn't reorder inside an RTL line. Null when no non-degenerate estimate is available.
	 */
	private static String collapsedTimeSegment(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		final int minutes = rate.estimatedMinutes(batteryDO.getBatteryPercentageInt());
		if (minutes <= 0) {
			return null;
		}
		final String duration = isolate(BatteryRateTracker.formatDuration(context, minutes));
		return context.getString(rate.charging()
				? R.string.notification_status_time_to_full
				: R.string.notification_status_time_remaining, duration);
	}

	/** The collapsed temperature segment, which always has a reading. */
	private static String temperatureSegment(Context context, BatteryDO batteryDO) {
		return isolate(TemperatureUtils.format(context, batteryDO.getTemperature()));
	}

	/**
	 * The collapsed power-source segment: "On battery" while unplugged, otherwise the charger type. Shorter than the details table's labels ("USB Port",
	 * "AC Charger"), which have a row to themselves; this one shares the line with up to two others. Both decode the plugged reading through
	 * {@link PowerSource}, so they never disagree about which source it is.
	 */
	private static String powerSourceSegment(Context context, BatteryDO batteryDO) {
		return context.getString(switch (PowerSource.fromPlugged(batteryDO.getPlugged())) {
			case BATTERY -> R.string.notification_status_source_battery;
			case USB -> R.string.notification_status_source_usb;
			case AC -> R.string.notification_status_source_ac;
			case WIRELESS -> R.string.notification_status_source_wireless;
			case OTHER -> R.string.notification_status_source_other;
		});
	}

	/**
	 * The charge power as a wattage-only segment ("~18 W"), or null when it can't be estimated or rounds
	 * below 1 W. Derived from the snapshot (not a fresh read), so it agrees with the details table and
	 * {@link SlowChargeDetector} within a tick (#157). The tier label ("Fast charging") is deliberately
	 * omitted — it would repeat the "Charging" the title already carries.
	 *
	 * @param context   The application context
	 * @param batteryDO Current battery snapshot (non-null; the caller already checked)
	 * @return the formatted wattage segment, or null when the charge power is unknown or sub-watt
	 */
	private static String powerSegment(Context context, BatteryDO batteryDO) {
		final ChargeSpeed speed = ChargeSpeed.fromMeasurements(batteryDO.getCurrentMicroAmps(), batteryDO.getVoltage());
		if (!speed.isKnown() || speed.getWatts() < 1) {
			return null;
		}
		// Western digits (0-9) in every locale (#96).
		return context.getString(R.string.notification_status_watts, String.valueOf(speed.getWatts()));
	}

}
