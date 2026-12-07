package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityHitboxDebugRenderer.class)
public abstract class EntityHitboxDebugRendererMixin {
	@Inject(method = "showHitboxes", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$drawCustomHitbox(Entity entity, float partialTick, boolean serverEntity, CallbackInfo ci) {
		ModuleManager modules = ModuleManager.get();
		if (!modules.customHitbox.isEnabled()) {
			return;
		}

		int border = modules.hitboxBorderColor.getColor().toArgb();
		int fill = modules.hitboxFillColor.getColor().toArgb();
		GizmoStyle style = GizmoStyle.strokeAndFill(border >>> 24 == 0 ? 0 : border, 2.5f, fill >>> 24 == 0 ? 0 : fill);
		stormvisuals$drawBox(entity, partialTick, style);
		if (entity instanceof EnderDragon dragon) {
			for (Entity part : dragon.getSubEntities()) {
				stormvisuals$drawBox(part, partialTick, style);
			}
		}
		ci.cancel();
	}

	@Unique
	private static void stormvisuals$drawBox(Entity entity, float partialTick, GizmoStyle style) {
		Gizmos.cuboid(entity.getBoundingBox().move(entity.getPosition(partialTick).subtract(entity.position())), style);
	}
}
