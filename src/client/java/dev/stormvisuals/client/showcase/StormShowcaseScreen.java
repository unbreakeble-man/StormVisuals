package dev.stormvisuals.client.showcase;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.hotswap.LiveAssetReloader;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.GradientMode;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Interactive GLSL Shader Showcase & Rect Studio for StormVisuals 26.2.
 * Rendered entirely using {@link Render2D} SDF shaders and Quicksand MTSDF typography.
 */
public final class StormShowcaseScreen extends Screen {
	private static final String[] CORNER_NAMES = { "TL", "TR", "BR", "BL" };
	private static final int[] QUICK_SWATCHES = {
		0xFF6366F1,
		0xFFEC4899,
		0xFFF59E0B,
		0xFF06B6D4,
		0xFF10B981,
		0xFFEF4444,
		0xFFA855F7,
		0xFFFFFFFF
	};

	private static final String[] GALLERY_TITLES = {
		"Asymmetric Rect",
		"Circle + Glow",
		"Oval / Ellipse",
		"Rounded Triangle",
		"Regular Polygon",
		"SDF Star",
		"Arc / Progress",
		"iOS Squircle",
		"Capsules",
		"Custom Polygon"
	};

	private static final String[] GALLERY_CODE = {
		"Render2D.rect(x, y, w, h).radii(26, 4, 26, 4).cornerColors(tl, tr, br, bl).draw(g);",
		"Render2D.circle(cx, cy, r).gradientMode(RADIAL).cornerColors(c0, c1, c2, c3).draw(g);",
		"Render2D.oval(x, y, w, h).cornerColors(tl, tr, br, bl).border(2f, b0, b1, b2, b3).draw(g);",
		"Render2D.triangle(x0, y0, x1, y1, x2, y2).radius(8f).cornerColors(tl, tr, br, bl).draw(g);",
		"Render2D.polygon(cx, cy, r, 6).rotationDeg(angle).radius(5f).border(2f, 0xCCFFFFFF).draw(g);",
		"Render2D.star(cx, cy, r, 5, 0.45f).rotationDeg(angle).radius(2f).draw(g);",
		"Render2D.arc(cx, cy, r, startDeg, sweepDeg, 7f).gradientMode(CONIC).roundCaps(true).draw(g);",
		"Render2D.squircle(x, y, w, h, 4.0f).cornerColors(tl, tr, br, bl).sheen(0.55f).draw(g);",
		"Render2D.capsule(x0, y0, x1, y1, 6f).gradientHorizontal(c1, c2).draw(g);",
		"Render2D.customPolygon(xs, ys, 3f).cornerColors(tl, tr, br, bl).border(1.5f, 0xCCFFFFFF).draw(g);"
	};

	@Nullable
	private final Screen parent;
	private final List<ClickZone> clickZones = new ArrayList<>();
	private final List<SliderZone> sliderZones = new ArrayList<>();

	@Nullable
	private String activeSliderId = null;
	private long lastFrameNanos = 0L;
	private float inspectorScroll = 0f;
	private float inspectorScrollTarget = 0f;
	private float inspectorMaxScroll = 0f;
	private float inspectorX, inspectorY, inspectorW, inspectorH;

	public StormShowcaseScreen(@Nullable Screen parent) {
		super(Component.literal("StormVisuals Studio"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		if (this.minecraft != null) {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		SafeRenderGuard.run("GLSLStudio", () -> renderSafe(graphics, mouseX, mouseY, delta));
		SafeRenderGuard.renderStatusOverlay(graphics);
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		long now = System.nanoTime();
		float dt = this.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		this.lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		this.inspectorScroll = AnimUtil.damp(this.inspectorScroll, this.inspectorScrollTarget, 14f, dt);

		this.clickZones.clear();
		this.sliderZones.clear();

		ShowcaseState state = ShowcaseState.get();
		int sw = this.width;
		int sh = this.height;

		Render2D.rect(0, 0, sw, sh)
			.color(0xCC070A12)
			.draw(graphics);

		float pad = Math.clamp(sw * 0.025f, 10f, 24f);
		float winX = pad;
		float winY = pad;
		float winW = sw - pad * 2f;
		float winH = sh - pad * 2f;

		Render2D.rect(winX, winY, winW, winH)
			.radius(16f)
			.cornerColors(0xF00D111C, 0xF0101522, 0xF00B0E18, 0xF00E1320)
			.border(1.0f, 0x20FFFFFF)
			.borderAlign(BorderAlign.INNER)
			.shadow(22f, 0f, 0f, 8f, 0x72000000)
			.draw(graphics);

		float topBarH = 42f;
		renderTopBar(graphics, state, time, winX, winY, winW, topBarH, mouseX, mouseY);

		Render2D.rect(winX + 14f, winY + topBarH, winW - 28f, 1f)
			.color(0x16FFFFFF)
			.draw(graphics);

		float contentX = winX + 14f;
		float contentY = winY + topBarH + 10f;
		float contentW = winW - 28f;
		float contentH = winH - topBarH - 22f;

		if (state.activeTab == 0) {
			renderRectStudio(graphics, state, time, contentX, contentY, contentW, contentH, mouseX, mouseY);
		} else {
			renderShapesGallery(graphics, state, time, contentX, contentY, contentW, contentH, mouseX, mouseY);
		}
	}

	private void renderTopBar(
		GuiGraphicsExtractor graphics, ShowcaseState state, float time,
		float x, float y, float w, float h, int mouseX, int mouseY
	) {
		float iconX = x + 14f;
		float iconY = y + (h - 22f) * 0.5f;
		Render2D.squircle(iconX, iconY, 22f, 22f, 4.0f)
			.cornerColors(0xFF6366F1, 0xFFEC4899, 0xFFF59E0B, 0xFF06B6D4)
			.gradientMode(GradientMode.CONIC)
			.gradientAngleDeg(time * 35f)
			.draw(graphics);

		Icons.STUDIO.drawCentered(graphics, iconX + 11f, iconY + 11f, 13f, 0xFFFFFFFF);

		MsdfFonts.BOLD.draw(graphics, "StormVisuals", iconX + 29f, y + 10.5f, 10.2f, 0xFFF8FAFC);
		MsdfFonts.MEDIUM.draw(graphics, "GLSL SDF + MTSDF", iconX + 29f, y + 23f, 7.2f, 0xFF64748B);

		float tabW = 96f;
		float tabH = 24f;
		float tabsTotalW = tabW * 2f + 6f;
		float tabsX = x + (w - tabsTotalW) * 0.5f;
		float tabsY = y + (h - tabH) * 0.5f;

		Render2D.rect(tabsX - 3f, tabsY - 3f, tabsTotalW + 6f, tabH + 6f)
			.radius(14f)
			.color(0x66060912)
			.border(0.8f, 0x1AFFFFFF)
			.draw(graphics);

		drawTabButton(graphics, tabsX, tabsY, tabW, tabH, "Rect Studio", state.activeTab == 0, mouseX, mouseY, () -> {
			state.activeTab = 0;
			this.activeSliderId = null;
		});
		drawTabButton(graphics, tabsX + tabW + 6f, tabsY, tabW, tabH, "Shapes Gallery", state.activeTab == 1, mouseX, mouseY, () -> {
			state.activeTab = 1;
			this.activeSliderId = null;
		});

		float btnY = y + (h - 22f) * 0.5f;
		float closeW = 24f;
		float closeX = x + w - 14f - closeW;
		drawPillButton(graphics, closeX, btnY, closeW, 22f, "X", false, 0xFFEF4444, mouseX, mouseY, this::onClose);

		float hudW = 68f;
		float hudX = closeX - 6f - hudW;
		drawPillButton(
			graphics, hudX, btnY, hudW, 22f,
			state.hudOverlayEnabled ? "HUD: ON" : "HUD: OFF",
			state.hudOverlayEnabled, 0xFF06B6D4, mouseX, mouseY,
			() -> state.hudOverlayEnabled = !state.hudOverlayEnabled
		);

		float animW = 68f;
		float animX = hudX - 6f - animW;
		drawPillButton(
			graphics, animX, btnY, animW, 22f,
			state.animateGradient ? "Anim: ON" : "Anim: OFF",
			state.animateGradient, 0xFF818CF8, mouseX, mouseY,
			() -> state.animateGradient = !state.animateGradient
		);
	}

	private void renderRectStudio(
		GuiGraphicsExtractor graphics, ShowcaseState state, float time,
		float x, float y, float w, float h, int mouseX, int mouseY
	) {
		float rightW = Math.clamp(w * 0.39f, 215f, 300f);
		float gap = 12f;
		float leftW = Math.max(180f, w - rightW - gap);

		renderHeroCanvas(graphics, state, time, x, y, leftW, h, mouseX, mouseY);
		renderInspectorPanel(graphics, state, x + leftW + gap, y, rightW, h, mouseX, mouseY);
	}

	private void renderHeroCanvas(
		GuiGraphicsExtractor graphics, ShowcaseState state, float time,
		float x, float y, float w, float h, int mouseX, int mouseY
	) {
		float presetsH = 54f;
		float stageH = Math.max(120f, h - presetsH - 10f);

		Render2D.rect(x, y, w, stageH)
			.radius(13f)
			.color(0xBB080B13)
			.border(0.9f, 0x1AFFFFFF)
			.draw(graphics);

		int dotStep = 24;
		for (float gx = x + 18f; gx < x + w - 12f; gx += dotStep) {
			for (float gy = y + 18f; gy < y + stageH - 12f; gy += dotStep) {
				Render2D.circle(gx, gy, 0.9f).color(0x16FFFFFF).draw(graphics);
			}
		}

		Color4 cTL = state.getCornerColor(0);
		Color4 cTR = state.getCornerColor(1);
		Color4 cBR = state.getCornerColor(2);
		Color4 cBL = state.getCornerColor(3);
		float angleDeg = state.gradientAngleDeg;

		if (state.animateGradient) {
			float hueShift = (time * 0.14f) % 1f;
			cTL = Color4.hsb((state.cornerHue[0] + hueShift) % 1f, state.cornerSat[0], state.cornerBri[0], state.cornerAlpha[0]);
			cTR = Color4.hsb((state.cornerHue[1] + hueShift) % 1f, state.cornerSat[1], state.cornerBri[1], state.cornerAlpha[1]);
			cBR = Color4.hsb((state.cornerHue[2] + hueShift) % 1f, state.cornerSat[2], state.cornerBri[2], state.cornerAlpha[2]);
			cBL = Color4.hsb((state.cornerHue[3] + hueShift) % 1f, state.cornerSat[3], state.cornerBri[3], state.cornerAlpha[3]);
			angleDeg = (state.gradientAngleDeg + time * 45f) % 360f;
		}

		float maxStageW = Math.max(60f, w - 76f);
		float maxStageH = Math.max(50f, stageH - 76f);
		float scale = Math.min(1f, Math.min(maxStageW / state.rectWidth, maxStageH / state.rectHeight));
		float drawW = state.rectWidth * scale;
		float drawH = state.rectHeight * scale;
		float rx = x + (w - drawW) * 0.5f;
		float ry = y + (stageH - drawH) * 0.5f;

		Color4 bTL = Color4.lerp(cTL, Color4.WHITE, 0.45f).withAlpha(0.85f);
		Color4 bTR = Color4.lerp(cTR, Color4.WHITE, 0.45f).withAlpha(0.85f);
		Color4 bBR = Color4.lerp(cBR, Color4.WHITE, 0.45f).withAlpha(0.85f);
		Color4 bBL = Color4.lerp(cBL, Color4.WHITE, 0.45f).withAlpha(0.85f);
		Color4 glowCol = Color4.lerp(Color4.lerp(cTL, cTR, 0.5f), Color4.lerp(cBL, cBR, 0.5f), 0.5f).withAlpha(0.45f);

		Render2D.rect(rx, ry, drawW, drawH)
			.radii(state.radiusTL * scale, state.radiusTR * scale, state.radiusBR * scale, state.radiusBL * scale)
			.cornerColors(cTL, cTR, cBR, cBL)
			.gradientMode(state.gradientMode)
			.gradientAngleDeg(angleDeg)
			.border(state.borderWidth, bTL, bTR, bBR, bBL)
			.borderAlign(state.borderAlign)
			.shadow(state.shadowSoftness, 0f, 0f, state.shadowOffsetY, glowCol)
			.sheen(state.sheenAmount)
			.draw(graphics);

		drawCornerBadge(graphics, rx - 30f, ry - 20f, 0, cTL, state.radiusTL, state.selectedCorner == 0, mouseX, mouseY, () -> state.selectedCorner = 0);
		drawCornerBadge(graphics, rx + drawW + 4f, ry - 20f, 1, cTR, state.radiusTR, state.selectedCorner == 1, mouseX, mouseY, () -> state.selectedCorner = 1);
		drawCornerBadge(graphics, rx + drawW + 4f, ry + drawH + 4f, 2, cBR, state.radiusBR, state.selectedCorner == 2, mouseX, mouseY, () -> state.selectedCorner = 2);
		drawCornerBadge(graphics, rx - 30f, ry + drawH + 4f, 3, cBL, state.radiusBL, state.selectedCorner == 3, mouseX, mouseY, () -> state.selectedCorner = 3);

		String info = String.format(
			Locale.ROOT,
			"%.0fx%.0f  •  R: %.0f / %.0f / %.0f / %.0f  •  %s %.0f°",
			state.rectWidth, state.rectHeight,
			state.radiusTL, state.radiusTR, state.radiusBR, state.radiusBL,
			state.gradientMode.label, angleDeg
		);
		MsdfFonts.MEDIUM.draw(graphics, info, x + 12f, y + 10f, 7.8f, 0xFF94A3B8);
		MsdfFonts.MEDIUM.draw(graphics, "Click TL / TR / BR / BL to edit each corner", x + 12f, y + stageH - 16f, 7.4f, 0xFF64748B);

		float dockY = y + stageH + 10f;
		Render2D.rect(x, dockY, w, presetsH)
			.radius(12f)
			.color(0x990A0E18)
			.border(0.9f, 0x18FFFFFF)
			.draw(graphics);

		MsdfFonts.SEMIBOLD.draw(graphics, "Presets", x + 10f, dockY + 7.5f, 8.2f, 0xFFCBD5E1);

		String[] presetNames = { "Aurora", "Cyber", "Sunset", "Leaf", "Ocean", "Conic" };
		int[] presetColors = { 0xFF818CF8, 0xFF06B6D4, 0xFFF97316, 0xFF10B981, 0xFF3B82F6, 0xFFEC4899 };
		Runnable[] presetActions = {
			state::applyPresetAurora,
			state::applyPresetCyberNeon,
			state::applyPresetSunsetGlass,
			state::applyPresetLeafAsymmetric,
			state::applyPresetOceanPill,
			state::applyPresetConicPrism
		};

		float pGap = 6f;
		float pBtnW = (w - 20f - pGap * (presetNames.length - 1)) / presetNames.length;
		float pBtnY = dockY + 22f;
		for (int i = 0; i < presetNames.length; i++) {
			float px = x + 10f + i * (pBtnW + pGap);
			drawPillButton(graphics, px, pBtnY, pBtnW, 22f, presetNames[i], false, presetColors[i], mouseX, mouseY, presetActions[i]);
		}
	}

	private void drawCornerBadge(
		GuiGraphicsExtractor graphics, float x, float y, int cornerIdx,
		Color4 color, float radius, boolean selected, int mouseX, int mouseY, Runnable onClick
	) {
		float bw = 44f;
		float bh = 16f;
		float drawX = (cornerIdx == 0 || cornerIdx == 3) ? (x - 14f) : x;
		boolean hovered = isInside(mouseX, mouseY, drawX, y, bw, bh);

		Render2D.rect(drawX, y, bw, bh)
			.radius(8f)
			.color(selected ? 0xEE1E293B : (hovered ? 0xCC161F30 : 0xB00D1320))
			.border(selected ? 1.2f : 0.85f, selected ? color : Color4.ofArgb(0x28FFFFFF))
			.draw(graphics);

		Render2D.circle(drawX + 7.5f, y + bh * 0.5f, 3.6f)
			.color(color)
			.border(0.75f, 0xAAFFFFFF)
			.draw(graphics);

		String text = CORNER_NAMES[cornerIdx] + " " + Math.round(radius);
		MsdfFonts.SEMIBOLD.draw(graphics, text, drawX + 14f, y + (bh - MsdfFonts.SEMIBOLD.capHeight(7.4f)) * 0.5f, 7.4f, selected ? 0xFFFFFFFF : 0xFFCBD5E1);
		this.clickZones.add(new ClickZone(drawX, y, bw, bh, onClick, false));
	}

	private void renderInspectorPanel(
		GuiGraphicsExtractor graphics, ShowcaseState state,
		float x, float y, float w, float h, int mouseX, int mouseY
	) {
		this.inspectorX = x;
		this.inspectorY = y;
		this.inspectorW = w;
		this.inspectorH = h;

		Render2D.rect(x, y, w, h)
			.radius(13f)
			.color(0xB80A0F1A)
			.border(0.9f, 0x1AFFFFFF)
			.draw(graphics);

		graphics.enableScissor((int) x + 2, (int) y + 2, (int) (x + w - 2), (int) (y + h - 2));
		try {
			float pad = 11f;
			float innerX = x + pad;
			float innerW = w - pad * 2f - 4f;
			float curY = y + 10f - this.inspectorScroll;

			drawSectionHeader(graphics, innerX, curY, innerW, "Corner Radii", state.linkRadii ? "Linked" : "Independent", state.linkRadii, mouseX, mouseY, () -> {
				state.linkRadii = !state.linkRadii;
				if (state.linkRadii) {
					state.radiusTR = state.radiusTL;
					state.radiusBR = state.radiusTL;
					state.radiusBL = state.radiusTL;
				}
			});
			curY += 19f;

			curY = drawSlider(graphics, "r_tl", innerX, curY, innerW, "Top-Left", state.radiusTL, 0f, 80f, "px", 0xFF818CF8, mouseX, mouseY, v -> {
				state.radiusTL = v;
				if (state.linkRadii) { state.radiusTR = v; state.radiusBR = v; state.radiusBL = v; }
			});
			curY = drawSlider(graphics, "r_tr", innerX, curY, innerW, "Top-Right", state.radiusTR, 0f, 80f, "px", 0xFFEC4899, mouseX, mouseY, v -> {
				state.radiusTR = v;
				if (state.linkRadii) { state.radiusTL = v; state.radiusBR = v; state.radiusBL = v; }
			});
			curY = drawSlider(graphics, "r_br", innerX, curY, innerW, "Bottom-Right", state.radiusBR, 0f, 80f, "px", 0xFFF59E0B, mouseX, mouseY, v -> {
				state.radiusBR = v;
				if (state.linkRadii) { state.radiusTL = v; state.radiusTR = v; state.radiusBL = v; }
			});
			curY = drawSlider(graphics, "r_bl", innerX, curY, innerW, "Bottom-Left", state.radiusBL, 0f, 80f, "px", 0xFF06B6D4, mouseX, mouseY, v -> {
				state.radiusBL = v;
				if (state.linkRadii) { state.radiusTL = v; state.radiusTR = v; state.radiusBR = v; }
			});

			curY += 4f;
			MsdfFonts.SEMIBOLD.draw(graphics, "Gradient Mode & Corners", innerX, curY, 8.6f, 0xFFF1F5F9);
			curY += 14f;

			GradientMode[] modes = GradientMode.values();
			float modeGap = 4f;
			float modeW = (innerW - modeGap * (modes.length - 1)) / modes.length;
			for (int i = 0; i < modes.length; i++) {
				GradientMode m = modes[i];
				drawPillButton(graphics, innerX + i * (modeW + modeGap), curY, modeW, 19f, m.label, state.gradientMode == m, 0xFF818CF8, mouseX, mouseY, () -> state.gradientMode = m, true);
			}
			curY += 24f;

			curY = drawSlider(graphics, "grad_ang", innerX, curY, innerW, "Gradient Angle", state.gradientAngleDeg, 0f, 360f, "°", 0xFFA855F7, mouseX, mouseY, v -> state.gradientAngleDeg = v);

			float cGap = 5f;
			float cTabW = (innerW - cGap * 3f) / 4f;
			for (int i = 0; i < 4; i++) {
				final int idx = i;
				float cx = innerX + i * (cTabW + cGap);
				Color4 col = state.getCornerColor(i);
				boolean sel = state.selectedCorner == i;
				boolean hov = isInside(mouseX, mouseY, cx, curY, cTabW, 20f);
				Render2D.rect(cx, curY, cTabW, 20f)
					.radius(7f)
					.color(sel ? 0xFF1E293B : (hov ? 0xCC172033 : 0xAA0E1525))
					.border(sel ? 1.2f : 0.85f, sel ? col : Color4.ofArgb(0x22FFFFFF))
					.draw(graphics);
				Render2D.circle(cx + 9f, curY + 10f, 4.0f)
					.color(col)
					.border(0.75f, 0xAAFFFFFF)
					.draw(graphics);
				MsdfFonts.SEMIBOLD.draw(graphics, CORNER_NAMES[i], cx + 17f, curY + 6.5f, 7.8f, sel ? 0xFFFFFFFF : 0xFF94A3B8);
				this.clickZones.add(new ClickZone(cx, curY, cTabW, 20f, () -> state.selectedCorner = idx, true));
			}
			curY += 26f;

			int sc = state.selectedCorner;
			Color4 activeCol = state.getCornerColor(sc);

			curY = drawHueSlider(graphics, "col_h", innerX, curY, innerW, "Hue (" + CORNER_NAMES[sc] + ")", state.cornerHue[sc], mouseX, mouseY, v -> state.cornerHue[sc] = v);
			curY = drawSlider(graphics, "col_s", innerX, curY, innerW, "Saturation", state.cornerSat[sc] * 100f, 0f, 100f, "%", activeCol.toArgb(), mouseX, mouseY, v -> state.cornerSat[sc] = v / 100f);
			curY = drawSlider(graphics, "col_b", innerX, curY, innerW, "Brightness", state.cornerBri[sc] * 100f, 0f, 100f, "%", activeCol.toArgb(), mouseX, mouseY, v -> state.cornerBri[sc] = v / 100f);
			curY = drawSlider(graphics, "col_a", innerX, curY, innerW, "Opacity", state.cornerAlpha[sc] * 100f, 0f, 100f, "%", activeCol.withAlpha(1f).toArgb(), mouseX, mouseY, v -> state.cornerAlpha[sc] = v / 100f);

			float swSpacing = innerW / QUICK_SWATCHES.length;
			for (int i = 0; i < QUICK_SWATCHES.length; i++) {
				int swatchArgb = QUICK_SWATCHES[i];
				float sx = innerX + i * swSpacing + swSpacing * 0.5f;
				float sy = curY + 7f;
				boolean hov = isInside(mouseX, mouseY, sx - 7f, sy - 7f, 14f, 14f);
				Render2D.circle(sx, sy, hov ? 6.2f : 5.2f)
					.color(swatchArgb)
					.border(0.9f, hov ? 0xFFFFFFFF : 0x44FFFFFF)
					.draw(graphics);
				this.clickZones.add(new ClickZone(sx - 7f, sy - 7f, 14f, 14f, () -> applyRgbToCorner(state, state.selectedCorner, swatchArgb), true));
			}
			curY += 19f;

			float halfBtnW = (innerW - 6f) * 0.5f;
			drawPillButton(graphics, innerX, curY, halfBtnW, 19f, "Copy to All", false, 0xFF38BDF8, mouseX, mouseY, state::copySelectedCornerToAll, true);
			drawPillButton(graphics, innerX + halfBtnW + 6f, curY, halfBtnW, 19f, "Random 4", false, 0xFFEC4899, mouseX, mouseY, state::randomizeCorners, true);
			curY += 26f;

			MsdfFonts.SEMIBOLD.draw(graphics, "Size, Border & Effects", innerX, curY, 8.6f, 0xFFF1F5F9);
			curY += 14f;

			curY = drawSlider(graphics, "sz_w", innerX, curY, innerW, "Width", state.rectWidth, 60f, 280f, "px", 0xFF38BDF8, mouseX, mouseY, v -> state.rectWidth = v);
			curY = drawSlider(graphics, "sz_h", innerX, curY, innerW, "Height", state.rectHeight, 40f, 190f, "px", 0xFF38BDF8, mouseX, mouseY, v -> state.rectHeight = v);
			curY = drawSlider(graphics, "fx_bw", innerX, curY, innerW, "Border Width", state.borderWidth, 0f, 10f, "px", 0xFFF472B6, mouseX, mouseY, v -> state.borderWidth = v);

			BorderAlign[] aligns = BorderAlign.values();
			float aGap = 4f;
			float aW = (innerW - aGap * 2f) / 3f;
			for (int i = 0; i < aligns.length; i++) {
				BorderAlign a = aligns[i];
				drawPillButton(graphics, innerX + i * (aW + aGap), curY, aW, 18f, a.label, state.borderAlign == a, 0xFFF472B6, mouseX, mouseY, () -> state.borderAlign = a, true);
			}
			curY += 24f;

			curY = drawSlider(graphics, "fx_glow", innerX, curY, innerW, "Glow / Shadow", state.shadowSoftness, 0f, 36f, "px", 0xFF818CF8, mouseX, mouseY, v -> state.shadowSoftness = v);
			curY = drawSlider(graphics, "fx_sy", innerX, curY, innerW, "Shadow Offset Y", state.shadowOffsetY, -16f, 20f, "px", 0xFF818CF8, mouseX, mouseY, v -> state.shadowOffsetY = v);
			curY = drawSlider(graphics, "fx_sheen", innerX, curY, innerW, "Glass Sheen", state.sheenAmount * 100f, 0f, 100f, "%", 0xFFE2E8F0, mouseX, mouseY, v -> state.sheenAmount = v / 100f);

			float totalContentH = (curY + this.inspectorScroll) - y + 8f;
			this.inspectorMaxScroll = Math.max(0f, totalContentH - h);
			this.inspectorScrollTarget = Math.clamp(this.inspectorScrollTarget, 0f, this.inspectorMaxScroll);
			this.inspectorScroll = Math.clamp(this.inspectorScroll, 0f, this.inspectorMaxScroll);
		} finally {
			graphics.disableScissor();
		}

		if (this.inspectorMaxScroll > 1f) {
			float trackH = h - 20f;
			float thumbH = Math.max(24f, trackH * (h / (h + this.inspectorMaxScroll)));
			float thumbY = y + 10f + (this.inspectorScroll / this.inspectorMaxScroll) * (trackH - thumbH);
			Render2D.rect(x + w - 5f, thumbY, 2.2f, thumbH).radius(1.1f).color(0x40CBD5E1).draw(graphics);
		}
	}

	private void renderShapesGallery(
		GuiGraphicsExtractor graphics, ShowcaseState state, float time,
		float x, float y, float w, float h, int mouseX, int mouseY
	) {
		float codeBarH = 30f;
		float gridH = Math.max(120f, h - codeBarH - 10f);
		int cols = w >= 520f ? 5 : (w >= 340f ? 3 : 2);
		int rows = (int) Math.ceil(GALLERY_TITLES.length / (float) cols);
		float gap = 10f;
		float cardW = (w - gap * (cols - 1)) / cols;
		float cardH = (gridH - gap * (rows - 1)) / rows;

		float animT = state.animateGradient ? time : 0.45f;

		for (int i = 0; i < GALLERY_TITLES.length; i++) {
			int col = i % cols;
			int row = i / cols;
			float cx = x + col * (cardW + gap);
			float cy = y + row * (cardH + gap);

			boolean selected = state.selectedGalleryCard == i;
			boolean hovered = isInside(mouseX, mouseY, cx, cy, cardW, cardH);

			Render2D.rect(cx, cy, cardW, cardH)
				.radius(12f)
				.color(selected ? 0xEE151E34 : (hovered ? 0xDD11192B : 0xCC0B101C))
				.border(selected ? 1.2f : 0.85f, selected ? 0x99818CF8 : (hovered ? 0x38FFFFFF : 0x18FFFFFF))
				.draw(graphics);

			float centerX = cx + cardW * 0.5f;
			float centerY = cy + (cardH - 18f) * 0.5f + 2f;
			float unit = Math.min(cardW, cardH - 22f) * 0.38f;

			renderGalleryPrimitive(graphics, i, centerX, centerY, unit, animT);

			MsdfFonts.SEMIBOLD.drawCenteredXY(
				graphics, GALLERY_TITLES[i], centerX, cy + cardH - 11f, 7.8f,
				selected ? 0xFFF8FAFC : 0xFFCBD5E1
			);

			final int idx = i;
			this.clickZones.add(new ClickZone(cx, cy, cardW, cardH, () -> state.selectedGalleryCard = idx, false));
		}

		float barY = y + gridH + 10f;
		Render2D.rect(x, barY, w, codeBarH)
			.radius(10f)
			.color(0xCC070B14)
			.border(0.9f, 0x22FFFFFF)
			.draw(graphics);

		int sel = Math.clamp(state.selectedGalleryCard, 0, GALLERY_CODE.length - 1);
		MsdfFonts.BOLD.draw(graphics, "API", x + 10f, barY + 11.5f, 8.0f, 0xFF818CF8);
		String snippet = MsdfFonts.MEDIUM.truncate(GALLERY_CODE[sel], 7.8f, w - 46f);
		MsdfFonts.MEDIUM.draw(graphics, snippet, x + 32f, barY + 11.5f, 7.8f, 0xFFE2E8F0);
	}

	private void renderGalleryPrimitive(GuiGraphicsExtractor graphics, int index, float cx, float cy, float unit, float t) {
		float pulse = 1.0f + (float) Math.sin(t * 2.2f) * 0.05f;
		switch (index) {
			case 0 -> {
				float rw = unit * 2.15f;
				float rh = unit * 1.45f;
				Render2D.rect(cx - rw * 0.5f, cy - rh * 0.5f, rw, rh)
					.radii(unit * 0.72f, 4f, unit * 0.72f, 4f)
					.cornerColors(0xFF6366F1, 0xFFEC4899, 0xFFF59E0B, 0xFF06B6D4)
					.gradientAngleDeg(t * 30f)
					.border(1.4f, 0x77FFFFFF)
					.sheen(0.30f)
					.draw(graphics);
			}
			case 1 -> Render2D.circle(cx, cy, unit * 0.88f * pulse)
				.gradientMode(GradientMode.RADIAL)
				.cornerColors(0xFFE0F2FE, 0xFF38BDF8, 0xFF6366F1, 0xFF06B6D4)
				.gradientAngleDeg(t * 50f)
				.border(1.4f, 0x99FFFFFF)
				.draw(graphics);
			case 2 -> {
				float ow = unit * 2.25f;
				float oh = unit * 1.25f;
				Render2D.oval(cx - ow * 0.5f, cy - oh * 0.5f, ow, oh)
					.cornerColors(0xFF10B981, 0xFF06B6D4, 0xFF3B82F6, 0xFF34D399)
					.border(1.8f, 0x88FFFFFF, 0x8867E8F9, 0x88818CF8, 0x886EE7B7)
					.borderAlign(BorderAlign.OUTER)
					.draw(graphics);
			}
			case 3 -> {
				float r = unit * 0.96f;
				Render2D.triangle(cx, cy - r, cx + r * 0.95f, cy + r * 0.75f, cx - r * 0.95f, cy + r * 0.75f)
					.radius(5.5f)
					.cornerColors(0xFFF43F5E, 0xFFFB923C, 0xFFFACC15, 0xFFEC4899)
					.border(1.3f, 0x88FFFFFF)
					.draw(graphics);
			}
			case 4 -> Render2D.polygon(cx, cy, unit * 0.92f, 6)
				.rotationDeg(t * 32f)
				.radius(4.5f)
				.cornerColors(0xFF8B5CF6, 0xFFEC4899, 0xFF06B6D4, 0xFF6366F1)
				.border(1.5f, 0x99FFFFFF)
				.draw(graphics);
			case 5 -> Render2D.star(cx, cy, unit * 0.98f, 5, 0.44f)
				.rotationDeg(-90f + t * 28f)
				.radius(1.8f)
				.cornerColors(0xFFFEF08A, 0xFFF59E0B, 0xFFEF4444, 0xFFFBBF24)
				.border(1.1f, 0xAAFFFFFF)
				.draw(graphics);
			case 6 -> {
				float r = unit * 0.88f;
				Render2D.ring(cx, cy, r, 5.5f).color(0x26FFFFFF).draw(graphics);
				float sweep = 120f + 180f * (0.5f + 0.5f * (float) Math.sin(t * 1.6f));
				Render2D.arc(cx, cy, r, (t * 90f) % 360f, sweep, 6.0f)
					.gradientMode(GradientMode.CONIC)
					.cornerColors(0xFF06B6D4, 0xFF818CF8, 0xFFEC4899, 0xFF10B981)
					.roundCaps(true)
					.draw(graphics);
			}
			case 7 -> {
				float sz = unit * 1.72f;
				Render2D.squircle(cx - sz * 0.5f, cy - sz * 0.5f, sz, sz, 4.2f)
					.cornerColors(0xFF3B82F6, 0xFF6366F1, 0xFFA855F7, 0xFF06B6D4)
					.border(1.2f, 0x77FFFFFF)
					.sheen(0.45f)
					.shadow(10f, 0f, 0f, 4f, 0x55000000)
					.draw(graphics);
			}
			case 8 -> {
				float dx = unit * 0.78f;
				float dy = unit * 0.48f;
				Render2D.capsule(cx - dx, cy - dy, cx + dx, cy - dy * 0.15f, 5.0f)
					.gradientHorizontal(0xFF06B6D4, 0xFF3B82F6)
					.draw(graphics);
				Render2D.capsule(cx - dx * 0.85f, cy + dy * 0.45f, cx + dx * 0.9f, cy + dy * 0.1f, 5.0f)
					.gradientHorizontal(0xFFEC4899, 0xFFF59E0B)
					.draw(graphics);
			}
			default -> {
				float r = unit * 0.95f;
				float[] xs = { cx, cx + r * 0.88f, cx + r * 0.48f, cx, cx - r * 0.48f, cx - r * 0.88f };
				float[] ys = { cy - r, cy - r * 0.15f, cy + r * 0.85f, cy + r * 0.35f, cy + r * 0.85f, cy - r * 0.15f };
				Render2D.customPolygon(xs, ys, 2.5f)
					.cornerColors(0xFF22D3EE, 0xFF818CF8, 0xFFEC4899, 0xFF34D399)
					.border(1.2f, 0x99FFFFFF)
					.draw(graphics);
			}
		}
	}

	private void drawSectionHeader(
		GuiGraphicsExtractor graphics, float x, float y, float w,
		String title, String toggleLabel, boolean active, int mouseX, int mouseY, Runnable onToggle
	) {
		MsdfFonts.SEMIBOLD.draw(graphics, title, x, y + 3f, 8.6f, 0xFFF1F5F9);
		float pillW = 68f;
		drawPillButton(graphics, x + w - pillW, y, pillW, 15f, toggleLabel, active, 0xFF818CF8, mouseX, mouseY, onToggle, true);
	}

	private void drawTabButton(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		String label, boolean active, int mouseX, int mouseY, Runnable onClick
	) {
		boolean hovered = isInside(mouseX, mouseY, x, y, w, h);
		if (active) {
			Render2D.rect(x, y, w, h)
				.radius(12f)
				.gradientHorizontal(0xFF6366F1, 0xFF8B5CF6)
				.draw(graphics);
		} else if (hovered) {
			Render2D.rect(x, y, w, h).radius(12f).color(0x1EFFFFFF).draw(graphics);
		}
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 8.4f, active ? 0xFFFFFFFF : 0xFF94A3B8);
		this.clickZones.add(new ClickZone(x, y, w, h, onClick, false));
	}

	private void drawPillButton(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		String label, boolean active, int accentArgb, int mouseX, int mouseY, Runnable onClick
	) {
		drawPillButton(graphics, x, y, w, h, label, active, accentArgb, mouseX, mouseY, onClick, false);
	}

	private void drawPillButton(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		String label, boolean active, int accentArgb, int mouseX, int mouseY, Runnable onClick, boolean inInspector
	) {
		boolean hovered = isInside(mouseX, mouseY, x, y, w, h) && (!inInspector || isInsideInspector(mouseX, mouseY));
		Color4 accent = Color4.ofArgb(accentArgb);
		Color4 bg = active
			? accent.withAlpha(0.26f)
			: (hovered ? Color4.ofArgb(0x26FFFFFF) : Color4.ofArgb(0x14FFFFFF));
		Color4 border = active ? accent.withAlpha(0.75f) : (hovered ? Color4.ofArgb(0x38FFFFFF) : Color4.ofArgb(0x1CFFFFFF));

		Render2D.rect(x, y, w, h)
			.radius(h * 0.45f)
			.color(bg)
			.border(0.85f, border)
			.draw(graphics);

		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 7.6f, active ? 0xFFFFFFFF : 0xFFCBD5E1);
		this.clickZones.add(new ClickZone(x, y, w, h, onClick, inInspector));
	}

	private float drawSlider(
		GuiGraphicsExtractor graphics, String id, float x, float y, float w,
		String label, float value, float min, float max, String suffix, int accentArgb,
		int mouseX, int mouseY, Consumer<Float> onChange
	) {
		MsdfFonts.MEDIUM.draw(graphics, label, x, y + 0.5f, 8.0f, 0xFFCBD5E1);
		MsdfFonts.SEMIBOLD.drawRight(graphics, Math.round(value) + suffix, x + w, y + 0.5f, 7.8f, 0xFF94A3B8);

		float trackY = y + 11.5f;
		float trackH = 5.0f;
		float t = Math.clamp((value - min) / Math.max(max - min, 0.0001f), 0f, 1f);
		float fillW = Math.max(trackH, w * t);

		Render2D.rect(x, trackY, w, trackH).radius(trackH * 0.5f).color(0xFF1A2236).draw(graphics);

		Color4 accent = Color4.ofArgb(accentArgb);
		Render2D.rect(x, trackY, fillW, trackH)
			.radius(trackH * 0.5f)
			.gradientHorizontal(accent.withAlpha(0.65f), accent)
			.draw(graphics);

		float thumbX = x + w * t;
		float thumbY = trackY + trackH * 0.5f;
		boolean active = id.equals(this.activeSliderId);
		boolean hovered = isInside(mouseX, mouseY, x - 4f, trackY - 5f, w + 8f, trackH + 10f) && isInsideInspector(mouseX, mouseY);
		Render2D.circle(thumbX, thumbY, active ? 4.8f : (hovered ? 4.4f : 3.9f))
			.color(0xFFFFFFFF)
			.border(1.2f, accent)
			.draw(graphics);

		this.sliderZones.add(new SliderZone(id, x, trackY - 5f, w, trackH + 10f, min, max, onChange));
		return y + 23f;
	}

	private float drawHueSlider(
		GuiGraphicsExtractor graphics, String id, float x, float y, float w,
		String label, float hue01, int mouseX, int mouseY, Consumer<Float> onChange
	) {
		MsdfFonts.MEDIUM.draw(graphics, label, x, y + 0.5f, 8.0f, 0xFFCBD5E1);
		MsdfFonts.SEMIBOLD.drawRight(graphics, Math.round(hue01 * 360f) + "°", x + w, y + 0.5f, 7.8f, 0xFF94A3B8);

		float trackY = y + 11.5f;
		float trackH = 6.0f;

		float segW = w / 3f;
		Render2D.rect(x, trackY, segW + 1f, trackH).radii(trackH * 0.5f, 0f, 0f, trackH * 0.5f).gradientHorizontal(0xFFFF2244, 0xFF22EE66).draw(graphics);
		Render2D.rect(x + segW, trackY, segW + 1f, trackH).gradientHorizontal(0xFF22EE66, 0xFF3366FF).draw(graphics);
		Render2D.rect(x + segW * 2f, trackY, segW, trackH).radii(0f, trackH * 0.5f, trackH * 0.5f, 0f).gradientHorizontal(0xFF3366FF, 0xFFFF2244).draw(graphics);

		float t = Math.clamp(hue01, 0f, 1f);
		float thumbX = x + w * t;
		float thumbY = trackY + trackH * 0.5f;
		Color4 hueCol = Color4.hsb(t, 0.9f, 1.0f, 1.0f);
		boolean active = id.equals(this.activeSliderId);

		Render2D.circle(thumbX, thumbY, active ? 5.2f : 4.5f)
			.color(hueCol)
			.border(1.4f, 0xFFFFFFFF)
			.draw(graphics);

		this.sliderZones.add(new SliderZone(id, x, trackY - 5f, w, trackH + 10f, 0f, 1f, onChange));
		return y + 24f;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("GLSLStudio.click", () -> {
			if (event.button() == 0) {
				double mx = event.x();
				double my = event.y();

				if (isInsideInspector(mx, my)) {
					for (SliderZone s : this.sliderZones) {
						if (isInside(mx, my, s.x - 4f, s.y, s.w + 8f, s.h)) {
							this.activeSliderId = s.id;
							updateSliderValue(s, mx);
							return true;
						}
					}
				}

				for (int i = this.clickZones.size() - 1; i >= 0; i--) {
					ClickZone z = this.clickZones.get(i);
					if (z.inInspector && !isInsideInspector(mx, my)) continue;
					if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
						z.onClick.run();
						return true;
					}
				}
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return SafeRenderGuard.runInput("GLSLStudio.drag", () -> {
			if (this.activeSliderId != null && event.button() == 0) {
				for (SliderZone s : this.sliderZones) {
					if (s.id.equals(this.activeSliderId)) {
						updateSliderValue(s, event.x());
						return true;
					}
				}
			}
			return super.mouseDragged(event, dx, dy);
		}, false);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		return SafeRenderGuard.runInput("GLSLStudio.release", () -> {
			if (event.button() == 0 && this.activeSliderId != null) {
				this.activeSliderId = null;
				return true;
			}
			return super.mouseReleased(event);
		}, false);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		return SafeRenderGuard.runInput("GLSLStudio.scroll", () -> {
			if (ShowcaseState.get().activeTab == 0 && isInsideInspector(mouseX, mouseY) && this.inspectorMaxScroll > 0f) {
				this.inspectorScrollTarget = Math.clamp(this.inspectorScrollTarget - (float) scrollY * 26f, 0f, this.inspectorMaxScroll);
				return true;
			}
			return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
		}, false);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return SafeRenderGuard.runInput("GLSLStudio.key", () -> {
			if (event.key() == GLFW.GLFW_KEY_F9) {
				LiveAssetReloader.reloadAllNow();
				return true;
			}
			return super.keyPressed(event);
		}, false);
	}

	private static void updateSliderValue(SliderZone s, double mouseX) {
		float t = (float) Math.clamp((mouseX - s.x) / Math.max(s.w, 1f), 0.0, 1.0);
		s.onChange.accept(s.min + (s.max - s.min) * t);
	}

	private boolean isInsideInspector(double mx, double my) {
		return isInside(mx, my, this.inspectorX, this.inspectorY, this.inspectorW, this.inspectorH);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	private static void applyRgbToCorner(ShowcaseState state, int corner, int argb) {
		float r = ((argb >>> 16) & 0xFF) / 255f;
		float g = ((argb >>> 8) & 0xFF) / 255f;
		float b = (argb & 0xFF) / 255f;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		float h = 0f;
		if (delta > 1e-5f) {
			if (max == r) {
				h = ((g - b) / delta) % 6f;
			} else if (max == g) {
				h = ((b - r) / delta) + 2f;
			} else {
				h = ((r - g) / delta) + 4f;
			}
			h /= 6f;
			if (h < 0f) h += 1f;
		}
		float s = max <= 1e-5f ? 0f : delta / max;
		state.setCornerHsb(corner, h, s, max, state.cornerAlpha[corner]);
	}

	private record ClickZone(float x, float y, float w, float h, Runnable onClick, boolean inInspector) {
	}

	private record SliderZone(String id, float x, float y, float w, float h, float min, float max, Consumer<Float> onChange) {
	}
}
