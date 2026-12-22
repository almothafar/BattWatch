package com.almothafar.simplebatterynotifier.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BatteryCapacityTracker;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.util.GeneralHelper;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import static com.almothafar.simplebatterynotifier.util.BidiText.isolate;
import static java.util.Objects.isNull;

/**
 * The dialog for setting, editing or clearing the battery's design (rated) capacity. Battery insights opens it from its design-capacity card, and the details
 * table from its "tap to set" row (#437), so both screens set the value the same way.
 * <p>
 * The input is prefilled with the stored value, or — when unset — with the measured full-capacity estimate (the stable learned average once one has formed,
 * #116), so the user only has to confirm or correct it. The message mentions the estimate only when the input holds it: a phone that can't measure one leaves
 * the input empty (#459). A "look up my model" action opens a web search for the device's rated capacity. Saving an empty field clears the value and reverts
 * to the cycle-based estimate.
 */
public final class DesignCapacityDialog {

	// Digit cap for the field; MAX_DESIGN_CAPACITY_MAH (15000) is 5 digits, so this bounds the input and guarantees Integer.parseInt can't overflow.
	private static final int MAX_DESIGN_CAPACITY_DIGITS = 5;

	private DesignCapacityDialog() {
	}

	/**
	 * Shows the dialog.
	 *
	 * @param context an activity context: the dialog needs its window, and the look-up action starts a browser from it
	 * @param onSaved run after a value was saved or cleared, so the caller can show the new one
	 */
	public static void show(Context context, Runnable onSaved) {
		final int stored = BatteryHealthTracker.getDesignCapacity(context);
		final int prefilledEstimate = stored > 0
		                              ? 0
		                              : BatteryCapacityTracker.stableOrLiveCapacityMah(context, BatteryCapacityTracker.getCapacitySummary(context));
		final TextInputLayout field = new TextInputLayout(context);
		final TextInputEditText input = addInput(field, stored > 0 ? stored : prefilledEstimate);

		final AlertDialog dialog = new MaterialAlertDialogBuilder(context)
				.setTitle(R.string.design_capacity_dialog_title)
				.setMessage(prefilledEstimate > 0 ? R.string.design_capacity_dialog_message_estimate : R.string.design_capacity_dialog_message)
				.setView(indented(context, field))
				.setPositiveButton(R.string.save, null) // overridden below to validate without dismissing
				.setNeutralButton(R.string.look_up_my_model, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();

		dialog.show();

		// Override click handlers so invalid input (Save) and the lookup action (Neutral) don't dismiss.
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
			final CharSequence text = input.getText();
			if (save(context, isNull(text) ? "" : text.toString())) {
				onSaved.run();
				dialog.dismiss();
			}
		});
		dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> lookUpBatteryModel(context));
	}

	/**
	 * The accepted design-capacity range as one sentence, e.g. {@code "Enter a capacity between 500 mAh and 15000 mAh"}.
	 * <p>
	 * Split out from the Toast so the wording can be asserted without driving the screen — the bidi property below is invisible to any {@code contains} check
	 * and only shows up once the string is laid out (#275).
	 *
	 * @param context context to resolve the strings against
	 *
	 * @return the range message for the current locale
	 */
	static String capacityRangeMessage(Context context) {
		// Western digits in every locale (#96/#273) via String.valueOf: getString formats with the configuration locale, so passing the bounds through
		// %1$d/%2$d placeholders would render ٥٠٠ and ١٥٠٠٠ under ar-EG/ar-SA/ar-JO — digits the capacity field's own \d{1,5} validation, which is ASCII-only,
		// would then reject if the user typed them back.
		// Each bound is built into its full "500 mAh" form and isolated as one run (#275). Isolating the bare number instead would leave the "mAh" in the
		// surrounding resource, where it is a neutral run in Arabic prose and reorders to the far side of the digits it belongs to — which is why the range
		// string no longer carries the unit at all.
		return context.getString(R.string.error_design_capacity_range,
				isolate(context.getString(R.string.design_capacity_value, String.valueOf(BatteryHealthTracker.MIN_DESIGN_CAPACITY_MAH))),
				isolate(context.getString(R.string.design_capacity_value, String.valueOf(BatteryHealthTracker.MAX_DESIGN_CAPACITY_MAH))));
	}

	/**
	 * Fills the outlined capacity field with its number input.
	 *
	 * @param field   the empty field
	 * @param prefill the capacity the input starts with, in mAh, or 0 or less to leave it empty
	 *
	 * @return the input, now inside the field
	 */
	private static TextInputEditText addInput(TextInputLayout field, int prefill) {
		final Context context = field.getContext();
		field.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
		field.setHint(context.getString(R.string.design_capacity_hint));
		field.setSuffixText(context.getString(R.string.capacity_unit_mah));

		final TextInputEditText input = new TextInputEditText(context);
		input.setInputType(InputType.TYPE_CLASS_NUMBER);
		input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_DESIGN_CAPACITY_DIGITS)});
		field.addView(input);

		if (prefill > 0) {
			input.setText(String.valueOf(prefill));
			input.setSelection(String.valueOf(prefill).length());
		}
		return input;
	}

	/** Wraps the field so it is indented to match the dialog's message padding. */
	private static View indented(Context context, View field) {
		final int padding = GeneralHelper.dpToPixel(context.getResources(), 24);
		final FrameLayout container = new FrameLayout(context);
		final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
		params.leftMargin = padding;
		params.rightMargin = padding;
		container.addView(field, params);
		return container;
	}

	/**
	 * Validates and stores the entered design capacity.
	 *
	 * @param context  context to store the value through and show a range error in
	 * @param rawInput the raw text from the input field
	 *
	 * @return true when the value was saved (or cleared) and the dialog may close; false when the input was invalid and the dialog should stay open
	 */
	private static boolean save(Context context, String rawInput) {
		final String trimmed = rawInput.trim();

		// Empty input clears the design capacity and reverts to the cycle-based estimate
		if (TextUtils.isEmpty(trimmed)) {
			BatteryHealthTracker.setDesignCapacity(context, 0);
			return true;
		}

		// Reject non-numeric / oversized input as a normal validation branch. Bounding it to 1–5 digits here means the parse below provably can't overflow,
		// so no exception handling needed.
		if (!trimmed.matches("\\d{1," + MAX_DESIGN_CAPACITY_DIGITS + "}")) {
			showCapacityRangeError(context);
			return false;
		}

		final int value = Integer.parseInt(trimmed); // safe: matched \d{1,5}, fits in an int
		if (!BatteryHealthTracker.isValidDesignCapacity(value)) {
			showCapacityRangeError(context);
			return false;
		}

		BatteryHealthTracker.setDesignCapacity(context, value);
		return true;
	}

	/** Shows the accepted design-capacity range as a Toast. */
	private static void showCapacityRangeError(Context context) {
		Toast.makeText(context, capacityRangeMessage(context), Toast.LENGTH_LONG).show();
	}

	/** Opens a web search for the current device's battery capacity so the user can find their rated (design) capacity. */
	private static void lookUpBatteryModel(Context context) {
		final String query = (Build.MANUFACTURER + " " + Build.MODEL + " battery capacity mAh").trim();
		final Uri uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query));
		try {
			context.startActivity(new Intent(Intent.ACTION_VIEW, uri));
		} catch (ActivityNotFoundException e) {
			Toast.makeText(context, R.string.no_browser_found, Toast.LENGTH_SHORT).show();
		}
	}
}
