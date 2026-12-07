package dev.stormvisuals.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.blur.GaussianBlurEngine;
import dev.stormvisuals.client.render.core.ShapeDataAtlas;
import dev.stormvisuals.client.render.visuals.MotionBlurRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Unique private final MotionBlurRenderer stormvisuals$motionBlur = new MotionBlurRenderer();

	@Shadow
	private float spinningEffectTime;

	@Shadow
	private float spinningEffectSpeed;

	@Inject(method = "extract", at = @At("HEAD"))
	private void stormvisuals$beginGuiFrame(CallbackInfo ci) {
		// A frame can be extracted even if an optimization mod reuses the previous HUD draw.
		ShapeDataAtlas.getInstance().resetFrame();
		GaussianBlurEngine.get().resetFrame();
	}

	@Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
		"Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
	private void stormvisuals$blurWorld(CallbackInfo ci) {
		this.stormvisuals$motionBlur.render((GameRenderer) (Object) this);
	}

	@Inject(method = {"resetData", "close"}, at = @At("HEAD"))
	private void stormvisuals$releaseMotionBlur(CallbackInfo ci) {
		this.stormvisuals$motionBlur.close();
	}

	@Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideHurtCam(CameraRenderState cameraState, PoseStack poseStack, CallbackInfo ci) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Hurt Cam")) {
			ci.cancel();
		}
	}

	@Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideTotemActivation(ItemStack stack, CallbackInfo ci) {
		if (stack == null || !stack.is(Items.TOTEM_OF_UNDYING)) {
			return;
		}
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Totem Pop")) {
			ci.cancel();
		}
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void stormvisuals$suppressNauseaSpin(CallbackInfo ci) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Nausea")) {
			this.spinningEffectSpeed = 0.0f;
			this.spinningEffectTime = 0.0f;
		}
	}
}
