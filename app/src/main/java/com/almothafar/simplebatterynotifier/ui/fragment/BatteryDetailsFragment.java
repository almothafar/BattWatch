package com.almothafar.simplebatterynotifier.ui.fragment;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.TypefaceSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.BatteryDO;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.service.BatteryRateTracker;
import com.almothafar.simplebatterynotifier.service.ScreenDrainTracker;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.almothafar.simplebatterynotifier.ui.DesignCapacityDialog;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.GeneralHelper;
import com.almothafar.simplebatterynotifier.util.TemperatureUtils;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

/**
 * Fragment displaying detailed battery information in a table layout
 */
public class BatteryDetailsFragment extends Fragment {

	private static final String TAG = "BatteryDetailsFragment";

	// Scroll hint (#75): a one-time bob showing the details table scrolls. All tunable.
	private static final long SCROLL_HINT_DELAY_MS = 1300L;   // wait before the first bob
	private static final long SCROLL_HINT_BOB_MS = 2300L;     // duration of one down+up bob
	private static final int SCROLL_HINT_BOB_COUNT = 2;       // how many bobs
	private static final int SCROLL_HINT_REVEAL_DP = 96;      // max peek distance

	// #173: the avg line under the Current value renders at this fraction of the cell's text size.
	private static final float AVG_LINE_SIZE_RATIO = 0.8f;

	// #216: worded placeholder hints ("calculating", "tap to set") render at this fraction of the value size, in a colour of their own (#417), so they read
	// as transient state rather than data. The label colour they used before is darker than the values in light mode, which made the rows without a
	// number the ones that stood out.
	private static final float HINT_SIZE_RATIO = 0.8f;

	// #417: a ready value renders in the medium weight, so a reading leads over its label and over a row still waiting; labels, the avg line, worded
	// hints and the capacity's "Unknown" stay regular. Family names rather than a numeric weight, which the platform only takes from API 28.
	private static final String VALUE_FONT_FAMILY = "sans-serif-medium";
	private static final String REGULAR_FONT_FAMILY = "sans-serif";

	// #417: a value that arrives while the table is open starts in the accent teal and settles into its own colour over this long.
	private static final long ARRIVAL_FADE_MS = 1000L;

	// The value TextView is the third cell of every row (label, separator, value).
	private static final int VALUE_CELL_INDEX = 2;

	private BatteryDO batteryDO;
	private Map<String, CharSequence> valuesMap;
	private View viewRef;

	// The rows currently in the table, keyed by label (#161): each refresh updates the value cells in
	// place and only adds/removes rows whose keys changed, instead of rebuilding the whole table —
	// which lost accessibility focus every 3 s and churned allocations. Rebuilt with the view.
	private final Map<String, TableRow> rowViews = new LinkedHashMap<>();
	private TableLayout tableLayout;
	private int cellPadding;
	private int cellPaddingTop;

	// #94: when this device's charge counter can't be trusted, the Capacity row shows "Unknown" with a
	// tappable amber-warning icon instead of a misleading mAh figure. Computed in fillBatteryInfo, applied
	// by the row binder to just the capacity row.
	private boolean capacityUnreliable;
	private String capacityLabel;

	// #437: with no design capacity entered, the row's "tap to set" hint opens the design-capacity dialog right here. Computed in fillBatteryInfo like the
	// capacity pair above, applied by the row binder to just that row.
	private boolean designCapacityUnset;
	private String designCapacityLabel;

	// Per-label value-cell decorations for this refresh, applied by the row binder (#161/#188). Keyed by
	// the row's current label (unique per row), so a row can be re-bound in place while its decoration
	// still tracks its live state.
	//   - valueColorByLabel: the drain-rate colour, amber near the user's limit / red at-or-above it while
	//     discharging (#108); absent = the default value colour.
	//   - infoByLabel: the rate/time/current rows stay present even when their value isn't ready yet
	//     (#188); such a row shows a placeholder — a small worded hint ("calculating") or the
	//     "—" dash when genuinely unavailable (#216) — plus a tappable info icon, and this maps the label
	//     to its {dialogTitleRes, dialogMessageRes}. The time remaining keeps its icon with a figure too (#354).
	private final Map<String, Integer> valueColorByLabel = new LinkedHashMap<>();
	private final Map<String, int[]> infoByLabel = new LinkedHashMap<>();

	/**
	 * Default constructor required for fragment instantiation
	 */
	public BatteryDetailsFragment() {
		// Required empty public constructor
	}

	/**
	 * Create and initialize the fragment view
	 *
	 * @param inflater           The LayoutInflater to inflate views
	 * @param container          The parent view container
	 * @param savedInstanceState Saved state bundle
	 *
	 * @return The created view
	 */
	@Override
	public View onCreateView(final LayoutInflater inflater,
	                         final ViewGroup container,
	                         final Bundle savedInstanceState) {
		final View view = inflater.inflate(R.layout.fragment_battery_details, container, false);
		this.viewRef = view;
		batteryDO = SystemService.getBatteryInfo(view.getContext());

		setupTable(view);

		// CRITICAL: Check for null batteryDO
		if (isNull(batteryDO)) {
			Log.w(TAG, "Unable to retrieve battery information");
		} else {
			refreshDetailsTable(view);
		}

		maybeShowScrollHint(view);

		return view;
	}

	/**
	 * One-time table setup for a freshly inflated view: column behaviour, cached paddings, and a clean
	 * row registry (the old view's rows are gone with it).
	 *
	 * @param view The fragment view containing the table
	 */
	private void setupTable(final View view) {
		tableLayout = view.findViewById(R.id.batteryDetailsTable);
		rowViews.clear();
		// Colon-aligned rows with the divider near the horizontal centre (#96): stretch BOTH the label (0)
		// and value (2) columns so they share the width evenly, and the end-aligned labels' colons line up
		// around the middle in both LTR and RTL (rather than wherever the widest label happens to end).
		// Locale direction orders columns right-to-left in Arabic; long labels/values shrink rather than clip.
		ViewCompat.setLayoutDirection(tableLayout, ViewCompat.LAYOUT_DIRECTION_LOCALE);
		tableLayout.setColumnStretchable(0, true);
		tableLayout.setColumnStretchable(1, false);
		tableLayout.setColumnStretchable(2, true);
		tableLayout.setColumnShrinkable(0, true);
		tableLayout.setColumnShrinkable(2, true);
		cellPadding = getResources().getDimensionPixelSize(R.dimen.battery_details_cell_padding);
		cellPaddingTop = getResources().getDimensionPixelSize(R.dimen.battery_details_cell_padding_top);
	}

	/**
	 * Refresh the battery details table with the current {@code batteryDO}.
	 * <p>
	 * Steady-state refreshes (every second while the screen is open) update the existing rows' value
	 * cells in place; rows are only created or removed when their key genuinely appears or vanishes
	 * (rate warm-up, time-to-full gating, capacity turning unknown). This keeps accessibility focus,
	 * scroll position and the view tree stable across refreshes (#161).
	 *
	 * @param view The fragment view containing the table
	 */
	private void refreshDetailsTable(final View view) {
		fillBatteryInfo(view);

		syncRows(tableLayout, rowViews, valuesMap, new RowBinder() {
			@Override
			public TableRow createRow(final String label, final CharSequence value) {
				return createTableRow(view, label, value, cellPadding, cellPaddingTop,
						isUnreliableRow(label), isSettableRow(label), valueColorFor(label), infoFor(label));
			}

			@Override
			public void bindValue(TableRow row, String label, CharSequence value) {
				final TextView valueView = (TextView) row.getChildAt(VALUE_CELL_INDEX);
				// Only a number earns the arrival fade (#417): the "—" dash is an answer too, but there is nothing in it to welcome.
				final boolean arrived = isHint(valueView.getText()) && !isHint(value) && !isUnavailable(value);
				valueView.setText(value);
				applyValueDecorations(valueView, isUnreliableRow(label), isSettableRow(label), valueColorFor(label), infoFor(label));
				if (arrived) {
					playArrivalFade(valueView);
				}
			}
		});
	}

	/** Only the capacity row gets the amber "unreliable reading" affordance (#94). */
	private boolean isUnreliableRow(final String label) {
		return capacityUnreliable && label.equals(capacityLabel);
	}

	/** Only the design-capacity row, and only while no value is entered, opens the dialog that sets it (#437). */
	private boolean isSettableRow(String label) {
		return designCapacityUnset && label.equals(designCapacityLabel);
	}

	/** The drain-rate row's amber/red colour near the limit while discharging (#108); 0 = default. */
	private int valueColorFor(final String label) {
		return valueColorByLabel.getOrDefault(label, 0);
	}

	/** The {titleRes, messageRes} for a row currently carrying the info icon (#188, #354), or null. */
	private int[] infoFor(final String label) {
		return infoByLabel.get(label);
	}

	/**
	 * Bring the table's rows in line with the desired label→value map: bind existing rows' value
	 * cells in place, remove rows whose label vanished, and insert new rows at their position.
	 * Relative order of surviving rows never changes (rows only appear/disappear), so inserting at
	 * the walk index keeps every row where it belongs. Static and binder-driven so the diffing is
	 * unit-testable without a fragment (#161).
	 *
	 * @param tableLayout the table being updated
	 * @param rowViews    the rows currently in the table, keyed by label — updated in place
	 * @param values      the desired rows for this refresh, in display order
	 * @param binder      creates a full row for a new label / rebinds the value cell of an existing one
	 */
	static void syncRows(final TableLayout tableLayout, final Map<String, TableRow> rowViews,
	                     final Map<String, CharSequence> values, final RowBinder binder) {
		// Drop rows whose label is gone this refresh.
		rowViews.entrySet().removeIf(entry -> {
			if (values.containsKey(entry.getKey())) {
				return false;
			}
			tableLayout.removeView(entry.getValue());
			return true;
		});

		int index = 0;
		for (final Map.Entry<String, CharSequence> entry : values.entrySet()) {
			TableRow row = rowViews.get(entry.getKey());
			if (isNull(row)) {
				row = binder.createRow(entry.getKey(), entry.getValue());
				tableLayout.addView(row, index);
				rowViews.put(entry.getKey(), row);
			} else {
				binder.bindValue(row, entry.getKey(), entry.getValue());
			}
			index++;
		}
	}

	/**
	 * How {@link #syncRows} materializes rows: create a complete row for a label that just appeared,
	 * or rebind the value cell of a row that persists across refreshes.
	 */
	interface RowBinder {

		TableRow createRow(String label, CharSequence value);

		void bindValue(TableRow row, String label, CharSequence value);
	}

	/**
	 * Update the battery details with new data
	 *
	 * @param batteryDO The new battery data object
	 */
	public void updateBatteryDetails(final BatteryDO batteryDO) {
		this.batteryDO = batteryDO;
		if (nonNull(viewRef) && nonNull(batteryDO)) {
			refreshDetailsTable(viewRef);
		}
	}

	/**
	 * #75: on first display, gently bob the details list down and back up when rows sit below the
	 * fold — a short motion cue that (with the always-on fading edge) shows the table scrolls. Bobs
	 * {@link #SCROLL_HINT_BOB_COUNT} times; the first touch cancels it so it never fights the user,
	 * and it is skipped when the system "remove animations" setting is on.
	 *
	 * @param root The fragment view containing the scroll view
	 */
	@SuppressLint("ClickableViewAccessibility")
	private void maybeShowScrollHint(View root) {
		final ScrollView scroll = root.findViewById(R.id.batteryDetailsScroll);
		if (isNull(scroll)) {
			return;
		}
		if (animationsOff(root.getContext())) {
			return;
		}
		// Delay so the screen settles first, then the bob reads as intentional (not a load glitch).
		scroll.postDelayed(() -> {
			final View content = scroll.getChildAt(0);
			if (isNull(content)) {
				return;
			}
			final int hiddenPx = content.getHeight() - scroll.getHeight();
			if (hiddenPx <= 0) {
				return; // nothing below the fold — no hint needed
			}
			final int reveal = Math.min(hiddenPx, Math.round(SCROLL_HINT_REVEAL_DP * scroll.getResources().getDisplayMetrics().density));
			// Peek down to `reveal` and back, repeated SCROLL_HINT_BOB_COUNT times.
			final ObjectAnimator hint = ObjectAnimator.ofInt(scroll, "scrollY", 0, reveal, 0);
			hint.setDuration(SCROLL_HINT_BOB_MS);
			hint.setRepeatCount(SCROLL_HINT_BOB_COUNT - 1);
			hint.setInterpolator(new AccelerateDecelerateInterpolator());

			// Never fight the user: the first touch cancels the hint and hands scrolling back.
			scroll.setOnTouchListener((v, event) -> {
				hint.cancel();
				return false; // don't consume — let the ScrollView scroll normally
			});
			hint.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(final Animator animation) {
					scroll.setOnTouchListener(null);
				}
			});
			hint.start();
		}, SCROLL_HINT_DELAY_MS);
	}

	/**
	 * Create a single table row with label, separator, and value
	 *
	 * @param view            The fragment view
	 * @param label           The label text
	 * @param value           The value text
	 * @param cellPadding     The horizontal cell padding
	 * @param cellPaddingTop  The top cell padding
	 * @param valueUnreliable When true, decorate the value cell with a tappable amber "unreliable reading" icon
	 * @param settable        When true, a tap on the value cell opens the design-capacity dialog (#437)
	 * @param valueColor      Colour for the value text, or 0 to keep the default value colour (#108)
	 * @param info            {dialogTitleRes, dialogMessageRes} for the row's info icon, or null (#188)
	 *
	 * @return The created table row
	 */
	private TableRow createTableRow(View view,
	                                String label,
	                                CharSequence value,
	                                int cellPadding,
	                                int cellPaddingTop,
	                                boolean valueUnreliable,
	                                boolean settable,
	                                int valueColor,
	                                int[] info) {
		final TableRow row = new TableRow(view.getContext());
		final TableRow.LayoutParams layoutParams = new TableRow.LayoutParams(
				TableRow.LayoutParams.MATCH_PARENT, TableRow.LayoutParams.WRAP_CONTENT, 1.0f);
		row.setLayoutParams(layoutParams);
		row.setWeightSum(3);

		// Enable proper RTL layout support
		ViewCompat.setLayoutDirection(row, ViewCompat.LAYOUT_DIRECTION_LOCALE);

		final TextView textViewLabel = createLabelTextView(view, label, cellPadding, cellPaddingTop);
		final TextView textViewSep = createSeparatorTextView(view);
		final TextView textViewValue = createValueTextView(view, value, cellPadding, cellPaddingTop, valueUnreliable, settable, valueColor, info);

		// Add views in logical order (label -> separator -> value)
		// RTL languages will automatically reverse the visual order
		row.addView(textViewLabel);
		row.addView(textViewSep);
		row.addView(textViewValue);

		return row;
	}

	/**
	 * Create a label TextView
	 *
	 * @param view           The fragment view
	 * @param text           The label text
	 * @param cellPadding    The horizontal cell padding
	 * @param cellPaddingTop The top cell padding
	 *
	 * @return The created TextView
	 */
	private TextView createLabelTextView(final View view, final String text,
	                                     final int cellPadding, final int cellPaddingTop) {
		final TextView textView = new TextView(view.getContext());
		textView.setTextAppearance(R.style.DefaultTextStyle);
		textView.setText(text);
		// Right-align the label against the colon (END) so labels form a fixed column and the colons line
		// up; relative padding + locale text direction keep the gap on the correct side in RTL (#96).
		textView.setGravity(Gravity.END);
		textView.setTextDirection(View.TEXT_DIRECTION_LOCALE);
		textView.setTextColor(GeneralHelper.getColor(getResources(), R.color.battery_details_label_color));
		textView.setPaddingRelative(0, 0, cellPadding, cellPaddingTop);
		return textView;
	}

	/**
	 * Create a separator TextView (colon)
	 * <p>
	 * Uses string resource for proper internationalization and RTL language support.
	 *
	 * @param view The fragment view
	 *
	 * @return The created TextView
	 */
	private TextView createSeparatorTextView(final View view) {
		final TextView textView = new TextView(view.getContext());
		textView.setText(getString(R.string.battery_details_separator));
		textView.setGravity(Gravity.CENTER);
		textView.setTextColor(GeneralHelper.getColor(getResources(), R.color.battery_details_label_color));
		return textView;
	}

	/**
	 * Create a value TextView
	 *
	 * @param view           The fragment view
	 * @param text           The value text
	 * @param cellPadding    The horizontal cell padding
	 * @param cellPaddingTop The top cell padding
	 * @param unreliable     When true, append a tappable amber info icon that opens the "unreliable
	 *                       reading" explanation (#94)
	 * @param settable       When true, a tap opens the design-capacity dialog (#437)
	 * @param valueColor     Colour for the value text, or 0 to keep the default value colour (#108)
	 * @param info           {dialogTitleRes, dialogMessageRes} for the row's info icon, or null (#188)
	 *
	 * @return The created TextView
	 */
	private TextView createValueTextView(View view,
	                                     CharSequence text,
	                                     int cellPadding,
	                                     int cellPaddingTop,
	                                     boolean unreliable,
	                                     boolean settable,
	                                     int valueColor,
	                                     int[] info) {
		final TextView textView = new TextView(view.getContext());
		textView.setTextAppearance(R.style.DefaultTextStyle);
		textView.setTypeface(Typeface.create(VALUE_FONT_FAMILY, Typeface.NORMAL));
		textView.setText(text);
		// Start-align + relative padding + locale text direction so numeric (Latin) values sit right after the colon like the Arabic text values do, instead
		// of flying to the far edge in RTL (#96). That direction lays every line out right to left in Arabic, whatever its first letter, so a Latin quantity
		// is isolated where it is put in the table, or its sign and unit draw on the wrong side of the number: "−245 mA" as "mA 245−" (#422).
		textView.setGravity(Gravity.START);
		textView.setTextDirection(View.TEXT_DIRECTION_LOCALE);
		textView.setPaddingRelative(cellPadding, 0, 0, cellPaddingTop);
		applyValueDecorations(textView, unreliable, settable, valueColor, info);
		return textView;
	}

	/**
	 * (Re-)apply the per-refresh decorations of a value cell: the rate colour (#108), the capacity row's
	 * amber "unreliable reading" affordance (#94), and the neutral info affordance on a rate/time/current
	 * row that is showing a placeholder because its value isn't ready yet (#188/#216), or on the time
	 * remaining, which keeps it with a figure (#354), and the design capacity's "tap to set" (#437). Called at creation and on every in-place rebind (#161),
	 * after the text is set, so it also has to <em>clear</em> all of them when a row's state changes back
	 * (e.g. the rate finishes warming up and the placeholder becomes a real number).
	 *
	 * @param textView   the value cell, its text already set
	 * @param unreliable when true, decorate with the tappable amber warning icon (capacity, #94)
	 * @param settable   when true, a tap opens the design-capacity dialog (#437)
	 * @param valueColor colour for the value text, or 0 for the default value colour
	 * @param info       {dialogTitleRes, dialogMessageRes} for the neutral info icon (#188), or null
	 */
	private void applyValueDecorations(TextView textView,
	                                   boolean unreliable,
	                                   boolean settable,
	                                   int valueColor,
	                                   int[] info) {
		setValueColor(textView, valueColor != 0 ? valueColor : GeneralHelper.getColor(getResources(), R.color.battery_details_value_color));
		final int iconPadding = GeneralHelper.dpToPixel(getResources(), 6);
		if (unreliable) {
			// #94: amber warning affordance after the value; tap to learn why the reading can't be trusted.
			// Same mark as the insights health figure, so the two screens read consistently.
			textView.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_warning_amber, 0);
			textView.setCompoundDrawablePadding(iconPadding);
			textView.setContentDescription(getString(R.string.battery_reading_unreliable_cd));
			textView.setOnClickListener(v -> showCapacityUnreliableDialog());
		} else if (settable) {
			// #437: the hint says "tap to set", so the tap sets. No icon: the hint is the affordance, and the dialog explains the value itself.
			textView.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
			textView.setContentDescription(null);
			textView.setOnClickListener(v -> DesignCapacityDialog.show(requireContext(), () -> updateBatteryDetails(batteryDO)));
		} else if (nonNull(info)) {
			// #188: neutral info affordance after the value; tap to learn why it isn't ready, or what it means (#354). The description keeps the cell's
			// own words, which it would otherwise replace for TalkBack.
			textView.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_info, 0);
			textView.setCompoundDrawablePadding(iconPadding);
			textView.setContentDescription(getString(R.string.battery_value_with_info_cd, textView.getText()));
			final int titleRes = info[0];
			final int messageRes = info[1];
			textView.setOnClickListener(v -> showInfoDialog(titleRes, messageRes));
		} else {
			textView.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
			textView.setContentDescription(null);
			textView.setOnClickListener(null);
			textView.setClickable(false);
		}
	}

	/**
	 * Gives a value cell the colour its row wants, unless an arrival fade (#417) is already carrying it there. The table refreshes every second, which is as
	 * long as the fade lasts, and a phone that slows its animations stretches the fade past that, so stopping it at each refresh would cut it short. A fade
	 * heading for another colour (the drain rate has crossed a warning line since) or running under a row gone back to waiting is stopped: it would paint
	 * over the colour the row now wants.
	 *
	 * @param textView the value cell, its text already set
	 * @param color    the colour its row wants
	 */
	private void setValueColor(TextView textView, int color) {
		if (textView.getTag(R.id.details_value_arrival_fade) instanceof ArrivalFade fade) {
			if (fade.toColor() == color && !isHint(textView.getText())) {
				return;
			}
			fade.animator().cancel();
		}
		textView.setTextColor(color);
	}

	/**
	 * Fill the battery information map with current battery data
	 *
	 * @param view The fragment view
	 */
	private void fillBatteryInfo(final View view) {
		valuesMap = new LinkedHashMap<>();
		valueColorByLabel.clear();
		infoByLabel.clear();

		// #108/#188: live charge/drain rate, time estimate and signed current at the very top. These rows
		// stay put across refreshes; a not-yet-ready value shows a placeholder + info icon rather than
		// hiding. Recording here also feeds the smoothing window from the foreground refresh (the other
		// feed is the battery broadcast) without any polling timer of our own.
		addLiveRows(view);

		valuesMap.put(getResources().getString(R.string.technology), batteryDO.getTechnology());

		// #168: chipset/SoC sits right after Technology, next to the readings it explains — the reporting
		// quirks this app fights are chipset-correlated (#69/#94/#152). Hidden when the device reports
		// unknown/blank, consistent with the table's gating of untrustworthy values.
		final String soc = SystemService.socLabel();
		if (nonNull(soc)) {
			valuesMap.put(getResources().getString(R.string.chipset), soc);
		}

		// Capacity is an estimate from BatteryManager. Prefer the STABLE learned average (#116) so the row
		// doesn't jump between refreshes; fall back to this tick's estimate while the learner warms up or on
		// untrusted-counter devices (where the average never forms). Show "Unknown" rather than "0 mAh" when
		// the device doesn't report the charge counter, and also when the reported figure can't be trusted
		// (#94) — in that case the row binder adds a tappable info icon explaining why. The snapshot's
		// capacity is passed down so no second capacity estimate is read this tick (#161).
		final int stableCapacity = batteryDO.getStableCapacityMah();
		final int capacity = stableCapacity > 0 ? stableCapacity : batteryDO.getCapacity();
		capacityUnreliable = BatteryHealthTracker.isBatteryReadingUnreliable(view.getContext(), capacity);
		final CharSequence capacityText = (capacity > 0 && !capacityUnreliable) ? isolate(capacity + " mAh") : inRegularWeight(getString(R.string.unknown));
		capacityLabel = getResources().getString(R.string.capacity);
		valuesMap.put(capacityLabel, capacityText);

		// Design (rated) capacity (issue #32). Always present (#188): when the user hasn't entered one it
		// shows a small "tap to set" hint (#216), rather than the row appearing only once a value is set.
		designCapacityLabel = getString(R.string.design_capacity);
		final int designCapacity = BatteryHealthTracker.getDesignCapacity(view.getContext());
		designCapacityUnset = designCapacity <= 0;
		// Western digits (0-9) in every locale — see design_capacity_value / #96. Unset, the hint's tap opens the design-capacity dialog (#437).
		valuesMap.put(designCapacityLabel, designCapacityUnset
		                                   ? hintValue(getString(R.string.battery_value_tap_to_set))
		                                   : isolate(getString(R.string.design_capacity_value, String.valueOf(designCapacity))));

		// Add charge cycles from the battery health tracker - positioned right after capacity. The
		// snapshot already carries the OS cycle count, so this triggers no extra sticky read (#161).
		final int chargeCycles = BatteryHealthTracker.getEffectiveCycleCount(view.getContext(), batteryDO.getCycleCount());
		valuesMap.put(getResources().getString(R.string.charge_cycles), String.valueOf(chargeCycles));

		valuesMap.put(getResources().getString(R.string.voltage), isolate(batteryDO.getVoltage() + " mV"));
		valuesMap.put(getResources().getString(R.string.power_source), batteryDO.getPowerSource());
		valuesMap.put(getResources().getString(R.string.temperature), isolate(TemperatureUtils.format(view.getContext(), batteryDO.getTemperature())));
		valuesMap.put(getResources().getString(R.string.battery_condition), batteryDO.getHealth());
	}

	/**
	 * Adds the "live" rows at the top of the table — rate, time estimate and signed current (#108, #124, #188), then the screen-on and screen-off drain while
	 * on battery (#193). Unlike the rest, these are <b>always present</b>: rather than hiding when a value isn't ready (which made rows appear/disappear and
	 * shift the table), a value that is still warming up shows a small "calculating" hint with a tappable info icon explaining why (#216), or, for the screen
	 * rows, when it will be ready (#395). The labels follow the charge direction — "Charge rate"/"Drain rate" and "Time to full"/"Time remaining" — while
	 * "Current" is constant; because the labels are stable within a direction, steady-state refreshes update the values in place with no flicker (a label
	 * only changes on plug/unplug, when the whole context changes anyway).
	 *
	 * @param view The fragment view
	 */
	private void addLiveRows(View view) {
		final BatteryRateTracker.BatteryRate rate = BatteryRateTracker.record(view.getContext(), batteryDO);
		final boolean charging = rate.charging();

		// Rate row: real %/h (coloured amber/red near the limit while discharging), else the smoothing
		// window is still filling — "calculating".
		final String rateLabel = getString(charging ? R.string.charge_rate : R.string.drain_rate);
		if (rate.hasRate()) {
			valuesMap.put(rateLabel, isolate(BatteryRateTracker.formatRateValue(view.getContext(), rate.percentPerHour())));
			final int color = rateColor(view.getContext(), rate);
			if (color != 0) {
				valueColorByLabel.put(rateLabel, color);
			}
		} else {
			putHintRow(rateLabel, R.string.battery_value_calculating,
					R.string.battery_rate_pending_dialog_title, R.string.battery_rate_pending_dialog_message);
		}

		addTimeRow(view, rate, charging);
		addCurrentRow(view, rate);
		addScreenDrainRows(view, rate);
	}

	/**
	 * Adds the Current row: the signed mA (with the windowed-average second line), else "calculating". A device that never reports current keeps the hint
	 * indefinitely — the info dialog covers that case; a real "unsupported" detection wasn't worth the plumbing for it (#216).
	 *
	 * @param view The fragment view
	 * @param rate The already-computed rate for this refresh
	 */
	private void addCurrentRow(View view, BatteryRateTracker.BatteryRate rate) {
		final String currentLabel = getString(R.string.battery_current);
		if (rate.hasCurrent()) {
			valuesMap.put(currentLabel, currentValueText(view, rate));
		} else {
			putHintRow(currentLabel, R.string.battery_value_calculating,
					R.string.battery_current_pending_dialog_title, R.string.battery_current_pending_dialog_message);
		}
	}

	/**
	 * Adds the screen-on and screen-off drain rows (#193): the drain since the last unplug, split by screen state. On battery only, by the tracker's own
	 * test, so a phone held at a charge cap shows no rows that can never fill; each state warms up on its own, so one row can show its drain while the other
	 * still says when it will be ready.
	 *
	 * @param view The fragment view
	 * @param rate The already-computed rate for this refresh, carrying the split
	 */
	private void addScreenDrainRows(View view, BatteryRateTracker.BatteryRate rate) {
		if (ScreenDrainTracker.appliesTo(batteryDO)) {
			addScreenDrainRow(view, R.string.screen_on_drain, R.string.screen_on_drain_counts, rate.screenSplit().on());
			addScreenDrainRow(view, R.string.screen_off_drain, R.string.screen_off_drain_counts, rate.screenSplit().off());
		}
	}

	/**
	 * Adds one screen state's row (#193): its average current, %/h and the time the battery would last in that state (#354). Until that state has run long
	 * enough since the last unplug, the row says when it will be ready, over a line naming the state that counts (#395): only time in that state moves it,
	 * so while someone looks the Screen on row counts down and the Screen off row stands still. Where no such time is known, past the warm-up with no drop yet
	 * or before the first observation, it keeps the "calculating" hint.
	 *
	 * @param view      The fragment view
	 * @param labelRes  The row label, Screen on or Screen off
	 * @param countsRes The line naming the state that counts towards it
	 * @param drain     That state's drain from this refresh's rate
	 */
	private void addScreenDrainRow(View view, int labelRes, int countsRes, ScreenDrainTracker.ScreenDrain drain) {
		final String label = getString(labelRes);
		final String value = ScreenDrainTracker.formatValue(view.getContext(), drain, batteryDO.getBatteryPercentageInt());
		if (nonNull(value)) {
			valuesMap.put(label, value);
			return;
		}
		final String readyIn = ScreenDrainTracker.formatReadyIn(view.getContext(), drain);
		final String hint = nonNull(readyIn) ? readyIn + "\n" + getString(countsRes) : getString(R.string.battery_value_calculating);
		putHintRow(label, hint, R.string.battery_screen_drain_pending_dialog_title, R.string.battery_screen_drain_pending_dialog_message);
	}

	/**
	 * Adds the estimated-time row directly below the rate: "Time to full" while charging, "Time remaining" while discharging (#124/#188). A rough
	 * capacity-free linear projection, by the same rule as the status notification ({@link BatteryRateTracker.BatteryRate#estimatedMinutes}): the time
	 * remaining projects from the overall drain since the last unplug once it is in (#354), and from the drain rate until then. Precision is a non-goal — the
	 * OS owns the accurate figure. The row always stays put, but its no-value state is split (#216): while no rate is in yet the estimate is genuinely on its
	 * way, so it shows "calculating"; once one is but the projection degenerates (already full/empty) nothing more is coming, so it shows the "—" dash.
	 * On battery the info icon stays with a figure too: why the time remaining sits between the screen-on and screen-off times is the question a figure
	 * raises, not a missing one. Reuses the already-computed {@code rate}; only the level is read here.
	 *
	 * @param view     The fragment view
	 * @param rate     The already-computed rate for this refresh
	 * @param charging Whether the battery is charging (picks the label and the info dialog)
	 */
	private void addTimeRow(View view, BatteryRateTracker.BatteryRate rate, boolean charging) {
		final String label = getString(charging ? R.string.time_to_full : R.string.time_remaining);
		final int messageRes = charging ? R.string.battery_time_to_full_pending_dialog_message : R.string.battery_time_remaining_pending_dialog_message;
		if (!rate.hasEstimateRate()) {
			putHintRow(label, R.string.battery_value_calculating, R.string.battery_time_pending_dialog_title, messageRes);
			return;
		}
		final int minutes = rate.estimatedMinutes(batteryDO.getBatteryPercentageInt());
		if (minutes > 0) {
			valuesMap.put(label, BatteryRateTracker.formatDuration(view.getContext(), minutes));
			if (!charging) {
				infoByLabel.put(label, new int[]{R.string.time_remaining, messageRes});
			}
			return;
		}
		putUnavailableRow(label, R.string.battery_time_pending_dialog_title, messageRes);
	}

	/**
	 * Places a row in a transient no-value state (#188/#216): a small dimmed worded hint ("calculating"
	 * while a live value warms up, "ready in ~12m" for a screen row (#395)) plus a tappable info icon whose dialog
	 * explains why. Keeps the row present so the table doesn't reflow, and reads differently from the
	 * "—" dash of {@link #putUnavailableRow} so warming-up is never mistaken for not-available.
	 *
	 * @param label      the row label
	 * @param hintRes    the hint text resource (battery_value_calculating)
	 * @param titleRes   the info dialog's title resource
	 * @param messageRes the info dialog's message resource
	 */
	private void putHintRow(String label, int hintRes, int titleRes, int messageRes) {
		putHintRow(label, getString(hintRes), titleRes, messageRes);
	}

	/** {@link #putHintRow(String, int, int, int)} with hint text built in code, such as a screen-drain row's time to ready (#395). */
	private void putHintRow(String label, String hint, int titleRes, int messageRes) {
		valuesMap.put(label, hintValue(hint));
		infoByLabel.put(label, new int[]{titleRes, messageRes});
	}

	/**
	 * Places a row in its genuinely-unavailable state (#188/#216): the "—" dash plus a tappable info icon
	 * whose dialog explains why. For values that aren't coming — e.g. a time estimate suppressed at the
	 * charge taper — as opposed to the worded hints of {@link #putHintRow} for values on their way.
	 *
	 * @param label      the row label
	 * @param titleRes   the info dialog's title resource
	 * @param messageRes the info dialog's message resource
	 */
	private void putUnavailableRow(String label, int titleRes, int messageRes) {
		valuesMap.put(label, getString(R.string.battery_value_pending));
		infoByLabel.put(label, new int[]{titleRes, messageRes});
	}

	/**
	 * Styles a worded placeholder hint (#216) so it reads as transient state rather than data: rendered at {@link #HINT_SIZE_RATIO} of the value size, in
	 * the regular weight and the hint colour (#417), quieter than a value in both themes. Deliberately not italic: Arabic has no true italics, and the
	 * synthetic slant looks off. A {@link HintMarker} rides along, so a refresh can tell a row that was waiting from one that already had its number.
	 *
	 * @param text the hint text
	 *
	 * @return the styled hint
	 */
	private CharSequence hintValue(String text) {
		final SpannableString styled = new SpannableString(text);
		quietFrom(styled, 0, HINT_SIZE_RATIO, R.color.battery_details_hint_color);
		styled.setSpan(new HintMarker(), 0, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return styled;
	}

	/**
	 * Sets the end of a value cell's text back from the value, from {@code start} on: smaller, in a colour of its own, and in the regular weight under the
	 * cell's medium (#417). The worded hints quiet all of their text, the Current row its avg line.
	 *
	 * @param styled    the cell's text
	 * @param start     where the quiet part begins; it runs to the end
	 * @param sizeRatio its size, as a fraction of the value's
	 * @param colorRes  its colour
	 */
	private void quietFrom(SpannableString styled, int start, float sizeRatio, int colorRes) {
		final int end = styled.length();
		styled.setSpan(new RelativeSizeSpan(sizeRatio), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		styled.setSpan(new ForegroundColorSpan(GeneralHelper.getColor(getResources(), colorRes)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		styled.setSpan(new TypefaceSpan(REGULAR_FONT_FAMILY), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
	}

	/** A word that answers without measuring, the capacity's "Unknown" (#417): in the regular weight, so only a reading draws in the medium. */
	private static CharSequence inRegularWeight(String text) {
		final SpannableString styled = new SpannableString(text);
		styled.setSpan(new TypefaceSpan(REGULAR_FONT_FAMILY), 0, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return styled;
	}

	/** Whether a value cell's text is a worded hint ({@link #hintValue}) rather than a value. */
	private static boolean isHint(CharSequence text) {
		return text instanceof Spanned spanned && spanned.getSpans(0, spanned.length(), HintMarker.class).length > 0;
	}

	/** Whether a value cell's text is the "—" dash of {@link #putUnavailableRow}: an answer, but not a number. */
	private boolean isUnavailable(CharSequence text) {
		return getString(R.string.battery_value_pending).contentEquals(text);
	}

	/**
	 * Lets a value that has just arrived while the table is open settle in (#417): it starts in the accent teal and fades into the colour the row has just
	 * set, over {@link #ARRIVAL_FADE_MS}. Skipped when animations are turned off. The fade rides on the cell's tag with the colour it lands on, so a rebind
	 * can leave it to land or stop it; see {@link #setValueColor}.
	 *
	 * @param textView the value cell, its text and colour already set
	 */
	private void playArrivalFade(TextView textView) {
		if (animationsOff(textView.getContext())) {
			return;
		}
		final int toColor = textView.getCurrentTextColor();
		final ValueAnimator animator = ValueAnimator.ofArgb(GeneralHelper.getColor(getResources(), R.color.accent_teal), toColor);
		animator.setDuration(ARRIVAL_FADE_MS);
		animator.addUpdateListener(animation -> textView.setTextColor((int) animation.getAnimatedValue()));
		animator.addListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(Animator animation) {
				textView.setTag(R.id.details_value_arrival_fade, null);
			}
		});
		textView.setTag(R.id.details_value_arrival_fade, new ArrivalFade(animator, toColor));
		animator.start();
	}

	/** Whether the accessibility "remove animations" setting is on. */
	private static boolean animationsOff(Context context) {
		return Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
	}

	/**
	 * The Current row's value (#173): the moment value as the headline, and — once the window has
	 * enough data — the windowed average on its own second line, rendered smaller and in the label
	 * colour so it reads as a quiet anchor under the ticking instant. A second line (rather than an
	 * inline "(avg: …)") because the inline form wrapped mid-parenthesis in narrow columns, larger
	 * font scales, and Arabic.
	 *
	 * @param view The fragment view
	 * @param rate The already-computed rate for this refresh
	 *
	 * @return the styled value text for the Current row
	 */
	private CharSequence currentValueText(View view, BatteryRateTracker.BatteryRate rate) {
		final String instant = isolate(BatteryRateTracker.formatCurrentValue(view.getContext(), rate.currentMilliAmps()));
		if (!rate.hasAvgCurrent()) {
			return instant;
		}
		// Not isolated (#422): the avg line starts with a Latin word in every language, which already keeps it left to right, and isolating the value inside
		// it would set that word apart instead: an Arabic cell would draw "−245 mA :avg".
		final String avgLine = BatteryRateTracker.formatAverageCurrentLine(view.getContext(), rate.avgCurrentMilliAmps());
		final SpannableString styled = new SpannableString(instant + "\n" + avgLine);
		quietFrom(styled, instant.length() + 1, AVG_LINE_SIZE_RATIO, R.color.battery_details_label_color);
		return styled;
	}

	/**
	 * The colour for the drain-rate value: red at/above the user's limit, amber as it approaches (derived
	 * just below the limit), otherwise the default. Charging is left uncoloured in v1 — its context traps
	 * (thermal throttling, deliberate trickle near 100%) make a single limit misleading (#108).
	 *
	 * @param context The context for resolving colours and the limit preference
	 * @param rate    The computed rate
	 *
	 * @return a colour int, or 0 to keep the default value colour
	 */
	private int rateColor(final Context context, final BatteryRateTracker.BatteryRate rate) {
		if (rate.charging()) {
			return 0;
		}
		final int limit = AppPrefs.drainLimitPph(context);
		if (rate.percentPerHour() >= limit) {
			return GeneralHelper.getColor(getResources(), R.color.battery_rate_high);
		}
		if (rate.percentPerHour() >= BatteryRateTracker.amberThreshold(limit)) {
			return GeneralHelper.getColor(getResources(), R.color.battery_rate_warn);
		}
		return 0;
	}

	/**
	 * Explains why the capacity (and the health figure derived from it) can't be trusted on this device,
	 * including the possibility that the battery is genuinely wearing out (#94). Shares its wording with
	 * the battery insights screen.
	 */
	private void showCapacityUnreliableDialog() {
		new MaterialAlertDialogBuilder(requireContext())
				.setTitle(R.string.battery_reading_unreliable_dialog_title)
				.setMessage(R.string.battery_reading_unreliable_dialog_message)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	/**
	 * Explains why a "live" row's value isn't ready yet (#188), opened from the neutral info icon on a
	 * placeholder rate/time/current row, or what the time remaining's figure rests on (#354). The wording is
	 * row-specific (rate settling, estimate not ready, current unavailable).
	 *
	 * @param titleRes   the dialog title resource
	 * @param messageRes the dialog message resource
	 */
	private void showInfoDialog(final int titleRes, final int messageRes) {
		new MaterialAlertDialogBuilder(requireContext())
				.setTitle(titleRes)
				.setMessage(messageRes)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	/** Marks a value cell's text as a worded hint (#216), which draws nothing; see {@link #isHint}. */
	private static final class HintMarker {
	}

	/** A running arrival fade (#417) and the colour it lands on, kept on the value cell's tag; see {@link #setValueColor}. */
	private record ArrivalFade(Animator animator, int toColor) {
	}
}
