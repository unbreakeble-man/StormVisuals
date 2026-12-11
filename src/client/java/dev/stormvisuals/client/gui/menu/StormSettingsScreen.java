package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.StormClickGuiScreen;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.ChatOptionsScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.MouseSettingsScreen;
import net.minecraft.client.gui.screens.options.OnlineOptionsScreen;
import net.minecraft.client.gui.screens.options.SkinCustomizationScreen;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.gui.screens.options.controls.ControlsScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Cohesive obsidian-glass Options screen matching StormClickGuiScreen and StormMainMenuScreen.
 * Preserves vanilla 2-column options access (including Sodium VideoSettingsScreen) with refined controls.
 */
public final class StormSettingsScreen extends Screen {
	public static volatile boolean bypassVanillaRedirect = false;
	public static volatile Screen allowedVanillaScreen = null;

	@Nullable
	private final Screen parent;

	private long lastFrameNanos = 0L;
	private float openProgress = 0f;
	private boolean closing = false;
	private float fovDisplay = 70f;
	private boolean draggingFov = false;
	private float fovTrackX, fovTrackY, fovTrackW, fovTrackH;

	private final Map<String, Float> hoverAnims = new HashMap<>();
	private final List<ClickZone> clickZones = new ArrayList<>();

	public StormSettingsScreen(@Nullable Screen parent) {
		super(Component.literal("StormVisuals Settings"));
		this.parent = parent;
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.options != null) {
			this.fovDisplay = mc.options.fov().get();
		}
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Rendered inside renderSafe
	}

	@Override
	public void removed() {
		super.removed();
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.options != null) {
			mc.options.save();
		}
	}

	@Override
	public void onClose() {
		this.draggingFov = false;
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.options != null) {
			mc.options.save();
		}
		if (!this.closing) {
			this.closing = true;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("SettingsScreen", () -> renderSafe(graphics, mouseX, mouseY));
		SafeRenderGuard.renderStatusOverlay(graphics);
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long now = System.nanoTime();
		float dt = this.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		this.lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		this.clickZones.clear();

		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.options == null) return;
		Options opt = mc.options;

		if (this.closing) {
			this.openProgress = Math.max(0f, this.openProgress - dt * 7.5f);
			if (this.openProgress <= 0.01f) {
				mc.gui.setScreen(this.parent);
				return;
			}
		} else {
			this.openProgress = Math.min(1f, this.openProgress + dt * 5.2f);
		}
		float eased = AnimUtil.easeOutQuint(this.openProgress);

		ThemeManager tm = ThemeManager.get();
		GuiTheme theme = tm.active();
		Color4 accent = theme.primary();

		MenuBackdrop.renderCustomBg(graphics, this.width, this.height, mouseX, mouseY, time, mc.level != null);

		// Unified obsidian-glass shell matching ClickGUI & Server List
		float pad = 14f;
		float gapX = 7f;
		float gapY = 5.5f;
		float btnH = 22f;
		float fovCardH = 34f;
		float headerH = 28f;
		float footerH = 32f;

		float shellW = Math.min(this.width - 20f, 344f);
		float innerW = shellW - pad * 2f;
		float colW = (innerW - gapX) * 0.5f;
		float shellH = pad + headerH + 8f + fovCardH + 8f + (btnH + gapY) * 5f - gapY + 10f + footerH + pad - 4f;

		float shellX = Math.round((this.width - shellW) * 0.5f);
		float shellY = Math.round(Math.max(10f, (this.height - shellH) * 0.5f)) + (1f - eased) * 8f;
		float shellRad = Math.min(tm.uiCornerRadius, 12f);
		float innerX = shellX + pad;

		// Soft outer shadow + seamless frosted glass shell
		Render2D.rect(shellX, shellY, shellW, shellH)
			.radius(shellRad)
			.color(Color4.TRANSPARENT)
			.glow(16f, Color4.ofArgb(0x5A000000).mulAlpha(eased))
			.draw(graphics);
		Render2D.blurRect(graphics, shellX, shellY, shellW, shellH, shellRad, theme.windowSurface(0.88f), eased);
		Render2D.rect(shellX, shellY, shellW, shellH)
			.radius(shellRad)
			.color(Color4.TRANSPARENT)
			.border(0.75f, Color4.ofArgb(0x16FFFFFF).mulAlpha(eased))
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);

		// ---- HEADER ----
		float headY = shellY + pad - 2f;
		MsdfFonts.SEMIBOLD.draw(graphics, StormLang.t("settings.title"), innerX, headY, 10.2f, Color4.ofArgb(0xFFF8FAFC).mulAlpha(eased).toArgb());
		MsdfFonts.MEDIUM.draw(graphics, StormLang.t("settings.subtitle"), innerX, headY + 13f, 6.2f, Color4.ofArgb(0xFF6B7471).mulAlpha(eased).toArgb());

		// ClickGUI pill button in top-right of header
		float cgW = 68f;
		float cgH = 20f;
		float cgX = innerX + innerW - cgW;
		float cgY = headY + 1.5f;
		boolean cgHov = !this.draggingFov && isInside(mouseX, mouseY, cgX, cgY, cgW, cgH);
		float cgHa = dampHover("opt_clickgui", cgHov, dt);
		Render2D.rect(cgX, cgY, cgW, cgH)
			.radius(cgH * 0.5f)
			.color(Color4.lerp(theme.cardSurface(0.90f), theme.controlSurface().withAlpha(0.98f), cgHa))
			.border(0.7f, Color4.lerp(Color4.ofArgb(0x16FFFFFF), accent.withAlpha(0.48f), cgHa))
			.borderAlign(BorderAlign.INNER)
			.alpha(eased)
			.draw(graphics);
		Icons.RENDER.drawCentered(graphics, cgX + 12f, cgY + cgH * 0.5f, 8.0f, accent.mulAlpha((0.85f + 0.15f * cgHa) * eased));
		MsdfFonts.SEMIBOLD.draw(
			graphics, "ClickGUI", cgX + 21f, cgY + (cgH - MsdfFonts.SEMIBOLD.capHeight(6.8f)) * 0.5f,
			6.8f, Color4.lerp(Color4.ofArgb(0xFFDCE3EE), Color4.WHITE, cgHa).mulAlpha(eased).toArgb()
		);
		this.clickZones.add(new ClickZone(cgX, cgY, cgW, cgH, btn -> {
			if (btn == 0) mc.gui.setScreen(new StormClickGuiScreen(this));
		}));

		float curY = headY + headerH;
		Render2D.rect(innerX, curY, innerW, 0.75f).color(Color4.ofArgb(0x10FFFFFF).mulAlpha(eased)).draw(graphics);
		curY += 8f;

		// ---- FOV SLIDER CARD (exact ClickGUI slider language) ----
		drawFovCard(graphics, opt, theme, innerX, curY, innerW, fovCardH, eased, dt, mouseX, mouseY);
		curY += fovCardH + 8f;

		// ---- 2-COLUMN VANILLA OPTIONS GRID (5 crisp rows) ----
		float leftX = innerX;
		float rightX = innerX + colW + gapX;

		drawOptionButton(graphics, theme, "opt_video", leftX, curY, colW, btnH, StormLang.t("settings.video"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new VideoSettingsScreen(this, mc, opt));
		});
		drawOptionButton(graphics, theme, "opt_sound", rightX, curY, colW, btnH, StormLang.t("settings.sound"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new SoundOptionsScreen(this, opt));
		});
		curY += btnH + gapY;

		drawOptionButton(graphics, theme, "opt_ctrl", leftX, curY, colW, btnH, StormLang.t("settings.controls"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new ControlsScreen(this, opt));
		});
		drawOptionButton(graphics, theme, "opt_mouse", rightX, curY, colW, btnH, StormLang.t("settings.mouse"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new MouseSettingsScreen(this, opt));
		});
		curY += btnH + gapY;

		drawOptionButton(graphics, theme, "opt_skin", leftX, curY, colW, btnH, StormLang.t("settings.skin"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new SkinCustomizationScreen(this, opt));
		});
		drawOptionButton(graphics, theme, "opt_packs", rightX, curY, colW, btnH, StormLang.t("settings.packs"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new PackSelectionScreen(
				mc.getResourcePackRepository(),
				repo -> {
					opt.updateResourcePacks(repo);
					mc.gui.setScreen(this);
				},
				mc.getResourcePackDirectory(),
				Component.translatable("resourcePack.title")
			));
		});
		curY += btnH + gapY;

		drawOptionButton(graphics, theme, "opt_lang", leftX, curY, colW, btnH, StormLang.t("settings.lang"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new LanguageSelectScreen(this, opt, mc.getLanguageManager()));
		});
		drawOptionButton(graphics, theme, "opt_chat", rightX, curY, colW, btnH, StormLang.t("settings.chat"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new ChatOptionsScreen(this, opt));
		});
		curY += btnH + gapY;

		drawOptionButton(graphics, theme, "opt_online", leftX, curY, colW, btnH, StormLang.t("settings.online"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new OnlineOptionsScreen(this, opt));
		});
		drawOptionButton(graphics, theme, "opt_access", rightX, curY, colW, btnH, StormLang.t("settings.accessibility"), eased, dt, mouseX, mouseY, () -> {
			mc.gui.setScreen(new AccessibilityOptionsScreen(this, opt));
		});
		curY += btnH + 9f;

		// ---- FOOTER DIVIDER & DONE BUTTON ----
		Render2D.rect(innerX, curY, innerW, 0.75f).color(Color4.ofArgb(0x10FFFFFF).mulAlpha(eased)).draw(graphics);
		curY += 8f;

		float doneW = 134f;
		float doneX = Math.round(shellX + (shellW - doneW) * 0.5f);
		drawDoneButton(graphics, theme, doneX, curY, doneW, 21f, eased, dt, mouseX, mouseY, this::onClose);
	}

	private void drawFovCard(
		GuiGraphicsExtractor graphics, Options opt, GuiTheme theme,
		float x, float y, float w, float h,
		float alpha, float dt, int mouseX, int mouseY
	) {
		int curFov = opt.fov().get();
		this.fovDisplay = AnimUtil.damp(this.fovDisplay, curFov, 18f, dt);
		float t = Math.clamp((this.fovDisplay - 30f) / 80f, 0f, 1f);

		boolean hov = this.draggingFov || isInside(mouseX, mouseY, x, y, w, h);
		float ha = dampHover("opt_fov", hov, dt);

		Render2D.rect(x, y, w, h)
			.radius(7.5f)
			.color(Color4.lerp(theme.cardSurface(0.92f), theme.controlSurface().withAlpha(0.94f), ha * 0.45f))
			.border(0.7f, Color4.lerp(Color4.ofArgb(0x0EFFFFFF), Color4.ofArgb(0x22FFFFFF), ha))
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		float tx = x + 11f;
		float tw = w - 22f;
		String valLabel = StormLang.fovValueLabel(curFov);
		MsdfFonts.MEDIUM.draw(graphics, StormLang.t("settings.fov"), tx, y + 7.5f, 7.0f, Color4.ofArgb(0xFFA2A2A2).mulAlpha(alpha).toArgb());
		MsdfFonts.SEMIBOLD.drawRight(graphics, valLabel, tx + tw, y + 7.5f, 7.0f, Color4.ofArgb(0xFFE6EAE9).mulAlpha(alpha).toArgb());

		float trackY = y + 22f;
		float trackH = 3.0f;
		this.fovTrackX = tx;
		this.fovTrackY = trackY - 6f;
		this.fovTrackW = tw;
		this.fovTrackH = trackH + 12f;

		Render2D.rect(tx, trackY, tw, trackH)
			.radius(trackH * 0.5f)
			.color(theme.trackSurface())
			.alpha(alpha)
			.draw(graphics);
		if (t > 0.005f) {
			Render2D.rect(tx, trackY, Math.max(trackH, tw * t), trackH)
				.radius(trackH * 0.5f)
				.color(theme.primary())
				.alpha(alpha)
				.draw(graphics);
		}
		float thumbR = this.draggingFov ? 4.2f : (3.5f + 0.4f * ha);
		Render2D.circle(tx + tw * t, trackY + trackH * 0.5f, thumbR)
			.color(theme.primary())
			.alpha(alpha)
			.draw(graphics);
	}

	private void drawOptionButton(
		GuiGraphicsExtractor graphics, GuiTheme theme, String id,
		float x, float y, float w, float h,
		String label, float alpha, float dt,
		int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = !this.draggingFov && isInside(mouseX, mouseY, x, y, w, h);
		float ha = dampHover(id, hov, dt);

		Color4 bg = Color4.lerp(theme.cardSurface(0.92f), theme.controlSurface().withAlpha(0.96f), ha);
		Color4 border = Color4.lerp(Color4.ofArgb(0x0EFFFFFF), Color4.ofArgb(0x26FFFFFF), ha);
		int textCol = Color4.lerp(Color4.ofArgb(0xFFD6DCE5), Color4.WHITE, ha).mulAlpha(alpha).toArgb();

		Render2D.rect(x, y, w, h)
			.radius(6.5f)
			.color(bg)
			.border(0.7f, border)
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		MsdfFonts.MEDIUM.draw(graphics, label, x + 10f, y + (h - MsdfFonts.MEDIUM.capHeight(7.1f)) * 0.5f, 7.1f, textCol);

		// Subtle chevron '>' indicating sub-screen navigation
		float chX = x + w - 10f + ha * 1.4f;
		float chY = y + h * 0.5f;
		Color4 chCol = Color4.lerp(Color4.ofArgb(0xFF525A66), Color4.ofArgb(0xFFD8DEE9), ha).mulAlpha(alpha);
		Render2D.capsule(chX - 1.3f, chY - 2.0f, chX + 0.9f, chY, 0.5f).color(chCol).draw(graphics);
		Render2D.capsule(chX + 0.9f, chY, chX - 1.3f, chY + 2.0f, 0.5f).color(chCol).draw(graphics);

		this.clickZones.add(new ClickZone(x, y, w, h, btn -> {
			if (btn == 0) onClick.run();
		}));
	}

	private void drawDoneButton(
		GuiGraphicsExtractor graphics, GuiTheme theme, float x, float y, float w, float h,
		float alpha, float dt, int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = !this.draggingFov && isInside(mouseX, mouseY, x, y, w, h);
		float ha = dampHover("opt_done", hov, dt);

		Color4 bg = Color4.lerp(theme.primary(), Color4.WHITE, ha * 0.16f);
		Render2D.rect(x, y, w, h)
			.radius(6.5f)
			.color(bg)
			.alpha(alpha)
			.draw(graphics);

		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, StormLang.t("settings.done"), x + w * 0.5f, y + h * 0.5f, 7.5f, Color4.ofArgb(0xFF090B0E).mulAlpha(alpha).toArgb());
		this.clickZones.add(new ClickZone(x, y, w, h, btn -> {
			if (btn == 0) onClick.run();
		}));
	}

	private float dampHover(String key, boolean hovered, float dt) {
		float cur = this.hoverAnims.getOrDefault(key, 0f);
		float next = AnimUtil.damp(cur, hovered ? 1f : 0f, 14f, dt);
		this.hoverAnims.put(key, next);
		return next;
	}

	private void applyFov(double mouseX) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.options == null) return;
		float t = (float) Math.clamp((mouseX - this.fovTrackX) / Math.max(this.fovTrackW, 1f), 0.0, 1.0);
		int val = Math.clamp(Math.round(30f + t * 80f), 30, 110);
		mc.options.fov().set(val);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("Settings.click", () -> {
			double mx = event.x();
			double my = event.y();
			int btn = event.button();

			if (btn == 0 && isInside(mx, my, this.fovTrackX - 4f, this.fovTrackY, this.fovTrackW + 8f, this.fovTrackH)) {
				this.draggingFov = true;
				applyFov(mx);
				return true;
			}

			for (int i = this.clickZones.size() - 1; i >= 0; i--) {
				ClickZone z = this.clickZones.get(i);
				if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
					z.onClick.accept(btn);
					return true;
				}
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return SafeRenderGuard.runInput("Settings.drag", () -> {
			if (this.draggingFov && event.button() == 0) {
				applyFov(event.x());
				return true;
			}
			return super.mouseDragged(event, dx, dy);
		}, false);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		return SafeRenderGuard.runInput("Settings.release", () -> {
			if (this.draggingFov && event.button() == 0) {
				this.draggingFov = false;
				return true;
			}
			return super.mouseReleased(event);
		}, false);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return SafeRenderGuard.runInput("Settings.key", () -> {
			if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
				onClose();
				return true;
			}
			return super.keyPressed(event);
		}, false);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	private record ClickZone(float x, float y, float w, float h, Consumer<Integer> onClick) {
	}
}
