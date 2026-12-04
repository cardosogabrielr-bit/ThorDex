# ThorDex

**A second-screen companion app for dual-screen Android handhelds, built for monster-catching RPGs.**

Play on the top screen. ThorDex watches it with on-device OCR and turns the bottom screen into a live battle assistant: it recognizes the wild Pokémon you just met, tells you which member of your team to send, what it is weak to and where to find it in the game you are playing — fully offline.

Made for the **AYN Thor** (1240×1080 bottom screen, landscape). On **single-screen** phones and handhelds it runs as a **floating panel** over the game, and it can also read a game playing on a **TV through the camera**.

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
- **Pokémon Champions** — selectable as a game: its own roster (with Megas), stats, learnsets, move changes and Smogon sets for VGC 2026 / OU / Battle Stadium. Battle-only, level 50.
- **Floating panel for single-screen devices** — a draggable bubble over the game; tap it for the recommendation and weaknesses. The magnifier next to it starts live OCR (or scans right now) without leaving the game. Hidden from the OCR capture.
- **Notification with the current Pokémon** — the live-OCR notification shows the enemy, who to send and its weaknesses, with *Open*, *Mark caught* and *Pause OCR* buttons, plus an optional pop-up at the top of the screen for each new Pokémon.
- **Game on TV** — point the rear camera at the TV; the same OCR identifies the Pokémon.
- **Battery-aware OCR** — capture only at read time, skips unchanged frames, slows down when idle, with the screen off or when the device is hot. Fast / Balanced / Battery saver modes.
- **About page** — licenses, support links and the other apps by the author.

## Requirements

- Android 8.0 or newer, ARM64 (tested on the AYN Thor, Android 13).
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
- Doubles-aware recommendations for Pokémon Champions / VGC
- Camera recognition of plushies and cards "in the wild"

Ideas and bug reports are welcome in [Issues](../../issues).

## Support

ThorDex is free, with a single light banner at the bottom of the app (never over the game, in the floating panel or in notifications). A consent prompt is shown where the law requires it. Ko-fi, Pix and Discord links are coming soon and will also be listed on the app's About page.

## Disclaimer

ThorDex is a free, non-commercial fan project. Pokémon and all related names, characters and images are trademarks and © of Nintendo, Game Freak, Creatures and The Pokémon Company. Game data comes from [PokeAPI](https://github.com/PokeAPI/pokeapi) and [pokemon-champions-data](https://github.com/otterlyclueless/pokemon-champions-data) (CC BY 4.0), sprites from [PokeAPI/sprites](https://github.com/PokeAPI/sprites) and competitive sets from [pkmn/smogon](https://github.com/pkmn/smogon) / Smogon University. ThorDex does not include or distribute any game ROMs.

## License

© 2026 Gabriel Cardoso. All rights reserved — free for personal use. Third-party licenses are listed in [NOTICE.md](NOTICE.md) and on the app's About page.

## Google Play

- Privacy policy: https://cardosogabrielr-bit.github.io/ThorDex/privacy.html (source in `docs/`)
- Play builds are an AAB signed with a private upload key. The key is **never** committed. CI reads it from the repository secrets `THORDEX_KEYSTORE_BASE64`, `THORDEX_KEYSTORE_PASSWORD`, `THORDEX_KEY_ALIAS` and `THORDEX_KEY_PASSWORD`, and uploads `ThorDex-vX.Y.Z-play.aab` as a workflow artifact.
- APKs on GitHub Releases still use the shared debug key. They can't update a copy installed from Google Play, and a Play copy can't update them: uninstall one before installing the other.
