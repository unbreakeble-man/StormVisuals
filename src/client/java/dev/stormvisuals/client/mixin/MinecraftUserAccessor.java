package dev.stormvisuals.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Clean accessor allowing AltManager to switch the active offline {@link User} session.
 */
@Mixin(Minecraft.class)
public interface MinecraftUserAccessor {
	@Mutable
	@Accessor("user")
	void stormvisuals$setUser(User user);
}
