# StormVisuals changelog

## 1.1.0 · 12 December 2026

Minecraft 26.2 · Fabric · Client only

Changes since [1.0.0, commit 407261e](https://github.com/unbreakeble-man/StormVisuals/commit/407261e76d5eaa60f9c16b7545e0bdbf3f0862c7).

### Menus and customization

- Choose a separate main menu cap of 60, 90, 120, 144, 165 or 240 FPS. The default is 60. In-game FPS Lock keeps its own setting.
- The main menu and offline account manager share an animated background. Drag the exit slider to quit.
- The loading screen shows a progress ring around the Storm logo and a percentage. Removed the glow.
- Settings now groups window appearance and motion controls under a plain 12-color palette. Hover to see a theme name and click to select it.
- Removed the Client Tools panel and enabled-module counter from Settings. Save, autosave and open-folder controls now live in Configs.
- The account manager now fits the saved list, filters names as you type and animates selection, favorites and removal. The active account has a check mark.

### Editing and search

- Switch between English, Russian and Polish in the main menu or client settings.
- Press **Ctrl + F** in ClickGUI to search modules and individual settings. Russian queries support synonyms, transliteration and keyboard layout correction.
- The redesigned crosshair editor supports undo with **Ctrl + Z** and redo with **Ctrl + Y** or **Ctrl + Shift + Z**.
- Added **FakePlayer** under Utils for previewing target effects on a local dummy. You can copy your skin and gear and enable auto-healing.

### Rendering and fixes

- Updated HUD transitions, music title scrolling and the rendering of ground reflections and trails.
- Updated glyph layout and font rendering for accented characters.
- Added a VulkanMod compatibility path for AncientDebris coloring that skips the conflicting block renderer mixin.
- Corrected the corner radius range and restored the 75% interface scale when loading a saved config.
