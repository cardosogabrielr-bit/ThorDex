# ThorDex

**A second-screen companion app for dual-screen Android handhelds, built for monster-catching RPGs.**

Play on the top screen. ThorDex watches it with on-device OCR and turns the bottom screen into a live battle assistant: it recognizes the wild Pokémon you just met, tells you which member of your team to send, what it is weak to and where to find it in the game you are playing — fully offline.

Made for the **AYN Thor** (1240×1080 bottom screen, landscape), and it should work on other dual-screen devices such as the AYANEO Pocket DS or Retroid Dual setups.

> Not affiliated with, endorsed or sponsored by Nintendo, Game Freak, Creatures or The Pokémon Company. See [Disclaimer](#disclaimer).

---

## Features

- **Live OCR of the top screen** — reads "Wild X appeared!", trainer send-outs, catch messages and the enemy HUD (name + level). Runs offline with Google ML Kit.
- **Recommended Pokémon** — scores every team member against the enemy using the real damage formula, STAB, type chart, speed and the enemy's predicted moveset (the last four level-up moves for its level in that game).
- **Per-game rules** — the type chart, physical/special split, abilities, old typings and base stats follow the generation of the selected game. Every rule can be overridden for ROM hacks.
- **Weaknesses & resistances** — for the enemy, for any Pokédex entry and for your whole team.
- **Where to find** — encounter locations, method, levels and rates for the selected game (Gen 1 to Sword/Shield).
- **Team builder** — six slots, level, moves picked from what the species can learn *in that game* (level, TM/HM, tutor).
- **Builds** — offline competitive sets from Smogon (Gen 1–9), with each move checked against the current game ("TM 24", "Not in FireRed").
- **Regional Pokédex** — seen / caught tracking per game, fed automatically by the OCR, with game-accurate sprites for Gen 1–5 and default sprites for all 1,025 species.
- **About page** — licenses, support links and the other apps by the author.

## Requirements

- Android 12 or newer (built for Android 13 on the AYN Thor), ARM64.
- About 120 MB of free space (offline database + sprites).

## Install

1. Download the latest `ThorDex-vX.Y.Z.apk` from [Releases](../../releases).
2. Install it on the handheld (allow installs from unknown sources when asked).
3. Open ThorDex **on the bottom screen**.
4. **Game** tab → pick the game you are playing.
5. **Team** tab → add your team and their moves (or tap *Use* on a build).
6. **Battle** tab → *Start live OCR*, accept the screen-capture prompt and start a battle on the top screen.

### Skip the screen-capture prompt (optional)

Android asks for screen-capture consent every session. To allow it permanently, connect the device to a PC once and run:

```
adb shell appops set com.gabriel.thordex PROJECT_MEDIA allow
```

After that, OCR starts by itself when the app opens (toggle in the Game tab).

## Build from source

```
git clone https://github.com/cardosogabrielr-bit/ThorDex.git
```

Open the folder in Android Studio and press **Run**, or run `./gradlew assembleDebug`. Every push to `main` is built by GitHub Actions; tags `v*` publish a release with the APK.

With the device connected over adb, each debug build also runs the `grantOcrPermission` task (the command above) automatically.

## Roadmap

- OCR team updater (name, level and moveset read from any screen)
- EV yield on the Pokédex, encounter / defeat counters
- EV tracking per team member (held items, Pokérus, manual calibration)
- Downloadable sprite and theme packs
- Camera mode (game on a TV, plushies and cards "in the wild")

Ideas and bug reports are welcome in [Issues](../../issues).

## Support

ThorDex is free. Ko-fi, Pix and Discord links are coming soon and will also be listed on the app's About page.

## Disclaimer

ThorDex is a free, non-commercial fan project. Pokémon and all related names, characters and images are trademarks and © of Nintendo, Game Freak, Creatures and The Pokémon Company. Game data comes from [PokeAPI](https://github.com/PokeAPI/pokeapi), sprites from [PokeAPI/sprites](https://github.com/PokeAPI/sprites) and competitive sets from [pkmn/smogon](https://github.com/pkmn/smogon) / Smogon University. ThorDex does not include or distribute any game ROMs.

## License

© 2026 Gabriel Cardoso. All rights reserved — free for personal use. Third-party licenses are listed in [NOTICE.md](NOTICE.md) and on the app's About page.
