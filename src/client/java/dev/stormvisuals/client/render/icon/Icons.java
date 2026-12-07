package dev.stormvisuals.client.render.icon;

import dev.stormvisuals.client.module.Category;

/**
 * Built-in crisp 128x128 Lucide PNG icon registry for StormVisuals.
 */
public final class Icons {
	public static final PngIcon RENDER = IconManager.get().of("render");
	public static final PngIcon HUD = IconManager.get().of("hud");
	public static final PngIcon WORLD = IconManager.get().of("world");
	public static final PngIcon THEMES = IconManager.get().of("themes");

	public static final PngIcon SEARCH = IconManager.get().of("search");
	public static final PngIcon SETTINGS = IconManager.get().of("settings");
	public static final PngIcon STUDIO = IconManager.get().of("studio");
	public static final PngIcon LOGO = IconManager.get().of("logo");
	public static final PngIcon USER = IconManager.get().of("user");
	public static final PngIcon CLOSE = IconManager.get().of("close");
	public static final PngIcon BIND = IconManager.get().of("bind");
	public static final PngIcon UTILS = IconManager.get().of("utils");
	public static final PngIcon WAYPOINTS = IconManager.get().of("waypoints");
	public static final PngIcon CONFIGS = IconManager.get().of("configs");

	public static final PngIcon FPS = IconManager.get().of("fps");
	public static final PngIcon PING = IconManager.get().of("ping");
	public static final PngIcon TPS = IconManager.get().of("tps");
	public static final PngIcon CLOCK = IconManager.get().of("clock");
	public static final PngIcon SERVER = IconManager.get().of("server");

	private Icons() {
	}

	public static PngIcon forCategory(Category category) {
		return switch (category) {
			case RENDER -> RENDER;
			case HUD -> HUD;
			case WORLD -> WORLD;
			case THEMES -> THEMES;
		};
	}

	public static int preloadAll() {
		return IconManager.get().preloadAllRegistered();
	}
}
