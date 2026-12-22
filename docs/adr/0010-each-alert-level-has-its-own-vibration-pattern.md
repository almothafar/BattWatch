# Each alert level has its own vibration pattern

Alerts vibrate with a pattern per severity, so they can be told apart by feel (#449): three long buzzes for the critical level, one tap and then two quick taps for the warning level, and the two buzzes every alert had before for the rest. Each level has a row under Vibrate that picks one of five patterns, the same way and for the same alerts as its sound row. The timings were chosen by feeling them on a phone, and `VibrationPattern` holds them.

## Considered Options

- **One pattern in three lengths** (short, normal, long): turned down in #449. A pattern tells the levels apart by feel, a length doesn't.
- **Patterns built in, with no setting**: turned down in #449, since letting users choose is what the issue was about.
- **A switch that turns the patterns off**: turned down in #449. Picking Two buzzes on every row already does that.
- **A small dialog for picking**, as #449's mock drew it: turned down when it was built. It closes at the first tap, so trying five patterns would mean opening it five times, and each pick would re-create the alert channels. The full list works like the sound list: tap as many as you like, and the channels are re-created once, on leaving, or at the next start if the app died with the list open (#457).
- **Checking before each alert for a pick the channels don't have**, as #457 suggested: turned down when the fix was built. The check would run on every battery change too, so it would re-create the channels while the user is still trying patterns out. Only the app's start looks for one.
- **One short buzz and One long buzz as the two extra choices**: felt on the phone next to Five quick taps and Heartbeat, and not picked.
