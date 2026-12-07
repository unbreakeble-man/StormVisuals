package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.hud.TpsTracker;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleSetTime", at = @At("HEAD"))
	private void stormvisuals$onSetTime(ClientboundSetTimePacket packet, CallbackInfo ci) {
		TpsTracker.onTimePacket(packet.gameTime());
	}
}
