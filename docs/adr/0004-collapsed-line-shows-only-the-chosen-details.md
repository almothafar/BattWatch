# The collapsed line shows only the chosen notification details

The status notification's collapsed line shows the notification details the user chose and no others (#359): showing one they left out overrides their choice, and it would then swap itself out when the chosen figures arrive, which reads as the line changing on its own. When none of the chosen details has a figure yet, the line shows a personality message until one arrives (#443), the same rotating line a choice of no details shows (#360). When none of them is coming, because this phone can't report them, the battery is full or held at a charge cap, or no time is left to estimate (#390), it says "Not available" instead: that tells the user to choose another detail, and a personality message there would hide it. The expanded view keeps "Calculating…" on each line still on its way (ADR 0003), so what is coming stays one drag away.

## Considered Options

- **A known figure while the chosen ones warm up**, such as the temperature: turned down in #359. The title already shows the level and whether the phone is charging, so the stand-in would in practice always be the temperature.
- **"Calculating…" while the chosen details are on their way**: the line's first wording (#359), replaced in #443. It looks stuck, and on a phone that reports its current in mA it can last until the app's mA check finishes (#440).
