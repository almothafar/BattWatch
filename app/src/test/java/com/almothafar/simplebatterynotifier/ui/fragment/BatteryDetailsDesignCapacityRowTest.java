package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.ui.BatteryInsightsActivity;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import static java.util.Objects.nonNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The details table's Design capacity row (#437): with no value entered it says "tap to set", so a tap opens the dialog that sets it, not an info box about
 * where else it could be set. That dialog is the one Battery insights opens, so its prefill and look-up are checked from here too. Once a value is in, the
 * row shows it and is no longer a button, and the Capacity row can be checked against it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BatteryDetailsDesignCapacityRowTest {

	private Context context;
	private AppCompatActivity activity;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
		publishBattery();
	}

	@Test
	public void tapToSet_opensTheDialog_emptyAndClaimingNoEstimate_whenNothingIsMeasured() {
		final TextView designCapacity = valueCellOf(showDetails(), R.string.design_capacity);
		assertEquals("premise: nothing entered yet", context.getString(R.string.battery_value_tap_to_set), designCapacity.getText().toString());

		designCapacity.performClick();

		assertDialogHolds("", R.string.design_capacity_dialog_message);
	}

	@Test
	public void theDialog_comesPrefilledWithTheMeasuredCapacity_andSaysSo() {
		measureA4421MahBattery();

		valueCellOf(showDetails(), R.string.design_capacity).performClick();

		assertDialogHolds("4421", R.string.design_capacity_dialog_message_estimate);
	}

	@Test
	public void reopenedFromBatteryInsights_theDialogShowsTheStoredValue_andDoesNotCallItAnEstimate() {
		// The row is no button once it shows a value, so the card in Battery insights is the way back. The phone still measures 4421 mAh.
		measureA4421MahBattery();
		BatteryHealthTracker.setDesignCapacity(context, 4500);

		try (ActivityController<BatteryInsightsActivity> insights = Robolectric.buildActivity(BatteryInsightsActivity.class).setup()) {
			insights.get().findViewById(R.id.designCapacityCard).performClick();

			assertDialogHolds("4500", R.string.design_capacity_dialog_message);
		}
	}

	@Test
	public void aCapacityThatCantBeTrusted_stillExplainsItselfOnTap() {
		// An entered design capacity is also what lets the Capacity row flag a reading: 4421 mAh is under 40% of 15000, too little to be believed (#94).
		measureA4421MahBattery();
		BatteryHealthTracker.setDesignCapacity(context, 15_000);
		final TextView capacity = valueCellOf(showDetails(), R.string.capacity);
		assertEquals("premise: the reading is hidden", context.getString(R.string.unknown), capacity.getText().toString());

		capacity.performClick();

		assertEquals(context.getString(R.string.battery_reading_unreliable_dialog_message), messageOf(latestDialog()));
	}

	@Test
	public void lookUpMyModel_searchesTheWebForThisPhonesCapacity() {
		valueCellOf(showDetails(), R.string.design_capacity).performClick();

		latestDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();

		final Intent search = shadowOf(activity).getNextStartedActivity();
		assertNotNull("no browser was opened", search);
		assertEquals(Intent.ACTION_VIEW, search.getAction());
		assertTrue(search.getDataString(), search.getDataString().contains(Uri.encode(Build.MODEL + " battery capacity mAh")));
	}

	@Test
	public void savingInTheDialog_putsTheValueInTheRow() {
		final TextView designCapacity = valueCellOf(showDetails(), R.string.design_capacity);
		designCapacity.performClick();
		final AlertDialog dialog = latestDialog();

		inputOf(dialog).setText("4500");
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		shadowOf(Looper.getMainLooper()).idle();

		assertEquals(4500, BatteryHealthTracker.getDesignCapacity(context));
		assertFalse("the dialog closes", dialog.isShowing());
		assertEquals("the row shows it straight away", context.getString(R.string.design_capacity_value, "4500"), designCapacity.getText().toString());
		assertFalse("and is no longer a button", designCapacity.isClickable());
	}

	@Test
	public void anEnteredValue_isShownAndNotTappable() {
		BatteryHealthTracker.setDesignCapacity(context, 4500);

		final TextView designCapacity = valueCellOf(showDetails(), R.string.design_capacity);

		assertEquals(context.getString(R.string.design_capacity_value, "4500"), designCapacity.getText().toString());
		assertFalse(designCapacity.isClickable());
	}

	// --- Helpers ----------------------------------------------------------------------------------

	/** Publishes the sticky battery broadcast {@code SystemService} reads, on battery. */
	@SuppressWarnings("deprecation")
	private void publishBattery() {
		final Intent battery = new Intent(Intent.ACTION_BATTERY_CHANGED);
		battery.putExtra(BatteryManager.EXTRA_LEVEL, 80);
		battery.putExtra(BatteryManager.EXTRA_SCALE, 100);
		battery.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
		battery.putExtra(BatteryManager.EXTRA_PLUGGED, 0);
		battery.putExtra(BatteryManager.EXTRA_TEMPERATURE, 300);
		battery.putExtra(BatteryManager.EXTRA_PRESENT, true);
		context.sendStickyBroadcast(battery);
	}

	/** Has the charge counter report 3,536,800 µAh at 80%, which is a 4421 mAh battery. */
	private void measureA4421MahBattery() {
		final BatteryManager batteryManager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
		shadowOf(batteryManager).setIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER, 3_536_800);
		shadowOf(batteryManager).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 80);
	}

	/** Hosts the fragment the way MainActivity does and returns its table. */
	private TableLayout showDetails() {
		final ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
		controller.get().setTheme(R.style.AppTheme_NoActionBar);
		activity = controller.setup().get();
		final BatteryDetailsFragment fragment = new BatteryDetailsFragment();
		activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment).commitNow();
		return fragment.requireView().findViewById(R.id.batteryDetailsTable);
	}

	/** The value cell of the row labelled {@code labelRes}; the test fails when the table has no such row. */
	private TextView valueCellOf(TableLayout table, int labelRes) {
		final String label = context.getString(labelRes);
		for (int i = 0; i < table.getChildCount(); i++) {
			final TableRow row = (TableRow) table.getChildAt(i);
			if (label.equals(((TextView) row.getChildAt(0)).getText().toString())) {
				return (TextView) row.getChildAt(2);
			}
		}
		throw new AssertionError("no " + label + " row");
	}

	/** The dialog that is up holds {@code field} in its input, under the text {@code messageRes} (#459). */
	private void assertDialogHolds(String field, int messageRes) {
		final AlertDialog dialog = latestDialog();
		assertEquals("the field", field, inputOf(dialog).getText().toString());
		assertEquals("the text above it", context.getString(messageRes), messageOf(dialog));
	}

	private static AlertDialog latestDialog() {
		shadowOf(Looper.getMainLooper()).idle();
		final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		assertNotNull("the tap opened no dialog", dialog);
		return dialog;
	}

	private static String messageOf(AlertDialog dialog) {
		final TextView message = dialog.findViewById(android.R.id.message);
		assertNotNull(message);
		return message.getText().toString();
	}

	private static EditText inputOf(AlertDialog dialog) {
		final EditText input = firstEditText(dialog.getWindow().getDecorView());
		assertNotNull("the dialog has no capacity field", input);
		return input;
	}

	private static EditText firstEditText(View view) {
		if (view instanceof EditText editText) {
			return editText;
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); i++) {
				final EditText found = firstEditText(group.getChildAt(i));
				if (nonNull(found)) {
					return found;
				}
			}
		}
		return null;
	}
}
