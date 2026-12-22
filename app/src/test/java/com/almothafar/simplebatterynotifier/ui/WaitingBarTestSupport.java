package com.almothafar.simplebatterynotifier.ui;

import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Objects.isNull;

/**
 * Collects garbage while a message bar waits for another one to leave, which is when {@code SnackbarManager} could lose it (#455).
 */
final class WaitingBarTestSupport {

	private WaitingBarTestSupport() {
	}

	/**
	 * Queue a garbage collection on the main thread. Call it right after the app has asked for the bar that has to wait: by the time the main thread gets to
	 * the collection, the bar in front has started to leave and the waiting one's fonts have loaded. Until then, the loading holds the waiting bar too, and a
	 * collection proves nothing.
	 *
	 * @return whether the collection has run and taken what nothing held, for the test to check: a run told to ignore {@code System.gc()} would prove nothing
	 */
	static AtomicBoolean collectWhileABarWaits() {
		final AtomicBoolean collected = new AtomicBoolean();
		new Handler(Looper.getMainLooper()).post(() -> {
			final WeakReference<Object> garbage = new WeakReference<>(new Object());
			System.gc();
			collected.set(isNull(garbage.get()));
		});
		return collected;
	}
}
