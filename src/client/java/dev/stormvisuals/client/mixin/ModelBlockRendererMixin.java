package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.render.debris.AncientDebrisModule;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ModelBlockRenderer.class)
public class ModelBlockRendererMixin {

	@ModifyVariable(method = "tesselateBlock", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private BlockQuadOutput stormvisuals$tintAncientDebris(
		BlockQuadOutput output,
		BlockQuadOutput originalOutput,
		float x,
		float y,
		float z,
		BlockAndTintGetter level,
		BlockPos pos,
		BlockState state,
		BlockStateModel model,
		long seed
	) {
		if (!AncientDebrisModule.isEnabled() || !state.is(Blocks.ANCIENT_DEBRIS)) {
			return output;
		}
		final int color = AncientDebrisModule.getColorArgb();
		return (qx, qy, qz, quad, instance) -> {
			instance.multiplyColor(color);
			output.put(qx, qy, qz, quad, instance);
		};
	}
}
