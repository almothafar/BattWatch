package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.StringRes;

import com.almothafar.simplebatterynotifier.service.NotificationService;
import com.almothafar.simplebatterynotifier.service.SeverityBucket;

/**
 * The list a sound row (#427) or a vibration row (#449) opens, to pick for the row's {@link SeverityBucket}.
 * <p>
 * A tap stores the pick and plays it. The alert channels are re-created once, when the list is left, rather than on every tap: Android only takes a channel's
 * sound and vibration when the channel is created, and every re-creation adds one more deleted channel to the count the system shows for the app. If the app
 * dies before the list is left, its next start re-creates them (#457).
 *
 * @param <P> what the list picks, compared with {@code equals}
 */
abstract class BucketPickerFragment<P> extends CardPreferenceFragment {

	/** Fragment argument naming the {@link SeverityBucket} the list picks for. */
	private static final String ARG_BUCKET = "bucket";

	private SeverityBucket bucket;
	/** The pick the alert channels were last built with, so leaving re-creates them only after a change. */
	private P applied;

	/**
	 * Tell a new list which bucket it picks for.
	 *
	 * @param list   the new list
	 * @param bucket the bucket its row sets
	 * @param <F>    the kind of list
	 *
	 * @return the same list, with its argument set
	 */
	static <F extends BucketPickerFragment<?>> F pickingFor(F list, SeverityBucket bucket) {
		final Bundle args = new Bundle();
		args.putString(ARG_BUCKET, bucket.name());
		list.setArguments(args);
		return list;
	}

	/**
	 * Read which bucket this list is for.
	 *
	 * @param savedInstanceState unused; the pick is stored on every tap
	 */
	@Override
	public void onCreate(Bundle savedInstanceState) {
		bucket = SeverityBucket.valueOf(requireArguments().getString(ARG_BUCKET));
		super.onCreate(savedInstanceState);
		applied = current();
	}

	/** Title the screen after the row that opened it. */
	@Override
	public void onResume() {
		super.onResume();
		requireActivity().setTitle(titleRes());
	}

	/** Stop the preview, and re-create the alert channels if the pick changed, so the next alert uses it. */
	@Override
	public void onPause() {
		super.onPause();
		stopPreview();
		final P pick = current();
		final Context context = requireContext();
		if (pick.equals(applied)) {
			// The user may have tapped others and come back to it, which leaves the next start nothing to apply.
			NotificationService.forgetPickToApply(context);
			return;
		}
		applied = pick;
		NotificationService.refreshAlertChannelsIfAffected(context, pickKey(context));
	}

	/** @return the bucket this list picks for */
	final SeverityBucket bucket() {
		return bucket;
	}

	/** @return what the bucket uses now: the stored pick, or its default */
	abstract P current();

	/** @return the preference the bucket's pick is stored under */
	abstract String pickKey(Context context);

	/** @return the title of the row that opened this list */
	@StringRes
	abstract int titleRes();

	/** Stop playing the last pick tapped, if it still plays. */
	abstract void stopPreview();
}
