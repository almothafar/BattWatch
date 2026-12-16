package com.almothafar.simplebatterynotifier.service;

import android.content.Context;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The sound a sound setting holds (#431): its kind, its name, what it plays, and that it reads back as it was stored. A phone sound's own title needs the
 * phone's sound lookup, so the sound list's tests cover that one; they also pin the stored strings themselves, which existing installs depend on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SoundPickTest {

	private static final Uri PHONE_DEFAULT = Uri.parse("content://settings/system/notification_sound");
	private static final Uri PHONE_SOUND = Uri.parse("content://media/internal/audio/media/63");

	private final Context context = ApplicationProvider.getApplicationContext();

	@Test
	public void eachKind_isToldApart() {
		assertEquals(SoundPick.Kind.SILENT, SoundPick.silent().kind(context));
		assertEquals(SoundPick.Kind.BUNDLED, sparkle().kind(context));
		assertEquals(SoundPick.Kind.PHONE_DEFAULT, SoundPick.phoneDefault().kind(context));
		assertEquals(SoundPick.Kind.PHONE_SOUND, SoundPick.of(PHONE_SOUND).kind(context));
	}

	@Test
	public void silent_playsNothing_andIsWhatThePhoneListMeansByNoSound() {
		assertNull(SoundPick.silent().uri());
		assertEquals(SoundPick.silent(), SoundPick.of(null));
	}

	@Test
	public void everyOtherKind_playsItsOwnUri() {
		assertEquals(BundledSound.SPARKLE.uri(context), sparkle().uri());
		assertEquals(PHONE_DEFAULT, SoundPick.phoneDefault().uri());
		assertEquals(PHONE_SOUND, SoundPick.of(PHONE_SOUND).uri());
	}

	@Test
	public void silent_aBundledSound_andPhoneDefault_areNamedAsTheListNamesThem() {
		assertEquals(context.getString(R.string.pref_ringtone_silent), SoundPick.silent().name(context));
		assertEquals(context.getString(R.string.sound_name_sparkle), sparkle().name(context));
		assertEquals(context.getString(R.string.sound_choice_phone_default), SoundPick.phoneDefault().name(context));
	}

	@Test
	public void eachKind_readsBackAsItWasStored() {
		for (SoundPick pick : List.of(SoundPick.silent(), sparkle(), SoundPick.phoneDefault(), SoundPick.of(PHONE_SOUND))) {
			SoundBucket.WARNING.storeSound(context, pick);

			assertEquals(pick, SoundBucket.WARNING.sound(context));
		}
	}

	private SoundPick sparkle() {
		return SoundPick.of(BundledSound.SPARKLE.uri(context));
	}
}
