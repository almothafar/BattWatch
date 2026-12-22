# A default that makes the app louder reaches new installs only

When a default changes, a change that makes the app quieter reaches every install, and one that makes it louder reaches new installs only (#448): nobody should find their phone sounding where it used to stay quiet without having chosen that. So "Play alerts in silent mode and Do Not Disturb" has a new key, which leaves unread the old "Mute alerts in silent mode" that opening Notification behaviour had stored off on most installs, and an install that had that old switch on gets "Play critical alerts in silent mode and Do Not Disturb" saved off, since it heard no critical alert there before. Quiet hours went off for new installs only, and `BattWatchApplication` saves them on for an older install that had nothing saved; settings restored from a backup count as an older install's, whatever the new phone's install times say.

This is about where an alert can be heard or felt, not how it feels there. The critical alert's longer vibration pattern (#449, [0010](0010-each-alert-level-has-its-own-vibration-pattern.md)) reached every install, because the alert already vibrated everywhere it does now.

## Considered Options

- **The quieter change for new installs only**: turned down in #448. The old default was the problem being fixed, and anyone who wants every alert to play in Do Not Disturb switches it back once.
- **The louder change for everyone**: turned down in #448. An install that never opened Notification behaviour has had quiet hours on all along, and turning them off would let alerts sound at night that never did.
