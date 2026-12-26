# The expanded notification follows the family order and never hides a line

The ongoing notification's **expanded** view now renders from the same families as the collapsed line (#361), superseding 0002's "the expanded view stays fixed". Every family gets a line: the chosen ones first in the user's order, then the rest in the picker's order. The expanded view stays the everything view, which is what makes the collapsed line's silent segment-collapse acceptable, so the choice orders it and never filters it. A line with no figure stays put and says why, as the details table's rows do (#216): "Calculating…" while the figure is on its way, "—" when it is not coming.

The old `Live` (current plus watts) and `Average` (average current plus %/h) lines are split by family: the watts and the %/h go to the Speed line, and the two currents share the Current line. The screen-on and screen-off drain lines (#193) follow the Current line wherever it goes, the overall figure and then its split by screen state, which is the details table's order too.

A personality message closes the view, whether or not the figures are in (#469). Before that it only showed on the collapsed line, when no details were chosen or none had a figure yet (ADR 0004), so anyone who kept the default details almost never saw one. It comes last, so where a small screen or large text cuts the view short, the message goes before any figure does. No empty line sets it apart: Android 16 drops empty lines from a notification's text.

## Considered Options

- **Filter the expanded view by the choice**: rejected for the reason above, as in 0002.
- **A separate switch to hide the expanded view's rate lines**, which the old show-rate switch used to do: rejected. The expanded view stays closed until the user drags the notification down, unless it comes first in the shade, where Android opens it by itself (#458), and a switch would be a form of hiding. Revisit if a user asks.
- **Screen lines under Time** (the time remaining is projected from them) **or under Speed** (they are drain figures): rejected. Each line starts with an average current, so it reads best beside the Current line's own average.
- **A switch to turn the closing message off** (#469): not added. It is one line, after all the figures. Revisit if a user asks.

## Consequences

`OngoingStatusContent.statusDetailExpanded()` reads the choice through `expandedOrder()` and always has a line per family, so the notification is expandable whenever there is a battery reading. The labels read "Screen on" / "Screen off" in the notification and the details table alike, since the figures already say it is a drain.
