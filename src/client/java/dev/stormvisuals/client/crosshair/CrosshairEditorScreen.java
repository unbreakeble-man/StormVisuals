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
		if (!this.closing) {
			this.closing = true;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("CrosshairEditor", () -> renderSafe(graphics, mouseX, mouseY));
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long now = System.nanoTime();
		float dt = this.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		this.lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		this.buttons.clear();

		DesignConfig d = DesignConfig.get();
		if (this.closing) {
			this.openProgress = Math.max(0f, this.openProgress - dt * 7.5f);
			if (this.openProgress <= 0.01f) {
				if (this.minecraft != null) {
					this.minecraft.gui.setScreen(this.parent);
				}
				return;
			}
		} else {
			this.openProgress = Math.min(1f, this.openProgress + dt * 5.2f);
		}
		float eased = AnimUtil.easeOutQuint(this.openProgress);

		GuiTheme theme = ThemeManager.get().active();
		ThemeManager tm = ThemeManager.get();
		ModuleManager mm = ModuleManager.get();
		CrosshairConfig cfg = CrosshairConfig.get();

		float winW = Math.min(this.width - 24f, 388f);
		float winH = Math.min(this.height - 24f, 252f);
		float winX = (this.width - winW) * 0.5f;
		float winY = (this.height - winH) * 0.5f;
		float rad = tm.uiCornerRadius;

		boolean scaling = eased < 0.998f;
		if (scaling) {
			float scale = 0.94f + 0.06f * eased;
			float cx = winX + winW * 0.5f;
			float cy = winY + winH * 0.5f;
			graphics.pose().pushMatrix();
			graphics.pose().translate(cx, cy);
			graphics.pose().scale(scale, scale);
			graphics.pose().translate(-cx, -cy);
		}

		try {
			Color4 bodyCol = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.bodyAlphaBlur : 0.98f);
			if (tm.backgroundBlur) {
				Render2D.blurRect(graphics, winX, winY, winW, winH, rad, bodyCol, eased);
			} else {
				Render2D.rect(winX, winY, winW, winH).radius(rad).color(bodyCol).alpha(eased).draw(graphics);
			}
			Render2D.rect(winX, winY, winW, winH)
				.radius(rad)
				.color(Color4.TRANSPARENT)
				.border(0.8f, 0x1AFFFFFF)
				.borderAlign(BorderAlign.INNER)
				.alpha(eased)
				.draw(graphics);

			// Header
			MsdfFonts.BOLD.draw(graphics, "Редактор прицела", winX + 14f, winY + 11f, 10.0f, 0xFFF8FAFC);
			MsdfFonts.MEDIUM.draw(graphics, "ЛКМ — рисовать  •  ПКМ — стирать  •  Применяется сразу", winX + 14f, winY + 23.5f, 6.8f, 0xFF7B879D);

			// Close / Done button in top-right
			float backW = 52f;
			float backH = 16f;
			float backX = winX + winW - 14f - backW;
			float backY = winY + 12f;
			boolean backHov = isInside(mouseX, mouseY, backX, backY, backW, backH);
			Render2D.rect(backX, backY, backW, backH)
				.radius(5.0f)
				.color(backHov ? 0x26FFFFFF : 0x14FFFFFF)
				.draw(graphics);
			MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, "Готово", backX + backW * 0.5f, backY + backH * 0.5f, 7.2f, 0xFFF8FAFC);
			this.buttons.add(new ButtonZone(backX, backY, backW, backH, btn -> {
				if (btn == 0) onClose();
			}));

			// ---- LEFT: INTERACTIVE 15x15 PIXEL CANVAS ----
			float canvasSide = Math.min(195f, winH - 52f);
			this.cellSize = canvasSide / CrosshairConfig.GRID_SIZE;
			this.canvasX = winX + 14f;
			this.canvasY = winY + 38f;

			Render2D.rect(this.canvasX - 2f, this.canvasY - 2f, canvasSide + 4f, canvasSide + 4f)
				.radius(6.0f)
				.color(0xFF090A0D)
				.border(0.6f, 0x18FFFFFF)
				.draw(graphics);

			int hoverGx = -1;
			int hoverGy = -1;
			if (isInside(mouseX, mouseY, this.canvasX, this.canvasY, canvasSide, canvasSide)) {
				hoverGx = Math.clamp((int) ((mouseX - this.canvasX) / this.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
				hoverGy = Math.clamp((int) ((mouseY - this.canvasY) / this.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
			}

			Color4 drawCol = mm.crosshairColor.getColor().withAlpha(1f);

			for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
				for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
					float cx = this.canvasX + gx * this.cellSize;
					float cy = this.canvasY + gy * this.cellSize;
					boolean lit = cfg.getPixel(gx, gy);
					boolean isCenter = (gx == CrosshairConfig.CENTER && gy == CrosshairConfig.CENTER);
					boolean isAxis = (gx == CrosshairConfig.CENTER || gy == CrosshairConfig.CENTER);
					boolean isHovered = isMirroredMatch(gx, gy, hoverGx, hoverGy, cfg.getSymmetry());

					Color4 cellBg;
					if (lit) {
						cellBg = drawCol;
					} else if (isHovered) {
						cellBg = Color4.ofArgb(0x36FFFFFF);
					} else if (isCenter) {
						cellBg = Color4.ofArgb(0x22FFFFFF);
					} else if (isAxis) {
						cellBg = Color4.ofArgb(0xFF15161D);
					} else {
						cellBg = Color4.ofArgb(((gx + gy) % 2 == 0) ? 0xFF0F1015 : 0xFF111218);
					}

					Render2D.rect(cx + 0.6f, cy + 0.6f, this.cellSize - 1.2f, this.cellSize - 1.2f)
						.radius(lit ? 1.8f : 1.0f)
						.color(cellBg)
						.draw(graphics);
				}
			}

			// ---- RIGHT: LIVE AUTO-DYNAMIC PREVIEW + CONTROLS ----
			float rightX = this.canvasX + canvasSide + 14f;
			float rightW = (winX + winW - 14f) - rightX;
			float curY = this.canvasY;

			// Live Preview box
			float prevH = 74f;
			Render2D.rect(rightX, curY, rightW, prevH)
				.radius(6.5f)
				.color(0xFF0A0B0F)
				.border(0.6f, 0x16FFFFFF)
				.draw(graphics);
			MsdfFonts.MEDIUM.draw(graphics, "Превью (авто-динамика)", rightX + 8f, curY + 6f, 6.6f, 0xFF7B879D);

			float demoSpread = mm.crosshairDynamic.get()
				? (float) (0.5 - 0.5 * Math.cos(time * 2.8f)) * 4.0f * mm.crosshairDynamicStrength.get()
				: 0f;
			drawPixelCrosshair(
				graphics,
				rightX + rightW * 0.5f,
				curY + prevH * 0.5f + 5f,
				Math.max(1.4f, mm.crosshairSize.get() * 1.4f),
				demoSpread,
				mm.crosshairColor.getColor(),
				mm.crosshairOutline.get(),
				cfg
			);
			curY += prevH + 9f;

			// Symmetry pills
			MsdfFonts.MEDIUM.draw(graphics, "Симметрия", rightX, curY, 7.0f, 0xFF94A3B8);
			curY += 10.5f;
			CrosshairConfig.Symmetry[] syms = CrosshairConfig.Symmetry.values();
			float symGap = 3.5f;
			float symW = (rightW - symGap * (syms.length - 1)) / syms.length;
			for (int i = 0; i < syms.length; i++) {
				CrosshairConfig.Symmetry sym = syms[i];
				float bx = rightX + i * (symW + symGap);
				boolean active = cfg.getSymmetry() == sym;
				boolean hov = isInside(mouseX, mouseY, bx, curY, symW, 15f);
				Render2D.rect(bx, curY, symW, 15f)
					.radius(4.5f)
					.color(active ? theme.primary().withAlpha(0.24f) : Color4.ofArgb(hov ? 0x1EFFFFFF : 0xFF15161D))
					.draw(graphics);
				MsdfFonts.SEMIBOLD.drawCenteredXY(
					graphics, sym.label, bx + symW * 0.5f, curY + 7.5f, 6.5f,
					active ? 0xFFFFFFFF : 0xFFA1A8B8
				);
				this.buttons.add(new ButtonZone(bx, curY, symW, 15f, btn -> {
					if (btn == 0) cfg.setSymmetry(sym);
				}));
			}
			curY += 22f;

			// Presets
			MsdfFonts.MEDIUM.draw(graphics, "Шаблоны", rightX, curY, 7.0f, 0xFF94A3B8);
			curY += 10.5f;
			String[] presets = {"Cross", "Cross + Dot", "Dot", "Circle", "Arrows", "Clear"};
			float pGap = 3.5f;
			float pW = (rightW - pGap * 2f) / 3f;
			for (int i = 0; i < presets.length; i++) {
				String preset = presets[i];
				int col = i % 3;
				int row = i / 3;
				float bx = rightX + col * (pW + pGap);
				float by = curY + row * 18.5f;
				boolean hov = isInside(mouseX, mouseY, bx, by, pW, 15f);
				boolean isClear = "Clear".equals(preset);
				Color4 bg = isClear
					? Color4.ofArgb(hov ? 0x36EF4444 : 0x22EF4444)
					: Color4.ofArgb(hov ? 0x22FFFFFF : 0xFF15161D);
				Render2D.rect(bx, by, pW, 15f).radius(4.5f).color(bg).draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(
					graphics, isClear ? "Очистить" : preset, bx + pW * 0.5f, by + 7.5f, 6.5f,
					isClear ? 0xFFFCA5A5 : 0xFFE2E8F0
				);
				this.buttons.add(new ButtonZone(bx, by, pW, 15f, btn -> {
					if (btn == 0) {
						if (isClear) cfg.clear();
						else cfg.applyPreset(preset);
					}
				}));
			}
			curY += 41f;

			// Quick toggles: Auto-Dynamic & Outline & Enable Crosshair
			float tGap = 4f;
			float tW = (rightW - tGap) * 0.5f;
			drawTogglePill(graphics, rightX, curY, tW, 16f, "Динамика", mm.crosshairDynamic.get(), theme, mouseX, mouseY, () -> mm.crosshairDynamic.toggle());
			drawTogglePill(graphics, rightX + tW + tGap, curY, tW, 16f, "Обводка", mm.crosshairOutline.get(), theme, mouseX, mouseY, () -> mm.crosshairOutline.toggle());
			curY += 20f;
			drawTogglePill(graphics, rightX, curY, rightW, 16f, mm.customCrosshair.isEnabled() ? "Прицел: ВКЛ" : "Прицел: ВЫКЛ", mm.customCrosshair.isEnabled(), theme, mouseX, mouseY, () -> mm.customCrosshair.toggle());

		} finally {
			if (scaling) {
				graphics.pose().popMatrix();
			}
		}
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
		if (cfg.isEmpty()) {
			return;
		}
		float px = Math.max(0.6f, pixelSize);
		float halfPx = px * 0.5f;

		// Pass 1: seamless dark outline behind all lit pixels
		if (outline) {
			Color4 outCol = Color4.ofArgb(0xCC000000).mulAlpha(color.a());
			float outPad = Math.max(0.65f, px * 0.45f);
			for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
				for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
					if (!cfg.getPixel(gx, gy)) continue;
					float dx = gx - CrosshairConfig.CENTER;
					float dy = gy - CrosshairConfig.CENTER;
					float ox = 0f, oy = 0f;
					if (dynamicSpread > 0.01f && (dx != 0f || dy != 0f)) {
						float len = (float) Math.hypot(dx, dy);
						ox = (dx / len) * dynamicSpread;
						oy = (dy / len) * dynamicSpread;
					}
					float x = centerX + dx * px + ox - halfPx - outPad;
					float y = centerY + dy * px + oy - halfPx - outPad;
					Render2D.rect(x, y, px + outPad * 2f, px + outPad * 2f)
						.radius(0.3f)
						.color(outCol)
						.draw(graphics);
				}
			}
		}

		// Pass 2: crisp foreground pixels
		for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
			for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
				if (!cfg.getPixel(gx, gy)) continue;
				float dx = gx - CrosshairConfig.CENTER;
				float dy = gy - CrosshairConfig.CENTER;
				float ox = 0f, oy = 0f;
				if (dynamicSpread > 0.01f && (dx != 0f || dy != 0f)) {
					float len = (float) Math.hypot(dx, dy);
					ox = (dx / len) * dynamicSpread;
					oy = (dy / len) * dynamicSpread;
				}
				float x = centerX + dx * px + ox - halfPx;
				float y = centerY + dy * px + oy - halfPx;
				Render2D.rect(x, y, px, px)
					.color(color)
					.draw(graphics);
			}
		}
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
			int btn = event.button();
			if ((btn == 0 || btn == 1) && tryPaintAt(event.x(), event.y(), btn)) {
				this.paintingButton = btn;
				return true;
			}
			for (int i = this.buttons.size() - 1; i >= 0; i--) {
				ButtonZone b = this.buttons.get(i);
				if (isInside(event.x(), event.y(), b.x, b.y, b.w, b.h)) {
					b.onClick.accept(btn);
					return true;
				}
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return SafeRenderGuard.runInput("CrosshairEditor.drag", () -> {
			if (this.paintingButton == 0 || this.paintingButton == 1) {
				tryPaintAt(event.x(), event.y(), this.paintingButton);
				return true;
			}
			return super.mouseDragged(event, dx, dy);
		}, false);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		this.paintingButton = -1;
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
			onClose();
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
