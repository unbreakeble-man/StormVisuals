package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.render.core.MainMenuSmokePipeline;
import dev.stormvisuals.client.render.core.StormGuiGraphicsAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

final class MainMenuBackground {
	private static final Identifier IMAGE =
		Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, "textures/gui/main_menu_background.png");

	private MainMenuBackground() {
	}

	static void draw(GuiGraphicsExtractor graphics, int width, int height) {
		if (width <= 0 || height <= 0) return;
		MenuFrameRate.apply();

		var smoke = MainMenuSmokePipeline.get();
		if (smoke != null) {
			StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
			access.stormvisuals$submitElement(new MainMenuSmokeRenderState(
				smoke, new Matrix3x2f(graphics.pose()), width, height, System.nanoTime(), access.stormvisuals$peekScissor()
			));
			return;
		}

		var texture = Minecraft.getInstance().getTextureManager().getTexture(IMAGE);
		var image = texture.getTexture();
		float imageAspect = (float) image.getWidth(0) / image.getHeight(0);
		float screenAspect = (float) width / height;
		float uMargin = (1f - Math.min(1f, screenAspect / imageAspect)) * 0.5f;
		float vMargin = (1f - Math.min(1f, imageAspect / screenAspect)) * 0.5f;

		graphics.blit(texture.getTextureView(), texture.getSampler(), 0, 0, width, height,
			uMargin, 1f - uMargin, vMargin, 1f - vMargin);
	}
}
