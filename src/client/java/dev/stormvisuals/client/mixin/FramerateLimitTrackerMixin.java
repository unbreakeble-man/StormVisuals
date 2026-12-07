package dev.stormvisuals.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.stormvisuals.client.module.ModuleManager;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FramerateLimitTracker.class)
public abstract class FramerateLimitTrackerMixin {
	@ModifyExpressionValue(method = "getFramerateLimit", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
		target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;framerateLimit:I", ordinal = 0))
	private int stormvisuals$applyFpsLock(int vanillaLimit) {
		ModuleManager modules = ModuleManager.get();
		return modules.fpsLock.isEnabled() ? Math.round(modules.fpsLockLimit.get()) : vanillaLimit;
	}
}
