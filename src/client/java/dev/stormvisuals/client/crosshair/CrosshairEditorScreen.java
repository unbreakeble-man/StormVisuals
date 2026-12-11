package dev.stormvisuals.client.crosshair;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Interactive 15x15 pixel crosshair editor matching the Monochrome Pro ClickGUI design.
 * Changes apply live and auto-save to {@code config/stormvisuals_crosshair.json}.
 */
public final class CrosshairEditorScreen extends Screen {
	@Nullable
	private final Screen parent;

	private long lastFrameNanos = 0L;
	private float openProgress = 0f;
	private boolean closing = false;

	private float canvasX, canvasY, cellSize;
	private int paintingButton = -1; // 0 = draw, 1 = erase

	private final List<ButtonZone> buttons = new ArrayList<>();

	public CrosshairEditorScreen(@Nullable Screen parent) {
		super(Component.literal("Crosshair Editor"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (this.minecraft != null && this.minecraft.level == null) {
			this.extractPanorama(graphics, partialTick);
		}
	}

	@Override
	public void onClose() {
		CrosshairEditorController.onClose(this);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("CrosshairEditor", () -> renderSafe(graphics, mouseX, mouseY));
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		CrosshairEditorController.render(this, this.parent, graphics, mouseX, mouseY);
	}

	private void drawTogglePill(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		String label, boolean on, GuiTheme theme, int mouseX, int mouseY, Runnable onToggle
	) {
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		Color4 bg = on
			? theme.primary().withAlpha(hov ? 0.30f : 0.22f)
			: Color4.ofArgb(hov ? 0x1EFFFFFF : 0xFF15161D);
		Render2D.rect(x, y, w, h).radius(5.0f).color(bg).draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 6.9f, on ? 0xFFFFFFFF : 0xFF94A3B8);
		this.buttons.add(new ButtonZone(x, y, w, h, btn -> {
			if (btn == 0) onToggle.run();
		}));
	}

	/**
	 * Shared renderer for custom 15x15 drawn crosshairs with automatic radial dynamics
	 * for ANY custom pixel pattern.
	 */
	public static void drawPixelCrosshair(
		GuiGraphicsExtractor graphics,
		float centerX, float centerY,
		float pixelSize, float dynamicSpread,
		Color4 color, boolean outline, CrosshairConfig cfg
	) {
		CrosshairRenderer.drawCrosshair(
			graphics, centerX, centerY, pixelSize, dynamicSpread,
			color, outline, cfg, CrosshairStore.get(),
			0f, 0f, 1f, 0f
		);
	}

	private static boolean isMirroredMatch(int gx, int gy, int hx, int hy, CrosshairConfig.Symmetry sym) {
		if (hx < 0 || hy < 0) return false;
		if (gx == hx && gy == hy) return true;
		int mx = CrosshairConfig.GRID_SIZE - 1 - hx;
		int my = CrosshairConfig.GRID_SIZE - 1 - hy;
		return switch (sym) {
			case X -> gx == mx && gy == hy;
			case Y -> gx == hx && gy == my;
			case QUAD -> (gx == mx && gy == hy) || (gx == hx && gy == my) || (gx == mx && gy == my);
			case OFF -> false;
		};
	}

	private boolean tryPaintAt(double mx, double my, int btn) {
		float side = this.cellSize * CrosshairConfig.GRID_SIZE;
		if (this.cellSize > 1f && isInside(mx, my, this.canvasX, this.canvasY, side, side)) {
			int gx = Math.clamp((int) ((mx - this.canvasX) / this.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
			int gy = Math.clamp((int) ((my - this.canvasY) / this.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
			CrosshairConfig.get().paint(gx, gy, btn == 0);
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("CrosshairEditor.click", () -> {
			if (CrosshairEditorController.mouseClicked(this, event)) {
				return true;
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return SafeRenderGuard.runInput("CrosshairEditor.drag", () -> {
			if (CrosshairEditorController.mouseDragged(this, event)) {
				return true;
			}
			return super.mouseDragged(event, dx, dy);
		}, false);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		CrosshairEditorController.mouseReleased(this);
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (CrosshairEditorController.keyPressed(this, event)) {
			return true;
		}
		return super.keyPressed(event);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	private record ButtonZone(float x, float y, float w, float h, Consumer<Integer> onClick) {
	}
}
