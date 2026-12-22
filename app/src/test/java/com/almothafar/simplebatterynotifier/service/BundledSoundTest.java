package com.almothafar.simplebatterynotifier.service;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import com.almothafar.simplebatterynotifier.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * {@link BundledSound} and {@link SeverityBucket} (#426): every bundled sound is a real file its URI finds, and each bucket starts on the sound picked for it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BundledSoundTest {

	private final Context context = ApplicationProvider.getApplicationContext();

	/**
	 * Resolved the way the system resolves a channel's sound: by the file name in the URI, not by a resource ID. A URI that named a missing or renamed file
	 * would post the alert with no sound at all.
	 */
	@Test
	public void everyUri_findsAnOggFile() throws IOException {
		for (BundledSound sound : BundledSound.values()) {
			final Uri uri = sound.uri(context);
			assertEquals(ContentResolver.SCHEME_ANDROID_RESOURCE, uri.getScheme());
			assertEquals(context.getPackageName(), uri.getAuthority());

			final List<String> path = uri.getPathSegments();
			final Resources resources = context.getResources();
			final int id = resources.getIdentifier(path.get(1), path.get(0), uri.getAuthority());
			assertNotEquals(sound + ": " + uri + " names no resource", 0, id);
			try (InputStream file = resources.openRawResource(id)) {
				final byte[] magic = new byte[4];
				assertEquals(4, file.read(magic));
				assertEquals(sound + " is not an Ogg file", "OggS", new String(magic, StandardCharsets.US_ASCII));
			}
		}
	}

	@Test
	public void everyUri_readsBackAsItsSound() {
		for (BundledSound sound : BundledSound.values()) {
			assertSame(sound, BundledSound.fromUri(context, sound.uri(context)));
		}
	}

	@Test
	public void phoneSounds_andSilent_areNotBundled() {
		assertNull(BundledSound.fromUri(context, Uri.parse("content://settings/system/notification_sound")));
		assertNull(BundledSound.fromUri(context, Uri.parse("content://media/internal/audio/media/63")));
		assertNull(BundledSound.fromUri(context, null));
	}

	@Test
	public void everySound_hasItsOwnName() {
		final Set<String> names = new HashSet<>();
		for (BundledSound sound : BundledSound.values()) {
			assertTrue(sound + " shares its name with another sound", names.add(context.getString(sound.nameRes())));
		}
	}

	@Test
	public void eachBucket_startsOnTheSoundPickedForIt() {
		assertSame(BundledSound.FALLING_ZAPS, SeverityBucket.CRITICAL.defaultSound());
		assertSame(BundledSound.LOW_QUESTION, SeverityBucket.WARNING.defaultSound());
		assertSame(BundledSound.CONFIRM_RISE, SeverityBucket.DEFAULT.defaultSound());
	}

	@Test
	public void forSoundKey_findsEachBucket_andNothingElse() {
		assertSame(SeverityBucket.CRITICAL, SeverityBucket.forSoundKey(context, context.getString(R.string._pref_key_notifications_alert_sound_ringtone)));
		assertSame(SeverityBucket.WARNING, SeverityBucket.forSoundKey(context, context.getString(R.string._pref_key_notifications_warning_sound_ringtone)));
		assertSame(SeverityBucket.DEFAULT, SeverityBucket.forSoundKey(context, context.getString(R.string._pref_key_notifications_full_sound_ringtone)));
		assertNull(SeverityBucket.forSoundKey(context, context.getString(R.string._pref_key_notifications_vibrate)));
		assertNull(SeverityBucket.forSoundKey(context, null));
	}
}
