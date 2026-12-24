package com.almothafar.simplebatterynotifier.ui;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.widget.Toolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.BatteryDO;
import com.almothafar.simplebatterynotifier.model.BatteryHealthGrade;
import com.almothafar.simplebatterynotifier.receiver.BatteryLevelReceiver;
import com.almothafar.simplebatterynotifier.service.BatteryCapacityTracker;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.service.BatteryTemperatureTracker;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.almothafar.simplebatterynotifier.ui.widget.MinMaxRangeView;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.BatteryPercentFormatter;
import com.almothafar.simplebatterynotifier.util.TemperatureUtils;

import static java.util.Objects.isNull;

/**
 * Activity displaying battery health insights including charge cycles and estimated health.
 */
public class BatteryInsightsActivity extends BaseActivity {

	/** How long the screen is left alone before Google's review card may come up over it (#172), so the figures the user came for get read first. */
	private static final long REVIEW_DELAY_MS = 3_000;

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable reviewTask = this::askForReviewInAGoodMoment;

	private TextView healthPercentageText;
	private TextView healthStatusText;
	private TextView healthBasisText;
	private ImageView healthWarningIcon;
	private TextView chargeCyclesText;
	private TextView daysInUseText;
	private TextView healthDescriptionText;
	private TextView designCapacityText;
	private ImageView healthMeasuredInfoIcon;
	private TextView measuredCapacityText;
	private MinMaxRangeView measuredCapacityRange;
	private MinMaxRangeView temperatureRange;

	// The health figure on screen, kept for the review ask (#172): the grade, and whether the app trusts the reading behind it.
	private BatteryHealthGrade shownGrade;
	private boolean readingTrusted;

	@Override
	protected void onCreate(final Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		setContentView(R.layout.activity_battery_insights);

		// Set up the Toolbar with back button
		final Toolbar toolbar = findViewById(R.id.toolbar);
		setupToolbar(toolbar, true);

		// Keep the scrollable content (down to the developer signature) clear of the system
		// navigation bar. Android 15+ (targetSdk 35+) enforces edge-to-edge and no longer insets
		// content above the nav bar, so without this the footer draws underneath it (#102).
		applyBottomSystemBarInset(findViewById(R.id.insightsScrollContent));

		// Initialize views
		healthPercentageText = findViewById(R.id.healthPercentageText);
		healthStatusText = findViewById(R.id.healthStatusText);
		healthBasisText = findViewById(R.id.healthBasisText);
		healthWarningIcon = findViewById(R.id.healthWarningIcon);
		chargeCyclesText = findViewById(R.id.chargeCyclesText);
		daysInUseText = findViewById(R.id.daysInUseText);
		healthDescriptionText = findViewById(R.id.healthDescriptionText);
		designCapacityText = findViewById(R.id.designCapacityText);
		healthMeasuredInfoIcon = findViewById(R.id.healthMeasuredInfoIcon);
		measuredCapacityText = findViewById(R.id.measuredCapacityText);
		measuredCapacityRange = findViewById(R.id.measuredCapacityRange);
		temperatureRange = findViewById(R.id.temperatureRange);

		// Tap the warning icon (shown only when the reading can't be trusted, #94) to explain why
		healthWarningIcon.setOnClickListener(v -> showUnreliableReadingDialog());

		// Tap the info icon (shown only when health is measured, #116) to explain the averaging
		healthMeasuredInfoIcon.setOnClickListener(v -> showMeasuredHealthInfoDialog());

		// Tap the design-capacity card to set/edit the rated capacity
		findViewById(R.id.designCapacityCard).setOnClickListener(v -> DesignCapacityDialog.show(this, this::updateHealthData));

		// Add debug menu (long-press on health percentage)
		setupDebugMenu();

		// Load and display battery health data
		updateHealthData();
	}

	@Override
	protected void onResume() {
		super.onResume();
		// Refresh data when returning to the activity
		updateHealthData();
		handler.postDelayed(reviewTask, REVIEW_DELAY_MS);
	}

	@Override
	protected void onPause() {
		super.onPause();
		handler.removeCallbacks(reviewTask);
	}

	/**
	 * Ask for a review on Google Play if this is a good moment for it (#172); {@link ReviewMoment} says what makes one.
	 */
	private void askForReviewInAGoodMoment() {
		final BatteryDO batteryDO = SystemService.getBatteryInfo(this);
		if (isNull(batteryDO)) {
			// Without a level there is no telling whether the battery is low, so this visit goes without.
			return;
		}
		final ReviewMoment moment = new ReviewMoment(
				shownGrade,
				readingTrusted,
				batteryDO.getBatteryPercentageInt(),
				AppPrefs.warningLevel(this),
				BatteryLevelReceiver.isTemperatureAlertOn(this),
				BatteryHealthTracker.getDaysSinceFirstUse(this),
				AppPrefs.reviewAskedAt(this));
		if (moment.isGood(System.currentTimeMillis())) {
			ReviewCard.show(this);
		}
	}

	/**
	 * Updates all health data displays with current values from BatteryHealthTracker.
	 */
	private void updateHealthData() {
		// One sticky read per refresh (#161): every cycle- and capacity-derived figure below is computed
		// from these values. The capacity figure prefers the STABLE learned average (#116) so both the
		// health % and the shown capacity stay steady across refreshes; it falls back to this tick's
		// estimate while the learner warms up (or on untrusted-counter devices, where it never forms).
		final int osCycles = SystemService.getChargeCycleCount(this);
		final int cycles = BatteryHealthTracker.getEffectiveCycleCount(this, osCycles);
		final BatteryCapacityTracker.CapacitySummary capacity = BatteryCapacityTracker.getCapacitySummary(this);
		final int capacityMah = BatteryCapacityTracker.stableOrLiveCapacityMah(this, capacity);

		// Always show the resolved health figure (measured, else cycle-based).
		showResolvedHealth(cycles, BatteryHealthTracker.isCycleCountFromOs(osCycles), capacityMah);

		// When the device's charge counter can't be trusted (#94) the figure may be wrong: keep showing
		// it, but flag it with a tappable warning that explains why (and the failing-battery edge case).
		final boolean unreliable = BatteryHealthTracker.isBatteryReadingUnreliable(this, capacityMah);
		healthWarningIcon.setVisibility(unreliable ? View.VISIBLE : View.GONE);
		readingTrusted = !unreliable;

		// Averaged measured capacity with its min/max spread (#116).
		showMeasuredCapacity(capacity, unreliable);

		// Coldest/hottest reading since the battery last finished charging (#260).
		showTemperatureRange(BatteryTemperatureTracker.getRange(this));

		// Metrics and the design-capacity row are shown the same way in every state.
		chargeCyclesText.setText(String.valueOf(cycles));
		daysInUseText.setText(String.valueOf(BatteryHealthTracker.getDaysSinceFirstUse(this)));

		final int designCapacity = BatteryHealthTracker.getDesignCapacity(this);
		// Pass the number as a String so it renders in Western digits (0-9) in every locale (#96).
		designCapacityText.setText(designCapacity > 0
		                           ? getString(R.string.design_capacity_value, String.valueOf(designCapacity))
		                           : getString(R.string.set_design_capacity_action));
	}

	/**
	 * Shows the resolved health figure: the measured percentage (current capacity vs. user-entered
	 * design capacity) when available, otherwise the cycle-based estimate. See issue #32 / #7.
	 * Works entirely from the values the caller already read this refresh (#161).
	 *
	 * @param cycles       the effective charge cycle count for this refresh
	 * @param cyclesFromOs whether that count came from the OS (labels the basis honestly, #114)
	 * @param capacityMah  the current full capacity estimate in mAh (0 when unknown)
	 */
	private void showResolvedHealth(final int cycles, final boolean cyclesFromOs, final int capacityMah) {
		final int measuredHealth = BatteryHealthTracker.getMeasuredHealthPercentage(this, capacityMah);
		final boolean measured = measuredHealth >= 0;

		final int healthPercentage = measured
		                             ? measuredHealth
		                             : BatteryHealthTracker.estimatedHealthForCycles(cycles);
		final BatteryHealthGrade grade = measured
		                                 ? BatteryHealthTracker.gradeForPercentage(measuredHealth)
		                                 : BatteryHealthTracker.gradeForCycles(cycles);
		shownGrade = grade;

		// Update health percentage and color it based on grade. The formatter is the whole figure — it supplies the digits and the '%', and keeps the digits
		// Western in every locale (#96/#273). No string resource sits behind it: one did, and once the formatter owned the sign it had no text left but its own
		// placeholder, so getString was being asked to return its own argument.
		healthPercentageText.setText(BatteryPercentFormatter.formatWhole(healthPercentage));
		healthPercentageText.setTextColor(getHealthColor(grade));

		// Update health status text
		healthStatusText.setText(BatteryHealthTracker.labelResId(grade));
		healthStatusText.setTextColor(getHealthColor(grade));

		// Tell the user what the figure is based on. The cycle-based estimate distinguishes OS-reported
		// cycles (whole battery life) from cycles this app tracked since install, which understate real
		// wear on a phone older than the app (#114).
		final int basisRes = measured
		                     ? R.string.health_basis_measured
		                     : cyclesFromOs
		                       ? R.string.health_basis_estimated_os
		                       : R.string.health_basis_estimated_tracked;
		healthBasisText.setText(basisRes);
		// The averaging explainer only applies to the measured figure (#116); hide it for the estimate.
		healthMeasuredInfoIcon.setVisibility(measured ? View.VISIBLE : View.GONE);

		healthDescriptionText.setText(BatteryHealthTracker.describeHealthGrade(this, grade));
	}

	/**
	 * Shows the averaged measured capacity with its min/max spread (#116). The learner averages many
	 * spaced, trust-gated samples, so the figure is stable across refreshes instead of tracking the
	 * live counter. Before the average forms, shows "Unknown" when the counter can't be trusted on this
	 * device (#94) and "calculating" while a trusted device is still warming up.
	 *
	 * @param capacity   the learned capacity summary, or null when none has formed yet
	 * @param unreliable whether this device's charge-counter reading can't be trusted (#94)
	 */
	private void showMeasuredCapacity(BatteryCapacityTracker.CapacitySummary capacity, boolean unreliable) {
		if (isNull(capacity)) {
			measuredCapacityText.setText(unreliable ? R.string.unknown : R.string.battery_value_calculating);
			measuredCapacityRange.setVisibility(View.GONE);
			return;
		}
		// Pass the numbers as Strings so they render in Western digits (0-9) in every locale (#96).
		measuredCapacityText.setText(getString(R.string.design_capacity_value, String.valueOf(capacity.averageMah())));
		measuredCapacityRange.setRange(String.valueOf(capacity.minMah()), String.valueOf(capacity.maxMah()));
		measuredCapacityRange.setVisibility(View.VISIBLE);
	}

	/**
	 * Shows the coldest and hottest battery temperature seen since the battery last finished charging
	 * (#260), in the user's display unit. Both cells read "—" until the monitoring service has folded
	 * in its first usable reading — on a fresh install, or right after a completed charge reset the
	 * range.
	 *
	 * @param range the recorded temperature range, or null when nothing has been recorded yet
	 */
	private void showTemperatureRange(BatteryTemperatureTracker.TemperatureRange range) {
		if (isNull(range)) {
			temperatureRange.setPending();
			return;
		}
		temperatureRange.setRange(
				TemperatureUtils.format(this, range.minTenthsC()),
				TemperatureUtils.format(this, range.maxTenthsC()));
	}

	/**
	 * Explains that the measured health figure is derived from the battery's capacity averaged over
	 * many spaced readings, so it stays stable instead of tracking a single fluctuating sample (#116).
	 */
	private void showMeasuredHealthInfoDialog() {
		new MaterialAlertDialogBuilder(this)
				.setTitle(R.string.health_measured_info_dialog_title)
				.setMessage(R.string.health_measured_info_dialog_message)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	/**
	 * Explains why the battery reading may be unreliable on this device, including the possibility that
	 * the battery is genuinely wearing out (#94). Shares its wording with the home Capacity row.
	 */
	private void showUnreliableReadingDialog() {
		new MaterialAlertDialogBuilder(this)
				.setTitle(R.string.battery_reading_unreliable_dialog_title)
				.setMessage(R.string.battery_reading_unreliable_dialog_message)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	/**
	 * Gets the appropriate color for a battery wear grade.
	 *
	 * @param grade The battery wear grade
	 *
	 * @return Color integer for the grade
	 */
	private int getHealthColor(BatteryHealthGrade grade) {
		return switch (grade) {
			case EXCELLENT -> getColor(R.color.accent_teal); // Green
			case GOOD -> getColor(R.color.accent_blue); // Blue
			case FAIR -> getColor(R.color.battery_rate_warn); // Orange
			case POOR -> getColor(R.color.battery_rate_high); // Red
		};
	}

	/**
	 * Sets up the hidden debug menu (long-press on health percentage).
	 * <p>
	 * The long-press entry point is always registered: in release builds it surfaces only the
	 * read-only "Show Debug Info" dump (harmless, useful for diagnosing user reports), while the
	 * data-mutating actions are gated to debuggable builds by {@link #showDebugMenu}.
	 */
	private void setupDebugMenu() {
		healthPercentageText.setOnLongClickListener(v -> {
			showDebugMenu();
			return true;
		});
	}

	/**
	 * Shows the debug menu. Read-only "Show Debug Info" is always available; the data-mutating
	 * actions (inject/reset cycles) are only offered in debuggable builds, where a long-press can't
	 * let a normal user silently corrupt their tracked health data.
	 */
	private void showDebugMenu() {
		final boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;

		if (!debuggable) {
			// Release: read-only tracking dump only
			showDebugInfo();
			return;
		}

		// Debug-only strings: this block runs only in debuggable builds, so its literals are
		// deliberately left untranslated (no values-ar). Skip them in i18n sweeps (#165).
		final String[] options = {
				"Show Debug Info",
				"Add 50 Test Cycles",
				"Add 300 Test Cycles",
				"Add 600 Test Cycles",
				"Reset debug data",
				"Reset ALL (incl. real data)"
		};

		new MaterialAlertDialogBuilder(this)
				.setTitle("Battery Health Debug")
				.setItems(options, (dialog, which) -> {
					switch (which) {
						case 0 -> showDebugInfo();
						case 1 -> addTestCycles(50);
						case 2 -> addTestCycles(300);
						case 3 -> addTestCycles(600);
						case 4 -> resetDebugData();
						case 5 -> resetHealthData();
					}
				})
				.setNegativeButton("Cancel", null)
				.show();
	}

	/**
	 * Shows detailed debug information about tracking state.
	 */
	private void showDebugInfo() {
		final String debugInfo = BatteryHealthTracker.getDebugInfo(this);
		new MaterialAlertDialogBuilder(this)
				.setTitle("Tracking Debug Info")
				.setMessage(debugInfo)
				.setPositiveButton("OK", null)
				.show();
	}

	/**
	 * Adds test charge cycles and refreshes display.
	 */
	private void addTestCycles(final int cycles) {
		BatteryHealthTracker.addTestChargeCycles(this, cycles);
		updateHealthData();
		Toast.makeText(this, "Added " + cycles + " test cycles", Toast.LENGTH_SHORT).show();
	}

	/**
	 * Clears only the debug-injected cycles, leaving the first-use date and real cycles intact.
	 */
	private void resetDebugData() {
		BatteryHealthTracker.resetDebugData(this);
		updateHealthData();
		Toast.makeText(this, "Debug data cleared", Toast.LENGTH_SHORT).show();
	}

	/**
	 * Resets all health tracking data, including the first-use date and real charge cycles.
	 */
	private void resetHealthData() {
		// Reached only from the debuggable-only debug menu, so these literals are deliberately
		// left untranslated (no values-ar). Skip them in i18n sweeps (#165).
		new MaterialAlertDialogBuilder(this)
				.setTitle("Reset ALL health data?")
				.setMessage("This deletes ALL tracked battery health data, including the first-use date "
						+ "and real charge cycles. Are you sure?")
				.setPositiveButton("Reset", (dialog, which) -> {
					BatteryHealthTracker.resetHealthData(this);
					updateHealthData();
					Toast.makeText(this, "All health data reset", Toast.LENGTH_SHORT).show();
				})
				.setNegativeButton("Cancel", null)
				.show();
	}
}
