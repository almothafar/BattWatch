package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.RateWindowTestSupport;
import com.almothafar.simplebatterynotifier.service.ScreenDrainTestSupport;
import com.almothafar.simplebatterynotifier.service.SystemService;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static java.util.Objects.isNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * How the details table sets a ready value apart from a row still waiting (#417): values in the medium weight, waiting text regular and in a colour of its own,
 * and a short fade when a value arrives while the table is open. A row waiting on the user rather than the battery, "tap to set", is teal and underlined like a
 * link (#441). Robolectric runs an animator to its end on the first idle of any length, so a fade is checked as started, on the accent teal, and then as
 * landed, never in between; until that idle no frame has run, so a fade a refresh left alone still shows the teal it started on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BatteryDetailsValueStyleTest {

	private static final long MINUTE = 60_000L;

	/** The drain limits the rate tests set: 17%/h is over the first, and short of the amber line of the second. */
	private static final int LOW_LIMIT = 5;
	private static final int HIGH_LIMIT = 60;

	private Context context;
	private BatteryDetailsFragment fragment;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
	}

	@Test
	@GraphicsMode(GraphicsMode.Mode.NATIVE)
	public void aReadyValue_isMedium_whileItsLabelStaysRegular() {
		publishBattery(80);
		final TableLayout table = showDetails();

		assertEquals("the value leads", 500, weightOf(valueOf(table, R.string.temperature)));
		assertEquals("its label stays regular", 400, weightOf(labelOf(table, R.string.temperature)));
	}

	@Test
	public void waitingText_isRegular_inAColourOfItsOwn() {
		publishBattery(80);
		final TableLayout table = showDetails();

		final Spanned hint = (Spanned) valueOf(table, R.string.screen_on_drain).getText();
		assertEquals(0xFF4F7680, spanOver(hint, ForegroundColorSpan.class).getForegroundColor());
		assertEquals("regular inside the medium value cell", "sans-serif", spanOver(hint, TypefaceSpan.class).getFamily());
		assertEquals("not underlined: nothing to tap", 0, hint.getSpans(0, hint.length(), UnderlineSpan.class).length);
	}

	@Test
	@Config(qualifiers = "night")
	public void inTheDark_waitingTextAndTheFadeTakeTheNightColours() {
		final TextView screenOn = openWithScreenOnWaiting();
		assertEquals("the night's waiting colour", 0xFF7C969E, spanOver((Spanned) screenOn.getText(), ForegroundColorSpan.class).getForegroundColor());

		becomeReady();
		shadowOf(Looper.getMainLooper()).idle();

		assertEquals("lands on the night's value colour", 0xFF6ED3EC, screenOn.getCurrentTextColor());
	}

	@Test
	public void tapToSet_isUnderlinedTeal_notTheHintColour() {
		publishBattery(80);
		final TableLayout table = showDetails();

		final Spanned tapToSet = (Spanned) valueOf(table, R.string.design_capacity).getText();
		assertEquals("premise: nothing entered yet", context.getString(R.string.battery_value_tap_to_set), tapToSet.toString());
		assertEquals("the accent's hue, dark enough to read on the page", 0xFF157A69, spanOver(tapToSet, ForegroundColorSpan.class).getForegroundColor());
		assertEquals("underlined like a link", 1, tapToSet.getSpans(0, tapToSet.length(), UnderlineSpan.class).length);
	}

	@Test
	@Config(qualifiers = "night")
	public void inTheDark_tapToSetTakesTheAccentTeal() {
		publishBattery(80);
		final TableLayout table = showDetails();

		final Spanned tapToSet = (Spanned) valueOf(table, R.string.design_capacity).getText();
		assertEquals(0xFF4FD8BE, spanOver(tapToSet, ForegroundColorSpan.class).getForegroundColor());
	}

	@Test
	public void theAvgLine_staysRegular_underAMediumValue() {
		setCurrentMicroAmps(-400_000);
		publishBattery(80);
		RateWindowTestSupport.fillWithCurrent(context, 80, -400_000);
		final TableLayout table = showDetails();

		final Spanned current = (Spanned) valueOf(table, R.string.battery_current).getText();
		final int avgStart = current.toString().indexOf(context.getString(R.string.battery_current_avg_line, ""));
		assertTrue("premise: the row has its avg line: " + current, avgStart > 0);
		final TypefaceSpan[] regular = current.getSpans(0, current.length(), TypefaceSpan.class);
		assertEquals(1, regular.length);
		assertEquals("sans-serif", regular[0].getFamily());
		assertEquals("the avg line only, not the reading above it", avgStart, current.getSpanStart(regular[0]));
	}

	@Test
	public void anUnknownCapacity_staysRegular() {
		publishBattery(80);
		final TableLayout table = showDetails();

		final CharSequence capacity = valueOf(table, R.string.capacity).getText();
		assertEquals("premise: no charge counter, so no capacity", context.getString(R.string.unknown), capacity.toString());
		assertEquals("an answer, not a reading", "sans-serif", spanOver((Spanned) capacity, TypefaceSpan.class).getFamily());
	}

	@Test
	public void aRowThatTurnsReady_whileTheTableIsOpen_fadesIntoItsOwnColour() {
		final TextView screenOn = openWithScreenOnWaiting();

		becomeReady();

		assertTrue("premise: the figure is in", screenOn.getText().toString().contains("%/"));
		assertNotNull("and fading in", screenOn.getTag(R.id.details_value_arrival_fade));
		assertEquals("from the accent teal", context.getColor(R.color.accent_teal), screenOn.getCurrentTextColor());
		shadowOf(Looper.getMainLooper()).idle();
		assertNull("the fade has finished", screenOn.getTag(R.id.details_value_arrival_fade));
		assertEquals("on the row's own colour", context.getColor(R.color.battery_details_value_color), screenOn.getCurrentTextColor());
	}

	@Test
	public void openingTheTable_fadesNothing() {
		publishBattery(80);
		RateWindowTestSupport.fill(context, false, 82, 80);

		final TableLayout table = showDetails();

		assertTrue("premise: the table opens with figures in it", valueOf(table, R.string.drain_rate).getText().toString().contains("%/h"));
		for (int i = 0; i < table.getChildCount(); i++) {
			final TextView value = (TextView) ((TableRow) table.getChildAt(i)).getChildAt(2);
			assertNull(value.getText() + " fades on opening", value.getTag(R.id.details_value_arrival_fade));
		}
	}

	@Test
	public void aValueThatWasAlreadyThere_doesNotFadeAgain() {
		publishBattery(80);
		final TableLayout table = showDetails();

		refresh();

		assertNull(valueOf(table, R.string.temperature).getTag(R.id.details_value_arrival_fade));
	}

	@Test
	public void aRefreshDuringTheFade_letsItLand() {
		final TextView screenOn = openWithScreenOnWaiting();
		becomeReady();

		refresh();

		assertNotNull("the refresh leaves the fade running", screenOn.getTag(R.id.details_value_arrival_fade));
		assertEquals("and the colour where the fade has it", context.getColor(R.color.accent_teal), screenOn.getCurrentTextColor());
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("which lands on the row's own colour", context.getColor(R.color.battery_details_value_color), screenOn.getCurrentTextColor());
	}

	@Test
	public void aDrainRateThatArrivesOverTheLimit_landsOnTheWarningColour() {
		setDrainLimit(LOW_LIMIT);
		final TextView drainRate = openWithDrainRateWaiting();

		drainRateArrives(drainRate);

		assertNotNull("premise: fading in", drainRate.getTag(R.id.details_value_arrival_fade));
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(context.getColor(R.color.battery_rate_high), drainRate.getCurrentTextColor());
	}

	@Test
	public void aFadeHeadingForAColourTheRowNoLongerWants_isStopped() {
		setDrainLimit(LOW_LIMIT);
		final TextView drainRate = openWithDrainRateWaiting();
		drainRateArrives(drainRate);

		setDrainLimit(HIGH_LIMIT);
		refresh();

		assertNull(drainRate.getTag(R.id.details_value_arrival_fade));
		assertEquals("on the colour the row now wants", context.getColor(R.color.battery_details_value_color), drainRate.getCurrentTextColor());
	}

	@Test
	public void aRowGoneBackToWaiting_stopsItsFade() {
		setDrainLimit(HIGH_LIMIT);
		final TextView drainRate = openWithDrainRateWaiting();
		drainRateArrives(drainRate);

		RateWindowTestSupport.clear(context);
		refresh();

		assertEquals("premise: waiting again", context.getString(R.string.battery_value_calculating), drainRate.getText().toString());
		assertNull(drainRate.getTag(R.id.details_value_arrival_fade));
	}

	@Test
	public void aRowThatSettlesOnTheDash_doesNotFade() {
		publishBattery(0);
		final TextView timeRemaining = valueOf(showDetails(), R.string.time_remaining);
		assertEquals("premise: waiting", context.getString(R.string.battery_value_calculating), timeRemaining.getText().toString());

		RateWindowTestSupport.fill(context, false, 2, 0);
		refresh();

		assertEquals("premise: an empty battery has no time left", context.getString(R.string.battery_value_pending), timeRemaining.getText().toString());
		assertNull(timeRemaining.getTag(R.id.details_value_arrival_fade));
	}

	@Test
	public void withAnimationsOff_theValueJustAppears() {
		Settings.Global.putFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
		final TextView screenOn = openWithScreenOnWaiting();

		becomeReady();

		assertNull(screenOn.getTag(R.id.details_value_arrival_fade));
		assertEquals(context.getColor(R.color.battery_details_value_color), screenOn.getCurrentTextColor());
	}

	// --- Helpers ----------------------------------------------------------------------------------

	/** Half an hour on battery with the screen on, none of it closed by monitoring yet: the table opens with the Screen on row still waiting. */
	private TextView openWithScreenOnWaiting() {
		publishBattery(80);
		ScreenDrainTestSupport.recordAt(context, System.currentTimeMillis() - 30 * MINUTE, SystemService.getBatteryInfo(context), true);
		setScreenOn(true);
		final TextView screenOn = valueOf(showDetails(), R.string.screen_on_drain);
		assertFalse("premise: still waiting", screenOn.getText().toString().contains("%/"));
		return screenOn;
	}

	/** Monitoring sees the level two points down a minute ago, closing 29 minutes with the screen on, and the open table refreshes. */
	private void becomeReady() {
		publishBattery(78);
		ScreenDrainTestSupport.recordAt(context, System.currentTimeMillis() - MINUTE, SystemService.getBatteryInfo(context), true);
		refresh();
	}

	/** On battery with an empty rate window: the table opens with the Drain rate row still waiting. */
	private TextView openWithDrainRateWaiting() {
		publishBattery(80);
		final TextView drainRate = valueOf(showDetails(), R.string.drain_rate);
		assertEquals("premise: still waiting", context.getString(R.string.battery_value_calculating), drainRate.getText().toString());
		return drainRate;
	}

	/** Seven minutes of readings two points apart come in, 17%/h, and the open table refreshes. */
	private void drainRateArrives(TextView drainRate) {
		RateWindowTestSupport.fill(context, false, 80, 78);
		publishBattery(78);
		refresh();
		assertTrue("premise: the rate is in", drainRate.getText().toString().contains("%/h"));
	}

	private void refresh() {
		fragment.updateBatteryDetails(SystemService.getBatteryInfo(context));
	}

	private void setDrainLimit(int percentPerHour) {
		PreferenceManager.getDefaultSharedPreferences(context).edit().putInt(context.getString(R.string._pref_key_fast_drain_limit), percentPerHour).commit();
	}

	/** Publishes the sticky battery broadcast {@code SystemService} reads, on battery. */
	@SuppressWarnings("deprecation")
	private void publishBattery(int level) {
		final Intent battery = new Intent(Intent.ACTION_BATTERY_CHANGED);
		battery.putExtra(BatteryManager.EXTRA_LEVEL, level);
		battery.putExtra(BatteryManager.EXTRA_SCALE, 100);
		battery.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
		battery.putExtra(BatteryManager.EXTRA_PLUGGED, 0);
		battery.putExtra(BatteryManager.EXTRA_TEMPERATURE, 300);
		battery.putExtra(BatteryManager.EXTRA_PRESENT, true);
		context.sendStickyBroadcast(battery);
	}

	private void setCurrentMicroAmps(int microAmps) {
		shadowOf((BatteryManager) context.getSystemService(Context.BATTERY_SERVICE)).setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, microAmps);
	}

	private void setScreenOn(boolean on) {
		shadowOf((PowerManager) context.getSystemService(Context.POWER_SERVICE)).setIsInteractive(on);
	}

	/** Hosts the fragment the way MainActivity does and returns its table. Runs no queued work, so a fade the opening started would still be running. */
	private TableLayout showDetails() {
		final ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
		controller.get().setTheme(R.style.AppTheme_NoActionBar);
		final AppCompatActivity activity = controller.setup().get();
		fragment = new BatteryDetailsFragment();
		activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment).commitNow();
		return fragment.requireView().findViewById(R.id.batteryDetailsTable);
	}

	private TextView valueOf(TableLayout table, int labelRes) {
		return cellOf(table, labelRes, 2);
	}

	private TextView labelOf(TableLayout table, int labelRes) {
		return cellOf(table, labelRes, 0);
	}

	/** The weight a cell draws with; one with no face of its own draws with the default. */
	private static int weightOf(TextView cell) {
		return (isNull(cell.getTypeface()) ? Typeface.DEFAULT : cell.getTypeface()).getWeight();
	}

	/** One cell of the row labelled {@code labelRes}; the test fails when the table has no such row. */
	private TextView cellOf(TableLayout table, int labelRes, int cell) {
		final String label = context.getString(labelRes);
		for (int i = 0; i < table.getChildCount(); i++) {
			final TableRow row = (TableRow) table.getChildAt(i);
			if (label.equals(((TextView) row.getChildAt(0)).getText().toString())) {
				return (TextView) row.getChildAt(cell);
			}
		}
		throw new AssertionError("no " + label + " row");
	}

	/** The one span of {@code type} on {@code text}, which must cover all of it. */
	private static <T> T spanOver(Spanned text, Class<T> type) {
		final T[] spans = text.getSpans(0, text.length(), type);
		assertEquals("one " + type.getSimpleName(), 1, spans.length);
		assertEquals(0, text.getSpanStart(spans[0]));
		assertEquals(text.length(), text.getSpanEnd(spans[0]));
		return spans[0];
	}
}
