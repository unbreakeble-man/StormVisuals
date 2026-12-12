<h1 align="center">StormVisuals</h1>
<p align="center">Minecraft 26.2 &nbsp; · &nbsp; Fabric &nbsp; · &nbsp; Client-side</p>

<p align="center">
  <a href="#get-started"><strong>Installation</strong></a> &nbsp; · &nbsp;
  <a href="#controls"><strong>Controls</strong></a> &nbsp; · &nbsp;
  <a href="https://github.com/unbreakeble-man/StormVisuals/issues"><strong>Issues</strong></a> &nbsp; · &nbsp;
  <a href="README.ru.md"><strong>Русский</strong></a>
</p>

**StormVisuals** is an open-source, client-side Minecraft mod. Build a HUD around the information you use, draw your own crosshair and tune the atmosphere of your world. Open the menu with <kbd>Right Shift</kbd>.

## Make it yours

| | What you can customize |
| :--- | :--- |
| **HUD** | Drag coordinates, movement speed, cooldowns, potion effects and music controls into place while chat is open. |
| **Crosshair** | Start with a preset or draw pixel by pixel. Adjust the outline, size and dynamic spread. |
| **World** | Combine custom weather and sky effects with ground reflections, ripples and footprints. |
| **Interface** | Pick one of 12 colors or click **+** in the palette to create your own. Adjust the panel style, scale and menu opening animation. |
| **Motion** | Tune motion blur and set the main menu frame cap independently of gameplay, from 60 to 240 FPS. |

## Get started

1. Set up **Minecraft 26.2** with [Fabric Loader](https://fabricmc.net/use/installer/) and **Java 25**. The project builds with Loader 0.20.1.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api/versions?g=26.2) for the same Minecraft version.
3. Place Fabric API and the StormVisuals mod JAR in your client’s `mods` folder. Launch the Fabric profile.

<details>
<summary><strong>Build the mod from source</strong></summary>

Use JDK 25 and run the Gradle wrapper from the repository root.

```sh
# Linux / macOS
./gradlew build

# Windows PowerShell
.\gradlew.bat build
```

The installable file is `build/libs/stormvisuals-1.1.0.jar`. The JAR ending in `-sources` is for development.

</details>

## Controls

| Shortcut | Action |
| :--- | :--- |
| <kbd>Right Shift</kbd> | Open the client menu |
| <kbd>Ctrl</kbd> + <kbd>F</kbd> | Find a module or setting inside the menu |
| <kbd>T</kbd> + drag | Open chat, then drag HUD widgets |
| <kbd>Ctrl</kbd> + <kbd>Z</kbd> / <kbd>Ctrl</kbd> + <kbd>Y</kbd> | Undo or redo a crosshair edit |
| <kbd>Right Ctrl</kbd> | Open GLSL Studio |

Select **Settings** in the lower-left corner to change the language, theme or animation speed. Use **Configs** to save manually, toggle autosave or open the configuration folder.

## Before you play

- **Performance** — If frames drop, try reducing blur and ground reflections first.
- **Multiplayer** — Check server rules before enabling TargetESP, Fullbright, AncientDebris or auction tools.
- **Privacy** — The offline account switcher stores names locally. To display player heads, the mod requests avatars by username from Minotar or MC-Heads.

---

<p align="center"><strong>StormVisuals</strong> &nbsp; · &nbsp; Client-side Fabric mod &nbsp; · &nbsp; MIT</p>
