package dev.stormvisuals.client.gui.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * HotSwap-safe screen redirect and loading color delegate.
 * Mixins call into this class so future menu/splash changes never require editing a Mixin or restarting.
 */
public final class MenuRedirectHandler {
	private MenuRedirectHandler() {
	}

	/**
	 * Only redirects vanilla TitleScreen to StormMainMenuScreen.
	 * Server list, Options/Settings, Mods, and all other screens stay vanilla/default.
	 */
	public static Screen redirect(Screen screen) {
		if (screen instanceof TitleScreen) {
			return new StormMainMenuScreen();
		}
		return screen;
	}

	/**
	 * Handles titles Minecraft creates inside Gui.setScreen(null), after the argument redirect.
	 */
	public static void onScreenAfterInit(Minecraft client, Screen screen) {
		if (screen instanceof TitleScreen && client.gui.screen() == screen) {
			client.gui.setScreen(redirect(screen));
		}
	}

	/**
	 * Early splash background ARGB color used by LoadingOverlayMixin (non-constant so it HotSwaps cleanly).
	 */
	public static int loadingBackgroundColor() {
		return 0xFF03050B;
	}
}
