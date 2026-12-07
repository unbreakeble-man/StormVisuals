package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.render.core.StormGuiGraphicsAccess;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiGraphicsExtractorMixin implements StormGuiGraphicsAccess {
	@Shadow
	@Final
	private GuiRenderState guiRenderState;

	@Shadow
	@Final
	private GuiGraphicsExtractor.ScissorStack scissorStack;

	@Override
	public void stormvisuals$submitElement(GuiElementRenderState element) {
		this.guiRenderState.addGuiElement(element);
	}

	@Override
	public @Nullable ScreenRectangle stormvisuals$peekScissor() {
		return this.scissorStack.peek();
	}
}
