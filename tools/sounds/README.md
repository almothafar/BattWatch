# Bundled alert sounds

`make_sounds.py` makes the nine sounds in `app/src/main/res/raw`. The owner picked them by ear on a listening page (#223).

| Sound | Group | Source |
| --- | --- | --- |
| `sound_clashing_strikes` | Critical | made by the script |
| `sound_error_blips` | Critical | Kenney Interface Sounds, `error_001`, three times |
| `sound_three_tone_zap` | Critical | Kenney Digital Audio, `zapThreeToneDown` |
| `sound_knock_knock` | Warning | made by the script |
| `sound_glass_clinks` | Warning | Kenney Interface Sounds, `glass_001`, twice |
| `sound_stepping_down` | Warning | Kenney Digital Audio, `powerUp3` |
| `sound_ding_dong_up` | Positive | made by the script |
| `sound_sparkle` | Positive | made by the script |
| `sound_confirm_chime` | Positive | Kenney Interface Sounds, `confirmation_004` |

Kenney's packs are CC0 (public domain), from [kenney.nl](https://kenney.nl). The made sounds are the project's own, under the app's licence.

To rebuild, unzip Interface Sounds and Digital Audio into one folder, then run:

```
uv run tools/sounds/make_sounds.py --kenney <that folder>
```

Without `--kenney`, only the four made sounds are rebuilt. Every sound comes out mono, at most 2 s long, and equally loud (-16 LUFS).

The file names are stored in users' settings once they pick a sound, so never rename one.
