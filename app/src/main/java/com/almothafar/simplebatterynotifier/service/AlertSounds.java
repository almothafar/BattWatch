package com.almothafar.simplebatterynotifier.service;

import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;

import androidx.annotation.VisibleForTesting;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * The alert sound/vibration playback path (issue #166): plays the user's alarm sound (and optionally vibrates) while the phone is silenced, for an alert its
 * caller found may sound through that ({@code QuietHours.soundsWhileSilenced}, #448). In normal ringer mode the high-importance notification channel plays its
 * own sound and vibration — the same picks, resolved through {@code NotificationChannels} — so this stays out of the way.
 * <p>
 * Split out of {@code NotificationService} so it owns its own thread pool. The single-thread executor runs for the app's lifetime and is reclaimed on process
 * death (there is no {@code Application} to hook an explicit shutdown to).
 */
final class AlertSounds {

	/**
	 * Thread pool for async sound playback. This single-thread executor is used throughout the app
	 * lifetime to play notification sounds asynchronously. Android reclaims it when the process
	 * terminates.
	 */
	private static final ExecutorService soundExecutor = Executors.newSingleThreadExecutor();

	/** How long {@link #awaitQueuedPlayback} waits: a generous bound, as a queued playback only starts a player and a vibration. */
	private static final long QUEUE_WAIT_SECONDS = 5;

	private AlertSounds() {
		// Utility class - prevent instantiation
	}

	/**
	 * Play the alert sound (and optionally vibrate) while the phone is in silent mode or Do Not Disturb, which keep the notification channel quiet. In normal
	 * ringer mode the channel plays its own sound, so this does nothing.
	 * <p>
	 * Callers decide whether this alert may sound now: that quiet hours allow it, and that it may play through silent mode and Do Not Disturb (#448).
	 *
	 * @param context   The application context
	 * @param sound     The alarm sound, which may be Silent
	 * @param vibration The pattern to vibrate with, or null when the user turned vibration off
	 */
	static void playAlarm(Context context, SoundPick sound, VibrationPattern vibration) {
		final Uri soundUri = sound.uri();
		final AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
		if (isNull(audioManager)) {
			return;
		}

		final boolean isNotNormalRingerMode = audioManager.getRingerMode() != AudioManager.RINGER_MODE_NORMAL || isInDoNotDisturbMode(context);

		if (isNotNormalRingerMode) {
			soundExecutor.execute(() -> {
				// A "Silent" pick still buzzes if the user asked for vibration, which is how the channel behaves too:
				// setSound(null, …) alongside enableVibration(true). Silent is a choice about the sound, not about the alert.
				if (nonNull(soundUri)) {
					SystemService.playSound(context, soundUri);
				}
				if (nonNull(vibration)) {
					SystemService.vibratePhone(context, vibration);
				}
			});
		}
	}

	/**
	 * Wait until every playback queued so far has run, so a test can see what an alert did. The executor runs one task at a time and in order, so an empty task
	 * queued now finishes only after them.
	 *
	 * @throws ExecutionException   never in practice, as the empty task cannot fail
	 * @throws InterruptedException when the waiting thread is interrupted
	 * @throws TimeoutException     when the queue has not drained within {@link #QUEUE_WAIT_SECONDS}
	 */
	@VisibleForTesting
	static void awaitQueuedPlayback() throws ExecutionException, InterruptedException, TimeoutException {
		soundExecutor.submit(() -> { }).get(QUEUE_WAIT_SECONDS, TimeUnit.SECONDS);
	}

	/**
	 * Whether the device is in any Do Not Disturb mode (priority-only, alarms-only or total silence).
	 * <p>
	 * Uses the public {@link NotificationManager#getCurrentInterruptionFilter()} instead of the undocumented {@code Settings.Global "zen_mode"} (issue #167).
	 * Any filter other than {@code INTERRUPTION_FILTER_ALL} counts as "silenced": priority-only, alarms-only and total silence all suppress the app's alerts,
	 * so an alert allowed to sound through silent mode and DND should still sound — a broader, more correct reading than the old priority-only check.
	 * {@code UNKNOWN} (and a null service) mean "can't tell", so they are treated as not-DND, leaving the alert on its normal path.
	 *
	 * @param context The application context
	 * @return true if the device is in any DND mode
	 */
	private static boolean isInDoNotDisturbMode(Context context) {
		final NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
		if (isNull(manager)) {
			return false;
		}
		final int filter = manager.getCurrentInterruptionFilter();
		return filter != NotificationManager.INTERRUPTION_FILTER_ALL
				&& filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
	}
}
