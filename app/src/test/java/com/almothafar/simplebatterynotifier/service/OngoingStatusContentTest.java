package com.almothafar.simplebatterynotifier.service;

import android.app.Notification;
import android.content.Context;
import android.content.res.Configuration;
import android.os.BatteryManager;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.model.BatteryDO;
import com.almothafar.simplebatterynotifier.model.DetailFamily;
import com.almothafar.simplebatterynotifier.util.AppPrefs;
import com.almothafar.simplebatterynotifier.util.TemperatureUtils;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The ongoing status notification (#192 title + #194 expandable body): the title is the stable percentage + state; the <b>collapsed</b> content is the chosen
 * families' segments (#357); the <b>expanded</b> content is every family on a labelled line, the chosen ones first (#361). Expected strings are built from
 * the same formatters the code uses, so the sign glyph, separators and units can't drift.
 * <p>
 * The text lives in {@link OngoingStatusContent}; the built {@link Notification} is assembled by
 * {@link NotificationService}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OngoingStatusContentTest {

	private static final String SEP = " · ";
	/** The wall clock the texts are built at. It only picks the personality message, so any time will do. */
	private static final long NOW = 0;
	private Context context;

	@Before
	public void setUp() {
		context = ApplicationProvider.getApplicationContext();
	}

	private static BatteryDO discharging85() {
		return new BatteryDO().setLevel(85).setScale(100)
				.setStatus(BatteryManager.BATTERY_STATUS_DISCHARGING)
				.setTemperature(346);
	}

	private static BatteryDO charging80() {
		// 2 A × 5 V = 10 W.
		return new BatteryDO().setLevel(80)
		                      .setScale(100)
		                      .setStatus(BatteryManager.BATTERY_STATUS_CHARGING)
		                      .setPlugged(BatteryManager.BATTERY_PLUGGED_AC)
		                      .setTemperature(346)
		                      .setCurrentMicroAmps(2_000_000)
		                      .setVoltage(5000);
	}

	/** Rate with a %/h but no current or average: a phone that reports no usable current, so none is coming (#359). */
	private static BatteryRateTracker.BatteryRate rate(boolean charging, int pph) {
		return new BatteryRateTracker.BatteryRate(
				true,
				pph,
				charging,
				BatteryRateTracker.CurrentAvailability.UNAVAILABLE,
				0,
				false,
				0,
				ScreenDrainTracker.ScreenSplit.NONE);
	}

	/** Rate with a %/h plus instantaneous and windowed-average current. */
	private static BatteryRateTracker.BatteryRate rateFull(boolean charging, int pph, int mA, int avgMa) {
		return new BatteryRateTracker.BatteryRate(
				true,
				pph,
				charging,
				BatteryRateTracker.CurrentAvailability.AVAILABLE,
				mA,
				true,
				avgMa,
				ScreenDrainTracker.ScreenSplit.NONE);
	}

	private String cur(int mA) {
		return BatteryRateTracker.formatCurrentValue(context, mA);
	}

	/** The worded collapsed current segment (#207): "Using 250 mA" / "Charging 2000 mA", unsigned magnitude. */
	private String curCollapsed(boolean charging, int mA) {
		final String magnitude = context.getString(R.string.battery_current_value, String.valueOf(Math.abs(mA)));
		return context.getString(charging
				? R.string.notification_status_current_charging
				: R.string.notification_status_current_using, magnitude);
	}

	private String line(int labelRes, String value) {
		return context.getString(R.string.notification_detail_line, context.getString(labelRes), value);
	}

	private String temp() {
		return TemperatureUtils.format(context, 346);
	}

	@Test
	public void title_isStableHeadline_notAppNameNorRate() {
		final Notification built = NotificationService.buildOngoingNotification(context, discharging85(), rate(false, 9));
		assertEquals("85% · Discharging", String.valueOf(built.extras.getCharSequence(Notification.EXTRA_TITLE)));
	}

	@Test
	public void collapsed_isRateCurrentRemaining_whileDischarging() {
		// 85% at 9 %/h → 566.67 → 567 min → "~9h 27m".
		final String remaining = context.getString(R.string.notification_status_time_remaining, "~9h 27m");
		final String expected = "9%/h" + SEP + curCollapsed(false, -250) + SEP + remaining;
		assertEquals(expected, OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW));
	}

	@Test
	public void collapsed_isWattsCurrentToFull_whileCharging() {
		// 20 points to full at 20 %/h → exactly 60 min → "~1h 0m".
		final String toFull = context.getString(R.string.notification_status_time_to_full, "~1h 0m");
		final String expected = "~10 W" + SEP + curCollapsed(true, 2000) + SEP + toFull;
		assertEquals(expected, OngoingStatusContent.statusDetail(context, charging80(), rateFull(true, 20, 2000, 1900), NOW));
	}

	@Test
	public void collapsed_dropsCurrent_whenNoneYet() {
		// A %/h but no current → rate · remaining, no mA segment.
		final String remaining = context.getString(R.string.notification_status_time_remaining, "~9h 27m");
		assertEquals("9%/h" + SEP + remaining,
				OngoingStatusContent.statusDetail(context, discharging85(), rate(false, 9), NOW));
	}

	@Test
	public void collapsed_wordsLoneCurrent_whenNoRateYet() {
		// #207: warm-up with an instantaneous current but no rate/time — the segment that used to read as a
		// bare, meaningless "−199 mA". It must now stand alone as the worded "Using 199 mA".
		final BatteryRateTracker.BatteryRate loneCurrent =
				new BatteryRateTracker.BatteryRate(
						false,
						0,
						false,
						BatteryRateTracker.CurrentAvailability.AVAILABLE,
						-199,
						false,
						0,
						ScreenDrainTracker.ScreenSplit.NONE);
		assertEquals(curCollapsed(false, -199),
				OngoingStatusContent.statusDetail(context, discharging85(), loneCurrent, NOW));
	}

	// --- Notification details: the user-chosen families (#357) ----------------------------------

	private void select(DetailFamily... families) {
		AppPrefs.setNotificationDetails(context, List.of(families));
	}

	/** The collapsed line with only {@code family} chosen. */
	private String alone(DetailFamily family, BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		select(family);
		return OngoingStatusContent.statusDetail(context, batteryDO, rate, NOW);
	}

	@Test
	public void speed_isTheDrainRate_whileDischarging_andTheWattage_whileCharging() {
		assertEquals("9%/h", alone(DetailFamily.SPEED, discharging85(), rateFull(false, 9, -250, -338)));
		assertEquals("~10 W", alone(DetailFamily.SPEED, charging80(), rateFull(true, 20, 2000, 1900)));
	}

	@Test
	public void speed_fallsBackToTheChargeRate_whenTheWattageIsUnknown() {
		// No current and no voltage → no wattage estimate, so the %/h stands in (the pre-#357 behaviour).
		final BatteryDO noWattage = new BatteryDO().setLevel(80).setScale(100).setStatus(BatteryManager.BATTERY_STATUS_CHARGING).setTemperature(346);
		assertEquals("20%/h", alone(DetailFamily.SPEED, noWattage, rate(true, 20)));
	}

	@Test
	public void current_isWorded_inBothDirections() {
		assertEquals(curCollapsed(false, -250), alone(DetailFamily.CURRENT, discharging85(), rateFull(false, 9, -250, -338)));
		assertEquals(curCollapsed(true, 2000), alone(DetailFamily.CURRENT, charging80(), rateFull(true, 20, 2000, 1900)));
	}

	@Test
	public void time_isRemaining_whileDischarging_andToFull_whileCharging() {
		assertEquals(context.getString(R.string.notification_status_time_remaining, "~9h 27m"),
				alone(DetailFamily.TIME, discharging85(), rateFull(false, 9, -250, -338)));
		assertEquals(context.getString(R.string.notification_status_time_to_full, "~1h 0m"),
				alone(DetailFamily.TIME, charging80(), rateFull(true, 20, 2000, 1900)));
	}

	@Test
	public void temperature_isTheSame_inBothDirections() {
		assertEquals(temp(), alone(DetailFamily.TEMPERATURE, discharging85(), rateFull(false, 9, -250, -338)));
		assertEquals(temp(), alone(DetailFamily.TEMPERATURE, charging80(), rateFull(true, 20, 2000, 1900)));
	}

	@Test
	public void powerSource_isOnBattery_whileUnplugged_andTheChargerType_whilePlugged() {
		assertEquals("On battery", alone(DetailFamily.POWER_SOURCE, discharging85(), rateFull(false, 9, -250, -338)));
		// Not "AC": many power banks and fast chargers report BATTERY_PLUGGED_AC too, so the line claims no wall socket (#122).
		assertEquals("Charger", alone(DetailFamily.POWER_SOURCE, charging80(), rateFull(true, 20, 2000, 1900)));
		assertEquals("USB", alone(DetailFamily.POWER_SOURCE, charging80().setPlugged(BatteryManager.BATTERY_PLUGGED_USB), rateFull(true, 20, 2000, 1900)));
		assertEquals("Wireless",
				alone(DetailFamily.POWER_SOURCE, charging80().setPlugged(BatteryManager.BATTERY_PLUGGED_WIRELESS), rateFull(true, 20, 2000, 1900)));
		// BATTERY_PLUGGED_DOCK (8) arrived in API 33, after the app's charger names were written.
		assertEquals("Plugged in", alone(DetailFamily.POWER_SOURCE, charging80().setPlugged(8), rateFull(true, 20, 2000, 1900)));
	}

	@Test
	public void aFamilyWithNoDataYet_dropsOutSilently() {
		// No current, so Current drops out and its neighbours close up around it.
		select(DetailFamily.SPEED, DetailFamily.CURRENT, DetailFamily.POWER_SOURCE);
		assertEquals("9%/h" + SEP + "On battery", OngoingStatusContent.statusDetail(context, discharging85(), rate(false, 9), NOW));
	}

	@Test
	@Config(qualifiers = "ar-rJO")
	public void arabic_keepsWesternDigits_inEveryFamily() {
		// Premise: a region-bearing Arabic locale really localises digits. Bare "ar" picks Western ones and would pass against the defect (#241).
		assertEquals("ar-rJO should select Eastern Arabic digits", "٤٠", String.format(Locale.getDefault(), "%d", 40));

		select(DetailFamily.SPEED, DetailFamily.CURRENT, DetailFamily.TIME);
		final String dischargingLine = OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW);
		final String chargingLine = OngoingStatusContent.statusDetail(context, charging80(), rateFull(true, 20, 2000, 1900), NOW);
		select(DetailFamily.TEMPERATURE, DetailFamily.POWER_SOURCE);
		final String staticLine = OngoingStatusContent.statusDetail(context, charging80(), rateFull(true, 20, 2000, 1900), NOW);

		// values-ar was really loaded, so these are assertions about the Arabic copy and not an English fallback.
		assertTrue(dischargingLine, dischargingLine.contains("استهلاك"));
		assertTrue(chargingLine, chargingLine.contains("واط") && chargingLine.contains("حتى الاكتمال"));
		assertTrue(staticLine, staticLine.contains("شاحن"));
		// "Charger", not "wall charger": power banks report AC too (#122).
		assertFalse(staticLine, staticLine.contains("جداري"));
		for (final String line : List.of(dischargingLine, chargingLine, staticLine)) {
			assertFalse(line, line.matches(".*[٠-٩].*"));
		}
		assertTrue(dischargingLine, dischargingLine.contains("250") && dischargingLine.contains("27"));
		assertTrue(chargingLine, chargingLine.contains("10") && chargingLine.contains("2000"));
		assertTrue(staticLine, staticLine.contains("34.6"));
	}

	@Test
	public void aChoiceWithNothingToShowYet_carriesAPersonalityMessage_notTheTemperature() {
		// "Calculating…" looked stuck there (#443). The temperature is a family the user can choose now, so showing it unbidden would override a choice that
		// left it out (#359).
		select(DetailFamily.CURRENT, DetailFamily.TIME);
		final String line = OngoingStatusContent.statusDetail(context, discharging85(), BatteryRateTracker.BatteryRate.empty(), NOW);
		assertTrue(line, personalityMessages(context).contains(line));
		assertNotEquals(temp(), line);
	}

	@Test
	public void aChoiceWithNothingComing_readsNotAvailable() {
		// A phone that reports no current: the rate is in, so Current alone has nothing coming. The words tell the user to choose another detail, which a
		// personality message would hide.
		select(DetailFamily.CURRENT);
		assertEquals("Not available", OngoingStatusContent.statusDetail(context, discharging85(), rate(false, 9), NOW));
	}

	@Test
	public void aFullBattery_readsNotAvailable_notAPersonalityMessage() {
		// Full on USB, as the Mate 10 Pro sits: no current, and a level that no longer moves, so no rate either. None comes while it stays full, and the
		// personality messages of a wait would stand there all night.
		final BatteryRateTracker.BatteryRate noRate = new BatteryRateTracker.BatteryRate(
				false,
				0,
				true,
				BatteryRateTracker.CurrentAvailability.CALCULATING,
				0,
				false,
				0,
				ScreenDrainTracker.ScreenSplit.NONE);
		final BatteryDO full = new BatteryDO().setLevel(100)
		                                      .setScale(100)
		                                      .setStatus(BatteryManager.BATTERY_STATUS_FULL)
		                                      .setPlugged(BatteryManager.BATTERY_PLUGGED_USB);
		select(DetailFamily.SPEED, DetailFamily.CURRENT, DetailFamily.TIME);
		assertEquals("Not available", OngoingStatusContent.statusDetail(context, full, noRate, NOW));
		// Still charging at 100%, as some phones report before they say full: no time left to estimate either.
		assertEquals("Not available", OngoingStatusContent.statusDetail(context, full.setStatus(BatteryManager.BATTERY_STATUS_CHARGING), noRate, NOW));
		// One point short of full, the same readings are a rate still settling.
		final String settling = OngoingStatusContent.statusDetail(context, full.setLevel(99), noRate, NOW);
		assertTrue(settling, personalityMessages(context).contains(settling));
	}

	@Test
	public void aTimeEstimateWithNoTimeLeft_readsNotAvailable() {
		// Discharging at 0%, where some phones hold for a while before they shut down: the rate is in, but there is no time left to estimate. The details
		// table shows its dash there too (#216).
		select(DetailFamily.TIME);
		assertEquals("Not available", OngoingStatusContent.statusDetail(context, discharging85().setLevel(0), rate(false, 9), NOW));
	}

	@Test
	public void aChoiceWithOneValueStillComing_carriesThePersonalityMessage() {
		// No family today can be on its way while another has none coming: both hang on the rate. A family added later can (#193, #354), and then one value
		// still coming keeps the line on a personality message (#443): the one an empty choice shows at the same time.
		final List<DetailFamily> choice = List.of(DetailFamily.CURRENT, DetailFamily.TIME);
		final long now = OngoingStatusContent.PERSONALITY_ROTATION_MS * 3;
		assertEquals(emptyLineAt(now), OngoingStatusContent.detailLine(
				context,
				choice,
				family -> null,
				family -> family == DetailFamily.CURRENT,
				now));
		assertEquals("Not available", OngoingStatusContent.detailLine(
				context,
				choice,
				family -> null,
				family -> true,
				now));
	}

	@Test
	public void aChosenTemperature_stillShowsOnAWarmUpTick() {
		// Chosen, not a fallback: it has a reading from the first tick, so the line never waits on a personality message while it is in the choice.
		select(DetailFamily.TEMPERATURE);
		assertEquals(temp(), OngoingStatusContent.statusDetail(context, discharging85(), BatteryRateTracker.BatteryRate.empty(), NOW));
		select(DetailFamily.SPEED, DetailFamily.TEMPERATURE);
		assertEquals(temp(), OngoingStatusContent.statusDetail(context, discharging85(), BatteryRateTracker.BatteryRate.empty(), NOW));
	}

	@Test
	public void anEmptyChoice_carriesAPersonalityMessage() {
		select();
		// Which one it is follows the clock; the test below pins the rotation.
		final String line = OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW);
		assertTrue(line, personalityMessages(context).contains(line));
	}

	@Test
	public void aPersonalityMessage_holdsTheLineForFiveMinutes_thenTheNextTakesOver_andTheLastWrapsToTheFirst() {
		final List<String> messages = personalityMessages(context);
		final long hold = OngoingStatusContent.PERSONALITY_ROTATION_MS;
		assertEquals(TimeUnit.MINUTES.toMillis(5), hold);
		assertEquals(messages.get(0), emptyLineAt(0));
		assertEquals(messages.get(0), emptyLineAt(hold - 1));
		assertEquals(messages.get(1), emptyLineAt(hold));
		assertEquals(messages.get(messages.size() - 1), emptyLineAt(hold * messages.size() - 1));
		assertEquals(messages.get(0), emptyLineAt(hold * messages.size()));
	}

	@Test
	public void thePersonalityIndex_staysInRange_atBothEndsOfTheClock() {
		// A phone with a bad clock can report a time before 1970; the last test pins a negative time's place in the cycle, which plain % would make negative.
		final int count = personalityMessages(context).size();
		for (final long now : new long[] { Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE }) {
			final int index = OngoingStatusContent.personalityIndex(now, count);
			assertTrue("index " + index + " at " + now, index >= 0 && index < count);
		}
		assertEquals(count - 1, OngoingStatusContent.personalityIndex(-1L, count));
	}

	@Test
	public void everyPersonalityMessage_fitsTheLine_inEveryLanguage() {
		// The budget is 40 visible characters: a full line of the default details is 39 ("9%/h · Using 250 mA · ~9h 27m remaining"), and a message may run
		// one past it. A character count is only a stand-in for width on screen, since glyphs differ in width, but it is the measure translators can check.
		final List<String> english = personalityMessages(context);
		for (final String tag : new String[] { "en", "ar-JO", "tr-TR" }) {
			final Configuration configuration = new Configuration(context.getResources().getConfiguration());
			configuration.setLocale(Locale.forLanguageTag(tag));
			final List<String> messages = personalityMessages(context.createConfigurationContext(configuration));
			if (!"en".equals(tag)) {
				// Premise: the context really reads that language, or the loop would measure the English set three times.
				assertNotEquals(tag, english.get(0), messages.get(0));
			}
			for (final String message : messages) {
				final long visible = visibleLength(message);
				assertTrue(tag + " \"" + message + "\" is " + visible, !message.isBlank() && visible <= 40);
			}
		}
	}

	/** Characters that take space on screen: the direction isolates (U+2066–U+2069) and Arabic vowel marks, which sit on a letter, don't count. */
	private static long visibleLength(String message) {
		return message.codePoints()
		              .filter(cp -> cp < 0x2066 || cp > 0x2069)
		              .filter(cp -> Character.getType(cp) != Character.NON_SPACING_MARK)
		              .count();
	}

	private static List<String> personalityMessages(Context context) {
		return List.of(context.getResources().getStringArray(R.array.personality_messages));
	}

	private String emptyLineAt(long now) {
		return OngoingStatusContent.detailLine(
				context,
				List.of(),
				family -> null,
				family -> false,
				now);
	}

	@Test
	public void collapsed_followsTheStoredOrder_notTheRegistryOrder() {
		select(DetailFamily.TIME, DetailFamily.SPEED);
		final String remaining = context.getString(R.string.notification_status_time_remaining, "~9h 27m");
		assertEquals(remaining + SEP + "9%/h", OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW));
	}

	// --- Expanded view: every family on its own line, the chosen ones first (#361) ---------------

	/** The Current line's value: the signed current, then its windowed average. */
	private String currentWithAverage(int mA, int avgMa) {
		return cur(mA) + SEP + context.getString(R.string.battery_current_avg_line, cur(avgMa));
	}

	/** The expanded view's figures: its text without the personality message it ends with (#469). */
	private String figures(BatteryDO batteryDO, BatteryRateTracker.BatteryRate rate) {
		return withoutMessage(OngoingStatusContent.statusDetailExpanded(context, batteryDO, rate, NOW));
	}

	/** Checks that an expanded text ends with a personality message, whichever it is, and drops it. */
	private String withoutMessage(String expanded) {
		final int figuresEnd = expanded.lastIndexOf('\n');
		assertTrue(expanded, figuresEnd > 0 && personalityMessages(context).contains(expanded.substring(figuresEnd + 1)));
		return expanded.substring(0, figuresEnd);
	}

	private String calculating() {
		return context.getString(R.string.notification_status_calculating);
	}

	private String dash() {
		return context.getString(R.string.battery_value_pending);
	}

	@Test
	public void expanded_listsTheChosenFamiliesFirst_inTheirOrder_thenEveryOtherInThePickersOrder() {
		select(DetailFamily.TIME, DetailFamily.SPEED);
		final String expected = String.join("\n",
				line(R.string.time_remaining, "~9h 27m"),
				line(R.string.drain_rate, "9%/h"),
				line(R.string.battery_current, currentWithAverage(-250, -338)),
				line(R.string.screen_on_drain, calculating()),
				line(R.string.screen_off_drain, calculating()),
				line(R.string.temperature, temp()),
				line(R.string.power_source, "On battery"));
		assertEquals(expected, figures(discharging85(), rateFull(false, 9, -250, -338)));
	}

	@Test
	public void expanded_endsWithThePersonalityMessage_whenEveryFigureIsIn_andTakesTheNextOneInTurn() {
		final List<String> messages = personalityMessages(context);
		final BatteryRateTracker.BatteryRate rate = rateWithScreen(drainInTenths(104), drainInTenths(5));
		final String first = OngoingStatusContent.statusDetailExpanded(context, discharging85(), rate, 0);
		// Premise: nothing is still on its way, which is when the collapsed line would carry the message anyway (#443).
		assertFalse(first, first.contains(calculating()));
		assertTrue(first, first.endsWith("\n" + line(R.string.power_source, "On battery") + "\n" + messages.get(0)));
		final String next = OngoingStatusContent.statusDetailExpanded(context, discharging85(), rate, OngoingStatusContent.PERSONALITY_ROTATION_MS);
		assertTrue(next, next.endsWith("\n" + messages.get(1)));
	}

	@Test
	public void builtNotification_showsTheSameMessage_inBothViews() {
		select();
		final Notification built = NotificationService.buildOngoingNotification(context, discharging85(), rateFull(false, 9, -250, -338));
		final String collapsed = String.valueOf(built.extras.getCharSequence(Notification.EXTRA_TEXT));
		final String expanded = String.valueOf(built.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
		assertTrue(collapsed, personalityMessages(context).contains(collapsed));
		assertTrue(expanded, expanded.endsWith("\n" + collapsed));
	}

	@Test
	public void expanded_whileCharging_putsTheWattsOnTheSpeedLine_andHasNoScreenLines() {
		// The screen split only runs on battery, so charging shows neither line rather than two that can never fill.
		final String expected = String.join("\n",
				line(R.string.notification_label_charge_power, "~10 W"),
				line(R.string.battery_current, currentWithAverage(2000, 1900)),
				line(R.string.time_to_full, "~1h 0m"),
				line(R.string.temperature, temp()),
				line(R.string.power_source, "Charger"));
		assertEquals(expected, figures(charging80(), rateFull(true, 20, 2000, 1900)));
	}

	@Test
	public void expanded_speedLine_fallsBackToTheChargeRate_whenTheWattsAreUnknown() {
		// No voltage reading, so no wattage: the line shows the charge rate instead, and its label says so.
		final String expanded = figures(charging80().setVoltage(0), rateFull(true, 20, 2000, 1900));
		assertTrue(expanded, expanded.startsWith(line(R.string.charge_rate, "20%/h") + "\n"));
		// With no rate either there is no figure to name, so the line keeps the name it leads with while charging.
		final String warmingUp = figures(charging80().setVoltage(0), BatteryRateTracker.BatteryRate.empty(true));
		assertTrue(warmingUp, warmingUp.startsWith(line(R.string.notification_label_charge_power, calculating()) + "\n"));
	}

	@Test
	public void expanded_currentLine_leavesTheAverageOff_untilItsWindowFills() {
		final BatteryRateTracker.BatteryRate noAverage = new BatteryRateTracker.BatteryRate(
				true,
				9,
				false,
				BatteryRateTracker.CurrentAvailability.AVAILABLE,
				-250,
				false,
				0,
				ScreenDrainTracker.ScreenSplit.NONE);
		final String expanded = figures(discharging85(), noAverage);
		assertTrue(expanded, expanded.contains(line(R.string.battery_current, cur(-250)) + "\n"));
	}

	@Test
	public void expanded_readsADash_forFiguresThatAreNotComing() {
		// Full on the charger: the level no longer moves, so no speed, current or time is coming (#359), and the details table shows the same dash.
		final BatteryDO full = new BatteryDO().setLevel(100)
		                                      .setScale(100)
		                                      .setStatus(BatteryManager.BATTERY_STATUS_FULL)
		                                      .setPlugged(BatteryManager.BATTERY_PLUGGED_AC)
		                                      .setTemperature(346);
		final BatteryRateTracker.BatteryRate charging = new BatteryRateTracker.BatteryRate(
				false,
				0,
				true,
				BatteryRateTracker.CurrentAvailability.CALCULATING,
				0,
				false,
				0,
				ScreenDrainTracker.ScreenSplit.NONE);
		final String expected = String.join("\n",
				line(R.string.notification_label_charge_power, dash()),
				line(R.string.battery_current, dash()),
				line(R.string.time_to_full, dash()),
				line(R.string.temperature, temp()),
				line(R.string.power_source, "Charger"));
		assertEquals(expected, figures(full, charging));
	}

	@Test
	public void expanded_withNoRateAtAll_stillListsEveryFamily_inTheBatterysOwnDirection() {
		// A caller with a reading but no rate yet gets the warm-up lines, not a bare temperature.
		final String expanded = figures(discharging85(), null);
		assertEquals(expanded, 7, expanded.split("\n").length);
		assertTrue(expanded, expanded.startsWith(line(R.string.drain_rate, calculating()) + "\n"));
		// The direction comes from the reading, so a charging phone keeps the charging labels and the watts the reading already holds.
		final String charging = figures(charging80(), null);
		assertTrue(charging, charging.startsWith(line(R.string.notification_label_charge_power, "~10 W") + "\n"));
		assertTrue(charging, charging.contains("\n" + line(R.string.time_to_full, calculating()) + "\n"));
		assertEquals("~10 W", OngoingStatusContent.statusDetail(context, charging80(), null, NOW));
	}

	@Test
	public void expanded_atAChargeCap_readsADash_notCalculating() {
		// Samsung "Protect battery" holding 85%: the cable in, NOT_CHARGING, the level standing still and the current a few mA under the floor. Nothing comes
		// until the cap lets go, so the lines must not say "Calculating…" all night, and the collapsed line says the same.
		select(DetailFamily.SPEED, DetailFamily.CURRENT, DetailFamily.TIME);
		final BatteryDO capped = discharging85().setStatus(BatteryManager.BATTERY_STATUS_NOT_CHARGING).setPlugged(BatteryManager.BATTERY_PLUGGED_AC);
		final String expected = String.join("\n",
				line(R.string.drain_rate, dash()),
				line(R.string.battery_current, dash()),
				line(R.string.time_remaining, dash()),
				line(R.string.temperature, temp()),
				line(R.string.power_source, "Charger"));
		assertEquals(expected, figures(capped, BatteryRateTracker.BatteryRate.empty()));
		assertEquals("Not available", OngoingStatusContent.statusDetail(context, capped, BatteryRateTracker.BatteryRate.empty(), NOW));
	}

	@Test
	public void notChargingWithNoCable_isNoChargeCap() {
		// Some phones report NOT_CHARGING on battery, where the level does drop, so a rate missing there is still on its way.
		final BatteryDO unplugged = discharging85().setStatus(BatteryManager.BATTERY_STATUS_NOT_CHARGING);
		final String expanded = figures(unplugged, BatteryRateTracker.BatteryRate.empty());
		assertTrue(expanded, expanded.startsWith(line(R.string.drain_rate, calculating()) + "\n" + line(R.string.battery_current, calculating()) + "\n"));
	}

	@Test
	public void expanded_stillReportingFull_afterUnplugging_keepsTheScreenLines_asTheDetailsTableDoes() {
		// Many phones report full for a while after the cable comes out: a charging status with no plug. The screen split starts at the unplug, so its lines
		// show from then, warming up, as the details table's rows do: every line stays (#361). The other labels follow the status in both places.
		final BatteryDO justUnplugged = new BatteryDO().setLevel(100).setScale(100).setStatus(BatteryManager.BATTERY_STATUS_FULL).setTemperature(346);
		final String expected = String.join("\n",
				line(R.string.notification_label_charge_power, dash()),
				line(R.string.battery_current, dash()),
				line(R.string.screen_on_drain, calculating()),
				line(R.string.screen_off_drain, calculating()),
				line(R.string.time_to_full, dash()),
				line(R.string.temperature, temp()),
				line(R.string.power_source, "On battery"));
		assertEquals(expected, figures(justUnplugged, BatteryRateTracker.BatteryRate.empty(true)));
	}

	/** The full discharging rate, carrying a screen-on / screen-off split (#193) whose overall drain is still warming up. */
	private static BatteryRateTracker.BatteryRate rateWithScreen(ScreenDrainTracker.ScreenDrain on, ScreenDrainTracker.ScreenDrain off) {
		return rateWithScreen(on, off, ScreenDrainTracker.ScreenDrain.NONE);
	}

	/** The full discharging rate, 9 %/h over the last ten minutes, carrying a screen-on / screen-off split and its overall drain (#193, #354). */
	private static BatteryRateTracker.BatteryRate rateWithScreen(
			ScreenDrainTracker.ScreenDrain on,
			ScreenDrainTracker.ScreenDrain off,
			ScreenDrainTracker.ScreenDrain overall) {
		return new BatteryRateTracker.BatteryRate(
				true,
				9,
				false,
				BatteryRateTracker.CurrentAvailability.AVAILABLE,
				-250,
				true,
				-338,
				new ScreenDrainTracker.ScreenSplit(on, off, overall));
	}

	/** A drain known only in tenths of a %/h, with no current: how the session's figures arrive (#193). */
	private static ScreenDrainTracker.ScreenDrain drainInTenths(int tenthsPercentPerHour) {
		return new ScreenDrainTracker.ScreenDrain(false, 0, true, tenthsPercentPerHour);
	}

	@Test
	public void expanded_putsTheScreenOnAndOffLinesUnderCurrent_eachWithTheTimeThatStateWouldLast() {
		// The default choice, Speed · Current · Time. The overall current first, then its split by screen state, as in the details table (#361). 85% at
		// 10.4 %/h lasts 490 min; at 1.5 %/h, 3400 min (#354). Nothing inside a figure can break (a no-break space, a word joiner after the slash), so a line
		// too wide for the shade wraps between figures.
		final ScreenDrainTracker.ScreenDrain on = new ScreenDrainTracker.ScreenDrain(true, -392, true, 104);
		final ScreenDrainTracker.ScreenDrain off = new ScreenDrainTracker.ScreenDrain(true, -56, true, 15);
		final String expected = String.join("\n",
				line(R.string.drain_rate, "9%/h"),
				line(R.string.battery_current, currentWithAverage(-250, -338)),
				line(R.string.screen_on_drain, "\u2212392\u00A0mA" + SEP + "10.4%/\u2060h" + SEP + "~8h\u00A010m"),
				line(R.string.screen_off_drain, "\u221256\u00A0mA" + SEP + "1.5%/\u2060h" + SEP + "~56h\u00A040m"),
				line(R.string.time_remaining, "~9h 27m"),
				line(R.string.temperature, temp()),
				line(R.string.power_source, "On battery"));
		assertEquals(expected, figures(discharging85(), rateWithScreen(on, off)));
	}

	@Test
	public void expanded_saysAScreenStateIsStillCalculating_andShowsWhicheverFigureIsReady() {
		// Screen-on has its current but no level drop yet; screen-off has nothing yet. The two degrade on their own.
		final ScreenDrainTracker.ScreenDrain on = new ScreenDrainTracker.ScreenDrain(true, -392, false, 0);
		final String expanded = figures(discharging85(), rateWithScreen(on, ScreenDrainTracker.ScreenDrain.NONE));
		assertTrue(expanded, expanded.contains(line(R.string.screen_on_drain, "\u2212392\u00A0mA") + "\n"));
		assertTrue(expanded, expanded.contains(line(R.string.screen_off_drain, calculating()) + "\n"));

		// The time hangs on the %/h alone, so a state with no current yet still has one.
		final String rateOnlyExpanded = figures(discharging85(), rateWithScreen(ScreenDrainTracker.ScreenDrain.NONE, drainInTenths(5)));
		assertTrue(rateOnlyExpanded, rateOnlyExpanded.contains(line(R.string.screen_off_drain, "0.5%/\u2060h" + SEP + "~170h\u00A00m") + "\n"));
	}

	// --- Time remaining: the whole cycle, not the last ten minutes (#354) ------------------------

	@Test
	public void timeRemaining_projectsFromTheOverallDrain_onceItIsIn() {
		// The last ten minutes ran at 9 %/h, which would say ~9h 27m. Over the whole time off the charger it has been 1.5 %/h: 85% lasts 3400 min.
		final BatteryRateTracker.BatteryRate rate = rateWithScreen(ScreenDrainTracker.ScreenDrain.NONE, ScreenDrainTracker.ScreenDrain.NONE, drainInTenths(15));

		assertEquals(context.getString(R.string.notification_status_time_remaining, "~56h 40m"), alone(DetailFamily.TIME, discharging85(), rate));
		final String expanded = figures(discharging85(), rate);
		assertTrue(expanded, expanded.contains(line(R.string.time_remaining, "~56h 40m")));
	}

	@Test
	public void timeRemaining_fallsBackToTheTenMinuteRate_whileTheOverallDrainWarmsUp() {
		// Under an hour off the charger, with the screen-on drain already in: the 10-minute 9 %/h stands in, so the estimate is there as it was before.
		final BatteryRateTracker.BatteryRate rate = rateWithScreen(drainInTenths(104), ScreenDrainTracker.ScreenDrain.NONE);

		assertEquals(context.getString(R.string.notification_status_time_remaining, "~9h 27m"), alone(DetailFamily.TIME, discharging85(), rate));
	}

	/** Only the session's figures: the 10-minute window has no rate, as on a phone whose level sat still for the last ten minutes. */
	private static BatteryRateTracker.BatteryRate sessionOnly(ScreenDrainTracker.ScreenDrain overall) {
		return new BatteryRateTracker.BatteryRate(
				false,
				0,
				false,
				BatteryRateTracker.CurrentAvailability.CALCULATING,
				0,
				false,
				0,
				new ScreenDrainTracker.ScreenSplit(ScreenDrainTracker.ScreenDrain.NONE, ScreenDrainTracker.ScreenDrain.NONE, overall));
	}

	@Test
	public void timeRemaining_needsNoTenMinuteRate_onceTheOverallDrainIsIn() {
		// Screen off, the level has not ticked in the last ten minutes, so the window has no rate; the session still does. 85% at 0.5 %/h lasts 170 h.
		assertEquals(context.getString(R.string.notification_status_time_remaining, "~170h 0m"),
				alone(DetailFamily.TIME, discharging85(), sessionOnly(drainInTenths(5))));
	}

	@Test
	public void timeRemaining_atZero_readsNotAvailable_whenOnlyTheOverallDrainIsIn() {
		// The session's rate is in, so a missing estimate means no time is left, not that one is on its way.
		assertEquals("Not available", alone(DetailFamily.TIME, discharging85().setLevel(0), sessionOnly(drainInTenths(15))));
	}

	@Test
	public void builtNotification_isExpandable_whenBreakdownAvailable() {
		final Notification built = NotificationService.buildOngoingNotification(context, discharging85(), rateFull(false, 9, -250, -338));
		final String bigText = String.valueOf(built.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
		assertEquals(figures(discharging85(), rateFull(false, 9, -250, -338)), withoutMessage(bigText));
	}

	/** Stores a value for the show-rate switch #357 removed, as an existing install would have it. */
	private void legacyShowRate(boolean on) {
		PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(context.getString(R.string._pref_key_show_rate_in_notification), on).commit();
	}

	@Test
	public void legacyRateSwitchOff_carriesOverAsTemperatureOnly() {
		legacyShowRate(false);
		// What the switch showed while off: the bare temperature, even with a full rate available.
		assertEquals(temp(), OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW));
		assertEquals(temp(), OngoingStatusContent.statusDetail(context, charging80(), rateFull(true, 20, 2000, 1900), NOW));
	}

	@Test
	public void legacyRateSwitchOff_keepsItsLine_butGetsTheFullExpandedView() {
		// The switch hid the expanded view's rate lines too. Only the line carries over: the expanded view is the everything view for everyone (docs/adr/0003),
		// ordered by the carried-over choice of Temperature alone.
		legacyShowRate(false);
		final Notification built = NotificationService.buildOngoingNotification(context, discharging85(), rateFull(false, 9, -250, -338));
		assertEquals(temp(), String.valueOf(built.extras.getCharSequence(Notification.EXTRA_TEXT)));
		final String expanded = withoutMessage(String.valueOf(built.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)));
		assertEquals(expanded, 7, expanded.split("\n").length);
		assertTrue(expanded, expanded.startsWith(line(R.string.temperature, temp()) + "\n" + line(R.string.drain_rate, "9%/h") + "\n"));
	}

	@Test
	public void legacyRateSwitchOn_carriesOverAsSpeedCurrentTime() {
		legacyShowRate(true);
		final String remaining = context.getString(R.string.notification_status_time_remaining, "~9h 27m");
		assertEquals("9%/h" + SEP + curCollapsed(false, -250) + SEP + remaining,
				OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW));
		final String toFull = context.getString(R.string.notification_status_time_to_full, "~1h 0m");
		assertEquals("~10 W" + SEP + curCollapsed(true, 2000) + SEP + toFull,
				OngoingStatusContent.statusDetail(context, charging80(), rateFull(true, 20, 2000, 1900), NOW));
	}

	@Test
	public void savedChoice_supersedesTheLegacySwitch() {
		legacyShowRate(false);
		select(DetailFamily.SPEED);
		assertEquals("9%/h", OngoingStatusContent.statusDetail(context, discharging85(), rateFull(false, 9, -250, -338), NOW));
	}

	@Test
	public void justUnplugged_everyLineStays_andSaysItIsCalculating() {
		// Nothing is measured yet right after a plug change. The lines stay put and say so, as the details table's rows do (#216), so the notification is
		// expandable even when the collapsed line already shows all that is ready. Narrowing the choice reorders the expanded view and never narrows it.
		select(DetailFamily.TEMPERATURE, DetailFamily.POWER_SOURCE);
		final Notification built = NotificationService.buildOngoingNotification(context, discharging85(), BatteryRateTracker.BatteryRate.empty());
		assertEquals(temp() + SEP + "On battery", String.valueOf(built.extras.getCharSequence(Notification.EXTRA_TEXT)));
		final String expected = String.join("\n",
				line(R.string.temperature, temp()),
				line(R.string.power_source, "On battery"),
				line(R.string.drain_rate, calculating()),
				line(R.string.battery_current, calculating()),
				line(R.string.screen_on_drain, calculating()),
				line(R.string.screen_off_drain, calculating()),
				line(R.string.time_remaining, calculating()));
		assertEquals(expected, withoutMessage(String.valueOf(built.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))));
	}

	@Test
	public void noReadingYet_stillBuildsTheNotification_withoutAPullDown() {
		// The monitoring service builds its first notification this way when no battery reading has arrived, so deciding on the pull-down must not need one.
		final Notification built = NotificationService.buildOngoingNotification(context, null);
		assertEquals("", String.valueOf(built.extras.getCharSequence(Notification.EXTRA_TEXT)));
		assertNull(built.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
	}

	@Test
	public void nullSnapshot_yieldsUnknownTitleAndEmptyDetail() {
		assertEquals("0% · Unknown", OngoingStatusContent.statusTitle(context, null));
		assertEquals("", OngoingStatusContent.statusDetail(context, null, null, NOW));
		assertEquals("", OngoingStatusContent.statusDetailExpanded(context, null, null, NOW));
	}

	// --- Level-mirroring small icon (#235) -------------------------------------------------------

	/** The ongoing small icon at a given level and {@code BatteryManager.BATTERY_STATUS_*} state. */
	private static int iconAt(int level, int status) {
		return OngoingStatusContent.ongoingIconRes(new BatteryDO().setLevel(level).setScale(100).setStatus(status));
	}

	/** Asserts the icon at both ends of a band, so a shifted boundary can't slip through. */
	private static void assertBand(
			int lowLevel,
			int highLevel,
			int status,
			int expectedIcon) {
		assertEquals("level " + lowLevel, expectedIcon, iconAt(lowLevel, status));
		assertEquals("level " + highLevel, expectedIcon, iconAt(highLevel, status));
	}

	@Test
	public void dischargingIcon_mirrorsLevel_atEveryBandBoundary() {
		final int discharging = BatteryManager.BATTERY_STATUS_DISCHARGING;
		assertBand(0, 9, discharging, R.drawable.ic_stat_battery_0_bar);
		assertBand(10, 24, discharging, R.drawable.ic_stat_battery_1_bar);
		assertBand(25, 39, discharging, R.drawable.ic_stat_battery_2_bar);
		assertBand(40, 54, discharging, R.drawable.ic_stat_battery_3_bar);
		assertBand(55, 69, discharging, R.drawable.ic_stat_battery_4_bar);
		assertBand(70, 84, discharging, R.drawable.ic_stat_battery_5_bar);
		assertBand(85, 99, discharging, R.drawable.ic_stat_battery_6_bar);
		assertBand(100, 100, discharging, R.drawable.ic_stat_battery_full);
	}

	@Test
	public void chargingIcon_mirrorsLevel_atEveryBandBoundary() {
		final int charging = BatteryManager.BATTERY_STATUS_CHARGING;
		assertBand(0, 24, charging, R.drawable.ic_stat_battery_charging_20);
		assertBand(25, 39, charging, R.drawable.ic_stat_battery_charging_30);
		assertBand(40, 54, charging, R.drawable.ic_stat_battery_charging_50);
		assertBand(55, 72, charging, R.drawable.ic_stat_battery_charging_60);
		assertBand(73, 87, charging, R.drawable.ic_stat_battery_charging_80);
		assertBand(88, 97, charging, R.drawable.ic_stat_battery_charging_90);
		assertBand(98, 100, charging, R.drawable.ic_stat_battery_charging_full);
	}

	@Test
	public void icon_distinguishesChargingFromDischarging_atTheSameLevel() {
		// Same level, different state → different artwork; the bolt is the only cue for "actively charging".
		assertEquals(R.drawable.ic_stat_battery_6_bar, iconAt(90, BatteryManager.BATTERY_STATUS_DISCHARGING));
		assertEquals(R.drawable.ic_stat_battery_charging_90, iconAt(90, BatteryManager.BATTERY_STATUS_CHARGING));
	}

	@Test
	public void icon_saysUnknown_whenSnapshotUnavailable() {
		// No reading at all must not render as a confident full battery.
		assertEquals(R.drawable.ic_stat_battery_unknown, OngoingStatusContent.ongoingIconRes(null));
	}

	@Test
	public void icon_readsAsFull_whenChargedButStillPlugged() {
		// BATTERY_STATUS_FULL is not CHARGING, so it takes the discharging ladder: a solid battery, no bolt.
		assertEquals(R.drawable.ic_stat_battery_full, iconAt(100, BatteryManager.BATTERY_STATUS_FULL));
	}

	@Test
	public void icon_holdsTheFloor_whenLevelIsNonsensical() {
		// The ladders end at a zero floor, so a negative level can't fall out of the loop untranslated.
		assertEquals(R.drawable.ic_stat_battery_0_bar, iconAt(-1, BatteryManager.BATTERY_STATUS_DISCHARGING));
		assertEquals(R.drawable.ic_stat_battery_charging_20, iconAt(-1, BatteryManager.BATTERY_STATUS_CHARGING));
	}
}
