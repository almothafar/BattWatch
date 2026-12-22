# The charge-connected notification sounds

The charge-connected message is a silent toast by default. A user only gets it as a notification by switching the charge notification style to "Notification", which is asking to be told, so that notification sounds, with the Default sound the full-battery alert also uses (`SeverityBucket.DEFAULT`). During quiet hours it posts on the silent channel (#111).

## Considered Options

- **The silent channel, or a low-importance one, at all hours**: turned down in #288, closed as not planned. The sound is what choosing the notification style asks for, and plugging in a phone that is already full dings too, which is a wanted nudge.
- **A channel and sound of its own**, apart from the full-battery alert's: turned down in #288. The sharing is on purpose: #308 renamed the "Full" sound to "Default" because this message uses it.
