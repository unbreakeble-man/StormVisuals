package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.gui.menu.MenuRedirectHandler;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Delegates screen redirects to {@link MenuRedirectHandler} so only TitleScreen is customized
 * while Server List, Options/Settings, Mods, and all other screens stay vanilla/default,
 * and future redirect adjustments stay 100% HotSwap-friendly.
 */
@Mixin(Gui.class)
public abstract class GuiScreenRedirectMixin {
	@ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
	private Screen stormvisuals$replaceVanillaMenus(Screen screen) {
		return MenuRedirectHandler.redirect(screen);
	}
}
