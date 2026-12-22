package com.almothafar.simplebatterynotifier.ui.fragment;

import android.content.Context;

import androidx.preference.CheckBoxPreference;

import com.almothafar.simplebatterynotifier.R;

/**
 * One choice in the sound list (#427) or the vibration pattern list (#449): a radio row whose tap is the pick, in place of the toggle the checkbox row it is
 * built on would make.
 * <p>
 * Built on the checkbox row on purpose, the way Android's own Settings app builds its radio rows ({@code SelectorWithWidgetPreference}): the checkbox row
 * keeps the ticked state, draws it into the widget, and, when accessibility is on, updates the tapped row's widget straight after the tap.
 */
abstract class ChoiceRow extends CheckBoxPreference {

	ChoiceRow(Context context) {
		super(context);
		setWidgetLayoutResource(R.layout.preference_widget_choice);
		setPersistent(false);
		setIconSpaceReserved(false);
	}

	/** Pick this row's choice. */
	@Override
	protected abstract void onClick();
}
