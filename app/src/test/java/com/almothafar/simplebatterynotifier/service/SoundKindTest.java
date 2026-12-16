package com.almothafar.simplebatterynotifier.service;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * The four kinds of stored sound (#427), which the sound rows, the sound list and the move to bundled sounds all tell apart through {@link SoundKind}. A
 * phone sound's own title needs the phone's sound lookup, so the sound list's tests cover that one.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SoundKindTest {

	private static final String PHONE_DEFAULT = "content://settings/system/notification_sound";
	private static final String PHONE_SOUND = "content://media/internal/audio/media/63";

	private final Context context = ApplicationProvider.getApplicationContext();

	@Test
	public void eachStoredSound_isToldApart() {
		assertEquals(SoundKind.SILENT, SoundKind.of(context, ""));
		assertEquals(SoundKind.BUNDLED, SoundKind.of(context, sparkle()));
		assertEquals(SoundKind.PHONE_DEFAULT, SoundKind.of(context, PHONE_DEFAULT));
		assertEquals(SoundKind.PHONE_SOUND, SoundKind.of(context, PHONE_SOUND));
	}

	@Test
	public void phoneDefault_isStoredAsThePhonesOwnUri() {
		assertEquals(PHONE_DEFAULT, SoundKind.phoneDefaultUri());
	}

	@Test
	public void silent_aBundledSound_andPhoneDefault_areNamedAsTheListNamesThem() {
		assertEquals(context.getString(R.string.pref_ringtone_silent), SoundKind.nameOf(context, ""));
		assertEquals(context.getString(R.string.sound_name_sparkle), SoundKind.nameOf(context, sparkle()));
		assertEquals(context.getString(R.string.sound_choice_phone_default), SoundKind.nameOf(context, PHONE_DEFAULT));
	}

	private String sparkle() {
		return BundledSound.SPARKLE.uri(context).toString();
	}
}
