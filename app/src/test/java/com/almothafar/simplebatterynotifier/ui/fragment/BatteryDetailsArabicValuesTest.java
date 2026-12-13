package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
import android.os.Looper;
import android.view.View;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.BidiVisualOrder;
import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.BatteryHealthTracker;
import com.almothafar.simplebatterynotifier.service.RateWindowTestSupport;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * How a Latin quantity in the details table reaches an Arabic reader (#422). A value cell takes its direction from the locale (#96), so every line in it is
 * laid out right to left whatever its first letter, and a quantity left as it is draws with its sign and unit on the wrong side: {@code "−245 mA"} as
 * {@code "mA 245−"}. Each test opens the real table and lays the row's cell out with {@link BidiVisualOrder#inRtlCell}, one kind of quantity per test.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ar-rJO")
public class BatteryDetailsArabicValuesTest {

	private static final int LEVEL = 80;

	private Context context;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
		// Premise: a region-bearing Arabic locale really is loaded, so the Western digits below are the table's own doing (#96) and not CLDR's.
		assertEquals("ar-rJO should select Eastern Arabic digits", "٤٠", String.format(Locale.getDefault(), "%d", 40));
	}

	@Test
	public void theCurrent_drawsAsWritten_andSoDoesItsAvgLine() {
		setBatteryProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, -400_000);
		publishBattery();
		RateWindowTestSupport.fillWithCurrent(context, LEVEL, -400_000);

		assertDrawsAsWritten(R.string.battery_current, "−400 mA", "avg: −400 mA");
	}

	@Test
	public void theDrainRate_drawsAsWritten() {
		publishBattery();
		RateWindowTestSupport.fill(context, false, LEVEL + 2, LEVEL);

		assertDrawsAsWritten(R.string.drain_rate, "17%/h");
	}

	@Test
	public void theCapacity_drawsAsWritten() {
		// 3200 mAh left at 80%: 4000 mAh full.
		setBatteryProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER, 3_200_000);
		setBatteryProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, LEVEL);
		publishBattery();

		assertDrawsAsWritten(R.string.capacity, "4000 mAh");
	}

	@Test
	public void theDesignCapacity_drawsAsWritten() {
		BatteryHealthTracker.setDesignCapacity(context, 4500);
		publishBattery();

		assertDrawsAsWritten(R.string.design_capacity, "4500 mAh");
	}

	@Test
	public void theVoltage_drawsAsWritten() {
		publishBattery();

		assertDrawsAsWritten(R.string.voltage, "4123 mV");
	}

	@Test
	public void theTemperature_drawsAsWritten() {
		publishBattery();

		assertDrawsAsWritten(R.string.temperature, "30.0 °C");
	}

	// --- Helpers ----------------------------------------------------------------------------------

	/**
	 * Opens the table and checks that each line of the row's value cell reaches the reader as written, laid out as the cell lays it out.
	 *
	 * @param labelRes the row's label
	 * @param lines    the cell's lines, in the order a reader sees them drawn, left to right
	 */
	private void assertDrawsAsWritten(int labelRes, String... lines) {
		final TextView cell = valueOf(showDetails(), labelRes);
		// A view resolves its text direction when it is laid out, and reports the default until then.
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("premise: the cell takes its direction from the locale", View.TEXT_DIRECTION_LOCALE, cell.getTextDirection());
		final List<String> drawn = Arrays.stream(cell.getText().toString().split("\n")).map(BidiVisualOrder::inRtlCell).toList();
		assertEquals(List.of(lines), drawn);
	}

	/** Publishes the sticky battery broadcast {@code SystemService} reads: on battery, at 30.0 °C and 4123 mV. */
	@SuppressWarnings("deprecation")
	private void publishBattery() {
		final Intent battery = new Intent(Intent.ACTION_BATTERY_CHANGED);
		battery.putExtra(BatteryManager.EXTRA_LEVEL, LEVEL);
		battery.putExtra(BatteryManager.EXTRA_SCALE, 100);
		battery.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
		battery.putExtra(BatteryManager.EXTRA_PLUGGED, 0);
		battery.putExtra(BatteryManager.EXTRA_TEMPERATURE, 300);
		battery.putExtra(BatteryManager.EXTRA_VOLTAGE, 4123);
		battery.putExtra(BatteryManager.EXTRA_PRESENT, true);
		context.sendStickyBroadcast(battery);
	}

	private void setBatteryProperty(int id, int value) {
		shadowOf((BatteryManager) context.getSystemService(Context.BATTERY_SERVICE)).setIntProperty(id, value);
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

	/** The value cell of the row labelled {@code labelRes}; the test fails when the table has no such row. */
	private TextView valueOf(TableLayout table, int labelRes) {
		final String label = context.getString(labelRes);
		for (int i = 0; i < table.getChildCount(); i++) {
			final TableRow row = (TableRow) table.getChildAt(i);
			if (label.equals(((TextView) row.getChildAt(0)).getText().toString())) {
				return (TextView) row.getChildAt(2);
			}
		}
		throw new AssertionError("no " + label + " row");
	}
}
