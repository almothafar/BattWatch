package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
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
import static org.robolectric.Shadows.shadowOf;

/**
 * The details table's Design capacity row (#437): with no value entered it says "tap to set", so a tap opens the dialog that sets it, not an info box about
 * where else it could be set. Once a value is in, the row shows it and is no longer a button.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BatteryDetailsDesignCapacityRowTest {

	private Context context;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
		publishBattery();
	}

	@Test
	public void tapToSet_opensTheDesignCapacityDialog() {
		final TextView designCapacity = valueOf(showDetails());
		assertEquals("premise: nothing entered yet", context.getString(R.string.battery_value_tap_to_set), designCapacity.getText().toString());

		designCapacity.performClick();

		assertEquals(context.getString(R.string.design_capacity_dialog_message), messageOf(latestDialog()));
	}

	@Test
	public void savingInTheDialog_putsTheValueInTheRow() {
		final TextView designCapacity = valueOf(showDetails());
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

		final TextView designCapacity = valueOf(showDetails());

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

	/** Hosts the fragment the way MainActivity does and returns its table. */
	private TableLayout showDetails() {
		final ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
		controller.get().setTheme(R.style.AppTheme_NoActionBar);
		final AppCompatActivity activity = controller.setup().get();
		final BatteryDetailsFragment fragment = new BatteryDetailsFragment();
		activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment).commitNow();
		return fragment.requireView().findViewById(R.id.batteryDetailsTable);
	}

	/** The Design capacity row's value cell; the test fails when the table has no such row. */
	private TextView valueOf(TableLayout table) {
		final String label = context.getString(R.string.design_capacity);
		for (int i = 0; i < table.getChildCount(); i++) {
			final TableRow row = (TableRow) table.getChildAt(i);
			if (label.equals(((TextView) row.getChildAt(0)).getText().toString())) {
				return (TextView) row.getChildAt(2);
			}
		}
		throw new AssertionError("no " + label + " row");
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
