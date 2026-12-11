package dev.stormvisuals.client.crosshair;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Redesigned compact & feature-rich Crosshair Editor controller.
 * <p>
 * Keeps all UI state out of {@link CrosshairEditorScreen} so HotSwap never triggers
 * class-schema errors on already loaded Screen classes.
 */
public final class CrosshairEditorController {
	private static final Map<CrosshairEditorScreen, EditorState> STATES = new WeakHashMap<>();

	private static final int[] QUICK_SWATCHES = {
		0xFFFFFFFF, 0xFFFF3B5C, 0xFFFF8A00, 0xFFFACC15,
		0xFF4ADE80, 0xFF10B981, 0xFF22D3EE, 0xFF38BDF8,
		0xFF6366F1, 0xFFA855F7, 0xFFEC4899, 0xFF18181B
	};

	private static final String[][] PRESETS = {
		{"Cross", "Cross"},
		{"Cross + Dot", "Cr+Dot"},
		{"Dot", "Dot"},
		{"Circle", "Circle"},
		{"Arrows", "Arrows"},
		{"Brackets", "Скобки"},
		{"RGB", "RGB"},
		{"X", "X-Mark"}
	};

	private CrosshairEditorController() {
	}

	private static EditorState state(CrosshairEditorScreen screen) {
		return STATES.computeIfAbsent(screen, s -> new EditorState());
	}

	public static void onClose(CrosshairEditorScreen screen) {
		state(screen).closing = true;
	}

	public static void render(
		CrosshairEditorScreen screen,
		@Nullable Screen parent,
		GuiGraphicsExtractor graphics,
		int mouseX, int mouseY
	) {
		EditorState st = state(screen);
		long now = System.nanoTime();
		float dt = st.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - st.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		st.lastFrameNanos = now;

		st.buttons.clear();
		st.sliders.clear();
		st.svBoxValid = false;
		st.hueBarValid = false;

		if (st.closing) {
			st.openProgress = Math.max(0f, st.openProgress - dt * 7.5f);
			if (st.openProgress <= 0.01f) {
				Minecraft mc = Minecraft.getInstance();
				if (mc != null && mc.gui != null) {
					mc.gui.setScreen(parent);
				}
				return;
			}
		} else {
			st.openProgress = Math.min(1f, st.openProgress + dt * 5.6f);
		}
		float eased = AnimUtil.easeOutQuint(st.openProgress);

		DesignConfig d = DesignConfig.get();
		ThemeManager tm = ThemeManager.get();
		GuiTheme theme = tm.active();
		ModuleManager mm = ModuleManager.get();
		CrosshairConfig cfg = CrosshairConfig.get();
		CrosshairStore store = CrosshairStore.get();

		// Update simulated Minecraft hit -> recharge -> crit-ready preview loop
		updatePreviewSim(st, mm, store, dt);

		// Compact centered window (368 x 234)
		float winW = Math.min(screen.width - 20f, 368f);
		float winH = Math.min(screen.height - 20f, 234f);
		float winX = (screen.width - winW) * 0.5f;
		float winY = (screen.height - winH) * 0.5f;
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
			Color4 bodyCol = DesignConfig.resolveColor(
				d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.bodyAlphaBlur : 0.98f
			);
			if (tm.backgroundBlur) {
				Render2D.blurRect(graphics, winX, winY, winW, winH, rad, bodyCol, eased);
			} else {
				Render2D.rect(winX, winY, winW, winH).radius(rad).color(bodyCol).alpha(eased).draw(graphics);
			}
			Render2D.rect(winX, winY, winW, winH)
				.radius(rad)
				.color(Color4.TRANSPARENT)
				.border(0.8f, 0x1CFFFFFF)
				.borderAlign(BorderAlign.INNER)
				.alpha(eased)
				.draw(graphics);

			// ==================== HEADER BAR ====================
			float headerY = winY + 9f;
			String titleTxt = StormLang.t("xhair.title");
			MsdfFonts.BOLD.draw(graphics, titleTxt, winX + 11f, headerY + 2f, 9.0f, 0xFFF8FAFC);

			// Inline ON/OFF badge next to title
			boolean enabled = mm.customCrosshair.isEnabled();
			float enX = winX + 11f + MsdfFonts.BOLD.width(titleTxt, 9.0f) + 6f;
			float enW = 34f;
			boolean enHov = isInside(mouseX, mouseY, enX, headerY + 0.5f, enW, 13.5f);
			Render2D.rect(enX, headerY + 0.5f, enW, 13.5f)
				.radius(4.5f)
				.color(enabled
					? Color4.ofArgb(enHov ? 0x4422C55E : 0x3022C55E)
					: Color4.ofArgb(enHov ? 0x26FFFFFF : 0x14FFFFFF))
				.draw(graphics);
			MsdfFonts.SEMIBOLD.drawCenteredXY(
				graphics, enabled ? StormLang.t("xhair.on") : StormLang.t("xhair.off"), enX + enW * 0.5f, headerY + 7.2f, 6.2f,
				enabled ? 0xFF4ADE80 : 0xFF94A3B8
			);
			st.buttons.add(new ButtonZone(enX, headerY + 0.5f, enW, 13.5f, b -> {
				if (b == 0) mm.customCrosshair.toggle();
			}));

			// Header right action buttons: Undo, Redo, 90°, Clear, Done
			float rightEdge = winX + winW - 10f;
			float doneW = 42f;
			float doneX = rightEdge - doneW;
			drawSmallAction(graphics, st, doneX, headerY, doneW, 14.5f, StormLang.t("xhair.done"), 0x1CFFFFFF, 0x2EFFFFFF, 0xFFF8FAFC, mouseX, mouseY, () -> onClose(screen));

			float clrW = 32f;
			float clrX = doneX - clrW - 3.5f;
			drawSmallAction(graphics, st, clrX, headerY, clrW, 14.5f, StormLang.t("xhair.clear"), 0x20EF4444, 0x38EF4444, 0xFFFCA5A5, mouseX, mouseY, store::clearAll);

			float rotW = 22f;
			float rotX = clrX - rotW - 3.5f;
			drawSmallAction(graphics, st, rotX, headerY, rotW, 14.5f, "90°", 0x14FFFFFF, 0x24FFFFFF, 0xFFE2E8F0, mouseX, mouseY, store::rotate90);

			float redoW = 28f;
			float redoX = rotX - redoW - 3.5f;
			drawSmallAction(graphics, st, redoX, headerY, redoW, 14.5f, StormLang.t("xhair.redo"),
				store.canRedo() ? 0x14FFFFFF : 0x08FFFFFF,
				store.canRedo() ? 0x24FFFFFF : 0x08FFFFFF,
				store.canRedo() ? 0xFFE2E8F0 : 0xFF475569,
				mouseX, mouseY, store::redo);

			float undoW = 28f;
			float undoX = redoX - undoW - 3.5f;
			drawSmallAction(graphics, st, undoX, headerY, undoW, 14.5f, StormLang.t("xhair.undo"),
				store.canUndo() ? 0x14FFFFFF : 0x08FFFFFF,
				store.canUndo() ? 0x24FFFFFF : 0x08FFFFFF,
				store.canUndo() ? 0xFFE2E8F0 : 0xFF475569,
				mouseX, mouseY, store::undo);

			// Subtle header divider
			Render2D.rect(winX + 10f, winY + 27.5f, winW - 20f, 0.7f).color(0x14FFFFFF).draw(graphics);

			// ==================== LEFT COLUMN: 15x15 CANVAS + TOOLS + SYMMETRY ====================
			float canvasSide = Math.min(150f, winH - 80f);
			st.cellSize = canvasSide / CrosshairConfig.GRID_SIZE;
			st.canvasX = winX + 11f;
			st.canvasY = winY + 33f;

			Render2D.rect(st.canvasX - 2f, st.canvasY - 2f, canvasSide + 4f, canvasSide + 4f)
				.radius(5.5f)
				.color(0xFF090A0D)
				.border(0.6f, 0x18FFFFFF)
				.draw(graphics);

			int hoverGx = -1;
			int hoverGy = -1;
			if (isInside(mouseX, mouseY, st.canvasX, st.canvasY, canvasSide, canvasSide)) {
				hoverGx = Math.clamp((int) ((mouseX - st.canvasX) / st.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
				hoverGy = Math.clamp((int) ((mouseY - st.canvasY) / st.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
			}

			Color4 globalCol = mm.crosshairColor.getColor().withAlpha(1f);
			int brushArgb = store.getBrushArgb();
			Color4 brushPreview = brushArgb != 0 ? Color4.ofArgb(brushArgb) : globalCol;

			for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
				for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
					float cx = st.canvasX + gx * st.cellSize;
					float cy = st.canvasY + gy * st.cellSize;
					boolean lit = cfg.getPixel(gx, gy);
					boolean isCenter = (gx == CrosshairConfig.CENTER && gy == CrosshairConfig.CENTER);
					boolean isAxis = (gx == CrosshairConfig.CENTER || gy == CrosshairConfig.CENTER);
					boolean isHovered = isMirroredMatch(gx, gy, hoverGx, hoverGy, cfg.getSymmetry());

					Color4 cellBg;
					if (lit) {
						int pixCol = store.getPixelColor(gx, gy);
						cellBg = pixCol != 0 ? Color4.ofArgb(pixCol) : globalCol;
					} else if (isHovered) {
						cellBg = brushPreview.withAlpha(0.38f);
					} else if (isCenter) {
						cellBg = Color4.ofArgb(0x22FFFFFF);
					} else if (isAxis) {
						cellBg = Color4.ofArgb(0xFF15171F);
					} else {
						cellBg = Color4.ofArgb(((gx + gy) % 2 == 0) ? 0xFF0F1016 : 0xFF12131A);
					}

					Render2D.rect(cx + 0.55f, cy + 0.55f, st.cellSize - 1.1f, st.cellSize - 1.1f)
						.radius(lit ? 1.6f : 0.8f)
						.color(cellBg)
						.draw(graphics);

					if (isHovered && lit) {
						Render2D.rect(cx + 0.55f, cy + 0.55f, st.cellSize - 1.1f, st.cellSize - 1.1f)
							.radius(1.6f)
							.color(Color4.TRANSPARENT)
							.border(0.9f, 0xCCFFFFFF)
							.draw(graphics);
					}
				}
			}

			// Tools row below canvas
			float toolY = st.canvasY + canvasSide + 6f;
			CrosshairStore.Tool[] tools = CrosshairStore.Tool.values();
			float tGap = 2.5f;
			float tW = (canvasSide - tGap * (tools.length - 1)) / tools.length;
			for (int i = 0; i < tools.length; i++) {
				CrosshairStore.Tool tool = tools[i];
				float bx = st.canvasX + i * (tW + tGap);
				boolean active = store.activeTool == tool;
				boolean hov = isInside(mouseX, mouseY, bx, toolY, tW, 15f);
				Render2D.rect(bx, toolY, tW, 15f)
					.radius(4.0f)
					.color(active ? theme.primary().withAlpha(0.28f) : Color4.ofArgb(hov ? 0x1EFFFFFF : 0xFF14151C))
					.draw(graphics);
				MsdfFonts.SEMIBOLD.drawCenteredXY(
					graphics, StormLang.crosshairTool(tool), bx + tW * 0.5f, toolY + 7.5f, 5.9f,
					active ? 0xFFFFFFFF : 0xFF94A3B8
				);
				st.buttons.add(new ButtonZone(bx, toolY, tW, 15f, b -> {
					if (b == 0) store.activeTool = tool;
				}));
			}

			// Symmetry row below tools
			float symY = toolY + 18.5f;
			CrosshairConfig.Symmetry[] syms = CrosshairConfig.Symmetry.values();
			String[] symLabels = StormLang.crosshairSymmetryLabels();
			float sW = (canvasSide - tGap * (syms.length - 1)) / syms.length;
			for (int i = 0; i < syms.length; i++) {
				CrosshairConfig.Symmetry sym = syms[i];
				float bx = st.canvasX + i * (sW + tGap);
				boolean active = cfg.getSymmetry() == sym;
				boolean hov = isInside(mouseX, mouseY, bx, symY, sW, 14f);
				Render2D.rect(bx, symY, sW, 14f)
					.radius(4.0f)
					.color(active ? theme.primary().withAlpha(0.22f) : Color4.ofArgb(hov ? 0x1AFFFFFF : 0xFF12131A))
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(
					graphics, symLabels[i], bx + sW * 0.5f, symY + 7.0f, 5.7f,
					active ? 0xFFFFFFFF : 0xFF7B879D
				);
				st.buttons.add(new ButtonZone(bx, symY, sW, 14f, b -> {
					if (b == 0) cfg.setSymmetry(sym);
				}));
			}

			// ==================== RIGHT COLUMN: LIVE HIT PREVIEW + 3 TABS ====================
			float rightX = st.canvasX + canvasSide + 11f;
			float rightW = (winX + winW - 11f) - rightX;
			float curY = st.canvasY;

			// Interactive Live Attack-Cooldown Preview Box
			float prevH = 54f;
			boolean prevHov = isInside(mouseX, mouseY, rightX, curY, rightW, prevH);
			Render2D.rect(rightX, curY, rightW, prevH)
				.radius(6.0f)
				.color(prevHov ? 0xFF0D0E14 : 0xFF0A0B0F)
				.border(0.6f, prevHov ? 0x26FFFFFF : 0x16FFFFFF)
				.draw(graphics);

			boolean critReady = st.simCharge >= 0.90f;
			String statusText = critReady
				? StormLang.t("xhair.crit_ready")
				: String.format(Locale.ROOT, StormLang.t("xhair.attack_cd_fmt"), Math.round(st.simCharge * 100f));
			MsdfFonts.SEMIBOLD.draw(
				graphics, statusText, rightX + 7f, curY + 5.5f, 6.2f,
				critReady ? 0xFF4ADE80 : 0xFFFBBF24
			);
			MsdfFonts.MEDIUM.drawRight(graphics, StormLang.t("xhair.click_hit"), rightX + rightW - 7f, curY + 5.5f, 5.9f, 0xFF64748B);

			// Draw live preview crosshair
			float previewScale = Math.max(1.25f, mm.crosshairSize.get() * 1.25f);
			CrosshairRenderer.drawCrosshair(
				graphics,
				rightX + rightW * 0.5f,
				curY + prevH * 0.5f + 3f,
				previewScale,
				st.simSpreadAnim,
				mm.crosshairColor.getColor(),
				mm.crosshairOutline.get(),
				cfg,
				store,
				0f,
				store.critPulse ? st.simCritFlash * 0.65f : 0f,
				st.simCharge,
				(store.cooldownStyle != CrosshairStore.CooldownStyle.OFF && st.simCharge < 0.995f) ? 1f : 0f
			);

			// Mini recharge progress bar at bottom of preview box
			float barY = curY + prevH - 3.5f;
			float barW = rightW - 14f;
			Render2D.rect(rightX + 7f, barY, barW, 1.8f).radius(0.9f).color(0x18FFFFFF).draw(graphics);
			Render2D.rect(rightX + 7f, barY, barW * st.simCharge, 1.8f)
				.radius(0.9f)
				.color(critReady ? 0xFF4ADE80 : theme.primary().toArgb())
				.draw(graphics);

			st.buttons.add(new ButtonZone(rightX, curY, rightW, prevH, b -> {
				if (b == 0) triggerPreviewHit(st);
			}));
			curY += prevH + 6f;

			// 3-Tab Switcher: Палитра | Динамика | Вид
			String[] tabNames = StormLang.crosshairTabNames();
			float tabGap = 3f;
			float tabW = (rightW - tabGap * 2f) / 3f;
			for (int i = 0; i < 3; i++) {
				int idx = i;
				float tx = rightX + i * (tabW + tabGap);
				boolean active = st.activeTab == i;
				boolean hov = isInside(mouseX, mouseY, tx, curY, tabW, 15.5f);
				Render2D.rect(tx, curY, tabW, 15.5f)
					.radius(4.5f)
					.color(active ? theme.primary().withAlpha(0.26f) : Color4.ofArgb(hov ? 0x1CFFFFFF : 0xFF13141B))
					.draw(graphics);
				MsdfFonts.SEMIBOLD.drawCenteredXY(
					graphics, tabNames[i], tx + tabW * 0.5f, curY + 7.75f, 6.4f,
					active ? 0xFFFFFFFF : 0xFF94A3B8
				);
				st.buttons.add(new ButtonZone(tx, curY, tabW, 15.5f, b -> {
					if (b == 0) st.activeTab = idx;
				}));
			}
			curY += 20f;

			// ==================== TAB CONTENT ====================
			switch (st.activeTab) {
				case 0 -> renderPaletteTab(graphics, st, store, theme, globalCol, rightX, curY, rightW, mouseX, mouseY);
				case 1 -> renderDynamicsTab(graphics, st, mm, store, theme, rightX, curY, rightW, mouseX, mouseY);
				default -> renderAppearanceTab(graphics, st, mm, store, theme, rightX, curY, rightW, mouseX, mouseY);
			}
		} finally {
			if (scaling) {
				graphics.pose().popMatrix();
			}
		}
	}

	private static void renderPaletteTab(
		GuiGraphicsExtractor graphics, EditorState st, CrosshairStore store, GuiTheme theme, Color4 globalCol,
		float x, float y, float w, int mouseX, int mouseY
	) {
		// Row 1: Brush Mode (Custom vs Global) + Current Color Chip + Reset Colors
		float modeW = 48f;
		drawModeChip(graphics, st, x, y, modeW, 13.5f, StormLang.t("xhair.custom_color"), !store.useGlobalBrush, theme, mouseX, mouseY, () -> store.useGlobalBrush = false);
		drawModeChip(graphics, st, x + modeW + 3f, y, 36f, 13.5f, StormLang.t("xhair.global_color"), store.useGlobalBrush, theme, mouseX, mouseY, () -> store.useGlobalBrush = true);

		Color4 curBrush = store.useGlobalBrush ? globalCol : Color4.hsb(store.brushHue, store.brushSat, store.brushVal, 1f);
		float chipX = x + modeW + 43f;
		Render2D.rect(chipX, y + 1.5f, 10.5f, 10.5f)
			.radius(2.8f)
			.color(curBrush)
			.border(0.6f, 0x44FFFFFF)
			.draw(graphics);

		int rgb = curBrush.toArgb() & 0xFFFFFF;
		MsdfFonts.MEDIUM.draw(graphics, String.format(Locale.ROOT, "#%06X", rgb), chipX + 13.5f, y + 3.2f, 5.9f, 0xFF94A3B8);

		float rstW = 35f;
		drawSmallAction(graphics, st, x + w - rstW, y, rstW, 13.5f, StormLang.t("xhair.reset"), 0x12FFFFFF, 0x22FFFFFF, 0xFFCBD5E1, mouseX, mouseY, store::resetColorsToGlobal);

		// Row 2: Compact HSB Color Picker (SV Box + Hue Strip) + 12 Swatches
		float pickerY = y + 17.5f;
		float pickerH = 48f;
		float svW = 70f;
		float hueX = x + svW + 4f;
		float hueW = 9.5f;

		st.svX = x;
		st.svY = pickerY;
		st.svW = svW;
		st.svH = pickerH;
		st.svBoxValid = true;

		Color4 pureHue = Color4.hsb(store.brushHue, 1f, 1f, 1f);
		Render2D.rect(x, pickerY, svW, pickerH)
			.radius(3.5f)
			.cornerColors(Color4.WHITE, pureHue, pureHue, Color4.WHITE)
			.draw(graphics);
		Render2D.rect(x, pickerY, svW, pickerH)
			.radius(3.5f)
			.cornerColors(Color4.TRANSPARENT, Color4.TRANSPARENT, Color4.BLACK, Color4.BLACK)
			.border(0.5f, 0x22FFFFFF)
			.draw(graphics);

		// SV handle dot
		float hx = x + store.brushSat * svW;
		float hy = pickerY + (1f - store.brushVal) * pickerH;
		Render2D.circle(hx, hy, 2.8f).color(curBrush).border(1.0f, 0xFFFFFFFF).draw(graphics);

		// Vertical Hue rainbow strip (6 segments)
		st.hueX = hueX;
		st.hueY = pickerY;
		st.hueW = hueW;
		st.hueH = pickerH;
		st.hueBarValid = true;

		int[] hueStops = {0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000};
		float segH = pickerH / 6f;
		for (int i = 0; i < 6; i++) {
			float sy = pickerY + i * segH;
			Render2D.rect(hueX, sy, hueW, segH + 0.5f)
				.cornerColors(hueStops[i], hueStops[i], hueStops[i + 1], hueStops[i + 1])
				.draw(graphics);
		}
		Render2D.rect(hueX, pickerY, hueW, pickerH)
			.radius(2.5f)
			.color(Color4.TRANSPARENT)
			.border(0.5f, 0x26FFFFFF)
			.draw(graphics);
		float hueCursorY = pickerY + store.brushHue * pickerH;
		Render2D.rect(hueX - 1f, hueCursorY - 1.2f, hueW + 2f, 2.4f)
			.radius(1.0f)
			.color(0xFFFFFFFF)
			.draw(graphics);

		// 12 Quick Color Swatches (4 cols x 3 rows)
		float swX = hueX + hueW + 6f;
		float swAreaW = (x + w) - swX;
		float swGap = 3f;
		float swCellW = (swAreaW - swGap * 3f) / 4f;
		float swCellH = (pickerH - swGap * 2f) / 3f;
		int curBrushArgb = store.getBrushArgb();
		for (int i = 0; i < QUICK_SWATCHES.length; i++) {
			int col = i % 4;
			int row = i / 4;
			int swatch = QUICK_SWATCHES[i];
			float bx = swX + col * (swCellW + swGap);
			float by = pickerY + row * (swCellH + swGap);
			boolean selected = !store.useGlobalBrush && (swatch == curBrushArgb);
			boolean hov = isInside(mouseX, mouseY, bx, by, swCellW, swCellH);
			Render2D.rect(bx, by, swCellW, swCellH)
				.radius(3.2f)
				.color(swatch)
				.border(selected ? 1.2f : (hov ? 0.8f : 0.4f), selected ? 0xFFFFFFFF : (hov ? 0xAAFFFFFF : 0x28FFFFFF))
				.draw(graphics);
			st.buttons.add(new ButtonZone(bx, by, swCellW, swCellH, b -> {
				if (b == 0) {
					store.setBrushFromArgb(swatch);
					if (store.activeTool == CrosshairStore.Tool.EYEDROPPER) {
						store.activeTool = CrosshairStore.Tool.BRUSH;
					}
				}
			}));
		}

		// Row 3: Compact 8 Presets (4 cols x 2 rows)
		float preY = pickerY + pickerH + 6f;
		MsdfFonts.MEDIUM.draw(graphics, StormLang.t("xhair.presets"), x, preY, 6.2f, 0xFF7B879D);
		preY += 9.5f;
		float pGap = 3f;
		float pW = (w - pGap * 3f) / 4f;
		for (int i = 0; i < PRESETS.length; i++) {
			String key = PRESETS[i][0];
			String label = StormLang.crosshairPreset(key, PRESETS[i][1]);
			int col = i % 4;
			int row = i / 4;
			float bx = x + col * (pW + pGap);
			float by = preY + row * 16.5f;
			boolean hov = isInside(mouseX, mouseY, bx, by, pW, 13.5f);
			Render2D.rect(bx, by, pW, 13.5f)
				.radius(4.0f)
				.color(hov ? 0x22FFFFFF : 0xFF14151C)
				.draw(graphics);
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, label, bx + pW * 0.5f, by + 6.75f, 5.9f, 0xFFE2E8F0);
			st.buttons.add(new ButtonZone(bx, by, pW, 13.5f, b -> {
				if (b == 0) store.applyPreset(key);
			}));
		}
	}

	private static void renderDynamicsTab(
		GuiGraphicsExtractor graphics, EditorState st, ModuleManager mm, CrosshairStore store, GuiTheme theme,
		float x, float y, float w, int mouseX, int mouseY
	) {
		float curY = y;
		drawTogglePill(graphics, st, x, curY, w, 15.5f, StormLang.t("xhair.hit_dynamics"), mm.crosshairDynamic.get(), theme, mouseX, mouseY, () -> mm.crosshairDynamic.toggle());
		curY += 19f;

		float halfW = (w - 4f) * 0.5f;
		drawTogglePill(graphics, st, x, curY, halfW, 15f, StormLang.t("xhair.lock_center"), store.lockCenter, theme, mouseX, mouseY, () -> {
			store.lockCenter = !store.lockCenter;
			store.save();
		});
		drawTogglePill(graphics, st, x + halfW + 4f, curY, halfW, 15f, StormLang.t("xhair.crit_pulse"), store.critPulse, theme, mouseX, mouseY, () -> {
			store.critPulse = !store.critPulse;
			store.save();
		});
		curY += 20f;

		// Spread strength slider
		drawSlider(
			graphics, st, theme, x, curY, w,
			StormLang.t("xhair.spread_strength"),
			String.format(Locale.ROOT, "%.1fx", mm.crosshairDynamicStrength.get()),
			mm.crosshairDynamicStrength.get(), 0.2f, 3.5f,
			mouseX, mouseY,
			v -> mm.crosshairDynamicStrength.set(roundStep(v, 0.1f))
		);
		curY += 22.5f;

		// Return speed slider
		drawSlider(
			graphics, st, theme, x, curY, w,
			StormLang.t("xhair.return_speed"),
			String.format(Locale.ROOT, "%.0f", store.dynamicSpeed),
			store.dynamicSpeed, 4.0f, 30.0f,
			mouseX, mouseY,
			v -> {
				store.dynamicSpeed = roundStep(v, 1.0f);
				store.save();
			}
		);
		curY += 23.5f;

		// Cooldown indicator style
		MsdfFonts.MEDIUM.draw(graphics, StormLang.t("xhair.cooldown_bar"), x, curY, 6.2f, 0xFF7B879D);
		curY += 9.5f;
		CrosshairStore.CooldownStyle[] styles = CrosshairStore.CooldownStyle.values();
		float gap = 3f;
		float pillW = (w - gap * (styles.length - 1)) / styles.length;
		for (int i = 0; i < styles.length; i++) {
			CrosshairStore.CooldownStyle style = styles[i];
			float bx = x + i * (pillW + gap);
			drawModeChip(graphics, st, bx, curY, pillW, 14.5f, StormLang.crosshairCooldown(style), store.cooldownStyle == style, theme, mouseX, mouseY, () -> {
				store.cooldownStyle = style;
				store.save();
			});
		}
	}

	private static void renderAppearanceTab(
		GuiGraphicsExtractor graphics, EditorState st, ModuleManager mm, CrosshairStore store, GuiTheme theme,
		float x, float y, float w, int mouseX, int mouseY
	) {
		float curY = y;
		drawSlider(
			graphics, st, theme, x, curY, w,
			StormLang.t("xhair.pixel_size"),
			String.format(Locale.ROOT, "%.1f px", mm.crosshairSize.get()),
			mm.crosshairSize.get(), 0.5f, 2.5f,
			mouseX, mouseY,
			v -> mm.crosshairSize.set(roundStep(v, 0.1f))
		);
		curY += 22f;

		float halfW = (w - 5f) * 0.5f;
		drawSlider(
			graphics, st, theme, x, curY, halfW,
			StormLang.t("xhair.gap"),
			String.format(Locale.ROOT, "%.1f", store.pixelGap),
			store.pixelGap, 0.0f, 1.5f,
			mouseX, mouseY,
			v -> {
				store.pixelGap = roundStep(v, 0.1f);
				store.save();
			}
		);
		drawSlider(
			graphics, st, theme, x + halfW + 5f, curY, halfW,
			StormLang.t("xhair.rounding"),
			String.format(Locale.ROOT, "%d%%", Math.round(store.pixelRound * 100f)),
			store.pixelRound, 0.0f, 1.0f,
			mouseX, mouseY,
			v -> {
				store.pixelRound = roundStep(v, 0.05f);
				store.save();
			}
		);
		curY += 22f;

		drawSlider(
			graphics, st, theme, x, curY, halfW,
			StormLang.t("xhair.opacity"),
			String.format(Locale.ROOT, "%d%%", Math.round(store.opacity * 100f)),
			store.opacity, 0.2f, 1.0f,
			mouseX, mouseY,
			v -> {
				store.opacity = roundStep(v, 0.05f);
				store.save();
			}
		);
		drawSlider(
			graphics, st, theme, x + halfW + 5f, curY, halfW,
			StormLang.t("xhair.outline_width"),
			String.format(Locale.ROOT, "%.2f", store.outlineThickness),
			store.outlineThickness, 0.4f, 1.8f,
			mouseX, mouseY,
			v -> {
				store.outlineThickness = roundStep(v, 0.05f);
				store.save();
			}
		);
		curY += 24f;

		// 2x2 toggles
		drawTogglePill(graphics, st, x, curY, halfW, 15f, StormLang.t("xhair.outline"), mm.crosshairOutline.get(), theme, mouseX, mouseY, () -> mm.crosshairOutline.toggle());
		drawTogglePill(graphics, st, x + halfW + 5f, curY, halfW, 15f, StormLang.t("xhair.glow"), store.glowEnabled, theme, mouseX, mouseY, () -> {
			store.glowEnabled = !store.glowEnabled;
			store.save();
		});
		curY += 18.5f;

		drawTogglePill(graphics, st, x, curY, halfW, 15f, StormLang.t("xhair.target_tint"), store.targetHighlight, theme, mouseX, mouseY, () -> {
			store.targetHighlight = !store.targetHighlight;
			store.save();
		});
		drawTogglePill(graphics, st, x + halfW + 5f, curY, halfW, 15f, StormLang.t("xhair.hide_f5"), store.hideInF5, theme, mouseX, mouseY, () -> {
			store.hideInF5 = !store.hideInF5;
			store.save();
		});
	}

	private static void drawSlider(
		GuiGraphicsExtractor graphics, EditorState st, GuiTheme theme,
		float x, float y, float w,
		String label, String valueText,
		float value, float min, float max,
		int mouseX, int mouseY,
		Consumer<Float> onChange
	) {
		MsdfFonts.MEDIUM.draw(graphics, label, x, y, 6.2f, 0xFF94A3B8);
		MsdfFonts.SEMIBOLD.drawRight(graphics, valueText, x + w, y, 6.2f, 0xFFE2E8F0);

		float trackY = y + 11.5f;
		float trackH = 3.2f;
		float norm = Math.clamp((value - min) / (max - min), 0f, 1f);
		boolean hov = isInside(mouseX, mouseY, x - 2f, trackY - 4f, w + 4f, trackH + 8f);

		Render2D.rect(x, trackY, w, trackH).radius(1.6f).color(0xFF171822).draw(graphics);
		if (norm > 0.005f) {
			Render2D.rect(x, trackY, Math.max(3f, w * norm), trackH)
				.radius(1.6f)
				.color(theme.primary().withAlpha(hov ? 0.95f : 0.80f))
				.draw(graphics);
		}
		float knobX = x + w * norm;
		Render2D.circle(knobX, trackY + trackH * 0.5f, hov ? 3.4f : 2.8f)
			.color(Color4.WHITE)
			.draw(graphics);

		st.sliders.add(new SliderZone(x, trackY - 5f, w, trackH + 10f, min, max, onChange));
	}

	private static void drawTogglePill(
		GuiGraphicsExtractor graphics, EditorState st,
		float x, float y, float w, float h,
		String label, boolean on, GuiTheme theme, int mouseX, int mouseY, Runnable onToggle
	) {
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		Color4 bg = on
			? theme.primary().withAlpha(hov ? 0.30f : 0.22f)
			: Color4.ofArgb(hov ? 0x1EFFFFFF : 0xFF14151C);
		Render2D.rect(x, y, w, h).radius(4.5f).color(bg).draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 6.2f, on ? 0xFFFFFFFF : 0xFF94A3B8);
		st.buttons.add(new ButtonZone(x, y, w, h, b -> {
			if (b == 0) onToggle.run();
		}));
	}

	private static void drawModeChip(
		GuiGraphicsExtractor graphics, EditorState st,
		float x, float y, float w, float h,
		String label, boolean active, GuiTheme theme, int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		Color4 bg = active
			? theme.primary().withAlpha(0.28f)
			: Color4.ofArgb(hov ? 0x1EFFFFFF : 0xFF14151C);
		Render2D.rect(x, y, w, h).radius(4.0f).color(bg).draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 6.0f, active ? 0xFFFFFFFF : 0xFF94A3B8);
		st.buttons.add(new ButtonZone(x, y, w, h, b -> {
			if (b == 0) onClick.run();
		}));
	}

	private static void drawSmallAction(
		GuiGraphicsExtractor graphics, EditorState st,
		float x, float y, float w, float h,
		String label, int bgNormal, int bgHover, int textArgb,
		int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		Render2D.rect(x, y, w, h).radius(4.2f).color(hov ? bgHover : bgNormal).draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 6.1f, textArgb);
		st.buttons.add(new ButtonZone(x, y, w, h, b -> {
			if (b == 0) onClick.run();
		}));
	}

	// ==================== PREVIEW HIT-COOLDOWN SIMULATION ====================

	private static void triggerPreviewHit(EditorState st) {
		st.simCharge = 0.0f;
		st.simIdleTimer = 0.0f;
		st.simCritFlash = 0.0f;
	}

	private static void updatePreviewSim(EditorState st, ModuleManager mm, CrosshairStore store, float dt) {
		if (st.simCharge < 1.0f) {
			float prev = st.simCharge;
			// ~0.65s sword recharge time in Minecraft
			st.simCharge = Math.min(1.0f, st.simCharge + dt / 0.65f);
			if (prev < 0.90f && st.simCharge >= 0.90f) {
				st.simCritFlash = 1.0f;
			}
		} else {
			st.simIdleTimer += dt;
			if (st.simIdleTimer >= 1.15f) {
				triggerPreviewHit(st);
			}
		}

		float targetSpread = 0f;
		if (mm.crosshairDynamic.get() && st.simCharge < 0.995f) {
			float deficit = Math.clamp(1.0f - st.simCharge, 0f, 1f);
			targetSpread = (float) Math.pow(deficit, 0.85) * 4.2f * mm.crosshairDynamicStrength.get();
		}
		float speed = targetSpread > st.simSpreadAnim
			? Math.max(28.0f, store.dynamicSpeed * 1.9f)
			: Math.clamp(store.dynamicSpeed, 4.0f, 30.0f);
		st.simSpreadAnim = AnimUtil.damp(st.simSpreadAnim, targetSpread, speed, dt);
		st.simCritFlash = AnimUtil.damp(st.simCritFlash, 0f, 9.5f, dt);
	}

	// ==================== INPUT HANDLING ====================

	public static boolean mouseClicked(CrosshairEditorScreen screen, MouseButtonEvent event) {
		EditorState st = state(screen);
		int btn = event.button();
		double mx = event.x();
		double my = event.y();

		// 1. Canvas interaction
		if ((btn == 0 || btn == 1) && isInsideCanvas(st, mx, my)) {
			CrosshairStore store = CrosshairStore.get();
			if (btn == 1) {
				store.pushUndoSnapshot();
				applyCanvasAction(st, mx, my, 1);
				st.paintingButton = 1;
				return true;
			}
			if (store.activeTool == CrosshairStore.Tool.EYEDROPPER) {
				pickColorAt(st, mx, my);
				return true;
			}
			if (store.activeTool == CrosshairStore.Tool.FILL) {
				store.pushUndoSnapshot();
				int gx = canvasGx(st, mx);
				int gy = canvasGy(st, my);
				store.floodFill(gx, gy, false);
				return true;
			}
			store.pushUndoSnapshot();
			applyCanvasAction(st, mx, my, 0);
			st.paintingButton = 0;
			return true;
		}

		// 2. Color picker (SV box / Hue bar)
		if (btn == 0 && st.svBoxValid && isInside(mx, my, st.svX, st.svY, st.svW, st.svH)) {
			st.draggingSv = true;
			updateSvFromMouse(st, mx, my);
			return true;
		}
		if (btn == 0 && st.hueBarValid && isInside(mx, my, st.hueX - 2f, st.hueY, st.hueW + 4f, st.hueH)) {
			st.draggingHue = true;
			updateHueFromMouse(st, my);
			return true;
		}

		// 3. Sliders
		if (btn == 0) {
			for (int i = st.sliders.size() - 1; i >= 0; i--) {
				SliderZone s = st.sliders.get(i);
				if (isInside(mx, my, s.x - 2f, s.y, s.w + 4f, s.h)) {
					st.activeSlider = s;
					applySlider(s, mx);
					return true;
				}
			}
		}

		// 4. Buttons
		for (int i = st.buttons.size() - 1; i >= 0; i--) {
			ButtonZone b = st.buttons.get(i);
			if (isInside(mx, my, b.x, b.y, b.w, b.h)) {
				b.onClick.accept(btn);
				return true;
			}
		}
		return false;
	}

	public static boolean mouseDragged(CrosshairEditorScreen screen, MouseButtonEvent event) {
		EditorState st = state(screen);
		double mx = event.x();
		double my = event.y();

		if (st.paintingButton == 0 || st.paintingButton == 1) {
			if (isInsideCanvas(st, mx, my)) {
				applyCanvasAction(st, mx, my, st.paintingButton);
			}
			return true;
		}
		if (st.draggingSv) {
			updateSvFromMouse(st, mx, my);
			return true;
		}
		if (st.draggingHue) {
			updateHueFromMouse(st, my);
			return true;
		}
		if (st.activeSlider != null) {
			applySlider(st.activeSlider, mx);
			return true;
		}
		return false;
	}

	public static void mouseReleased(CrosshairEditorScreen screen) {
		EditorState st = state(screen);
		st.paintingButton = -1;
		st.draggingSv = false;
		st.draggingHue = false;
		st.activeSlider = null;
	}

	public static boolean keyPressed(CrosshairEditorScreen screen, KeyEvent event) {
		int key = event.key();
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			onClose(screen);
			return true;
		}
		boolean ctrl = (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
		boolean shift = (event.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
		CrosshairStore store = CrosshairStore.get();
		if (ctrl && key == GLFW.GLFW_KEY_Z) {
			if (shift) store.redo();
			else store.undo();
			return true;
		}
		if (ctrl && key == GLFW.GLFW_KEY_Y) {
			store.redo();
			return true;
		}
		if (key == GLFW.GLFW_KEY_1) {
			store.activeTool = CrosshairStore.Tool.BRUSH;
			return true;
		}
		if (key == GLFW.GLFW_KEY_2) {
			store.activeTool = CrosshairStore.Tool.RECOLOR;
			return true;
		}
		if (key == GLFW.GLFW_KEY_3) {
			store.activeTool = CrosshairStore.Tool.FILL;
			return true;
		}
		if (key == GLFW.GLFW_KEY_4) {
			store.activeTool = CrosshairStore.Tool.EYEDROPPER;
			return true;
		}
		return false;
	}

	private static boolean isInsideCanvas(EditorState st, double mx, double my) {
		float side = st.cellSize * CrosshairConfig.GRID_SIZE;
		return st.cellSize > 1f && isInside(mx, my, st.canvasX, st.canvasY, side, side);
	}

	private static int canvasGx(EditorState st, double mx) {
		return Math.clamp((int) ((mx - st.canvasX) / st.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
	}

	private static int canvasGy(EditorState st, double my) {
		return Math.clamp((int) ((my - st.canvasY) / st.cellSize), 0, CrosshairConfig.GRID_SIZE - 1);
	}

	private static void applyCanvasAction(EditorState st, double mx, double my, int btn) {
		int gx = canvasGx(st, mx);
		int gy = canvasGy(st, my);
		CrosshairStore store = CrosshairStore.get();
		if (btn == 1) {
			store.paintWithColor(gx, gy, false);
			return;
		}
		if (store.activeTool == CrosshairStore.Tool.RECOLOR) {
			store.recolorAt(gx, gy);
		} else {
			store.paintWithColor(gx, gy, true);
		}
	}

	private static void pickColorAt(EditorState st, double mx, double my) {
		int gx = canvasGx(st, mx);
		int gy = canvasGy(st, my);
		CrosshairConfig cfg = CrosshairConfig.get();
		CrosshairStore store = CrosshairStore.get();
		if (!cfg.getPixel(gx, gy)) return;
		int col = store.getPixelColor(gx, gy);
		store.setBrushFromArgb(col);
		store.activeTool = CrosshairStore.Tool.BRUSH;
	}

	private static void updateSvFromMouse(EditorState st, double mx, double my) {
		CrosshairStore store = CrosshairStore.get();
		store.useGlobalBrush = false;
		store.brushSat = Math.clamp((float) ((mx - st.svX) / st.svW), 0f, 1f);
		store.brushVal = Math.clamp(1.0f - (float) ((my - st.svY) / st.svH), 0f, 1f);
		if (store.activeTool == CrosshairStore.Tool.EYEDROPPER) {
			store.activeTool = CrosshairStore.Tool.BRUSH;
		}
	}

	private static void updateHueFromMouse(EditorState st, double my) {
		CrosshairStore store = CrosshairStore.get();
		store.useGlobalBrush = false;
		store.brushHue = Math.clamp((float) ((my - st.hueY) / st.hueH), 0f, 0.999f);
		if (store.activeTool == CrosshairStore.Tool.EYEDROPPER) {
			store.activeTool = CrosshairStore.Tool.BRUSH;
		}
	}

	private static void applySlider(SliderZone s, double mx) {
		float norm = Math.clamp((float) ((mx - s.x) / s.w), 0f, 1f);
		s.onChange.accept(s.min + norm * (s.max - s.min));
	}

	private static float roundStep(float val, float step) {
		return Math.round(val / step) * step;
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

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	private record ButtonZone(float x, float y, float w, float h, Consumer<Integer> onClick) {
	}

	private record SliderZone(float x, float y, float w, float h, float min, float max, Consumer<Float> onChange) {
	}

	private static final class EditorState {
		long lastFrameNanos = 0L;
		float openProgress = 0f;
		boolean closing = false;
		int activeTab = 0; // 0 = Palette, 1 = Dynamics, 2 = Appearance

		float canvasX, canvasY, cellSize;
		int paintingButton = -1;

		boolean svBoxValid, hueBarValid;
		float svX, svY, svW, svH;
		float hueX, hueY, hueW, hueH;
		boolean draggingSv = false;
		boolean draggingHue = false;
		@Nullable
		SliderZone activeSlider = null;

		float simCharge = 1.0f;
		float simIdleTimer = 0.0f;
		float simSpreadAnim = 0.0f;
		float simCritFlash = 0.0f;

		final List<ButtonZone> buttons = new ArrayList<>();
		final List<SliderZone> sliders = new ArrayList<>();
	}
}
