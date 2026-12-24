package com.almothafar.simplebatterynotifier.ui;

import org.junit.Test;

/**
 * The classes the foss build is checked for ({@code NoGoogleLibrariesTest}) are in the play build under those names, so that check still looks for real ones.
 */
public class ReviewLibraryClassesTest {

	@Test
	public void theClassesTheFossBuildMustNotHave_areInThisOne() throws ClassNotFoundException {
		for (final String name : ReviewLibraryClasses.NAMES) {
			Class.forName(name);
		}
	}
}
