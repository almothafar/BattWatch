# Alerts follow the phone's silent mode and Do Not Disturb, except the critical alert

By default an alert stays silent while the phone is in silent mode or Do Not Disturb, and the critical alert still sounds through both and through quiet hours (#448). One switch, "Critical alerts still sound", covers all three: a battery about to die is worth waking for (#111), and nothing else the app says is. Quiet hours start off on new installs, since the phone's own Do Not Disturb schedule already covers the night.

## Considered Options

- **Every alert sounds through silent mode and Do Not Disturb**, the default until #448, kept on purpose in #112: turned down in #448. It played a daytime "charged" alert out loud on a phone set to vibrate, and a one-star review complained about an alert sounding in Do Not Disturb.
- **The critical alert follows the phone too**: turned down in #448, for the reason above. A user who wants that turns the switch off.
- **Quiet hours on by default**, set in #111 when every alert sounded through Do Not Disturb: turned down in #448 for new installs. Older installs keep them, see 0008.
