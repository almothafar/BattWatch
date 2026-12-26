package com.almothafar.simplebatterynotifier.service;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.BatteryDO;
import com.almothafar.simplebatterynotifier.model.ChargeSpeed;
import com.almothafar.simplebatterynotifier.model.ChargeSpeedTier;
import com.almothafar.simplebatterynotifier.model.DetailFamily;
import com.almothafar.simplebatterynotifier.ui.MainActivity;
import com.almothafar.simplebatterynotifier.util.AppLanguage;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.BatteryPercentFormatter;
import com.almothafar.simplebatterynotifier.util.TemperatureUtils;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * Battery-notification dispatch (issue #166): the public façade the receivers and the foreground service
 * call to post battery alerts and the ongoing status notification.
 * <p>
 * The heavy lifting is delegated to focused collaborators in this package, each owning one job:
 * <ul>
 *   <li>{@link NotificationChannels} — channel registry and versioned-ID resolution;</li>
 *   <li>{@link QuietHours} — quiet-hours / silent-mode policy;</li>
 *   <li>{@link AlertSounds} — the alarm sound + vibration playback and its executor;</li>
 *   <li>{@link OngoingStatusContent} — the ongoing notification's title / detail text.</li>
 * </ul>
 * This class owns the notification IDs, the single shared alert-builder chain, the per-charge-style
 * delivery, and the per-level {@link NotificationConfig}.
 * <p>
 * Everything this class posts, the notifications and the charge toast, is worded through {@link AppLanguage#applyTo}, so it follows the in-app language below
 * Android 13 too, where nothing else applies it outside the app's screens (#381); a new method that posts has to do the same. {@link #liveStatus} and
 * {@link #refreshAlertChannelsIfAffected} need not: only a screen calls them, and AppCompat already words a screen's context in that language.
 */
public final class NotificationService {
	// Battery thresholds
	public static final int RED_ALERT_LEVEL = 4;
	private static final String TAG = NotificationService.class.getSimpleName();

	// Notification IDs — each alert gets its own so one can never replace another.
	private static final int NOTIFICATION_ID = 1641987;
	// The persistent foreground-service status notification.
	private static final int ONGOING_NOTIFICATION_ID = 1641988;
	// A temperature alert doesn't replace a battery-level alert.
	private static final int TEMPERATURE_NOTIFICATION_ID = 1641989;
	// A fast-drain alert doesn't replace a level or temperature alert (#109).
	private static final int FAST_DRAIN_NOTIFICATION_ID = 1641990;
	// A slow-charge warning doesn't replace any other alert (#123).
	private static final int SLOW_CHARGE_NOTIFICATION_ID = 1641991;
	// "Charging started" doesn't replace a level alert (#155). The level alert is still dismissed at
	// plug-in, but explicitly (see clearLevelAlert), not by ID collision.
	private static final int CHARGE_CONNECTED_NOTIFICATION_ID = 1641992;

	// Charge-connected notification style (values persisted by the ListPreference in pref_behaviour.xml).
	// Toast is the default so plugging in stays low-clutter (issue #122).
	static final String CHARGE_STYLE_TOAST = "toast";
	static final String CHARGE_STYLE_NOTIFICATION = "notification";
	static final String CHARGE_STYLE_NONE = "none";

	private NotificationService() {
		// Utility class - prevent instantiation
	}

	/**
	 * Send a battery status notification
	 *
	 * @param callerContext The caller's context; the alert is worded in the app's language whatever language it speaks (see {@link AppLanguage})
	 * @param type          Which battery-level alert to send
	 * @param levelPercent  The battery level this alert fired at. The full-battery alert's copy depends on it (#263): a charge that completed below the user's
	 * charge target must not claim the target was reached. The critical/warning alerts word themselves from their configured thresholds and ignore it.
	 * @param reminder      Whether this post repeats an alert the user has already been sent — today only the unplug reminder (#264). It re-posts the same
	 * notification ID, and a re-post is silent unless it is allowed to alert again, so this is what decides whether the user is actually reminded or the shade
	 * quietly updates behind their back.
	 */
	public static void sendNotification(Context callerContext, AlertType type, int levelPercent, boolean reminder) {
		if (isNull(type)) {
			Log.w(TAG, "No alert type given, notification not sent");
			return;
		}
		final Context context = AppLanguage.applyTo(callerContext);
		if (lacksNotificationPermission(context)) {
			Log.w(TAG, "Missing POST_NOTIFICATIONS permission, notification not sent");
			return;
		}

		NotificationChannels.ensureChannels(context);

		final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		final NotificationConfig config = new NotificationConfig(context, prefs, type, levelPercent);

		final String channelId = NotificationChannels.channelFor(context, config.alertsAllowed, config.channelId);
		final NotificationCompat.Builder builder = alertBuilder(context, channelId, config.toAlertSpec(NOTIFICATION_ID));
		if (!type.alertsEveryTime() && !reminder) {
			// Non-critical alerts update quietly when re-posted; only critical alerts alert every time — and a
			// reminder, which exists precisely to be noticed again (#264).
			builder.setOnlyAlertOnce(true);
		}

		final Notification notification = builder.build();
		if (config.stickyNotification) {
			notification.flags |= Notification.FLAG_NO_CLEAR | Notification.FLAG_ONGOING_EVENT;
		}
		post(context, NOTIFICATION_ID, notification);

		// In normal ringer mode the channel sounds by itself. The app plays an alert only through silent mode and Do Not Disturb, and only one that may (#448).
		if (config.alertsAllowed && config.soundsWhileSilenced) {
			AlertSounds.playAlarm(context, config.alarmSound, config.vibration);
		}
	}

	/**
	 * Announce that charging has started, honoring the user's chosen style.
	 * <p>
	 * Instead of the old, often-misleading "AC charger connected" message, this reports what's
	 * actually useful: the estimated charging speed (tier + wattage) and whether it's wired or
	 * wireless (issue #122). The user picks how it's surfaced via the "Charge notification style"
	 * preference:
	 * <ul>
	 *   <li>{@link #CHARGE_STYLE_TOAST} (default) — a brief, low-clutter toast;</li>
	 *   <li>{@link #CHARGE_STYLE_NOTIFICATION} — a full system notification (quiet-hours aware);</li>
	 *   <li>{@link #CHARGE_STYLE_NONE} — nothing at all.</li>
	 * </ul>
	 *
	 * @param callerContext The caller's context; the message is worded in the app's language whatever language it speaks (see {@link AppLanguage})
	 * @param speed         The estimated charging speed (may be {@link ChargeSpeed#unknown()})
	 * @param wireless      true when charging over a wireless charger, false when wired
	 */
	public static void notifyChargeConnected(Context callerContext, ChargeSpeed speed, boolean wireless) {
		final Context context = AppLanguage.applyTo(callerContext);
		final String content = chargeConnectedMessage(context, speed, wireless);
		deliverPerChargeStyle(context, content, () -> postChargeNotification(context, content));
	}

	/**
	 * Send a high-temperature safety alert.
	 * <p>
	 * Uses a dedicated channel and notification ID so it does not replace battery-level alerts.
	 * Honors the same quiet-hours and silent-mode preferences as the other alerts, reusing the
	 * critical alert sound.
	 *
	 * @param callerContext The caller's context; the alert is worded in the app's language whatever language it speaks (see {@link AppLanguage})
	 * @param rawTenthsC    Battery temperature in tenths of a degree Celsius (as reported by BatteryManager)
	 */
	public static void sendTemperatureNotification(Context callerContext, int rawTenthsC) {
		final Context context = AppLanguage.applyTo(callerContext);
		// Isolated (#275): "32.0 °C" is a number and a Latin unit joined by a degree sign the bidi algorithm treats as neutral, so unisolated it reaches an
		// Arabic reader as "C° 32.0" — the unit detached from its number and reversed. The unit belongs inside the isolated run, so the whole formatted
		// temperature is what gets wrapped.
		final String temperature = isolate(TemperatureUtils.format(context, rawTenthsC));
		sendQuietHoursAwareAlert(context, new AlertSpec(
				"temperature",
				NotificationChannels.CHANNEL_ID_TEMPERATURE,
				TEMPERATURE_NOTIFICATION_ID,
				R.drawable.ic_stat_temperature_hot,
				context.getString(R.string.notification_temperature_ticker),
				context.getString(R.string.notification_temperature_title),
				context.getString(R.string.notification_temperature_content, temperature),
				context.getString(R.string.notification_temperature_content_big, temperature)));
	}

	/**
	 * Send a "battery draining fast" alert (issue #109).
	 * <p>
	 * Uses a dedicated channel and notification ID so it never replaces a level or temperature alert, and
	 * honours the same quiet-hours / silent-mode / vibrate preferences as the other alerts. The message is
	 * transparent: it states the real measured rate, how long it has been sustained, and the user's own
	 * limit, so it explains why it fired and that the user controls it. It deliberately cannot name the
	 * culprit app (that needs a privileged permission — see the issue).
	 *
	 * @param callerContext  The caller's context; the alert is worded in the app's language whatever language it speaks (see {@link AppLanguage})
	 * @param ratePph        The measured drain rate in %/h
	 * @param limitPph       The user's high-drain limit in %/h
	 * @param elapsedMinutes How long the rate has been sustained at/above the limit, in minutes
	 */
	public static void sendFastDrainNotification(Context callerContext, int ratePph, int limitPph, int elapsedMinutes) {
		final Context context = AppLanguage.applyTo(callerContext);
		// Western digits in every locale (#96), and each figure arrives carrying its own unit rather than meeting it in the resource (#275). The message used
		// to read "~%1$s%% per hour … (your limit: %3$s%%/h)": those signs sat outside the isolated run, so an Arabic reader got "%27" and "h/%20" — the unit
		// resolved to the surrounding right-to-left direction and moved to the far side of the number. Isolating "27%" and "20%/h" whole is what fixes it, so
		// the units move into the arguments and the two existing formatters that already produce those exact forms are what build them.
		//
		// The two are deliberately different presentations of the same kind of quantity, and the copy is what decides which: the sentence says "per hour" in
		// words after the rate, so the rate is a bare percentage (formatWhole), while the limit stands alone inside a parenthesis where "20%" would read as a
		// battery level rather than a speed, so it carries the "/h" (formatRateValue). Changing one without the other desynchronises the sentence, which is
		// what ArabicAlertRenderingTest pins by asserting both forms.
		final String rate = isolate(BatteryPercentFormatter.formatWhole(ratePph));
		final String limit = isolate(BatteryRateTracker.formatRateValue(context, limitPph));
		final String minutes = isolate(String.valueOf(elapsedMinutes));
		final String content = context.getString(R.string.notification_fast_drain_content, rate, minutes, limit);

		sendQuietHoursAwareAlert(context, new AlertSpec(
				"fast-drain",
				NotificationChannels.CHANNEL_ID_FAST_DRAIN,
				FAST_DRAIN_NOTIFICATION_ID,
				R.drawable.ic_stat_battery_alert,
				context.getString(R.string.notification_fast_drain_ticker),
				context.getString(R.string.notification_fast_drain_title),
				content,
				content));
	}

	/**
	 * Warn that charging power has stayed abnormally low — a likely frayed cable, dirty/loose port, or
	 * dying charger (issue #123).
	 * <p>
	 * Surfaced per the user's charge-notification style (#122): a brief toast, a full quiet-hours-aware
	 * notification on its own channel/id, or nothing when they opted out of charge feedback. The message
	 * states the measured wattage so it explains itself; it deliberately can't tell cable from port from
	 * brick (indistinguishable via public APIs), so it advises checking all three.
	 *
	 * @param callerContext The caller's context; the warning is worded in the app's language whatever language it speaks (see {@link AppLanguage})
	 * @param watts         The estimated charging power in watts
	 */
	public static void sendSlowChargeWarning(Context callerContext, int watts) {
		final Context context = AppLanguage.applyTo(callerContext);
		// Western digits in every locale (#96) via String.valueOf, isolated for RTL copy (#275). The unit here is the Arabic word واط, not a Latin one, so the
		// number alone is the left-to-right run and the '~' the resource carries stays outside it.
		final String wattage = isolate(String.valueOf(watts));
		final String content = context.getString(R.string.notification_slow_charge_content, wattage);
		deliverPerChargeStyle(context, content, () -> sendQuietHoursAwareAlert(context, new AlertSpec(
				"slow-charge",
				NotificationChannels.CHANNEL_ID_SLOW_CHARGE,
				SLOW_CHARGE_NOTIFICATION_ID,
				R.drawable.ic_stat_battery_error,
				context.getString(R.string.notification_slow_charge_ticker),
				context.getString(R.string.notification_slow_charge_title),
				content,
				context.getString(R.string.notification_slow_charge_content_big, wattage))));
	}

	/**
	 * Clear the charge-session notifications: the level alert and the "Charging started"
	 * notification (#155). Called on charger disconnect, so neither a stale level alert nor a stale
	 * "Charging started" lingers after unplug.
	 *
	 * @param context The application context
	 */
	public static void clearNotifications(Context context) {
		cancel(context, NOTIFICATION_ID, CHARGE_CONNECTED_NOTIFICATION_ID);
	}

	/**
	 * Dismiss a displayed critical/warning/full level alert.
	 * <p>
	 * Called when a charger is connected: charging resolves the low-battery concern, so the alert is
	 * deliberately dismissed (#155). Previously this happened only as a side effect of the
	 * charge-connected notification reusing the level alert's ID — and therefore only in the
	 * "notification" charge style; now it is an explicit action in every style.
	 *
	 * @param context The application context
	 */
	public static void clearLevelAlert(Context context) {
		cancel(context, NOTIFICATION_ID);
	}

	/**
	 * Dismiss a shown "battery draining fast" alert (#109).
	 * <p>
	 * Called when a charger is connected: the drain warning reports a discharge %/h that stops being
	 * true the moment charging begins, so a lingering "Losing ~27% per hour" reads as stale. The
	 * notification only ever updates in place while a fresh drain episode keeps firing, so nothing
	 * would otherwise clear it once the drain stops — hence the explicit dismissal here, the
	 * charging-side counterpart to {@link FastDrainDetector} re-arming its streak while charging.
	 *
	 * @param context The application context
	 */
	public static void clearFastDrainAlert(Context context) {
		cancel(context, FAST_DRAIN_NOTIFICATION_ID);
	}

	/**
	 * Dismiss a shown high-temperature alert (#259).
	 * <p>
	 * Called when the hot spell ends — the battery cooled past the hysteresis point, or the user
	 * switched the alert off while one was showing. The alert is posted once per spell and never
	 * updated in place, so nothing else would ever take it down: without this it sat in the shade
	 * reading as "still overheating" on a phone that had long since cooled. Same "don't leave a
	 * stale alert alive" cleanup as {@link #clearFastDrainAlert}.
	 *
	 * @param context The application context
	 */
	public static void clearTemperatureAlert(Context context) {
		cancel(context, TEMPERATURE_NOTIFICATION_ID);
	}

	/**
	 * Re-create the alert channels if the preference that just changed is one they are built from — the "Vibrate"
	 * toggle (issue #153), or a per-severity sound (issue #286) or vibration (#449) pick.
	 * <p>
	 * The test and the effect are one call rather than two, and both live behind this class rather than in the settings
	 * screen. Split up, each half can be right while the pair does nothing: a picker added to the screen without being
	 * added to the test saves a choice that never re-versions anything, which is #286 again, and nothing fails. Joined,
	 * the settings screen has no decision left to get wrong and the whole path is exercised by one test.
	 *
	 * @param context The application context
	 * @param prefKey the preference key that changed, or null
	 *
	 * @return true when the alert channels were re-created
	 */
	public static boolean refreshAlertChannelsIfAffected(Context context, String prefKey) {
		if (!NotificationChannels.affectsAlertChannels(context, prefKey)) {
			return false;
		}
		NotificationChannels.refreshAlertChannels(context, prefKey);
		return true;
	}

	/**
	 * Re-create the alert channels for a sound or vibration pick the app died on before its list was left (#457). Called as the app starts; does nothing when
	 * every pick reached the channels.
	 *
	 * @param callerContext The caller's context; the channels are named in the app's language whatever language it speaks (see {@link AppLanguage})
	 */
	public static void applyPickLeftBehind(Context callerContext) {
		final String prefKey = NotificationChannels.pickKeyToApply(callerContext);
		if (nonNull(prefKey)) {
			NotificationChannels.refreshAlertChannels(AppLanguage.applyTo(callerContext), prefKey);
		}
	}

	/**
	 * Leave nothing for {@link #applyPickLeftBehind} to do, when a sound or vibration list is left on the pick it opened with.
	 *
	 * @param context The application context
	 */
	public static void forgetPickToApply(Context context) {
		NotificationChannels.forgetPickToApply(context);
	}

	/**
	 * ID of the persistent status notification (used by the foreground service).
	 *
	 * @return The ongoing notification ID
	 */
	public static int getOngoingNotificationId() {
		return ONGOING_NOTIFICATION_ID;
	}

	/**
	 * Build the persistent (ongoing) battery-status notification shown by the foreground service.
	 * <p>
	 * This is a low-importance, silent, non-dismissible notification that displays the live
	 * battery percentage, charging state and temperature (AccuBattery-style). It keeps the
	 * monitoring service alive so alerts are delivered even when the app is closed.
	 *
	 * @param context   The application context
	 * @param batteryDO Current battery snapshot, or null if unavailable
	 * @return The built ongoing notification
	 */
	public static Notification buildOngoingNotification(Context context, BatteryDO batteryDO) {
		return buildOngoingNotification(context, batteryDO, BatteryRateTracker.getRate(context, batteryDO));
	}

	/**
	 * Build the ongoing notification from an already-computed rate, so a caller that just fed the rate
	 * window (see {@link BatteryRateTracker#record}) doesn't trigger a second read-and-parse of the
	 * persisted samples (issue #108).
	 *
	 * @param callerContext The caller's context; the notification is worded in the app's language whatever language it speaks (see {@link AppLanguage})
	 * @param batteryDO     Current battery snapshot, or null if unavailable
	 * @param rate          The precomputed charge/drain rate
	 * @return The built ongoing notification
	 */
	public static Notification buildOngoingNotification(Context callerContext, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		return buildOngoingNotification(callerContext, batteryDO, rate, System.currentTimeMillis());
	}

	/**
	 * Build the ongoing notification as of {@code now}. Both views take that one time, so they can't fall on either side of a personality message's turn and
	 * show different ones.
	 *
	 * @param callerContext The caller's context, in whatever language it speaks
	 * @param batteryDO     Current battery snapshot, or null if unavailable
	 * @param rate          The precomputed charge/drain rate
	 * @param now           The wall-clock time in milliseconds, which picks the personality message
	 * @return The built ongoing notification
	 */
	static Notification buildOngoingNotification(Context callerContext, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate, long now) {
		final Context context = AppLanguage.applyTo(callerContext);
		NotificationChannels.ensureChannels(context);

		final String collapsed = OngoingStatusContent.statusDetail(context, batteryDO, rate, now);
		final String expanded = OngoingStatusContent.statusDetailExpanded(context, batteryDO, rate, now);
		final NotificationCompat.Builder builder = new NotificationCompat.Builder(context, NotificationChannels.CHANNEL_ID_STATUS)
				.setSmallIcon(OngoingStatusContent.ongoingIconRes(batteryDO))
				.setContentTitle(OngoingStatusContent.statusTitle(context, batteryDO))
				.setContentText(collapsed)
				.setContentIntent(createMainActivityIntent(context))
				.setOnlyAlertOnce(true)
				.setOngoing(true)
				.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
				.setCategory(NotificationCompat.CATEGORY_STATUS);

		// Expandable whenever there is a reading: the expanded view lists every family, so it always says more than the line's three at most (#361).
		if (!expanded.isEmpty()) {
			builder.setStyle(new NotificationCompat.BigTextStyle().bigText(expanded));
		}
		return builder.build();
	}

	/**
	 * Refresh the persistent status notification with the latest battery data.
	 * <p>
	 * Called whenever the battery state changes so the ongoing notification stays live.
	 * Uses the same notification ID as the foreground service, so it updates in place.
	 *
	 * @param context   The application context
	 * @param batteryDO Current battery snapshot, or null if unavailable
	 * @param rate      The rate already computed while feeding the sample window
	 */
	public static void updateOngoingNotification(Context context, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		if (lacksNotificationPermission(context)) {
			return;
		}
		post(context, ONGOING_NOTIFICATION_ID, buildOngoingNotification(context, batteryDO, rate));
	}

	/**
	 * Re-post the status notification from a fresh reading, for a settings change that alters its text (#357). Nothing else reaches it until the next battery
	 * broadcast, which can be minutes away on a quiet phone.
	 * <p>
	 * Only replaces a notification that is already up. When it isn't — the system stopped monitoring (#302), or notifications are off — posting from a settings
	 * screen would raise a status notification that no service stands behind.
	 *
	 * @param context The caller's context; the notification is worded in the app's language whatever language it speaks, as the next battery broadcast will
	 *                word it (#381)
	 */
	public static void refreshOngoingNotification(Context context) {
		if (lacksOngoingNotification(context)) {
			return;
		}
		final BatteryDO batteryDO = SystemService.getBatteryInfo(context);
		if (isNull(batteryDO)) {
			// Re-posting from no reading would replace live text with "0% · Unknown"; the next broadcast brings the change instead.
			Log.w(TAG, "No battery reading; status notification left for the next broadcast to refresh");
			return;
		}
		updateOngoingNotification(context, batteryDO, BatteryRateTracker.getRate(context, batteryDO));
	}

	/**
	 * The status notification's title, and each family's segment as the collapsed line would render it, from a battery reading — the notification-details
	 * picker's live-value column (#357) and its preview (#358), which orders the segments into a line with {@link OngoingStatusContent#detailLine}. A family
	 * with no segment is either still on its way or unavailable, which the column and the preview tell apart (#359).
	 *
	 * @param context The picker's own context, so the text is worded in the language the screen is showing
	 * @param battery The {@code ACTION_BATTERY_CHANGED} broadcast just received, or the sticky copy registering for it returned; null when there is none
	 * @return the title, segments and unavailable families; null when there is no battery reading
	 */
	public static LiveStatus liveStatus(Context context, Intent battery) {
		final BatteryDO batteryDO = SystemService.getBatteryInfo(context, battery);
		if (isNull(batteryDO)) {
			return null;
		}
		final BatteryRateTracker.BatteryRate rate = BatteryRateTracker.getRate(context, batteryDO);
		final Map<DetailFamily, String> segments = new EnumMap<>(DetailFamily.class);
		final Set<DetailFamily> unavailable = EnumSet.noneOf(DetailFamily.class);
		for (final DetailFamily family : DetailFamily.values()) {
			final String segment = OngoingStatusContent.detailSegment(context, family, batteryDO, rate);
			if (nonNull(segment)) {
				segments.put(family, segment);
			} else if (OngoingStatusContent.isUnavailable(family, batteryDO, rate)) {
				unavailable.add(family);
			}
		}
		return new LiveStatus(OngoingStatusContent.statusTitle(context, batteryDO), segments, unavailable);
	}

	/**
	 * Check if app lacks POST_NOTIFICATIONS permission (required for API 33+)
	 *
	 * @param context any context of this app
	 * @return true if permission is missing, false if granted or not required
	 */
	public static boolean lacksNotificationPermission(Context context) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
		}
		return false; // Permission isn't required before API 33, so never lacking
	}

	// ========== Private Helper Methods ==========

	private static boolean lacksOngoingNotification(Context context) {
		final NotificationManager manager = getNotificationManager(context);
		if (isNull(manager)) {
			return true;
		}
		for (final StatusBarNotification active : manager.getActiveNotifications()) {
			if (active.getId() == ONGOING_NOTIFICATION_ID) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Send an alert on its own channel and notification ID, honouring quiet hours, silent-mode and
	 * vibrate preferences.
	 * <p>
	 * The single home of the quiet-hours dance shared by the temperature (#18/#111), fast-drain (#109)
	 * and slow-charge (#123) alerts: rerouting to the silent channel outside the notification window,
	 * and gating the alarm sound/vibration on the window — so a quiet-hours fix can't be applied to one
	 * alert and missed on another.
	 * <p>
	 * None of the three has a sound or vibration picker of its own, so both come from the severity bucket its channel belongs to
	 * ({@link NotificationChannels#alertSound}, {@link NotificationChannels#alertVibration}) — the same resolution the channel itself was created with, rather
	 * than the critical pref all three used to reach for regardless of severity (#286).
	 *
	 * @param context The application context
	 * @param spec    What to show: channel, id, icon and text content
	 */
	private static void sendQuietHoursAwareAlert(Context context, AlertSpec spec) {
		final AlertRouting routing = routeAlert(context, spec);
		if (isNull(routing)) {
			return;
		}

		post(context, spec.notificationId(), alertBuilder(context, routing.channelId(), spec).build());

		// None of the three is the critical alert, so they play in silent mode and Do Not Disturb only while every alert does (#448).
		if (routing.withinWindow() && AppPrefs.playAlertsWhenSilenced(context)) {
			final SoundPick sound = NotificationChannels.alertSound(context, spec.audibleChannelId());
			final VibrationPattern vibration = NotificationChannels.alertVibration(context, spec.audibleChannelId());
			AlertSounds.playAlarm(context, sound, vibration);
		}
	}

	/**
	 * Resolve where an own-channel alert posts: its quiet-hours-aware channel and whether alerts may sound
	 * now. The single home of the permission guard, channel setup and window resolution shared by
	 * {@link #sendQuietHoursAwareAlert} and {@link #postChargeNotification}; each caller then differs only
	 * in its {@code setOnlyAlertOnce} and whether it sounds.
	 *
	 * @param context The application context
	 * @param spec    The alert being routed (its audible base channel and log name)
	 * @return the resolved channel and window state, or null (already logged) when the alert can't be posted
	 */
	private static AlertRouting routeAlert(Context context, AlertSpec spec) {
		if (lacksNotificationPermission(context)) {
			Log.w(TAG, "Missing POST_NOTIFICATIONS permission, " + spec.logName() + " alert not sent");
			return null;
		}

		NotificationChannels.ensureChannels(context);

		final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		// These are not critical battery alerts, so they respect quiet hours (#111).
		final boolean withinWindow = QuietHours.isWithinNotificationWindow(context, prefs);
		return new AlertRouting(NotificationChannels.channelFor(context, withinWindow, spec.audibleChannelId()), withinWindow);
	}

	/**
	 * Where a quiet-hours-aware alert posts: the resolved channel id and whether alerts may sound now.
	 *
	 * @param channelId    the channel to post on (silent channel outside the window, audible inside)
	 * @param withinWindow whether now falls inside the notification window (so the alarm may sound)
	 */
	private record AlertRouting(String channelId, boolean withinWindow) {
	}

	/**
	 * Post the charge-connected message as a system notification (the "notification" style).
	 * <p>
	 * Plugging in during quiet hours shouldn't ding: shown on the silent channel outside the window
	 * instead of the audible full-battery channel (issue #111). Posted under its own ID so it can
	 * never replace a level alert (#155) — the level alert's dismissal at plug-in is the explicit
	 * {@link #clearLevelAlert} call in {@code PowerConnectionReceiver}, not an ID collision here.
	 *
	 * @param context The application context
	 * @param content The charge message to display
	 */
	private static void postChargeNotification(Context context, String content) {
		final String title = context.getString(R.string.notification_charge_started_title);
		final String ticker = title.concat(", ").concat(content);
		final AlertSpec spec = new AlertSpec(
				"charge-connected",
				NotificationChannels.CHANNEL_ID_FULL,
				CHARGE_CONNECTED_NOTIFICATION_ID,
				R.drawable.ic_stat_battery_charging_full,
				ticker,
				title,
				content,
				content);

		final AlertRouting routing = routeAlert(context, spec);
		if (isNull(routing)) {
			return;
		}

		// Sounds outside quiet hours, on purpose (ADR 0005). setOnlyAlertOnce: a re-post while it still shows stays silent.
		final NotificationCompat.Builder builder = alertBuilder(context, routing.channelId(), spec);
		builder.setOnlyAlertOnce(true);
		post(context, spec.notificationId(), builder.build());
	}

	/**
	 * Apply the shared alert-notification builder chain (issue #166): the identical
	 * {@code setSmallIcon/Ticker/ContentTitle/ContentText/setWhen/setLargeIcon/setContentIntent/setVisibility/BigTextStyle}
	 * sequence that the level, own-channel and charge-connected alerts each used to spell out separately.
	 * Each caller still owns its own channel resolution, notification id, {@code setOnlyAlertOnce}, sticky
	 * flag and sound — only the identical content chain lives here.
	 *
	 * @param context   The application context
	 * @param channelId The resolved channel id to post on
	 * @param display   What to show: icon + text (an {@link AlertSpec})
	 * @return a NotificationCompat.Builder with the shared content applied
	 */
	private static NotificationCompat.Builder alertBuilder(Context context, String channelId, AlertSpec display) {
		return new NotificationCompat.Builder(context, channelId)
				.setSmallIcon(display.iconRes())
				.setTicker(display.ticker())
				.setContentTitle(display.title())
				.setContentText(display.content())
				.setWhen(System.currentTimeMillis())
				.setLargeIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
				.setContentIntent(createMainActivityIntent(context))
				.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
				.setStyle(new NotificationCompat.BigTextStyle().bigText(display.bigContent()));
	}

	/**
	 * Deliver a charge-related message per the user's chosen charge-notification style (issue #122):
	 * nothing when they opted out, a brief toast, or the caller's own notification path. The single home
	 * of the read-pref → resolve → none/toast/notification branch shared by {@link #notifyChargeConnected}
	 * and {@link #sendSlowChargeWarning}.
	 *
	 * @param context              The application context
	 * @param content              the message to show as a toast (and that the caller shows in its notification)
	 * @param notificationDelivery the caller's notification path, run only for the "notification" style
	 */
	private static void deliverPerChargeStyle(Context context, String content, Runnable notificationDelivery) {
		final String style = chargeStyle(context);
		if (CHARGE_STYLE_NONE.equals(style)) {
			return; // User opted out of charge feedback entirely.
		}
		if (CHARGE_STYLE_TOAST.equals(style)) {
			showChargeToast(context, content);
			return;
		}
		notificationDelivery.run();
	}

	/**
	 * The user's charge-notification style preference, normalized to a known {@code CHARGE_STYLE_*} value.
	 *
	 * @param context The application context
	 * @return one of the {@code CHARGE_STYLE_*} constants
	 */
	private static String chargeStyle(Context context) {
		final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		return resolveChargeStyle(prefs.getString(
				context.getString(R.string._pref_key_charge_notification_style), CHARGE_STYLE_TOAST));
	}

	/**
	 * Normalize a stored charge-style preference value to a known style, defaulting to
	 * {@link #CHARGE_STYLE_TOAST} for a null/blank/unrecognized value. Pure and Android-free so it is
	 * unit-testable.
	 *
	 * @param stored the raw persisted value
	 *
	 * @return one of the {@code CHARGE_STYLE_*} constants
	 */
	static String resolveChargeStyle(String stored) {
		if (CHARGE_STYLE_NOTIFICATION.equals(stored)) {
			return CHARGE_STYLE_NOTIFICATION;
		}
		if (CHARGE_STYLE_NONE.equals(stored)) {
			return CHARGE_STYLE_NONE;
		}
		return CHARGE_STYLE_TOAST;
	}

	/**
	 * Build the charge-connected message, e.g. "Wireless · Fast charging · ~18 W", or
	 * "Wired charging" when the speed can't be estimated.
	 *
	 * @param context  The application context
	 * @param speed    The estimated charging speed
	 * @param wireless true for wireless charging, false for wired
	 *
	 * @return the localized message shown in the toast or notification
	 */
	private static String chargeConnectedMessage(Context context, ChargeSpeed speed, boolean wireless) {
		final String source = context.getString(
				wireless ? R.string.charge_source_wireless : R.string.charge_source_wired);

		if (!speed.isKnown()) {
			return context.getString(R.string.charge_connected_plain, source);
		}

		final String tierLabel = context.getString(tierLabelRes(speed.getTier()));
		final int watts = speed.getWatts();
		if (watts < 1) {
			// Known tier but sub-watt (e.g. trickle): showing "~0 W" would read as an error.
			return context.getString(R.string.charge_connected_tier, source, tierLabel);
		}
		// Western digits in every locale (#96/#273) via String.valueOf: getString formats with the configuration locale, so passing the int through a %3$d
		// placeholder would render ~١٨ واط under ar-EG/ar-SA/ar-JO. Isolated like OngoingStatusContent's wattage (#275) — the unit here is the Arabic word
		// واط rather than a Latin one, so the number is the whole left-to-right run and the '~' the resource carries sits outside it, where it reads correctly.
		return context.getString(R.string.charge_connected_power, source, tierLabel, isolate(String.valueOf(watts)));
	}

	/**
	 * Map a {@link ChargeSpeedTier} to its localized label resource.
	 *
	 * @param tier the charging-speed tier
	 *
	 * @return a string resource id for the tier's label
	 */
	private static int tierLabelRes(ChargeSpeedTier tier) {
		return switch (tier) {
			case TRICKLE -> R.string.charge_tier_trickle;
			case NORMAL -> R.string.charge_tier_normal;
			case FAST -> R.string.charge_tier_fast;
			case SUPER_FAST -> R.string.charge_tier_super_fast;
			case SUPER_FAST_PLUS -> R.string.charge_tier_super_fast_plus;
			case UNKNOWN -> R.string.charging;
		};
	}

	/**
	 * Show the charge message as a toast. Toasts must be posted from a thread with a Looper, so this
	 * hops to the main thread when called from a background context. Uses the application context to
	 * avoid leaking the caller.
	 *
	 * @param context The context
	 * @param message The message to show
	 */
	private static void showChargeToast(Context context, String message) {
		final Context appContext = context.getApplicationContext();
		if (Looper.myLooper() == Looper.getMainLooper()) {
			Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show();
		} else {
			new Handler(Looper.getMainLooper()).post(
					() -> Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show());
		}
	}

	/**
	 * Post a notification, no-op when the NotificationManager is unavailable.
	 *
	 * @param context      The application context
	 * @param id           The notification id to post under
	 * @param notification The notification to post
	 */
	private static void post(Context context, int id, Notification notification) {
		final NotificationManager manager = getNotificationManager(context);
		if (nonNull(manager)) {
			manager.notify(id, notification);
		}
	}

	/**
	 * Dismiss notifications by id, no-op when the NotificationManager is unavailable. The counterpart
	 * to {@link #post}: every {@code clearX} entry point routes through here, so the manager lookup and
	 * its null guard have one home rather than one per alert type.
	 *
	 * @param context The application context
	 * @param ids     The notification ids to dismiss
	 */
	private static void cancel(Context context, int... ids) {
		final NotificationManager manager = getNotificationManager(context);
		if (nonNull(manager)) {
			for (final int id : ids) {
				manager.cancel(id);
			}
		}
	}

	/**
	 * Get NotificationManager system service
	 *
	 * @param context The application context
	 * @return NotificationManager instance, or null if unavailable
	 */
	private static NotificationManager getNotificationManager(Context context) {
		return (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
	}

	/**
	 * Create PendingIntent for MainActivity
	 *
	 * @param context The application context
	 * @return PendingIntent for MainActivity
	 */
	private static PendingIntent createMainActivityIntent(Context context) {
		final Intent intent = new Intent(context, MainActivity.class);
		final int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
		return PendingIntent.getActivity(context, 0, intent, flags);
	}

	/**
	 * One battery reading as the status notification renders it, before a choice of families orders it into a line.
	 *
	 * @param title       the notification's title, e.g. "85% · Discharging"
	 * @param segments    each family that has something to show, mapped to its segment of the collapsed line; read-only
	 * @param unavailable each family with nothing to show and nothing coming (#359); any other family without a segment is still on its way. Read-only
	 */
	public record LiveStatus(String title, Map<DetailFamily, String> segments, Set<DetailFamily> unavailable) {
		/** Keeps the segments and the unavailable families read-only, so whoever holds the reading cannot change it under anyone else. */
		public LiveStatus {
			segments = Collections.unmodifiableMap(segments);
			unavailable = Collections.unmodifiableSet(unavailable);
		}
	}
}
