package com.almothafar.simplebatterynotifier.ui;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;
import com.almothafar.simplebatterynotifier.ui.fragment.BatteryDetailsFragment;
import com.almothafar.simplebatterynotifier.ui.preference.BatteryRangeSliderHelper;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.RangeSlider;
import com.google.android.material.snackbar.Snackbar;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentManager;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.BatteryDO;
import com.almothafar.simplebatterynotifier.model.LevelThresholds;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.service.BatteryRateTracker;
import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.service.PowerConnectionService;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.almothafar.simplebatterynotifier.ui.widget.HorseshoeProgressBar;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.BatteryPercentFormatter;

import java.util.List;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * Main activity displaying battery status with circular progress bar
 */
public class MainActivity extends BaseActivity {

	private static final String TAG = "MainActivity";
	private static final long UPDATER_DELAY = 300;
	// Gauge refresh cadence. 1 s (not 3) so the live percentage — including the synthesized sub-percent
	// decimals — tracks fast charge/discharge closely instead of lurching between updates. This loop
	// runs only while the screen is foreground (started onPostResume, stopped onPause), so it adds no
	// background or notification cost.
	private static final long UPDATER_PERIOD = 1000;

	/**
	 * How long the "no longer following the system" offer stays on screen, in milliseconds (#333).
	 * <p>
	 * Deliberately not {@code Snackbar.LENGTH_LONG}, which is 2750 ms in Material 1.14 and which on-device testing found gone before a two-line bar could be
	 * read (#302). {@code SnackbarManager.scheduleTimeoutLocked} passes any positive duration straight to {@code Handler.sendMessageDelayed} with no clamping,
	 * so this value is simply the one used. Seven seconds suits one short line, and the bar is the only route back to the system theme that does not go through
	 * Settings, shown exactly once per departure.
	 */
	private static final int THEME_HINT_DURATION_MS = 7_000;

	/** Google Play's own app, so the Play page opens there rather than in a browser. */
	private static final String PLAY_STORE_PACKAGE = "com.android.vending";

	private static final String STATE_PERMISSION_PENDING = "notificationPermissionPending";
	private static final String STATE_BAR_OWED_ON_RETURN = "permissionBarOwedOnReturn";

	// Use Handler(Looper) constructor - Handler() deprecated to prevent null Looper
	private final Handler handler = new Handler(Looper.getMainLooper());

	private int batteryPercentage;
	private String batteryPercentageText;
	private String subTitle;
	private BatteryDO batteryDO;
	// Glides the displayed percentage between the device's infrequent counter updates (#217); a no-op
	// on devices without genuine sub-percent data or a trustworthy rate. Bound to this activity, since
	// it only smooths the on-screen gauge.
	private final GaugeValueSmoother gaugeSmoother = new GaugeValueSmoother();
	// Whether the ring has already swept up from empty for this instance (#339). The sweep is an opening flourish, so it belongs to a cold start and to
	// nothing else: a recreate seeds this true, and the first call latches it, which keeps it off the trip back from Settings.
	private boolean gaugeIntroPlayed;
	private ActivityResultLauncher<Intent> settingsLauncher;
	private ActivityResultLauncher<String> notificationPermissionLauncher;
	// Whether the notification-permission question is on screen, its answer still to come. Kept across a recreate, since the answer goes to the new instance.
	private boolean notificationPermissionPending;
	// Whether the denial bar waits for the user to come back from the search the tip's Search how opened (#411). Kept across a recreate while they are away.
	private boolean permissionBarOwedOnReturn;

	// UI elements, looked up once in onCreate — the refresh loop runs every second, so per-tick
	// findViewById/findFragmentById traversals are pointless work (#161).
	private MaterialButton batteryInsightsButton;
	private RangeSlider thresholdSlider;
	private HorseshoeProgressBar batteryGauge;
	private BatteryDetailsFragment batteryDetailsFragment;

	// Self-reposting refresh loop, bound to the foreground lifecycle (started in onPostResume,
	// stopped in onPause) so it never stacks across resumes or keeps polling in the background.
	private final Runnable updateTask = new Runnable() {
		@Override
		public void run() {
			refreshBatteryUi();
			handler.postDelayed(this, UPDATER_PERIOD);
		}
	};

	/**
	 * Create the options menu
	 *
	 * @param menu The options menu
	 * @return True if menu was created successfully
	 */
	@Override
	public boolean onCreateOptionsMenu(final Menu menu) {
		getMenuInflater().inflate(R.menu.menu_main, menu);
		return true;
	}

	/**
	 * Handle options menu item selection
	 *
	 * @param item The selected menu item
	 * @return True if item was handled
	 */
	@Override
	public boolean onOptionsItemSelected(final MenuItem item) {
		final int id = item.getItemId();
		if (id == R.id.action_settings) {
			openSettings();
			return true;
		}
		if (id == R.id.action_feedback) {
			showFeedbackChooser();
			return true;
		}
		if (id == R.id.action_about) {
			AboutDialog.show(this);
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	/**
	 * Initialize the activity
	 *
	 * @param savedInstanceState Saved state bundle
	 */
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		// A recreate already had a level on screen a moment ago — rotation, or the theme toggle, which recreates through setDefaultNightMode. Replaying the
		// opening sweep there would show a number that is wrong on purpose, right where the user is looking (#339).
		gaugeIntroPlayed = nonNull(savedInstanceState);

		setContentView(R.layout.activity_main);

		// Set up the Toolbar
		final Toolbar toolbar = findViewById(R.id.toolbar);
		setupToolbar(toolbar);

		// Keep the bottom section (Insights button + developer signature) clear of the system
		// navigation bar. Android 15+ (targetSdk 35+) enforces edge-to-edge and no longer insets
		// content above the nav bar, so without this the signature draws underneath it (#102).
		applyBottomSystemBarInset(findViewById(R.id.homeBottomSection));

		// setStatusBarColor()/setNavigationBarColor() removed (deprecated in API 35).
		// Edge-to-edge is enforced by the platform on Android 15+; system-bar insets are handled
		// in BaseActivity. System bar colors should be set via themes (values/themes.xml).

		// Register activity result launcher for settings
		// Replaces deprecated startActivityForResult() - modern approach doesn't require result handling
		settingsLauncher = registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					// When returning from settings, refresh the UI with updated preferences
					initializeFirstValues();
				}
		);

		// Register notification permission launcher for Android 13+ (API 33+)
		notificationPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::onNotificationPermissionAnswered);
		getSupportFragmentManager().setFragmentResultListener(KeepMonitoringDialog.TIP_CLOSED, this, (key, result) -> onFirstLaunchTipClosed(result));

		// Asked on a fresh start only, not on a recreate (a rotation, the theme toggle). Asking there would put the question over a popup the recreate just
		// restored. And a question still on screen from before the recreate answers to this instance anyway: asking twice makes Android cancel the second
		// request at once, which arrives as a denial while the first still waits for the user.
		notificationPermissionPending = nonNull(savedInstanceState) && savedInstanceState.getBoolean(STATE_PERMISSION_PENDING);
		permissionBarOwedOnReturn = nonNull(savedInstanceState) && savedInstanceState.getBoolean(STATE_BAR_OWED_ON_RETURN);
		if (isNull(savedInstanceState)) {
			requestNotificationPermissionIfNeeded();
		}

		// Initialize UI elements
		batteryInsightsButton = findViewById(R.id.batteryInsightsButton);
		batteryGauge = findViewById(R.id.batteryPercentage);
		// The details fragment is declared in the layout, so it exists for the activity's lifetime.
		batteryDetailsFragment = (BatteryDetailsFragment) getSupportFragmentManager().findFragmentById(R.id.detailsFragmentLayout);

		// Set up button click listeners
		batteryInsightsButton.setOnClickListener(v -> openBatteryInsights());

		// Info affordance in the gauge corner: explains that the live percentage is smoothed/estimated
		// between the phone's less-frequent real readings, so users know why it can differ from the
		// system percentage (#217).
		final ImageButton gaugeInfoButton = findViewById(R.id.gaugeInfoButton);
		gaugeInfoButton.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
				.setTitle(R.string.gauge_info_title)
				.setMessage(R.string.gauge_info_message)
				.setPositiveButton(android.R.string.ok, null)
				.show());

		setupThemeToggle();

		// Wire the in-fly critical/warning threshold slider (portrait home screen).
		setupThresholdSlider();

		// Best-effort: auto-fill the battery design capacity from the device on first run, so the
		// measured health/capacity works without the user having to look up and type it in (#104).
		// No-op on devices where the kernel node isn't readable — manual entry still applies there.
		BatteryHealthTracker.autoDetectDesignCapacityIfUnset(this);

		// Checked before monitoring is started below and before this launch is recorded, so both answers describe the time before this launch (#410).
		showMonitoringWasOffPopupIfNeeded();
		AppPrefs.setAppOpened(this);
		showFirstLaunchTipIfOwed();

		// Start the power connection service as a foreground service so monitoring
		// survives the app being closed (required on Android 8+).
		ContextCompat.startForegroundService(this, new Intent(this, PowerConnectionService.class));

		showThemeLeftSystemHintIfNeeded();
	}

	/**
	 * Called when activity is resumed
	 */
	@Override
	protected void onPostResume() {
		super.onPostResume();

		initializeFirstValues();

		startUpdateTimer();

		// Back from the search the tip's Search how opened: the denial bar held for this moment can be read now (#411).
		if (permissionBarOwedOnReturn) {
			permissionBarOwedOnReturn = false;
			showPermissionDeniedSnackbarIfDenied();
		}

		// Resume the motion paused in onPause(); restarts only what the battery state still
		// warrants (charging/discharging wave, full pulse, or critical breathing).
		batteryGauge.resumeAnimations();
	}

	/**
	 * Stop the refresh loop and pause the decorative pulse while the activity is not in the
	 * foreground, so neither keeps running (and draining the battery) in the background.
	 */
	@Override
	protected void onPause() {
		super.onPause();
		stopUpdateTimer();

		// Motion is only auto-stopped when the view is destroyed (onDetachedFromWindow),
		// not on backgrounding, so pause it here for the same reason we stop the timer.
		batteryGauge.pauseAnimations();
	}

	/**
	 * Clean up resources when activity is destroyed
	 */
	@Override
	protected void onDestroy() {
		super.onDestroy();
		stopUpdateTimer();
	}

	/**
	 * Keep what a recreate cannot work out again: whether the permission question is still on screen, and whether the denial bar waits for the user to come
	 * back from Search how.
	 *
	 * @param outState the bundle the next instance is created with
	 */
	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putBoolean(STATE_PERMISSION_PENDING, notificationPermissionPending);
		outState.putBoolean(STATE_BAR_OWED_ON_RETURN, permissionBarOwedOnReturn);
	}

	/**
	 * Fill battery information from system
	 * Updates batteryDO, batteryPercentage, and subTitle fields
	 */
	protected void fillBatteryInfo() {
		batteryDO = SystemService.getBatteryInfo(this);

		// CRITICAL: Check for null batteryDO
		if (isNull(batteryDO)) {
			Log.w(TAG, "Unable to retrieve battery information");
			batteryPercentage = 0;
			batteryPercentageText = BatteryPercentFormatter.formatLive(null);
			subTitle = getResources().getString(R.string.unknown);
			return;
		}

		batteryPercentage = batteryDO.getBatteryPercentageInt();
		// Two decimals when the device genuinely resolves below one percent, whole otherwise (#158),
		// smoothed between the device's infrequent counter updates when a rate is available (#217).
		batteryPercentageText = smoothedPercentageText(batteryDO);
		subTitle = SystemService.getStatusLabel(this, batteryDO.getStatus());
	}

	/**
	 * The gauge percentage text: the whole percent on devices without genuine sub-percent data, else
	 * the two-decimal value glided between the device's infrequent counter updates from the current
	 * charge/drain rate ({@link GaugeValueSmoother}, #217). When no trustworthy rate is available the
	 * smoother passes the measured value through unchanged.
	 *
	 * @param batteryDO the current snapshot (non-null)
	 *
	 * @return the formatted percentage text for the gauge
	 */
	private String smoothedPercentageText(final BatteryDO batteryDO) {
		if (!batteryDO.hasPrecisePercentage()) {
			gaugeSmoother.reset();
			return BatteryPercentFormatter.formatLive(batteryDO);
		}
		final BatteryRateTracker.BatteryRate rate = BatteryRateTracker.getRate(this, batteryDO);
		final float shown = gaugeSmoother.displayValue(
				batteryDO.getPrecisePercentage(), rate.hasRate(), rate.percentPerHour(), rate.charging(), System.currentTimeMillis());
		return BatteryPercentFormatter.formatPrecise(shown);
	}

	/**
	 * Start the periodic battery refresh loop.
	 * <p>
	 * Removes any pending run first so repeated resume cycles can't stack multiple loops.
	 */
	private void startUpdateTimer() {
		handler.removeCallbacks(updateTask);
		handler.postDelayed(updateTask, UPDATER_DELAY);
	}

	/**
	 * Stop the periodic battery refresh loop and drop any pending run.
	 */
	private void stopUpdateTimer() {
		handler.removeCallbacks(updateTask);
	}

	/**
	 * Refresh the battery UI (circular gauge + details fragment) with the latest reading.
	 * Runs on the main thread via {@link #handler}.
	 */
	private void refreshBatteryUi() {
		fillBatteryInfo();

		// Stand off while the opening sweep is running. The first run of this loop lands at UPDATER_DELAY (300 ms) and the sweep lasts LEVEL_ANIMATION_MS
		// (1000 ms), so exactly one tick falls inside it — long enough to throw the ring to the final level for a frame before the animation drags it back to
		// where it had climbed to. The sweep keeps the text in step itself, through the per-step callback in initializeFirstValues.
		//
		// Not covered by a test, and not coverable by one here: Robolectric runs a ValueAnimator to completion on the first idle of any length, so the gauge
		// is only ever seen un-started or finished and the overlap this guards has no moment to happen in. Device-verified instead.
		if (!batteryGauge.isAnimatingLevel()) {
			showGaugeReading();
		}

		// Drive the gauge motion: charging wave, full-on-charger idle pulse, or discharge wave.
		if (nonNull(batteryDO)) {
			batteryGauge.setFlow(flowOf(batteryDO.getStatus()));
		}

		if (nonNull(batteryDetailsFragment) && nonNull(batteryDO)) {
			batteryDetailsFragment.updateBatteryDetails(batteryDO);
		}
	}

	/**
	 * Map the OS battery status onto the gauge's three flow states: charging fills (wave forward),
	 * full-on-charger idles with a periodic pulse, anything else counts as draining.
	 */
	private static HorseshoeProgressBar.Flow flowOf(final int batteryStatus) {
		switch (batteryStatus) {
			case BatteryManager.BATTERY_STATUS_CHARGING:
				return HorseshoeProgressBar.Flow.FILLING;
			case BatteryManager.BATTERY_STATUS_FULL:
				return HorseshoeProgressBar.Flow.FULL;
			default:
				return HorseshoeProgressBar.Flow.DRAINING;
		}
	}

	/**
	 * Put the current battery reading on the gauge, sweeping up to it on a cold start and landing on it directly every other time.
	 * <p>
	 * Two callers, and between them this runs far more often than "first values" suggests: {@link #onPostResume()}, so every return to the screen — from
	 * Insights, from the background, from the lock screen — as well as every rotation and every theme flip, since both recreate the activity; and the
	 * settings launcher's result callback, for the thresholds that may have changed while the user was in there.
	 * <p>
	 * The sweep is an opening flourish and belongs to the first of those only. Replayed on any of the rest it spends a second showing a level the app already
	 * knows is wrong (#339), so it is spent once per cold-started instance. Live updates never animate either — {@link #refreshBatteryUi()} has always set the
	 * level outright.
	 */
	private void initializeFirstValues() {
		fillBatteryInfo();

		final LevelThresholds levels = AppPrefs.batteryLevels(this);
		batteryGauge.setThresholds(levels.critical(), levels.warning());

		// Keep the in-fly slider in sync with values that may have changed in Settings.
		syncThresholdSlider();

		if (gaugeIntroPlayed) {
			showGaugeReading();
			return;
		}
		gaugeIntroPlayed = true;

		// The ring still animates whole levels; only the final title carries the decimals (#158).
		// Intermediate steps count up in whole percent, then the last step lands on the precise text.
		batteryGauge.animateLevelTo(batteryPercentage, progress -> {
			batteryGauge.setTitle(progress >= batteryPercentage ? batteryPercentageText : BatteryPercentFormatter.formatWhole(progress));
			batteryGauge.setStatusText(subTitle);
		});
	}

	/** Write the current reading — level, percentage and status — straight onto the gauge, with no animation. This is the state the opening sweep ends on. */
	private void showGaugeReading() {
		batteryGauge.setLevel(batteryPercentage);
		batteryGauge.setTitle(batteryPercentageText);
		batteryGauge.setStatusText(subTitle);
	}

	/**
	 * Wire the in-fly critical/warning threshold slider on the home screen.
	 * <p>
	 * The control is portrait-only (absent from the landscape layout), so this no-ops when the
	 * slider isn't present. Captions update live while dragging; the new values are persisted to the
	 * same preference keys Settings uses — and the gauge refreshed — only when the drag ends.
	 */
	private void setupThresholdSlider() {
		thresholdSlider = findViewById(R.id.thresholdSlider);
		if (isNull(thresholdSlider)) {
			return;
		}
		BatteryRangeSliderHelper.configure(thresholdSlider,
				BatteryRangeSliderHelper.LEVEL_FROM,
				BatteryRangeSliderHelper.LEVEL_TO,
				BatteryRangeSliderHelper.MIN_SEPARATION);

		final TextView criticalCaption = findViewById(R.id.thresholdCriticalCaption);
		final TextView warningCaption = findViewById(R.id.thresholdWarningCaption);

		thresholdSlider.addOnChangeListener((slider, value, fromUser) -> {
			final List<Float> values = slider.getValues();
			final LevelThresholds levels = new LevelThresholds(Math.round(values.get(0)), Math.round(values.get(1)));
			BatteryRangeSliderHelper.applyCaptions(this, criticalCaption, warningCaption, levels);
		});

		thresholdSlider.addOnSliderTouchListener(new RangeSlider.OnSliderTouchListener() {
			@Override
			public void onStartTrackingTouch(@NonNull final RangeSlider slider) {
				// No-op: applied on release.
			}

			@Override
			public void onStopTrackingTouch(@NonNull final RangeSlider slider) {
				final List<Float> values = slider.getValues();
				final LevelThresholds levels = new LevelThresholds(Math.round(values.get(0)), Math.round(values.get(1)));

				AppPrefs.setBatteryLevels(MainActivity.this, levels);

				batteryGauge.setThresholds(levels.critical(), levels.warning());
			}
		});

		syncThresholdSlider();
	}

	/**
	 * Load the persisted critical/warning levels onto the in-fly slider and captions, clamping into
	 * the slider's bounds so values set elsewhere (e.g. Settings) are always displayable.
	 */
	private void syncThresholdSlider() {
		if (isNull(thresholdSlider)) {
			return;
		}
		final LevelThresholds pair = BatteryRangeSliderHelper.clampPair(AppPrefs.batteryLevels(this),
				BatteryRangeSliderHelper.LEVEL_FROM, BatteryRangeSliderHelper.LEVEL_TO,
				BatteryRangeSliderHelper.MIN_SEPARATION);

		thresholdSlider.setValues((float) pair.critical(), (float) pair.warning());
		BatteryRangeSliderHelper.applyCaptions(this, findViewById(R.id.thresholdCriticalCaption), findViewById(R.id.thresholdWarningCaption), pair);
	}

	/**
	 * Request notification permission if needed (Android 13+), and note that the question is on screen until its answer comes back.
	 */
	private void requestNotificationPermissionIfNeeded() {
		// The version check repeats the helper's own: lint wants one beside the permission's name, which exists only from Android 13.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && NotificationService.lacksNotificationPermission(this)) {
			Log.d(TAG, "Requesting notification permission");
			notificationPermissionPending = true;
			notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
		}
	}

	/**
	 * Act on the answer to the notification-permission question, then show the first-launch tip if it was waiting for that answer (#411).
	 * <p>
	 * When the tip goes up, a denial's bar waits until the tip closes, and {@link #onFirstLaunchTipClosed(Bundle)} brings it then: shown now, it would run out
	 * its time unread beneath the tip.
	 *
	 * @param granted whether the user allowed notifications
	 */
	private void onNotificationPermissionAnswered(boolean granted) {
		notificationPermissionPending = false;
		if (granted) {
			Log.d(TAG, "Notification permission granted");
			Toast.makeText(this, R.string.notifications_enabled_toast, Toast.LENGTH_SHORT).show();
		} else {
			Log.w(TAG, "Notification permission denied");
		}

		final boolean tipShown = showFirstLaunchTipIfOwed();
		if (!granted && !tipShown) {
			showPermissionDeniedSnackbar();
		}
	}

	/**
	 * Bring the denial bar the first-launch tip held back (#411). After Search how the user is in their search app, where the bar would run out its time
	 * unseen, so it waits for {@link #onPostResume()} to find them back.
	 *
	 * @param result the tip's closing report, carrying {@link KeepMonitoringDialog#LEFT_FOR_SEARCH}
	 */
	private void onFirstLaunchTipClosed(Bundle result) {
		if (result.getBoolean(KeepMonitoringDialog.LEFT_FOR_SEARCH)) {
			permissionBarOwedOnReturn = true;
		} else {
			showPermissionDeniedSnackbarIfDenied();
		}
	}

	/**
	 * Show the denial bar if notifications are still not allowed: the one the first-launch tip held back (#411), which by now the user may have answered in
	 * Settings.
	 */
	private void showPermissionDeniedSnackbarIfDenied() {
		if (NotificationService.lacksNotificationPermission(this)) {
			showPermissionDeniedSnackbar();
		}
	}

	/**
	 * Shows a Snackbar when permission is denied, with action to open notification settings
	 */
	private void showPermissionDeniedSnackbar() {
		showBar(Snackbar.make(findViewById(R.id.containerLayout), R.string.notifications_permission_rationale, Snackbar.LENGTH_LONG)
				.setAction(R.string.open_settings, v -> openNotificationSettings()));
	}

	/**
	 * Show a message bar, and hold on to it until the next one. Only one bar shows at a time, and {@code SnackbarManager} keeps one that waits for another to
	 * leave by a weak reference alone, so a garbage collection could take it before its turn, and it never came (#455).
	 * <p>
	 * Held as a tag on the layout's root view, not in a field: nothing reads it back, and R8 removes a field that is only written from the release build.
	 *
	 * @param bar the bar to show
	 */
	private void showBar(Snackbar bar) {
		findViewById(R.id.containerLayout).setTag(R.id.latest_message_bar, bar);
		bar.show();
	}

	/**
	 * Opens the app's notification settings page directly
	 */
	private void openNotificationSettings() {
		// minSdk is 26 (O), so the app notification settings screen is always available and the
		// pre-O fallback to the app details screen can never run.
		final Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
		intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());

		startActivity(intent);
	}

	/**
	 * Wire the gauge-corner theme toggle (#333).
	 * <p>
	 * Two states rather than the picker's three: a tap flips light and dark, and counts as an explicit choice, so it leaves "System default" behind. Getting
	 * back there is the snackbar's job — see {@link #showThemeLeftSystemHintIfNeeded()} — and the Settings picker's.
	 */
	private void setupThemeToggle() {
		final ImageButton themeButton = findViewById(R.id.gaugeThemeButton);

		updateThemeToggleFace(themeButton);
		themeButton.setOnClickListener(v -> flipTheme());
	}

	/**
	 * Put the face on the toggle that names where a tap goes, not where it already is. The screen itself is unmistakably light or dark, so a glyph repeating
	 * that says nothing; one naming the destination is what a button is normally read as. The description states both, for anyone who cannot see either.
	 * <p>
	 * The glyph is named here and only previewed in the layout ({@code tools:src}), because a real {@code android:src} would match one of the two states and
	 * make a test asserting that state pass whether this method ran or not. The description stays in the layout as well, since lint requires one and this
	 * build treats its warnings as errors — which is why the icon direction is the assertion worth trusting.
	 *
	 * @param themeButton the toggle in the gauge corner
	 */
	private void updateThemeToggleFace(ImageButton themeButton) {
		final boolean showingDark = showingDark();

		themeButton.setImageResource(showingDark ? R.drawable.ic_light_mode : R.drawable.ic_dark_mode);
		themeButton.setContentDescription(getString(showingDark ? R.string.gauge_theme_switch_to_light : R.string.gauge_theme_switch_to_dark));
	}

	/**
	 * Whether the app is rendering dark at this moment.
	 * <p>
	 * Read from this activity's configuration, not from the stored choice and not from the application context. The stored choice is {@code system} most of
	 * the time, which describes the rule and says nothing about the result; and AppCompat applies the night mode while it themes the <em>activity</em>, so an
	 * application context can still be reporting the un-nighted configuration. The Mate 10 Pro is where that would show: EMUI does not propagate night to the
	 * app config at all, and it was {@code setDefaultNightMode(FOLLOW_SYSTEM)} in #334 that made dark work there.
	 * <p>
	 * No test guards the choice of context, and none can: Robolectric hands the activity and the application the same {@code Resources}, so swapping this for
	 * {@code getApplicationContext()} keeps the whole suite green. Green tests are not evidence here — the device is.
	 *
	 * @return true when the current configuration is a night one
	 */
	private boolean showingDark() {
		return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
	}

	/**
	 * Flip to the opposite of what is on screen, recording the departure from the system theme when this is the tap that causes it.
	 * <p>
	 * The flag has to be written before the mode is applied: {@code setDefaultNightMode} recreates this activity, and everything not already in
	 * {@code SharedPreferences} goes with it.
	 */
	private void flipTheme() {
		final boolean leavingSystem = AppPrefs.THEME_SYSTEM.equals(AppPrefs.themeChoice(this));
		final String choice = AppPrefs.themeChoiceOpposite(showingDark());

		AppPrefs.setThemeChoice(this, choice);
		if (leavingSystem) {
			AppPrefs.setThemeLeftSystem(this, true);
		}

		AppCompatDelegate.setDefaultNightMode(AppPrefs.themeModeOf(choice));
	}

	/**
	 * Explain the outage when monitoring is found off as the app opens: the service has no screen of its own to say it was down (#410).
	 * <p>
	 * Nothing in the app turns monitoring off, so a service that is not running is always an outage, except on the first launch of a fresh install, when it has
	 * never run. A screen restored from saved state is asked too: the system can kill the process while the app sits in Recents, and coming back to it then
	 * reports the same outage a cold open would. A rotation or a theme change finds monitoring running, and a popup already up is restored with the fragments,
	 * so neither adds a second one.
	 */
	private void showMonitoringWasOffPopupIfNeeded() {
		final FragmentManager fragments = getSupportFragmentManager();
		if (PowerConnectionService.isRunning() || isFirstLaunch() || nonNull(fragments.findFragmentByTag(KeepMonitoringDialog.FRAGMENT_TAG))) {
			return;
		}
		KeepMonitoringDialog.outage().show(fragments, KeepMonitoringDialog.FRAGMENT_TAG);
	}

	/**
	 * Show how to keep monitoring running, once per fresh install, before any outage could happen (#411).
	 * <p>
	 * On Android 13+ it waits for the answer to the notification-permission question, so the two never stack. A popup already up can only be the outage one,
	 * restored after the system killed the app while the question was up. It carries the same advice, so the tip is spent on it rather than stacked over it.
	 *
	 * @return true when the tip went up
	 */
	private boolean showFirstLaunchTipIfOwed() {
		if (notificationPermissionPending || !isFirstLaunchTipOwed()) {
			return false;
		}
		AppPrefs.setFirstLaunchTipShown(this);
		final FragmentManager fragments = getSupportFragmentManager();
		if (nonNull(fragments.findFragmentByTag(KeepMonitoringDialog.FRAGMENT_TAG))) {
			return false;
		}
		KeepMonitoringDialog.firstLaunchTip().show(fragments, KeepMonitoringDialog.FRAGMENT_TAG);
		return true;
	}

	/**
	 * Whether the first-launch tip is still owed: a fresh install that has not shown it yet (#411).
	 * <p>
	 * Read from storage rather than from the first launch, so leaving while the permission question is up does not lose the tip. An install updated from an
	 * earlier version never owes it: its user had the app before, and {@link #showMonitoringWasOffPopupIfNeeded()} reports any outage.
	 *
	 * @return true until the tip has gone up on a fresh install
	 */
	private boolean isFirstLaunchTipOwed() {
		// The stored marker first: once the tip has gone up, every later launch stops there, without asking the package manager.
		return !AppPrefs.firstLaunchTipShown(this) && SystemService.isFreshInstall(this);
	}

	/**
	 * Whether this is the first launch of a fresh install, when monitoring has never run (#410).
	 * <p>
	 * An install updated from an earlier version counts as opened before even without the marker, because the versions before #410 never wrote it, and the
	 * outage that the very update shipping this causes on a Huawei phone would otherwise be the one left unreported.
	 *
	 * @return true when no launch has been recorded and no update has replaced the install
	 */
	private boolean isFirstLaunch() {
		return !AppPrefs.appOpenedBefore(this) && SystemService.isFreshInstall(this);
	}

	/**
	 * Offer the system theme back, once, on the launch that follows the tap which left it (#333).
	 * <p>
	 * Raised here rather than at the tap because {@code setDefaultNightMode} recreates the activity: a bar posted at tap time dies with the instance that
	 * posted it, so the new one collects the message from a flag instead.
	 * <p>
	 * The action says "Match my phone" rather than "Undo". Undo has no fixed meaning once a second tap has happened — previous state, or system? — and that
	 * ambiguity belongs to the word, not to the timing. A named destination stays true however the user got here.
	 * <p>
	 * The flag is cleared when the bar leaves the screen, not when it is put up, and only for the three ways it can leave with the user present: it timed
	 * out, they used the action, or they swiped it away. A rotation inside the window tears the bar down with the activity — Material reports that as
	 * {@code DISMISS_EVENT_MANUAL} — and clearing on show would spend the one-shot offer on a bar nobody had a chance to read.
	 */
	private void showThemeLeftSystemHintIfNeeded() {
		if (!AppPrefs.themeLeftSystem(this)) {
			return;
		}

		final int staying = showingDark() ? R.string.theme_staying_dark : R.string.theme_staying_light;
		final Snackbar offer = Snackbar.make(findViewById(R.id.containerLayout), staying, THEME_HINT_DURATION_MS);

		offer.setAction(R.string.theme_match_phone_action, v -> followSystemTheme());
		offer.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar bar, int event) {
				if (event == DISMISS_EVENT_TIMEOUT || event == DISMISS_EVENT_ACTION || event == DISMISS_EVENT_SWIPE) {
					AppPrefs.setThemeLeftSystem(MainActivity.this, false);
				}
			}
		});
		showBar(offer);
	}

	/**
	 * Hand the theme back to the system, from the snackbar the flip put up.
	 */
	private void followSystemTheme() {
		AppPrefs.setThemeChoice(this, AppPrefs.THEME_SYSTEM);
		AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
	}

	/**
	 * Open the settings activity
	 */
	private void openSettings() {
		final Intent intent = new Intent(this, SettingsActivity.class);
		// Use modern ActivityResultLauncher instead of deprecated startActivityForResult()
		settingsLauncher.launch(intent);
	}

	/**
	 * Open the battery insights activity
	 */
	private void openBatteryInsights() {
		final Intent intent = new Intent(this, BatteryInsightsActivity.class);
		startActivity(intent);
	}

	/**
	 * Show the feedback chooser: report on GitHub, email the developer, or rate on Google Play.
	 */
	private void showFeedbackChooser() {
		final CharSequence[] options = {
				getString(R.string.feedback_option_github),
				getString(R.string.feedback_option_email),
				getString(R.string.feedback_option_rate)
		};
		new MaterialAlertDialogBuilder(this)
				.setTitle(R.string.feedback_dialog_title)
				.setItems(options, (dialog, which) -> {
					switch (which) {
						case 0 -> openInBrowser(Uri.parse(getString(R.string.feedback_github_url)));
						case 1 -> emailDeveloper();
						default -> openPlayPage();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	/**
	 * Open the app's page on Google Play, in the Play app or else in a browser (#172). The page and not the review card: Google limits how often the card
	 * shows, so a menu item that asked for it could do nothing.
	 */
	private void openPlayPage() {
		final Uri page = Uri.parse(getString(R.string.play_store_url));
		try {
			startActivity(new Intent(Intent.ACTION_VIEW, page).setPackage(PLAY_STORE_PACKAGE));
		} catch (ActivityNotFoundException e) {
			Log.i(TAG, "No Google Play app, so the page opens in a browser");
			openInBrowser(page);
		}
	}

	/**
	 * Open a web page in the browser.
	 *
	 * @param page the page's address
	 */
	private void openInBrowser(Uri page) {
		try {
			startActivity(new Intent(Intent.ACTION_VIEW, page));
		} catch (ActivityNotFoundException e) {
			Toast.makeText(this, R.string.no_browser_found, Toast.LENGTH_SHORT).show();
		}
	}

	/**
	 * Open the mail app to the developer with a prefilled subject and a device-info block.
	 */
	private void emailDeveloper() {
		final Intent intent = new Intent(Intent.ACTION_SENDTO,
				Uri.fromParts("mailto", getString(R.string.feedback_support_email), null));
		intent.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.feedback_email_subject, AboutDialog.appVersionName(this)));
		intent.putExtra(Intent.EXTRA_TEXT, deviceInfoBlock());
		try {
			startActivity(intent);
		} catch (ActivityNotFoundException e) {
			Toast.makeText(this, R.string.no_email_app, Toast.LENGTH_SHORT).show();
		}
	}

	/**
	 * A short diagnostic block appended to a feedback email so reports carry the essentials.
	 */
	private String deviceInfoBlock() {
		// SoC included so every bug report carries the chipset — the reporting quirks are chipset-correlated
		// (#168). Shown even when the table hides it: "unknown" is itself signal in a report.
		final String soc = SystemService.socLabel();
		return "\n\n---\n"
				+ "App: " + AboutDialog.appVersionName(this) + "\n"
				+ "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
				+ "SoC: " + (nonNull(soc) ? soc : Build.UNKNOWN) + "\n"
				+ "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
	}
}
