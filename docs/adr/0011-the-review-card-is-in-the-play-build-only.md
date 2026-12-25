# Google's review card is in the Play build only

BattWatch asks for a review with Google Play's in-app review card (#172). The card's library is closed source, which F-Droid refuses (#4), so the app has two builds from one branch: `play`, uploaded to Google Play, and `foss`, for F-Droid and an APK outside Play (#436). They differ in one class, `ui/ReviewCard`: the play one asks Google Play for the card, and the foss one does nothing. Everything else, the version included, is shared, and a test in `src/testFoss` fails if a closed-source Google library reaches the foss build. The GPL doesn't allow combining the app with a closed-source library, so the README's License section adds an exception for this one, and contributors agree to it by opening a pull request.

The card may come up after three seconds on Battery insights, when the battery's health is Excellent or Good by a reading the app trusts, the level is above the warning level, no high-temperature alert is on, the app has been in use for 14 days, and the last ask is 120 days old. Google decides whether it shows: it limits how often, and skips a user who has already reviewed. "Rate on Google Play" in the Send feedback menu is in both builds and opens the Play page, because Google says a button must not ask for a card that may not come.

## Considered Options

- **Our own message with a Rate button**: turned down in #172. It needs no Google library and always shows, but Google Play doesn't tell an app who has already reviewed, so it would go on asking people who have, and it sends them out of the app to rate.
- **One build that skips the card at runtime on phones without Google Play**: turned down in #172. The library would still be in every copy, so F-Droid would refuse the app.
- **Asking "Do you like BattWatch?" first, and showing the card to those who say yes**: Google's rules for the card forbid it.
