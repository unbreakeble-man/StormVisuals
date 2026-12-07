package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.config.ClientConfig;

public final class ThemeManager {
	private static final ThemeManager INSTANCE = new ThemeManager();

	private int activeIndex = 4; // Mint
	public float uiCornerRadius = 12f;
	public float glowStrength = 0.0f;
	public boolean animateAccents = false;
	public boolean backgroundBlur = true;

	// Ruhtles-style Settings controls
	public String styleMode = "Glass";        // Glass | Matte
	public String openAnimMode = "Fade";      // Fade | Scale
	public String backgroundMode = "Blur";    // Blur | Dim | None
	public float uiScale = 1.00f;             // 0.85 .. 1.15
	public float animSpeed = 1.00f;           // 0.50 .. 2.00
	public boolean autosave = true;

	private ThemeManager() {
	}

	public static ThemeManager get() {
		return INSTANCE;
	}

	public GuiTheme active() {
		var list = GuiTheme.presets();
		return list.get(Math.clamp(this.activeIndex, 0, list.size() - 1));
	}

	public int getActiveIndex() {
		return this.activeIndex;
	}

	public void setActiveIndex(int index) {
		int next = Math.clamp(index, 0, GuiTheme.presets().size() - 1);
		if (this.activeIndex != next) {
			this.activeIndex = next;
			ClientConfig.markDirty();
		}
	}

	public void setActiveIndexSilent(int index) {
		this.activeIndex = Math.clamp(index, 0, GuiTheme.presets().size() - 1);
	}
}
