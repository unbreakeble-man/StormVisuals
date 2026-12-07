package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.hud.HudDragManager;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$onChatMouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
		boolean handled = SafeRenderGuard.runInput(
			"HudDrag.click",
			() -> HudDragManager.get().onChatMouseClicked(event.x(), event.y(), event.button()),
			false
		);
		if (handled) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "removed", at = @At("HEAD"))
	private void stormvisuals$onChatRemoved(CallbackInfo ci) {
		SafeRenderGuard.run("HudDrag.removed", () -> HudDragManager.get().releaseDrag());
	}
}
