package com.almothafar.simplebatterynotifier.ui;

import android.app.Activity;
import android.app.Dialog;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.regex.Pattern;

import static java.util.Objects.nonNull;

/**
 * Tells the user how to keep monitoring running, in one of two variants that {@code MainActivity} chooses between: the outage popup, shown when the app opens
 * and finds monitoring was off (#410), and the tip, shown once on the first launch of a fresh install, before any outage (#411).
 * <p>
 * Some phones stop background apps on top of Android's own battery optimization. Huawei's App launch setting blocks both the restart after an update and the
 * one after a reboot (#385), and an app can neither change it nor open its screen. So the popup names no phone maker: it points at dontkillmyapp.com, a web
 * search for the phone's own model, or an AI assistant. The outage popup also offers the battery-optimization list while the app is still optimized, the one
 * such setting every app may open. The tip keeps to the advice alone.
 * <p>
 * A {@link DialogFragment} rather than a bare dialog so it survives a rotation: by then monitoring is running and the tip is recorded as shown, so
 * {@code MainActivity} would show neither variant a second time, and a dialog that died with the old instance would be gone before the user had read it. The
 * variant travels in the fragment's arguments for the same reason.
 */
public class KeepMonitoringDialog extends DialogFragment {

	/** The tag the popup is shown under in the fragment manager. Both variants share it, so a screen never holds two popups at once. */
	public static final String FRAGMENT_TAG = "KeepMonitoringDialog";

	/** The fragment-result key the tip sets when one of its buttons closes it, so the screen can show what the tip held back (#411). */
	public static final String TIP_CLOSED = "KeepMonitoringDialog.tipClosed";

	/** The {@link #TIP_CLOSED} result's flag: true when Search how took the user to their search app, so the screen waits for them to come back. */
	public static final String LEFT_FOR_SEARCH = "leftForSearch";

	private static final String ARG_FIRST_LAUNCH_TIP = "firstLaunchTip";

	/**
	 * The popup that reports an outage (#410).
	 *
	 * @return a new outage popup, ready to show
	 */
	public static KeepMonitoringDialog outage() {
		return new KeepMonitoringDialog();
	}

	/**
	 * The tip shown once on the first launch of a fresh install (#411).
	 *
	 * @return a new tip, ready to show
	 */
	public static KeepMonitoringDialog firstLaunchTip() {
		final Bundle arguments = new Bundle();
		arguments.putBoolean(ARG_FIRST_LAUNCH_TIP, true);

		final KeepMonitoringDialog tip = new KeepMonitoringDialog();
		tip.setArguments(arguments);
		return tip;
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		final Activity activity = requireActivity();
		final MaterialAlertDialogBuilder builder = isFirstLaunchTip() ? tipBuilder(activity) : outageBuilder(activity);

		// A stray tap beside the popup, or Back, would throw away advice the user gets only here, so only its buttons close it. Set on the fragment rather
		// than the dialog, which the fragment would otherwise reset to its own default.
		setCancelable(false);
		return builder.create();
	}

	@Override
	public void onStart() {
		super.onStart();
		// The site name is a link, and a dialog's message view follows links only with a movement method. The view exists only once the dialog is showing.
		final TextView message = requireDialog().findViewById(android.R.id.message);
		message.setMovementMethod(LinkMovementMethod.getInstance());
	}

	/**
	 * Whether this is the first-launch tip rather than the outage popup.
	 *
	 * @return true for the tip
	 */
	boolean isFirstLaunchTip() {
		final Bundle arguments = getArguments();
		return nonNull(arguments) && arguments.getBoolean(ARG_FIRST_LAUNCH_TIP);
	}

	/**
	 * The outage popup: what happened, then the advice, with the battery-optimization list offered until the app is exempt.
	 *
	 * @param activity the activity the popup belongs to
	 *
	 * @return the builder, ready to create
	 */
	private static MaterialAlertDialogBuilder outageBuilder(Activity activity) {
		final String outage = activity.getString(R.string.monitoring_off_message) + "\n\n";
		final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.monitoring_off_title)
				.setMessage(message(activity, outage))
				.setPositiveButton(R.string.keep_monitoring_search, (dialog, which) -> searchHow(activity))
				.setNegativeButton(android.R.string.ok, null);
		// Once the app is exempt the advice has been taken, and the list would show the user nothing left to change.
		if (!SystemService.isIgnoringBatteryOptimizations(activity)) {
			builder.setNeutralButton(R.string.keep_monitoring_battery_settings, (dialog, which) -> openBatteryOptimizationSettings(activity));
		}
		return builder;
	}

	/**
	 * The first-launch tip: the advice alone. Either button reports {@link #TIP_CLOSED}, because the screen holds back the notification-permission bar until
	 * the tip is gone, so the bar does not run out its time unread beneath it. Search how also says whether it left the app, since a bar shown then would run
	 * out its time behind the search app instead.
	 *
	 * @param activity the activity the tip belongs to
	 *
	 * @return the builder, ready to create
	 */
	private MaterialAlertDialogBuilder tipBuilder(Activity activity) {
		return new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.keep_monitoring_title)
				.setMessage(message(activity, ""))
				.setPositiveButton(R.string.keep_monitoring_search, (dialog, which) -> {
					final boolean leftForSearch = searchHow(activity);
					reportTipClosed(leftForSearch);
				})
				.setNegativeButton(R.string.keep_monitoring_got_it, (dialog, which) -> reportTipClosed(false));
	}

	/**
	 * Tell the screen the tip is gone, so it can show the bar the tip held back.
	 *
	 * @param leftForSearch whether Search how took the user to their search app
	 */
	private void reportTipClosed(boolean leftForSearch) {
		final Bundle result = new Bundle();
		result.putBoolean(LEFT_FOR_SEARCH, leftForSearch);
		getParentFragmentManager().setFragmentResult(TIP_CLOSED, result);
	}

	/**
	 * The popup's text: whatever leads in, then the advice, with the site name as a link.
	 * <p>
	 * The site comes in through a placeholder rather than being written into each translation, so the link target cannot drift from the text that carries it.
	 *
	 * @param context a context for the strings
	 * @param lead    the text before the advice, empty for none
	 *
	 * @return the message, its site name linked
	 */
	private static CharSequence message(Context context, String lead) {
		final String site = context.getString(R.string.dontkillmyapp_site);
		final SpannableString message = new SpannableString(lead + context.getString(R.string.keep_monitoring_message, site));
		Linkify.addLinks(message, Pattern.compile(Pattern.quote(site)), "https://");
		return message;
	}

	/**
	 * Open the phone's default search app on a query about keeping apps running on this phone.
	 * <p>
	 * {@code ACTION_WEB_SEARCH} rather than a search engine's address: the user's own search app answers, and the app hardcodes no engine. The query carries
	 * the maker and model because the steps differ between phones, and it is written in the app's language so the results are too.
	 *
	 * @param activity the activity to start the search from, and to show the toast on when no app can search
	 *
	 * @return true when a search app opened, false when none could and the toast said so
	 */
	private static boolean searchHow(Activity activity) {
		final String phone = (Build.MANUFACTURER + " " + Build.MODEL).trim();
		final String query = activity.getString(R.string.keep_monitoring_search_query, phone);
		final Intent search = new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query);
		try {
			activity.startActivity(search);
			return true;
		} catch (ActivityNotFoundException e) {
			Toast.makeText(activity, R.string.no_search_app, Toast.LENGTH_SHORT).show();
			return false;
		}
	}

	/**
	 * Open the system's battery-optimization list, where the app can be exempted.
	 * <p>
	 * {@code ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS} rather than the one-tap {@code ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS} prompt: the prompt needs
	 * the {@code REQUEST_IGNORE_BATTERY_OPTIMIZATIONS} permission, which Play grants only to apps whose core function genuinely requires it. The list needs no
	 * permission and costs the user one extra tap.
	 *
	 * @param activity the activity to open the list from, and to show the toast on when the phone has no such screen
	 */
	private static void openBatteryOptimizationSettings(Activity activity) {
		try {
			activity.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
		} catch (ActivityNotFoundException e) {
			Toast.makeText(activity, R.string.no_battery_settings, Toast.LENGTH_SHORT).show();
		}
	}
}
