package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.render.Color4;

import java.util.List;

/** Dark interface surfaces and the accent colors used by the menu and HUD. */
public record GuiTheme(
	String id,
	String name,
	String styleTag,
	int accent1,
	int accent2,
	int accent3,
	int accent4,
	int windowTop,
	int windowBottom,
	int sidebarBg,
	int cardBg,
	int cardEnabledBg
) {
	public Color4 primary() {
		return Color4.ofArgb(this.accent1);
	}

	public Color4 secondary() {
		return Color4.ofArgb(this.accent2);
	}

	public Color4 corner1() {
		return Color4.ofArgb(this.accent1);
	}

	public Color4 corner2() {
		return Color4.ofArgb(this.accent2);
	}

	public Color4 corner3() {
		return Color4.ofArgb(this.accent3);
	}

	public Color4 corner4() {
		return Color4.ofArgb(this.accent4);
	}

	public Color4 windowSurface(float alpha) {
		return Color4.ofArgb(this.windowTop).withAlpha(alpha);
	}

	public Color4 sidebarSurface(float alpha) {
		return Color4.ofArgb(this.sidebarBg).withAlpha(alpha);
	}

	public Color4 cardSurface(float alpha) {
		return Color4.ofArgb(this.cardBg).withAlpha(alpha);
	}

	public Color4 rowSelectedSurface() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.025f);
	}

	public Color4 searchSurface() {
		return cardSurface(1f);
	}

	public Color4 controlSurface() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.045f);
	}

	public Color4 controlActiveSurface() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.11f);
	}

	public Color4 kbdSurface() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.07f);
	}

	public Color4 trackSurface() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.09f);
	}

	public Color4 dividerColor() {
		return Color4.WHITE.withAlpha(0.09f);
	}

	public Color4 chipBorderColor() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.16f);
	}

	public Color4 scrollbarColor() {
		return Color4.lerp(cardSurface(1f), Color4.WHITE, 0.19f);
	}

	public Color4 accentMutedText() {
		return Color4.lerp(Color4.ofArgb(0xFF9EA6B3), primary(), 0.58f);
	}

	private static GuiTheme swatch(String id, String name, int hex) {
		Color4 accent = Color4.ofArgb(hex);
		int winBg = tintedSurface(0xFF090A0B, accent);
		int sideBg = tintedSurface(0xFF060708, accent);
		int cardBg = tintedSurface(0xFF111315, accent);
		int enabled = tintedSurface(0xFF141618, accent);
		int secondary = Color4.lerp(accent, Color4.ofArgb(winBg), 0.18f).toArgb();
		return new GuiTheme(id, name, "Storm", hex, secondary, hex, secondary, winBg, winBg, sideBg, cardBg, enabled);
	}

	private static int tintedSurface(int argb, Color4 accent) {
		Color4 base = Color4.ofArgb(argb);
		// Apply a little of the accent's hue while keeping all themes equally dark.
		float gray = accent.r() * 0.2126f + accent.g() * 0.7152f + accent.b() * 0.0722f;
		return new Color4(
			base.r() + (accent.r() - gray) * 0.007f,
			base.g() + (accent.g() - gray) * 0.007f,
			base.b() + (accent.b() - gray) * 0.007f,
			base.a()
		).toArgb();
	}

	public static final List<GuiTheme> PRESETS = buildPresets();

	private static List<GuiTheme> livePresets;

	/** HotSwap-safe accessor that guarantees the latest swatch definitions even without JVM restart. */
	public static List<GuiTheme> presets() {
		List<GuiTheme> cached = livePresets;
		int expectedAmethystWin = tintedSurface(0xFF090A0B, Color4.ofArgb(0xFF9364FF));
		if (cached == null || cached.size() != CustomAccent.INDEX + 1
			|| cached.get(1).windowTop() != expectedAmethystWin || cached.getLast().accent1() != CustomAccent.rgb()) {
			cached = buildPresets();
			livePresets = cached;
		}
		return cached;
	}

	private static List<GuiTheme> buildPresets() {
		return List.of(
			swatch("01-white",  "Snow",     0xFFE5E8EE),
			swatch("02-violet", "Amethyst", 0xFF9364FF),
			swatch("03-blue",   "Sapphire", 0xFF367BFF),
			swatch("04-sky",    "Ice",      0xFF38C8FF),
			swatch("05-mint",   "Mint",     0xFF37E0A6),
			swatch("06-amber",  "Amber",    0xFFFFBB38),
			swatch("07-orange", "Sunset",   0xFFFF8A3D),
			swatch("08-pink",   "Orchid",   0xFFDE55EB),
			swatch("09-rose",   "Rose",     0xFFF34F92),
			swatch("10-red",    "Ruby",     0xFFF64C49),
			swatch("11-green",  "Emerald",  0xFF45C96B),
			swatch("12-cyan",   "Teal",     0xFF20C4CF),
			swatch("custom",    "Custom",   CustomAccent.rgb())
		);
	}
}
