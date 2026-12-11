# StormVisuals

Open-source client-side visual & HUD mod for **Minecraft 26.2 (Fabric)** with a custom GLSL SDF shader rendering engine, Gaussian blur, MTSDF typography, ClickGUI, and customizable HUD widgets.

## Requirements

- **Minecraft:** 26.2
- **Mod Loader:** Fabric Loader `>=0.20.1`
- **Dependencies:** Fabric API (`0.161.0+26.2`)
- **Java:** 25+

## Features

- **Render:** `TargetESP` (Ghosts, Crystals, Chains), `HitColor`, `CustomHitbox`, `MotionBlur`, `FPS Lock`, `NoRender`, `Fullbright`
- **HUD:** `Watermark`, `ArrayList`, `Keystrokes`, `TargetHUD`, `MusicHUD`, `BossBar`, `Coords`, `BPS`, `Crosshair` (with editor), `Notifications`, `Potions`, `Cooldowns`, `Hotkeys`
- **World:** `Atmosphere` (weather, sky, ground reflections, ripples, footprints)
- **Utils:** `AucHelper` (auction sorting by price), `AncientDebris` (custom color)
- **Interface & Profiles:** ClickGUI with themes, search, keybinds, draggable HUD elements (in chat), and config saving

## Controls

- `Right Shift` — Open ClickGUI
- `Right Ctrl` — Open GLSL Studio
- `/sv` or `/stormvisuals` — Client commands

## Building from Source

```bash
./gradlew build
```

The compiled mod JAR will be located in `build/libs/stormvisuals-1.1.0.jar`.

See the [changelog](CHANGELOG.md) for the changes in this version.

## License

MIT
