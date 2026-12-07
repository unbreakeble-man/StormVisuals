package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.gui.menu.StormMainMenuScreen;
import dev.stormvisuals.client.gui.menu.StormServerListScreen;
import dev.stormvisuals.client.gui.menu.StormSettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Seamlessly replaces vanilla TitleScreen, SafetyScreen, JoinMultiplayerScreen, and OptionsScreen
 * with StormVisuals' Monochrome Pro screens with zero frame flicker.
 */
@Mixin(Gui.class)
public abstract class GuiScreenRedirectMixin {
	@ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
	private Screen stormvisuals$replaceVanillaMenus(Screen screen) {
		if (screen instanceof TitleScreen) {
			return new StormMainMenuScreen();
		}
		if (screen instanceof JoinMultiplayerScreen multiplayer) {
			return new StormServerListScreen(multiplayer.lastScreen);
		}
		if (screen instanceof SafetyScreen safety) {
			return new StormServerListScreen(safety.previous);
		}
		if (screen instanceof OptionsScreen && !StormSettingsScreen.bypassVanillaRedirect && screen != StormSettingsScreen.allowedVanillaScreen) {
			Minecraft mc = Minecraft.getInstance();
			Screen parent = (mc != null && mc.gui != null) ? mc.gui.screen() : null;
			return new StormSettingsScreen(parent);
		}
		return screen;
	}
}
