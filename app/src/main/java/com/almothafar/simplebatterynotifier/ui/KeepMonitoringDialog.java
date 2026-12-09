package com.almothafar.simplebatterynotifier.ui;

import android.app.Activity;
import android.app.Dialog;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Log;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.almothafar.simplebatterynotifier.R;
import com.almothafar.simplebatterynotifier.service.SystemService;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.regex.Pattern;

/**
 * Tells the user that monitoring was off until they opened the app, and how to keep it running (#410).
 * <p>
 * Some phones stop background apps on top of Android's own battery optimization. Huawei's App launch setting blocks both the restart after an update and the
 * one after a reboot (#385), and an app can neither change it nor open its screen. So the popup names no phone maker: it points at dontkillmyapp.com, a web
 * search for the phone's own model, or an AI assistant, and offers the battery-optimization list while the app is still optimized, the one such setting
 * every app may open.
 * <p>
 * A {@link DialogFragment} rather than a bare dialog so it survives a rotation: {@code MainActivity} asks whether to show it only on a cold open, so a dialog
 * that died with the old instance would not come back.
 */
public class KeepMonitoringDialog extends DialogFragment {

	/** The tag the popup is shown under in the fragment manager. */
	public static final String FRAGMENT_TAG = "KeepMonitoringDialog";

	private static final String TAG = "KeepMonitoringDialog";

	/**
	 * Whether monitoring was down when the app opened, as opposed to about to start for the first time.
	 * <p>
	 * Nothing in the app turns monitoring off, so a service that is not running on a cold open is always an outage, with one exception: the first launch of a
	 * fresh install, when it has never run. An install updated from an earlier version counts as opened before even without the marker, because the versions
	 * before #410 never wrote it, and the outage that the very update shipping this causes on a Huawei phone would otherwise be the one left unreported.
	 *
	 * @param serviceRunning whether {@code PowerConnectionService} was running as the app opened
	 * @param openedBefore   whether an earlier launch has been recorded
	 * @param freshInstall   whether this install has never been updated
	 *
	 * @return true when the popup is owed
	 */
	public static boolean monitoringWasOff(boolean serviceRunning, boolean openedBefore, boolean freshInstall) {
		return !serviceRunning && (openedBefore || !freshInstall);
	}

	/**
	 * Whether this install has never been updated: its first install and its last update are the same moment.
	 *
	 * @param context any context of this app
	 *
	 * @return true for an install that no update has replaced yet
	 */
	public static boolean isFreshInstall(Context context) {
		try {
			final PackageInfo info = ownPackageInfo(context);
			return info.firstInstallTime == info.lastUpdateTime;
		} catch (PackageManager.NameNotFoundException e) {
			// The app can always resolve its own package. Were it ever to fail, a fresh install is the safe answer: no outage reported rather than a false one.
			Log.w(TAG, "Unable to read this app's install times", e);
			return true;
		}
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		final Activity activity = requireActivity();
		final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.monitoring_off_title)
				.setMessage(message(activity))
				.setPositiveButton(R.string.keep_monitoring_search, (dialog, which) -> searchHow(activity))
				.setNegativeButton(android.R.string.ok, null);
		// Once the app is exempt the advice has been taken, and the list would show the user nothing left to change.
		if (!SystemService.isIgnoringBatteryOptimizations(activity)) {
			builder.setNeutralButton(R.string.keep_monitoring_battery_settings, (dialog, which) -> openBatteryOptimizationSettings(activity));
		}

		final Dialog dialog = builder.create();
		// A stray tap beside the popup would throw away the only explanation of the outage the user will get. Back still closes it.
		dialog.setCanceledOnTouchOutside(false);
		return dialog;
	}

	@Override
	public void onStart() {
		super.onStart();
		// The site name is a link, and a dialog's message view follows links only with a movement method. The view exists only once the dialog is showing.
		final TextView message = requireDialog().findViewById(android.R.id.message);
		message.setMovementMethod(LinkMovementMethod.getInstance());
	}

	/**
	 * The popup's text: what happened, then the advice, with the site name as a link.
	 * <p>
	 * The site comes in through a placeholder rather than being written into each translation, so the link target cannot drift from the text that carries
	 * it.
	 *
	 * @param context a context for the strings
	 *
	 * @return the message, its site name linked
	 */
	static CharSequence message(Context context) {
		final String site = context.getString(R.string.dontkillmyapp_site);
		final SpannableString message = new SpannableString(context.getString(R.string.monitoring_off_message) + "\n\n"
		                                                    + context.getString(R.string.keep_monitoring_message, site));
		Linkify.addLinks(message, Pattern.compile(Pattern.quote(site)), "https://");
		return message;
	}

	/**
	 * Open the phone's default search app on a query about keeping apps running on this phone.
	 * <p>
	 * {@code ACTION_WEB_SEARCH} rather than a search engine's address: the user's own search app answers, and the app hardcodes no engine. The query carries
	 * the maker and model because the steps differ between phones, and it is written in the app's language so the results are too.
	 */
	private static void searchHow(Activity activity) {
		final String phone = (Build.MANUFACTURER + " " + Build.MODEL).trim();
		final String query = activity.getString(R.string.keep_monitoring_search_query, phone);
		final Intent search = new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query);
		try {
			activity.startActivity(search);
		} catch (ActivityNotFoundException e) {
			Toast.makeText(activity, R.string.no_search_app, Toast.LENGTH_SHORT).show();
		}
	}

	/**
	 * Open the system's battery-optimization list, where the app can be exempted.
	 * <p>
	 * {@code ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS} rather than the one-tap {@code ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS} prompt: the prompt needs
	 * the {@code REQUEST_IGNORE_BATTERY_OPTIMIZATIONS} permission, which Play grants only to apps whose core function genuinely requires it. The list needs no
	 * permission and costs the user one extra tap.
	 */
	private static void openBatteryOptimizationSettings(Activity activity) {
		try {
			activity.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
		} catch (ActivityNotFoundException e) {
			Toast.makeText(activity, R.string.no_battery_settings, Toast.LENGTH_SHORT).show();
		}
	}

	/**
	 * This app's own package info, through the overload each API level accepts.
	 */
	private static PackageInfo ownPackageInfo(Context context) throws PackageManager.NameNotFoundException {
		final PackageManager packageManager = context.getPackageManager();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			return packageManager.getPackageInfo(context.getPackageName(), PackageManager.PackageInfoFlags.of(0));
		}
		return legacyPackageInfo(packageManager, context.getPackageName());
	}

	/**
	 * The int-flags {@code getPackageInfo}, deprecated from API 33 and the only overload below it.
	 */
	@SuppressWarnings("deprecation")
	private static PackageInfo legacyPackageInfo(PackageManager packageManager, String packageName) throws PackageManager.NameNotFoundException {
		return packageManager.getPackageInfo(packageName, 0);
	}
}
