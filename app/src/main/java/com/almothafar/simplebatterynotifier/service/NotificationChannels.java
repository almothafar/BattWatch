package com.almothafar.simplebatterynotifier.service;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.AudioAttributes;

import androidx.preference.PreferenceManager;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.util.AppPrefs;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * The notification-channel registry (issue #166): creates, updates, refreshes and resolves the app's
 * notification channels. Split out of {@code NotificationService} so channel bookkeeping lives in one
 * place.
 * <p>
 * The six alert channels are listed once, in {@link #alertChannels()}. They used to be spelled out three times over —
 * created, deleted on refresh, and mapped to a sound — so adding one meant remembering all three, and forgetting the
 * deletion left an orphan in the user's system settings.
 * <p>
 * Each entry's ID is a <em>base</em> ID: the actual channel ID carries a version suffix (see {@link #versionedChannelId})
 * because Android un-deletes a channel recreated under the same ID, restoring its old settings — which made the Vibrate
 * toggle a no-op (issue #153). {@link #refreshAlertChannels} bumps the version so a changed setting really applies, and
 * {@link #ALERT_CHANNEL_DEFINITION} does the same for installs that never change a setting at all.
 * <p>
 * From Android 8 the <em>channel</em> owns the alert sound, so the user's per-severity sound picks are applied here as
 * well. Until they were, every alert channel was created with the framework default and the three pickers saved a choice
 * that changed nothing audible (issue #286). A sound pick is therefore as much a channel setting as the Vibrate toggle —
 * see {@link #affectsAlertChannels}. Those pickers moved to Settings › Notification Behaviour in #307, since each one
 * sets a whole severity bucket rather than the single alert it used to sit under. The channel owns the vibration pattern the same way, picked per severity
 * bucket too (#449).
 */
final class NotificationChannels {

	// Alert (audible, high-importance) channels — base IDs, see class javadoc and alertChannels().
	static final String CHANNEL_ID_CRITICAL = "battery_critical";
	static final String CHANNEL_ID_WARNING = "battery_warning";
	static final String CHANNEL_ID_FULL = "battery_full";
	static final String CHANNEL_ID_TEMPERATURE = "battery_temperature";
	static final String CHANNEL_ID_FAST_DRAIN = "battery_fast_drain";
	static final String CHANNEL_ID_SLOW_CHARGE = "battery_slow_charge";
	// Silent, low-importance channels: the persistent status notification, and the quiet-hours channel
	// used to deliver an alert quietly during the user's quiet hours — still visible, no sound/vibration
	// (issue #111).
	static final String CHANNEL_ID_STATUS = "battery_status";
	static final String CHANNEL_ID_ALERTS_SILENT = "battery_alerts_quiet";

	// Current version of the alert channels' settings, stored in the default SharedPreferences.
	// Version 1 means the original unsuffixed channel IDs.
	private static final String PREF_ALERT_CHANNEL_VERSION = "alert_channel_version";
	// Which generation of the app's channel definitions this install's channels were created from. Absent (0) means they
	// predate issue #286. Deliberately separate from the version above, which counts the user's own setting changes and
	// so already reads 2 or more on any install that ever toggled Vibrate.
	private static final String PREF_ALERT_CHANNEL_DEFINITION = "alert_channel_definition";
	// The key of a sound or vibration setting picked since the alert channels were last created, so they don't have the pick yet. Absent when no such pick is
	// noted, which is also how a pick lost before #457 looks.
	private static final String PREF_PICK_TO_APPLY = "alert_channel_pick_to_apply";

	/**
	 * The generation of channel definitions this build creates. Raising it re-versions every install's alert channels
	 * once, on the next {@link #ensureChannels} — the only way a change to what the channels are <em>made of</em> reaches
	 * users who never change a setting themselves.
	 * <p>
	 * Generation 1 is issue #286. Everything before it created channels without ever calling {@code setSound}, so an
	 * install that had already picked a sound would have gone on playing the device default forever: the pick is passed
	 * on every alert and the system ignores it, and nothing else would ever re-version the channels. That is the exact
	 * population #286 was filed about, so the fix is inert without this.
	 * <p>
	 * Generation 2 is issue #303, and exists for the same reason one step along: generation 1 shipped, but the refresh it
	 * relies on never fired for a sound pick, so those installs recorded the pick in preferences and built their channels
	 * from the default anyway. Their stored value is already correct, and a re-version is only ever triggered by a
	 * <em>change</em>, so without a second generation the fix would reach only users who happen to pick a new sound.
	 * <p>
	 * Generation 3 is #426: an unpicked sound became a bundled one instead of the phone's default, and a channel only takes a sound when it is created.
	 * <p>
	 * Generation 4 is #449: each severity bucket got a vibration pattern of its own, and a channel only takes a pattern when it is created too.
	 */
	private static final int ALERT_CHANNEL_DEFINITION = 4;

	/** The generation whose first re-version also forgets saved phone defaults — see {@link #reVersionAlertChannels}. */
	private static final int GENERATION_BUNDLED_SOUNDS = 3;

	private NotificationChannels() {
		// Utility class - prevent instantiation
	}

	/**
	 * Create the notification channels if they don't exist, or refresh their name/description if they
	 * do (so translated names reach upgraded installs — issue #165).
	 *
	 * @param context The application context
	 */
	static void ensureChannels(Context context) {
		final NotificationManager manager = getManager(context);
		if (isNull(manager)) {
			return;
		}

		final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		migrateAlertChannels(context, manager, prefs);

		final int version = alertChannelVersion(prefs);
		for (AlertChannel definition : alertChannels()) {
			manager.createNotificationChannel(definition.toNotificationChannel(context, version));
		}

		createOrUpdateSilentChannel(manager, CHANNEL_ID_STATUS,
				context.getString(R.string.notification_status_channel_name),
				context.getString(R.string.notification_status_channel_description));
		createOrUpdateSilentChannel(manager, CHANNEL_ID_ALERTS_SILENT,
				context.getString(R.string.notification_quiet_channel_name),
				context.getString(R.string.notification_quiet_channel_description));
	}

	/**
	 * Re-create the alert channels so a changed "Vibrate", sound or vibration-pattern preference takes effect.
	 * <p>
	 * Deleting and recreating a channel under the same ID is not enough: Android un-deletes it with
	 * its old settings (issue #153). So the old-version channels are deleted (keeping system
	 * settings free of orphans) and the channels are recreated under the next version's IDs, which
	 * the system treats as brand-new channels with the new settings. The silent channels are
	 * untouched.
	 *
	 * @param context    The application context
	 * @param changedKey the preference that changed
	 */
	static void refreshAlertChannels(Context context, String changedKey) {
		final NotificationManager manager = getManager(context);
		if (isNull(manager)) {
			return;
		}

		final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		reVersionAlertChannels(context, manager, prefs, changedKey);
		ensureChannels(context);
	}

	/**
	 * Store a sound or vibration pick, and note in the same write that the alert channels don't have it yet (#457).
	 * <p>
	 * Its list re-creates the channels when it is left, which never happens if the app dies while the list is open: the settings then showed the new pick while
	 * alerts kept the old one. The note is read as the app starts ({@link NotificationService#applyPickLeftBehind}) and not in {@link #ensureChannels}, which
	 * runs on every battery change and so would re-create the channels while the user is still trying picks out.
	 *
	 * @param context The application context
	 * @param prefKey the setting the pick is for
	 * @param pick    the pick, as stored
	 */
	static void storePick(Context context, String prefKey, String pick) {
		PreferenceManager.getDefaultSharedPreferences(context).edit().putString(prefKey, pick).putString(PREF_PICK_TO_APPLY, prefKey).apply();
	}

	/**
	 * The setting whose pick the alert channels don't have yet.
	 *
	 * @param context The application context
	 *
	 * @return its preference key, or null when no such pick is noted
	 */
	static String pickKeyToApply(Context context) {
		return PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_PICK_TO_APPLY, null);
	}

	/**
	 * Note that the alert channels are up to date after all, because the pick is back to what they were created with.
	 *
	 * @param context The application context
	 */
	static void forgetPickToApply(Context context) {
		PreferenceManager.getDefaultSharedPreferences(context).edit().remove(PREF_PICK_TO_APPLY).apply();
	}

	/**
	 * Whether a changed preference is one the alert channels are built from, so the channels have to be re-created for it to take effect: the "Vibrate"
	 * toggle (issue #153), and the per-severity sound (issue #286) and vibration (#449) picks.
	 * <p>
	 * Android freezes a channel's sound and vibration at creation, so a setting that never reaches {@link #refreshAlertChannels} is simply ignored — which is
	 * what made the first two look like they worked and not. The sound and vibration keys come from {@link SeverityBucket}, the one list of those settings,
	 * rather than being listed again here: a setting missing from the membership test would save a choice that never re-versions anything, which is #286 all
	 * over again.
	 *
	 * @param context The application context
	 * @param prefKey the preference key that changed, or null
	 *
	 * @return true when the alert channels have to be re-created under a new version
	 */
	static boolean affectsAlertChannels(Context context, String prefKey) {
		return context.getString(R.string._pref_key_notifications_vibrate).equals(prefKey)
				|| nonNull(SeverityBucket.forSoundKey(context, prefKey))
				|| nonNull(SeverityBucket.forVibrationKey(context, prefKey));
	}

	/**
	 * The sound an alert channel plays: what the user picked for the severity bucket that channel belongs to, or the bucket's bundled default.
	 * <p>
	 * Three pickers cover six channels, so the two rate alerts and the overheat alert — which have no picker of their own — take a bucket that is chosen rather
	 * than the critical pref they reached by accident (issue #286). The buckets are the ones #223 designs its bundled sounds around and are recorded per
	 * channel in {@link #alertChannels()}: the critical level and overheating are the same "act now" severity, while low battery, fast drain and slow charge
	 * are all "something is off, look at it".
	 * <p>
	 * The same resolution feeds the channel and {@link AlertSounds#playAlarm}, so the sound a user hears can't depend on which of the two paths delivered the
	 * alert. Silent is a real answer, not a missing one, and both paths read it through {@link SoundPick#uri()}.
	 *
	 * @param context       The application context
	 * @param baseChannelId the unversioned channel ID whose sound is wanted
	 *
	 * @return the picked sound, or the bucket's bundled default when nothing was picked (#426)
	 */
	static SoundPick alertSound(Context context, String baseChannelId) {
		return bucketFor(baseChannelId).sound(context);
	}

	/**
	 * The pattern an alert channel vibrates with: the one its severity bucket is set to (#449), while Vibrate is on.
	 * <p>
	 * Like {@link #alertSound}, the one answer for the channel and for {@link AlertSounds#playAlarm}, so an alert feels the same whichever of the two delivers
	 * it.
	 *
	 * @param context       The application context
	 * @param baseChannelId the unversioned channel ID whose vibration is wanted
	 *
	 * @return the pattern, or null when Vibrate is off
	 */
	static VibrationPattern alertVibration(Context context, String baseChannelId) {
		return AppPrefs.vibrateEnabled(context) ? bucketFor(baseChannelId).vibration(context) : null;
	}

	/**
	 * The channel an alerting notification should post to: its normal audible (high-importance) channel
	 * when alerts may sound now, or the shared silent channel during quiet hours so the alert is still
	 * shown but makes no sound or vibration (issue #111). The audible channel's base ID is resolved to
	 * its current versioned ID (issue #153), so every posting site tracks version bumps automatically.
	 *
	 * @param context              The application context
	 * @param alertsAllowed        whether alerts may sound now (inside the window, or a critical override)
	 * @param audibleBaseChannelId the base channel ID to use when alerts are allowed to sound
	 * @return the channel id to post the notification on
	 */
	static String channelFor(Context context, boolean alertsAllowed, String audibleBaseChannelId) {
		if (!alertsAllowed) {
			return CHANNEL_ID_ALERTS_SILENT;
		}
		final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
		return versionedChannelId(audibleBaseChannelId, alertChannelVersion(prefs));
	}

	/**
	 * The alert-channel ID for a given settings version. Version 1 is the original unsuffixed ID;
	 * later versions append a suffix ("battery_critical_v2", ...) so Android sees a brand-new channel
	 * instead of un-deleting the old one with its stale settings (issue #153).
	 *
	 * @param baseChannelId the unversioned channel ID
	 * @param version       the alert-channel settings version (1-based)
	 * @return the channel ID to create and post on for that version
	 */
	static String versionedChannelId(String baseChannelId, int version) {
		return version <= 1 ? baseChannelId : baseChannelId + "_v" + version;
	}

	/**
	 * The six alert channels, each with everything about it that doesn't change between versions: its base ID, its
	 * translated name and description, its LED colour, and the severity bucket it takes its sound and vibration from.
	 * <p>
	 * Built per call rather than held in a static field so nothing in {@code android.graphics} is touched at class-init
	 * time, which would throw {@code Stub!} in the plain-JUnit tests that use this class's pure channel-ID helpers.
	 *
	 * @return the alert-channel definitions, in creation order
	 */
	private static AlertChannel[] alertChannels() {
		// The amber both rate alerts and the low-battery alert light up in.
		final int amber = Color.rgb(0xff, 0x66, 0x00);
		return new AlertChannel[]{
				new AlertChannel(CHANNEL_ID_CRITICAL,
						R.string.notification_critical_channel_name,
						R.string.notification_critical_channel_description,
						Color.RED,
						SeverityBucket.CRITICAL),
				new AlertChannel(CHANNEL_ID_WARNING,
						R.string.notification_warning_channel_name,
						R.string.notification_warning_channel_description,
						amber,
						SeverityBucket.WARNING),
				new AlertChannel(CHANNEL_ID_FULL,
						R.string.notification_full_channel_name,
						R.string.notification_full_channel_description,
						Color.GREEN,
						SeverityBucket.DEFAULT),
				new AlertChannel(CHANNEL_ID_TEMPERATURE,
						R.string.notification_temperature_channel_name,
						R.string.notification_temperature_channel_description,
						Color.RED,
						SeverityBucket.CRITICAL),
				new AlertChannel(CHANNEL_ID_FAST_DRAIN,
						R.string.notification_fast_drain_channel_name,
						R.string.notification_fast_drain_channel_description,
						amber,
						SeverityBucket.WARNING),
				new AlertChannel(CHANNEL_ID_SLOW_CHARGE,
						R.string.notification_slow_charge_channel_name,
						R.string.notification_slow_charge_channel_description,
						amber,
						SeverityBucket.WARNING),
		};
	}

	/**
	 * The severity bucket a base channel ID takes its sound and vibration from.
	 *
	 * @param baseChannelId the unversioned channel ID
	 *
	 * @return that channel's severity bucket
	 */
	private static SeverityBucket bucketFor(String baseChannelId) {
		for (AlertChannel definition : alertChannels()) {
			if (definition.baseId().equals(baseChannelId)) {
				return definition.bucket();
			}
		}
		// Deliberately a real bucket rather than nothing, for a channel added without an entry above: an alert on a neighbouring
		// severity's sound is a far smaller failure than one that loses its sound. The default bucket rather than the critical one
		// since #307, which is what its name now promises the user — an unmapped alert is of unknown severity, so borrowing the
		// critical sound overstates it, and the pick the user made for "alerts without a sound of their own" is the honest answer.
		return SeverityBucket.DEFAULT;
	}

	/**
	 * Re-version the alert channels once when this build's {@link #ALERT_CHANNEL_DEFINITION} is newer than the one the
	 * install's channels were created from.
	 * <p>
	 * Runs before the channels are created, so the same {@link #ensureChannels} call that migrates also creates the
	 * replacements. Keyed on the definition generation rather than on the settings version, because the version counts
	 * the user's own changes: an install that toggled Vibrate once is already on version 2, and a migration that tested
	 * "version below 2" would skip precisely the long-standing installs it exists for.
	 * <p>
	 * A fresh install has no channels to replace and still passes through here, so it starts one version up. That costs
	 * nothing — the version only names the channel IDs — and it beats testing "is this install new?", which the version
	 * preference cannot answer: an install that never changed a setting has never written it either.
	 *
	 * @param context The application context
	 * @param manager The NotificationManager
	 * @param prefs   the default SharedPreferences
	 */
	private static void migrateAlertChannels(Context context, NotificationManager manager, SharedPreferences prefs) {
		if (prefs.getInt(PREF_ALERT_CHANNEL_DEFINITION, 0) >= ALERT_CHANNEL_DEFINITION) {
			return;
		}
		reVersionAlertChannels(context, manager, prefs, null);
	}

	/**
	 * Forget a sound setting that holds the phone's default sound, so it plays its bucket's bundled default instead (#426).
	 * <p>
	 * Before generation 3 the settings screen stored the phone's default in each sound setting the first time it was shown, so that value nearly always
	 * means "never picked". The few who did pick the phone's default get the bundled sound and can pick theirs again. Runs once, never after: from then on,
	 * a stored phone default really is a pick.
	 *
	 * @param context The application context
	 * @param keepKey a sound setting to leave alone because the user has just picked it, or null
	 */
	private static void forgetSavedPhoneDefaults(Context context, String keepKey) {
		for (SeverityBucket bucket : SeverityBucket.values()) {
			if (!bucket.soundKey(context).equals(keepKey)) {
				bucket.forgetPhoneDefault(context);
			}
		}
	}

	/**
	 * Delete the alert channels at the version the install is on and move it to the next one, so the channels
	 * {@link #ensureChannels} creates next are ones the system sees as brand new rather than un-deleting with their old
	 * settings (issue #153). Deleting first keeps the user's system settings free of orphans.
	 * <p>
	 * The single home of the re-version, shared by the user-driven {@link #refreshAlertChannels} and the one-time
	 * definition migration, so the two can't disagree about what re-versioning means. Recording the definition
	 * generation here is what stops the migration re-firing on every alert.
	 * <p>
	 * That is also why the move to generation 3 forgets saved phone defaults here, whichever of the two paths makes it. A sound change records the
	 * generation too, and the migration never fires after that, so forgetting only in the migration would skip it for good on an install whose first
	 * re-version came from the settings screen. The setting that change was made in keeps its value: the user has just picked it.
	 *
	 * @param context    The application context
	 * @param manager    The NotificationManager
	 * @param prefs      the default SharedPreferences
	 * @param changedKey the preference whose change asked for this re-version, or null for the migration
	 */
	private static void reVersionAlertChannels(Context context, NotificationManager manager, SharedPreferences prefs, String changedKey) {
		if (prefs.getInt(PREF_ALERT_CHANNEL_DEFINITION, 0) < GENERATION_BUNDLED_SOUNDS) {
			forgetSavedPhoneDefaults(context, changedKey);
		}
		final int oldVersion = alertChannelVersion(prefs);
		for (AlertChannel definition : alertChannels()) {
			manager.deleteNotificationChannel(versionedChannelId(definition.baseId(), oldVersion));
		}
		prefs.edit()
		     .putInt(PREF_ALERT_CHANNEL_VERSION, oldVersion + 1)
		     .putInt(PREF_ALERT_CHANNEL_DEFINITION, ALERT_CHANNEL_DEFINITION)
		     .remove(PREF_PICK_TO_APPLY)
		     .apply();
	}

	/**
	 * The current alert-channel settings version, bumped by {@link #refreshAlertChannels(Context, String)}
	 * whenever one of the {@link #affectsAlertChannels} preferences changes, and once more when this build's
	 * {@link #ALERT_CHANNEL_DEFINITION} is newer than the one the install's channels were created from.
	 *
	 * @param prefs the default SharedPreferences
	 * @return the current version, 1 for installs still on the original unsuffixed channels
	 */
	private static int alertChannelVersion(SharedPreferences prefs) {
		return prefs.getInt(PREF_ALERT_CHANNEL_VERSION, 1);
	}

	/**
	 * Create a low-importance, fully silent channel (no sound, vibration, lights or badge), or update
	 * its name/description if it already exists.
	 * <p>
	 * Used both by the persistent status notification and, during the user's quiet hours, to deliver
	 * an alert quietly so it stays visible without disturbing the user (issue #111).
	 * <p>
	 * As with the alert channels, re-calling for an existing ID updates only name/description, so
	 * translated names reach upgraded installs (#165) without disturbing the silent behaviour.
	 *
	 * @param manager     The NotificationManager
	 * @param channelId   The channel ID to create
	 * @param name        The channel name
	 * @param description The channel description
	 */
	private static void createOrUpdateSilentChannel(NotificationManager manager, String channelId, String name, String description) {
		final NotificationChannel channel = new NotificationChannel(channelId, name, NotificationManager.IMPORTANCE_LOW);
		channel.setDescription(description);
		channel.enableLights(false);
		channel.enableVibration(false);
		channel.setSound(null, null);
		channel.setShowBadge(false);
		manager.createNotificationChannel(channel);
	}

	/**
	 * The attributes an alert channel's sound plays under: a notification, so it follows the notification stream's
	 * volume and the system's Do Not Disturb rules.
	 * <p>
	 * Deliberately not the {@code USAGE_ALARM} that {@link AlertSounds} plays under. That path only runs when the ringer
	 * is silenced or DND is on, and those are exactly the conditions in which a {@code USAGE_NOTIFICATION} sound is
	 * suppressed — so in normal ringer mode, silent mode and DND alike, one of the two plays and never both (issue #286,
	 * requirement 4). The one case the split does not cover is a user who has explicitly allowed this app's channel
	 * through Do Not Disturb in system settings: the channel then sounds under a priority filter that {@code AlertSounds}
	 * still reads as DND, and both play. The app cannot take that override back — it is the user's setting, and
	 * {@code setBypassDnd(false)} here would only restate the default the channel already has.
	 *
	 * @return the audio attributes for an alert channel's sound
	 */
	private static AudioAttributes alertAudioAttributes() {
		return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
	}

	private static NotificationManager getManager(Context context) {
		return (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
	}

	/**
	 * One alert channel's definition — the part of it that is the same at every settings version.
	 *
	 * @param baseId         the unversioned channel ID
	 * @param nameRes        the translated channel name
	 * @param descriptionRes the translated channel description
	 * @param ledColor       the LED colour for this channel's notifications
	 * @param bucket         the severity bucket this channel takes its sound (#286) and vibration (#449) from
	 */
	private record AlertChannel(
			String baseId,
			int nameRes,
			int descriptionRes,
			int ledColor,
			SeverityBucket bucket) {

		/**
		 * This channel as the system object to create, at a given settings version.
		 * <p>
		 * Re-calling {@code createNotificationChannel} with an existing ID updates only the name, description and group —
		 * Android ignores importance, vibration, lights and sound, so the user's (and the versioned #153) settings are
		 * preserved. That is how translated channel names reach <em>upgraded</em> installs, not just fresh ones (#165),
		 * and equally why a changed sound has to come back through {@link NotificationChannels#refreshAlertChannels}
		 * instead of being re-applied here on the next alert.
		 *
		 * @param context The application context
		 * @param version the alert-channel settings version to create at
		 *
		 * @return the channel to hand to {@code NotificationManager.createNotificationChannel}
		 */
		NotificationChannel toNotificationChannel(Context context, int version) {
			final NotificationChannel channel = new NotificationChannel(versionedChannelId(baseId, version),
					context.getString(nameRes), NotificationManager.IMPORTANCE_HIGH);
			channel.setDescription(context.getString(descriptionRes));
			channel.enableLights(true);
			channel.setLightColor(ledColor);
			final VibrationPattern vibration = alertVibration(context, baseId);
			channel.enableVibration(nonNull(vibration));
			if (nonNull(vibration)) {
				channel.setVibrationPattern(vibration.timings());
			}
			channel.setSound(alertSound(context, baseId).uri(), alertAudioAttributes());
			return channel;
		}
	}
}
