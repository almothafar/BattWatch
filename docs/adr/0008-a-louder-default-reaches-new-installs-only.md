# A default that makes the app louder reaches new installs only

When a default changes, a change that makes the app quieter reaches every install, and one that makes it louder reaches new installs only (#448): nobody should find their phone sounding where it used to stay quiet without having chosen that. So the mute switch moved to a new key, which leaves unread the `false` that opening Notification behaviour had stored on most installs, while quiet hours went off for new installs only, and `BattWatchApplication` saves them on for an older install that had nothing saved. The one exception is an install that had turned muting on: unless it had also turned off "Critical alerts ignore quiet hours", its critical alert now sounds through silent mode and Do Not Disturb too, because that switch covers both now (0007) and saving it off would silence the alert in quiet hours as well.

## Considered Options

- **The quieter change for new installs only**: turned down in #448. The old default was the problem being fixed, and anyone who wants every alert to sound through Do Not Disturb switches it back once.
- **The louder change for everyone**: turned down in #448. An install that never opened Notification behaviour has had quiet hours on all along, and turning them off would let alerts sound at night that never did.
