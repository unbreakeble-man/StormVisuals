package dev.stormvisuals.client.render.core;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;

public interface StormGuiGraphicsAccess {
	void stormvisuals$submitElement(GuiElementRenderState element);

	@Nullable
	ScreenRectangle stormvisuals$peekScissor();
}
