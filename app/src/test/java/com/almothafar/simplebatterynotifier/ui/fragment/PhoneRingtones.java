package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The phone's sound lookup, which Robolectric leaves empty, for the sound screens' tests: every sound is titled "Phone sound" and its URI's last segment,
 * and every sound played is recorded.
 * <p>
 * The title follows a phone, which names an app sound by its URI's last segment, the file name. Code that named a bundled sound through this lookup rather
 * than by its own name would show "sound_knock_knock" here as on a phone, where an empty lookup would hide it.
 */
@Implements(RingtoneManager.class)
public class PhoneRingtones {

	/** The sounds played, in order. A test that reads it clears it first. */
	static final List<Uri> played = new ArrayList<>();

	@Implementation
	protected static Ringtone getRingtone(Context context, Uri uri) {
		final Ringtone ringtone = mock(Ringtone.class);
		when(ringtone.getTitle(any())).thenReturn("Phone sound " + uri.getLastPathSegment());
		doAnswer(invocation -> played.add(uri)).when(ringtone).play();
		return ringtone;
	}
}
