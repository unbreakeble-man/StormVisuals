package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.security.ResourcePackSecurity;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts incoming server resource pack pushes and blocks malicious URLs
 * ({@code level://}, {@code file://}, {@code data:base64}, path traversal, loopback SSRF).
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerMixin {
	@Inject(method = "handleResourcePackPush", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$guardResourcePackPush(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
		boolean allowed = SafeRenderGuard.runInput(
			"ResourcePackSecurity",
			() -> ResourcePackSecurity.isSafe(packet),
			false
		);
		if (!allowed) {
			ci.cancel();
		}
	}
}
