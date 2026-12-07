package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.alt.AltManager;
import dev.stormvisuals.client.alt.AltManagerScreen;
import dev.stormvisuals.client.config.ClientConfig;
import dev.stormvisuals.client.crosshair.CrosshairEditorScreen;
import dev.stormvisuals.client.gui.menu.MenuBackdrop;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hotswap.LiveAssetReloader;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.hud.HudDragManager;
import dev.stormvisuals.client.hud.NotificationManager;
import dev.stormvisuals.client.module.Category;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import dev.stormvisuals.client.showcase.StormShowcaseScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Main menu for modules, keybinds, and appearance settings. */
public final class StormClickGuiScreen extends Screen {
	private enum NavTab {
		RENDER("Render", Category.RENDER),
		HUD("HUD", Category.HUD),
		WORLD("World", Category.WORLD),
		UTILS("Utils", null),
		KEYBINDS("Keybinds", null),
		WAYPOINTS("Waypoints", null),
		CONFIGS("Configs", null),
		SETTINGS("Settings", null);

		final String title;
		@Nullable
		final Category category;

		NavTab(String title, @Nullable Category category) {
			this.title = title;
			this.category = category;
		}
	}

	private static NavTab persistentTab = NavTab.RENDER;

	private static final int COL_TEXT_PRIMARY     = 0xFFF1F3F7;
	private static final int COL_TEXT_STRONG      = 0xFFDEE4ED;
	private static final int COL_TEXT_SECONDARY   = 0xFFB6BFCD;
	private static final int COL_TEXT_TERTIARY    = 0xFF9EA6B3;
	private static final int COL_TEXT_PLACEHOLDER = 0xFF97A1AF;
	private static final int COL_BORDER_WINDOW    = 0x16FFFFFF;
	private static final int COL_BORDER_CARD      = 0x0AFFFFFF;

	@Nullable
	private final Screen parent;

	private float winX, winY, winW, winH;
	private float dragOffsetX = 0f;
	private float dragOffsetY = 0f;
	private boolean draggingWindow = false;
	private float dragGrabX = 0f;
	private float dragGrabY = 0f;

	private float contentX, contentY, contentW, contentH;

	private long lastFrameNanos = 0L;
	private float openProgress = 0f;
	private boolean closing = false;
	private float tabFade = 1f;
	private float scrollTarget = 0f;
	private float scrollCurrent = 0f;
	private float maxScroll = 0f;
	private float searchFocusAnim = 0f;
	private float studioHoverAnim = 0f;
	private float profileHoverAnim = 0f;
	private float autosaveAnim = ThemeManager.get().autosave ? 1f : 0f;
	private float modulesRatioAnim = 0f;
	private float[] navHoverAnims = new float[NavTab.values().length];
	private float cornerRadDisplay = ThemeManager.get().uiCornerRadius;
	private float uiScaleDisplay = ThemeManager.get().uiScale;
	private float animSpeedDisplay = ThemeManager.get().animSpeed;

	private boolean bgDropOpen = false;
	private float bgDropAnim = 0f;
	private boolean openAnimDropOpen = false;
	private float openAnimDropAnim = 0f;

	private String searchQuery = "";
	private boolean searchFocused = false;
	@Nullable
	private VisualModule bindingModule = null;
	@Nullable
	private String activeSliderId = null;
	@Nullable
	private String activePicker2DId = null;

	private final List<ClickZone> clickZones = new ArrayList<>();
	private final List<ClickZone> overlayClickZones = new ArrayList<>();
	private final List<PendingDropdown> pendingDropdowns = new ArrayList<>();
	private final List<PendingCustomDropdown> pendingCustomDropdowns = new ArrayList<>();
	private final List<SliderZone> sliderZones = new ArrayList<>();
	private final List<Picker2DZone> picker2DZones = new ArrayList<>();

	public StormClickGuiScreen(@Nullable Screen parent) {
		super(Component.literal("StormVisuals ClickGUI"));
		this.parent = parent;
		ModuleManager mm = ModuleManager.get();
		int total = Math.max(1, mm.getAll().size());
		this.modulesRatioAnim = (float) mm.countTotalEnabled() / total;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (this.minecraft != null && this.minecraft.level == null) {
			MenuBackdrop.renderCustomBg(
				graphics, this.width, this.height, mouseX, mouseY,
				(System.nanoTime() % 1_000_000_000_000L) / 1_000_000_000.0f, false
			);
		}
	}

	@Override
	public void onClose() {
		this.bindingModule = null;
		this.searchFocused = false;
		this.activeSliderId = null;
		this.activePicker2DId = null;
		closeAllDropdowns();
		if (ThemeManager.get().autosave) {
			ClientConfig.saveNow();
		}
		if (!this.closing) {
			this.closing = true;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("ClickGUI", () -> renderSafe(graphics, mouseX, mouseY));
		SafeRenderGuard.renderStatusOverlay(graphics);
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long now = System.nanoTime();
		float rawDt = this.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		this.lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		ThemeManager tm = ThemeManager.get();
		GuiTheme theme = tm.active();
		DesignConfig d = DesignConfig.get();
		float dt = rawDt * Math.clamp(tm.animSpeed, 0.45f, 2.2f);

		this.clickZones.clear();
		this.overlayClickZones.clear();
		this.pendingDropdowns.clear();
		this.pendingCustomDropdowns.clear();
		this.sliderZones.clear();
		this.picker2DZones.clear();

		if (this.closing) {
			this.openProgress = Math.max(0f, this.openProgress - dt * 6.8f);
			if (this.openProgress <= 0.01f) {
				if (this.minecraft != null) {
					this.minecraft.gui.setScreen(this.parent);
				}
				return;
			}
		} else {
			this.openProgress = Math.min(1f, this.openProgress + dt * 4.8f);
		}
		float easedOpen = AnimUtil.easeOutQuint(this.openProgress);
		this.tabFade = AnimUtil.damp(this.tabFade, 1f, 12f, dt);
		this.scrollCurrent = AnimUtil.damp(this.scrollCurrent, this.scrollTarget, 14f, dt);

		if ("Dim".equalsIgnoreCase(tm.backgroundMode)) {
			Render2D.rect(0f, 0f, this.width, this.height)
				.color(Color4.BLACK.withAlpha(0.39f * easedOpen))
				.draw(graphics);
		} else if ("Blur".equalsIgnoreCase(tm.backgroundMode)) {
			Render2D.rect(0f, 0f, this.width, this.height)
				.color(Color4.BLACK.withAlpha(0.085f * easedOpen))
				.draw(graphics);
		}

		// Narrower balanced window proportion (~1.48:1)
		float scaleFactor = Math.clamp(tm.uiScale, 0.75f, 1.15f);
		this.winW = Math.clamp(this.width * 0.55f * scaleFactor, 330f, Math.min(this.width - 24f, 445f));
		this.winH = Math.clamp(this.winW / 1.48f, 220f, Math.min(this.height - 24f, 300f));

		float baseCenterX = (this.width - this.winW) * 0.5f;
		float baseCenterY = (this.height - this.winH) * 0.5f;
		this.winX = Math.clamp(baseCenterX + this.dragOffsetX, 8f, Math.max(8f, this.width - this.winW - 8f));
		this.winY = Math.clamp(baseCenterY + this.dragOffsetY, 8f, Math.max(8f, this.height - this.winH - 8f));

		boolean useScaleAnim = "Scale".equalsIgnoreCase(tm.openAnimMode);
		boolean animatingOpen = easedOpen < 0.998f;
		if (animatingOpen && useScaleAnim) {
			float s = 0.95f + 0.05f * easedOpen;
			float cx = this.winX + this.winW * 0.5f;
			float cy = this.winY + this.winH * 0.5f;
			graphics.pose().pushMatrix();
			graphics.pose().translate(cx, cy);
			graphics.pose().scale(s, s);
			graphics.pose().translate(-cx, -cy);
		}

		try {
			float radius = Math.min(tm.uiCornerRadius, 14f);
			boolean glassStyle = "Glass".equalsIgnoreCase(tm.styleMode);
			boolean blurActive = "Blur".equalsIgnoreCase(tm.backgroundMode) || (glassStyle && !"None".equalsIgnoreCase(tm.backgroundMode));
			float winTintAlpha = blurActive ? (glassStyle ? 0.94f : 0.97f) : (glassStyle ? 0.96f : 0.98f);
			float cardFillAlpha = blurActive ? (glassStyle ? 0.86f : 0.91f) : (glassStyle ? 0.93f : 0.97f);

			// Sidebar
			float sidebarW = Math.round(Math.clamp(this.winW * 0.21f, 78f, 95f));
			float rightX = this.winX + sidebarW;
			float rightW = this.winW - sidebarW;

			// Window soft outer drop shadow (Figma: 0 0 24px rgba(0,0,0,0.35))
			Render2D.rect(this.winX, this.winY, this.winW, this.winH)
				.radius(radius)
				.color(Color4.TRANSPARENT)
				.glow(14f, Color4.ofArgb(0x52000000).mulAlpha(easedOpen))
				.draw(graphics);

			// Seamless full-window frosted glass (zero seam!)
			Color4 winBg = theme.windowSurface(winTintAlpha);
			if (blurActive) {
				Render2D.blurRect(graphics, this.winX, this.winY, this.winW, this.winH, radius, winBg, easedOpen);
			} else {
				Render2D.rect(this.winX, this.winY, this.winW, this.winH)
					.radius(radius)
					.color(winBg)
					.alpha(easedOpen)
					.draw(graphics);
			}

			// Sidebar overlay on top of the window surface
			renderSidebar(graphics, theme, dt, this.winX, this.winY, sidebarW, this.winH, radius, blurActive, glassStyle, easedOpen, mouseX, mouseY);

			// Window Border (subtle luminous glass rim)
			Render2D.rect(this.winX, this.winY, this.winW, this.winH)
				.radius(radius)
				.color(Color4.TRANSPARENT)
				.border(0.75f, Color4.ofArgb(COL_BORDER_WINDOW).mulAlpha(easedOpen))
				.borderAlign(BorderAlign.INNER)
				.draw(graphics);

			// Top Header
			float padL = 14f;
			float padR = 13f;
			float headerH = 38f;
			renderHeader(graphics, theme, time, dt, rightX, this.winY, rightW, headerH, padL, padR, blurActive, easedOpen, mouseX, mouseY);

			// Content Slot (clipped viewport)
			this.contentX = rightX + padL;
			this.contentY = this.winY + headerH + 3f;
			this.contentW = rightW - padL - padR;
			this.contentH = this.winH - headerH - 9f;

			boolean scissorActive = !(animatingOpen && useScaleAnim);
			if (scissorActive) {
				graphics.enableScissor(
					(int) Math.floor(this.contentX - 1f),
					(int) Math.floor(this.contentY),
					(int) Math.ceil(this.contentX + this.contentW + 1f),
					(int) Math.ceil(this.contentY + this.contentH)
				);
			}
			try {
				boolean searching = !this.searchQuery.isBlank();
				if (persistentTab == NavTab.SETTINGS && !searching) {
					renderSettingsDashboard(graphics, theme, tm, dt, this.contentX, this.contentY, this.contentW, this.contentH, cardFillAlpha, easedOpen, mouseX, mouseY);
				} else if (persistentTab == NavTab.KEYBINDS && !searching) {
					renderKeybindsTab(graphics, theme, this.contentX, this.contentY, this.contentW, this.contentH, cardFillAlpha, easedOpen, mouseX, mouseY);
				} else if (persistentTab == NavTab.WAYPOINTS && !searching) {
					renderWaypointsTab(graphics, theme, this.contentX, this.contentY, this.contentW, this.contentH, cardFillAlpha, easedOpen);
				} else if (persistentTab == NavTab.CONFIGS && !searching) {
					renderConfigsTab(graphics, theme, tm, dt, this.contentX, this.contentY, this.contentW, this.contentH, cardFillAlpha, easedOpen, mouseX, mouseY);
				} else {
					renderModulesGrid(graphics, theme, tm, d, dt, this.contentX, this.contentY, this.contentW, this.contentH, cardFillAlpha, easedOpen, mouseX, mouseY, searching);
				}
			} finally {
				if (scissorActive) {
					graphics.disableScissor();
				}
			}

			// Figma Scroll Fade Top (6px) & Bottom (9px)
			Color4 fadeSolid = theme.windowSurface(blurActive ? 0.56f : 0.96f).mulAlpha(easedOpen);
			Color4 fadeClear = fadeSolid.withAlpha(0f);
			if (this.scrollCurrent > 1f) {
				Render2D.rect(this.contentX - 1f, this.contentY, this.contentW + 2f, 6f)
					.gradientVertical(fadeSolid, fadeClear)
					.draw(graphics);
			}
			if (this.maxScroll - this.scrollCurrent > 1f) {
				Render2D.rect(this.contentX - 1f, this.contentY + this.contentH - 9f, this.contentW + 2f, 9f)
					.gradientVertical(fadeClear, fadeSolid)
					.draw(graphics);
			}

			// Scrollbar thumb
			if (this.maxScroll > 1f) {
				float trackH = this.contentH - 8f;
				float thumbH = Math.max(20f, trackH * (this.contentH / (this.contentH + this.maxScroll)));
				float thumbY = this.contentY + 4f + (this.scrollCurrent / this.maxScroll) * (trackH - thumbH);
				Render2D.rect(rightX + rightW - 4.5f, thumbY, 2.2f, thumbH)
					.radius(1.1f)
					.color(theme.scrollbarColor())
					.alpha(easedOpen)
					.draw(graphics);
			}

			// Floating Dropdown Overlays (rendered ABOVE everything!)
			if (!this.pendingDropdowns.isEmpty()) {
				renderPendingDropdowns(graphics, theme, mouseX, mouseY);
			}
			if (!this.pendingCustomDropdowns.isEmpty()) {
				renderPendingCustomDropdowns(graphics, theme, mouseX, mouseY);
			}
		} finally {
			if (animatingOpen && useScaleAnim) {
				graphics.pose().popMatrix();
			}
		}
	}

	// =========================================================================
	// SIDEBAR (Exact Figma Verdant Nav Rail)
	// =========================================================================

	private void renderSidebar(
		GuiGraphicsExtractor graphics, GuiTheme theme, float dt,
		float x, float y, float w, float h, float radius, boolean blurActive, boolean glassStyle, float alpha,
		int mouseX, int mouseY
	) {
		float sideAlpha = blurActive ? (glassStyle ? 0.68f : 0.78f) : 0.96f;
		Render2D.rect(x, y, w, h)
			.radii(radius, 0f, 0f, radius)
			.color(theme.sidebarSurface(sideAlpha))
			.alpha(alpha)
			.draw(graphics);

		// Top Brand Mark + "Storm"
		Icons.LOGO.drawCentered(graphics, x + 17.5f, y + 16.5f, 10.6f, theme.primary().mulAlpha(alpha));
		MsdfFonts.SEMIBOLD.draw(graphics, "Storm", x + 27f, y + 12.2f, 8.6f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb());

		// Nav categories: Render, HUD, World, Utils
		float curY = y + 34f;
		float rowH = 16.5f;
		float rowGap = 3.0f;

		for (NavTab tab : new NavTab[] { NavTab.RENDER, NavTab.HUD, NavTab.WORLD, NavTab.UTILS }) {
			drawSidebarItem(graphics, tab, x, curY, w, rowH, theme, alpha, dt, mouseX, mouseY);
			curY += rowH + rowGap;
		}

		// Divider
		curY += 2.0f;
		Render2D.rect(x + 9f, curY, w - 18f, 0.75f)
			.color(theme.dividerColor().mulAlpha(alpha))
			.draw(graphics);
		curY += 5.5f;

		// Secondary section: Keybinds, Waypoints, Configs
		for (NavTab tab : new NavTab[] { NavTab.KEYBINDS, NavTab.WAYPOINTS, NavTab.CONFIGS }) {
			drawSidebarItem(graphics, tab, x, curY, w, rowH, theme, alpha, dt, mouseX, mouseY);
			curY += rowH + rowGap;
		}

		// ---- BOTTOM PROFILE BLOCK ----
		float profH = 25f;
		float profY = y + h - profH - 8.5f;
		boolean settingsActive = (persistentTab == NavTab.SETTINGS && this.searchQuery.isBlank());
		boolean profHov = isInside(mouseX, mouseY, x + 7.5f, profY - 1.5f, w - 15f, profH + 3f);
		this.profileHoverAnim = AnimUtil.damp(this.profileHoverAnim, (profHov || settingsActive) ? 1f : 0f, 13f, dt);

		if (this.profileHoverAnim > 0.01f) {
			Render2D.rect(x + 7.5f, profY - 1.5f, w - 15f, profH + 3f)
				.radius(5.5f)
				.color(theme.rowSelectedSurface().withAlpha((settingsActive ? 0.78f : 0.45f) * this.profileHoverAnim * alpha))
				.draw(graphics);
		}

		float avR = 10.0f;
		float avCx = x + 19f;
		float avCy = profY + profH * 0.5f;
		Minecraft mc = Minecraft.getInstance();
		String playerName = resolvePlayerName(mc);

		Render2D.circle(avCx, avCy, avR - 1.2f)
			.color(theme.controlSurface())
			.alpha(alpha)
			.draw(graphics);

		boolean drewSkin = false;
		if (mc != null && mc.player != null) {
			Identifier skinTex = mc.player.getSkin().body().texturePath();
			if (skinTex != null) {
				float innerR = avR - 1.3f;
				Render2D.roundedTexture(graphics, skinTex, avCx - innerR, avCy - innerR, innerR * 2f, innerR * 2f, innerR, 8f / 64f, 8f / 64f, 16f / 64f, 16f / 64f, alpha);
				Render2D.roundedTexture(graphics, skinTex, avCx - innerR, avCy - innerR, innerR * 2f, innerR * 2f, innerR, 40f / 64f, 8f / 64f, 48f / 64f, 16f / 64f, alpha);
				drewSkin = true;
			}
		}
		if (!drewSkin) {
			String init = initialsOf(playerName);
			MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, init, avCx, avCy, 6.6f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());
		}

		Render2D.ring(avCx, avCy, avR, 1.3f)
			.color(theme.primary().mulAlpha(alpha))
			.draw(graphics);

		String shownName = MsdfFonts.SEMIBOLD.truncate(playerName, 7.0f, w - 36f);
		MsdfFonts.SEMIBOLD.draw(graphics, shownName, x + 33f, profY + 4.2f, 7.0f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.draw(
			graphics, "Settings", x + 33f, profY + 13.6f, 6.0f,
			(settingsActive ? theme.primary() : theme.accentMutedText()).mulAlpha(alpha).toArgb()
		);

		this.clickZones.add(new ClickZone(x + 7.5f, profY - 1.5f, w - 15f, profH + 3f, false, btn -> {
			if (btn == 0) switchTab(NavTab.SETTINGS);
		}));
	}

	private void drawSidebarItem(
		GuiGraphicsExtractor graphics, NavTab tab,
		float x, float y, float w, float h,
		GuiTheme theme, float alpha, float dt, int mouseX, int mouseY
	) {
		boolean active = (persistentTab == tab && this.searchQuery.isBlank());
		boolean hov = isInside(mouseX, mouseY, x + 8f, y, w - 16f, h);
		int idx = tab.ordinal();
		if (idx >= this.navHoverAnims.length) {
			this.navHoverAnims = java.util.Arrays.copyOf(this.navHoverAnims, NavTab.values().length);
		}
		this.navHoverAnims[idx] = AnimUtil.damp(this.navHoverAnims[idx], (active || hov) ? 1f : 0f, 14f, dt);
		float ha = this.navHoverAnims[idx];

		if (active || ha > 0.01f) {
			float fillA = active ? 0.90f : (0.45f * ha);
			Render2D.rect(x + 8f, y, w - 16f, h)
				.radius(4.8f)
				.color(theme.rowSelectedSurface().withAlpha(fillA * alpha))
				.draw(graphics);
		}

		Color4 iconCol = active
			? theme.primary().mulAlpha(alpha)
			: Color4.lerp(Color4.ofArgb(COL_TEXT_TERTIARY), Color4.ofArgb(COL_TEXT_SECONDARY), ha).mulAlpha(alpha);
		float icx = x + 17f;
		float icy = y + h * 0.5f;
		switch (tab) {
			case RENDER -> Icons.RENDER.drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case HUD -> Icons.HUD.drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case WORLD -> Icons.WORLD.drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case UTILS -> dev.stormvisuals.client.render.icon.IconManager.get().of("utils").drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case KEYBINDS -> Icons.BIND.drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case WAYPOINTS -> dev.stormvisuals.client.render.icon.IconManager.get().of("waypoints").drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case CONFIGS -> dev.stormvisuals.client.render.icon.IconManager.get().of("configs").drawCentered(graphics, icx, icy, 7.6f, iconCol);
			case SETTINGS -> Icons.SETTINGS.drawCentered(graphics, icx, icy, 7.6f, iconCol);
		}

		int textCol = active
			? Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb()
			: Color4.lerp(Color4.ofArgb(COL_TEXT_TERTIARY), Color4.ofArgb(COL_TEXT_STRONG), ha * 0.7f).mulAlpha(alpha).toArgb();
		MsdfFonts.MEDIUM.draw(graphics, tab.title, x + 26.5f, y + (h - MsdfFonts.MEDIUM.capHeight(6.8f)) * 0.5f, 6.8f, textCol);

		this.clickZones.add(new ClickZone(x + 8f, y, w - 16f, h, false, btn -> {
			if (btn == 0) switchTab(tab);
		}));
	}

	private void switchTab(NavTab tab) {
		if (persistentTab != tab || !this.searchQuery.isBlank()) {
			persistentTab = tab;
			this.searchQuery = "";
			this.searchFocused = false;
			this.scrollTarget = 0f;
			this.scrollCurrent = 0f;
			this.tabFade = 0f;
			closeAllDropdowns();
		}
	}

	// =========================================================================
	// HEADER (Figma: 16.5px Title + "X of Y modules enabled" + #16201B Pill Search)
	// =========================================================================

	private void renderHeader(
		GuiGraphicsExtractor graphics, GuiTheme theme, float time, float dt,
		float x, float y, float w, float h, float padL, float padR, boolean blurActive, float alpha,
		int mouseX, int mouseY
	) {
		boolean searching = !this.searchQuery.isBlank();
		ModuleManager mm = ModuleManager.get();
		String title = searching ? "Search" : persistentTab.title;
		String subtitle;
		if (searching) {
			subtitle = mm.search(this.searchQuery).size() + " modules found";
		} else if (persistentTab == NavTab.SETTINGS) {
			subtitle = timeGreeting() + ", " + resolvePlayerName(Minecraft.getInstance());
		} else if (persistentTab == NavTab.UTILS) {
			int on = 0;
			int all = 0;
			for (VisualModule m : mm.getAll()) {
				if (dev.stormvisuals.client.module.AucHelperModule.isUtilityModule(m)) {
					all++;
					if (m.isEnabled()) on++;
				}
			}
			subtitle = on + " of " + all + " modules enabled";
		} else if (persistentTab == NavTab.KEYBINDS) {
			int boundCnt = 0;
			for (VisualModule m : mm.getAll()) if (m.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN) boundCnt++;
			subtitle = boundCnt + " active keybinds";
		} else if (persistentTab == NavTab.WAYPOINTS) {
			subtitle = "Saved world coordinates";
		} else if (persistentTab == NavTab.CONFIGS) {
			subtitle = "Manage client profiles";
		} else if (persistentTab.category != null) {
			int on = 0;
			int all = 0;
			for (VisualModule m : mm.getByCategory(persistentTab.category)) {
				if (!dev.stormvisuals.client.module.AucHelperModule.isUtilityModule(m)) {
					all++;
					if (m.isEnabled()) on++;
				}
			}
			subtitle = on + " of " + all + " modules enabled";
		} else {
			subtitle = "";
		}

		MsdfFonts.SEMIBOLD.draw(graphics, title, x + padL, y + 10.5f, 10.5f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.draw(graphics, subtitle, x + padL, y + 23.5f, 6.6f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(alpha).toArgb());

		// Figma Pill Search Bar (#16201B, radius 999px, border 4% white, #222F28 Ctrl F badge)
		this.searchFocusAnim = AnimUtil.damp(this.searchFocusAnim, (this.searchFocused || searching) ? 1f : 0f, 12f, dt);

		float baseW = Math.clamp(w * 0.35f, 104f, 130f);
		float expW = Math.clamp(w * 0.43f, 120f, 154f);
		float searchW = baseW + (expW - baseW) * this.searchFocusAnim;
		float searchH = 20f;
		float searchX = x + w - padR - searchW;
		float searchY = y + 12f;

		Color4 searchBg = theme.searchSurface().withAlpha(blurActive ? 0.83f : 1.0f);
		Color4 searchBorder = Color4.lerp(Color4.ofArgb(COL_BORDER_CARD), theme.primary().withAlpha(0.45f), this.searchFocusAnim);

		Render2D.rect(searchX, searchY, searchW, searchH)
			.radius(searchH * 0.5f)
			.color(searchBg)
			.border(0.65f, searchBorder)
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		Color4 iconCol = Color4.lerp(Color4.ofArgb(COL_TEXT_PLACEHOLDER), theme.primary(), this.searchFocusAnim).mulAlpha(alpha);
		Icons.SEARCH.drawCentered(graphics, searchX + 10f, searchY + searchH * 0.5f, 7.6f, iconCol);

		float textY = searchY + (searchH - MsdfFonts.MEDIUM.capHeight(6.7f)) * 0.5f;
		String placeholder = "Search " + persistentTab.title.toLowerCase(Locale.ROOT);
		if (this.searchQuery.isEmpty() && !this.searchFocused) {
			MsdfFonts.MEDIUM.draw(graphics, placeholder, searchX + 18.5f, textY, 6.7f, Color4.ofArgb(COL_TEXT_PLACEHOLDER).mulAlpha(alpha).toArgb());
		} else {
			boolean blink = this.searchFocused && ((int) (time * 2.2f) % 2 == 0);
			String shown = this.searchQuery + (blink ? "|" : "");
			float clipR = searchX + searchW - (searching ? 17f : 29f);
			MsdfFonts.MEDIUM.drawClippedFade(graphics, shown, searchX + 18.5f, textY, 6.7f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb(), searchX + 18.5f, clipR, 7f);
		}

		if (searching) {
			float clearX = searchX + searchW - 14.5f;
			float clearY = searchY + 5f;
			boolean clearHov = isInside(mouseX, mouseY, clearX, clearY, 10f, 10f);
			Render2D.circle(clearX + 5f, clearY + 5f, 4.6f)
				.color(Color4.WHITE.withAlpha((clearHov ? 0.22f : 0.10f) * alpha))
				.draw(graphics);
			Icons.CLOSE.drawCentered(graphics, clearX + 5f, clearY + 5f, 5.5f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha));
			this.clickZones.add(new ClickZone(clearX, clearY, 10f, 10f, false, btn -> {
				if (btn == 0) {
					this.searchQuery = "";
					this.scrollTarget = 0f;
				}
			}));
		} else {
			float keyW = 22f;
			float keyH = 11.5f;
			float keyX = searchX + searchW - keyW - 5f;
			float keyY = searchY + (searchH - keyH) * 0.5f;
			Render2D.rect(keyX, keyY, keyW, keyH)
				.radius(3.5f)
				.color(theme.kbdSurface().withAlpha(blurActive ? 0.72f : 1.0f))
				.alpha(alpha)
				.draw(graphics);
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, "Ctrl F", keyX + keyW * 0.5f, keyY + keyH * 0.5f, 5.5f, Color4.ofArgb(COL_TEXT_PLACEHOLDER).mulAlpha(alpha).toArgb());
		}

		this.clickZones.add(new ClickZone(searchX, searchY, searchW - (searching ? 14f : 0f), searchH, false, btn -> {
			if (btn == 0) {
				this.searchFocused = true;
				this.bindingModule = null;
			}
		}));
	}

	// =========================================================================
	// SETTINGS & THEME 2-COLUMN DASHBOARD (Figma Section Cards + 12 Swatches!)
	// =========================================================================

	private void renderSettingsDashboard(
		GuiGraphicsExtractor graphics, GuiTheme theme, ThemeManager tm, float dt,
		float x, float y, float w, float h, float cardFillAlpha, float alpha, int mouseX, int mouseY
	) {
		float cardAlpha = this.tabFade * alpha;
		float gap = 6f;
		float colW = (w - gap) * 0.5f;
		float leftX = x;
		float rightX = x + colW + gap;
		float startY = y + 3f - this.scrollCurrent;

		// ---- LEFT COLUMN ----
		float leftY = startY;

		// 1. Config Card
		float cfgH = 54f;
		drawSectionCard(graphics, leftX, leftY, colW, cfgH, theme, cardFillAlpha, cardAlpha);

		Render2D.rect(leftX + 8f, leftY + 7.5f, colW - 16f, 16f)
			.radius(4.8f)
			.color(theme.searchSurface().withAlpha(0.75f))
			.alpha(cardAlpha)
			.draw(graphics);
		Render2D.circle(leftX + 14.5f, leftY + 15.5f, 1.7f)
			.color(theme.primary())
			.alpha(cardAlpha)
			.draw(graphics);
		MsdfFonts.MEDIUM.draw(graphics, "default", leftX + 19.5f, leftY + 12.2f, 6.2f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(cardAlpha).toArgb());

		float svW = 28f;
		float svX = leftX + colW - 10.5f - svW;
		boolean svHov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, svX, leftY + 9.5f, svW, 12f);
		Render2D.rect(svX, leftY + 9.5f, svW, 12f)
			.radius(3.4f)
			.color(svHov ? theme.controlActiveSurface() : theme.kbdSurface())
			.alpha(cardAlpha)
			.draw(graphics);
		MsdfFonts.MEDIUM.drawCenteredXY(graphics, "Save", svX + svW * 0.5f, leftY + 15.5f, 5.4f, Color4.ofArgb(svHov ? COL_TEXT_STRONG : COL_TEXT_SECONDARY).mulAlpha(cardAlpha).toArgb());
		this.clickZones.add(new ClickZone(svX, leftY + 9.5f, svW, 12f, true, btn -> {
			if (btn == 0) {
				ClientConfig.saveNow();
				NotificationManager.get().pushInfo("Config", "Конфиг сохранён");
			}
		}));

		float cfgBotY = leftY + 31f;
		this.autosaveAnim = AnimUtil.damp(this.autosaveAnim, tm.autosave ? 1f : 0f, 14f, dt);
		drawFigmaToggle(graphics, leftX + 8f, cfgBotY + 1.5f, 16.5f, 9.5f, this.autosaveAnim, theme, cardAlpha);
		MsdfFonts.MEDIUM.draw(graphics, "Autosave", leftX + 29f, cfgBotY + 2.8f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(cardAlpha).toArgb());
		this.clickZones.add(new ClickZone(leftX + 8f, cfgBotY - 1f, 62f, 14f, true, btn -> {
			if (btn == 0) {
				tm.autosave = !tm.autosave;
				ClientConfig.markDirty();
			}
		}));

		String folderTxt = "Open folder";
		float fW = MsdfFonts.MEDIUM.width(folderTxt, 5.9f) + 6f;
		float fX = leftX + colW - 8f - fW;
		boolean fHov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, fX, cfgBotY - 1f, fW, 14f);
		MsdfFonts.MEDIUM.drawRight(
			graphics, folderTxt, leftX + colW - 8f, cfgBotY + 2.8f, 5.9f,
			Color4.lerp(Color4.ofArgb(COL_TEXT_TERTIARY), Color4.ofArgb(COL_TEXT_STRONG), fHov ? 1f : 0f).mulAlpha(cardAlpha).toArgb()
		);
		this.clickZones.add(new ClickZone(fX, cfgBotY - 1f, fW, 14f, true, btn -> {
			if (btn == 0) {
				try {
					Util.getPlatform().openPath(ClientConfig.configPath().getParent());
				} catch (Exception ignored) {
				}
			}
		}));
		leftY += cfgH + gap;

		// 2. Client Tools Card
		float toolsH = 100f;
		drawSectionCard(graphics, leftX, leftY, colW, toolsH, theme, cardFillAlpha, cardAlpha);
		MsdfFonts.MEDIUM.draw(graphics, "Client Tools", leftX + 9f, leftY + 8f, 7.4f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(cardAlpha).toArgb());
		MsdfFonts.MEDIUM.draw(graphics, "Editors and HUD layout utilities", leftX + 9f, leftY + 17.5f, 5.6f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(cardAlpha).toArgb());

		float tCurY = leftY + 29f;
		tCurY = drawToolRow(graphics, leftX + 8f, tCurY, colW - 16f, "Редактор прицела", "Открыть", theme, cardAlpha, mouseX, mouseY, () -> {
			if (this.minecraft != null) this.minecraft.gui.setScreen(new CrosshairEditorScreen(this));
		});
		tCurY = drawToolRow(graphics, leftX + 8f, tCurY, colW - 16f, "AltManager", "Аккаунты", theme, cardAlpha, mouseX, mouseY, () -> {
			if (this.minecraft != null) this.minecraft.gui.setScreen(new AltManagerScreen(this));
		});
		drawToolRow(graphics, leftX + 8f, tCurY, colW - 16f, "Позиции HUD", "Сбросить", theme, cardAlpha, mouseX, mouseY, () -> {
			HudDragManager.get().resetAllPositions();
			ClientConfig.markDirty();
			NotificationManager.get().pushInfo("HUD", "Позиции сброшены");
		});
		leftY += toolsH + gap;

		// ---- RIGHT COLUMN ----
		float rightY = startY;

		// 1. Modules Enabled Progress Card
		ModuleManager mm = ModuleManager.get();
		int enabledCnt = mm.countTotalEnabled();
		int totalCnt = Math.max(1, mm.getAll().size());
		this.modulesRatioAnim = AnimUtil.damp(this.modulesRatioAnim, (float) enabledCnt / totalCnt, 12f, dt);

		float statH = 31f;
		drawSectionCard(graphics, rightX, rightY, colW, statH, theme, cardFillAlpha, cardAlpha);
		MsdfFonts.MEDIUM.draw(graphics, "Modules enabled", rightX + 9f, rightY + 7.5f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(cardAlpha).toArgb());
		MsdfFonts.MEDIUM.drawRight(graphics, enabledCnt + "/" + totalCnt, rightX + colW - 9f, rightY + 7.5f, 6.2f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(cardAlpha).toArgb());

		float barX = rightX + 9f;
		float barW = colW - 18f;
		float barY = rightY + 20f;
		Render2D.rect(barX, barY, barW, 2.6f).radius(1.3f).color(theme.trackSurface()).alpha(cardAlpha).draw(graphics);
		Render2D.rect(barX, barY, Math.max(3.5f, barW * this.modulesRatioAnim), 2.6f)
			.radius(1.3f)
			.color(theme.primary())
			.alpha(cardAlpha)
			.draw(graphics);
		rightY += statH + gap;

		// 2. Theme Section Card (Exact Figma 12 Swatches + Segmented + Dropdowns + Sliders!)
		float themeH = 166f;
		drawSectionCard(graphics, rightX, rightY, colW, themeH, theme, cardFillAlpha, cardAlpha);
		float tx = rightX + 9f;
		float tw = colW - 18f;
		float ty = rightY + 8f;

		MsdfFonts.MEDIUM.draw(graphics, "Theme", tx, ty, 7.4f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(cardAlpha).toArgb());
		float themeNameY = ty + 9.5f;
		String themeName = theme.name();
		ty += 20f;

		// Theme swatches
		List<GuiTheme> presets = GuiTheme.presets();
		int dotCount = presets.size();
		float dotR = 3.7f;
		float dotSpan = (tw - dotR * 2f) / Math.max(1, dotCount - 1);
		for (int i = 0; i < dotCount; i++) {
			GuiTheme p = presets.get(i);
			float dcx = tx + dotR + i * dotSpan;
			float dcy = ty + dotR + 1.5f;
			boolean sel = (i == tm.getActiveIndex());
			boolean hov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, dcx - 5.2f, dcy - 5.2f, 10.4f, 10.4f);
			if (hov) {
				themeName = p.name();
			}

			if (sel) {
				Render2D.ring(dcx, dcy, dotR + 1.8f, 0.85f)
					.color(theme.primary().mulAlpha(cardAlpha))
					.draw(graphics);
			} else if (hov) {
				Render2D.ring(dcx, dcy, dotR + 1.3f, 0.65f)
					.color(Color4.WHITE.withAlpha(0.32f * cardAlpha))
					.draw(graphics);
			}

			Render2D.circle(dcx, dcy, dotR).color(p.primary()).alpha(cardAlpha).draw(graphics);

			if (sel) {
				Color4 ck = p.windowSurface(cardAlpha);
				Render2D.capsule(dcx - 1.6f, dcy + 0.1f, dcx - 0.4f, dcy + 1.4f, 0.48f).color(ck).draw(graphics);
				Render2D.capsule(dcx - 0.4f, dcy + 1.4f, dcx + 1.8f, dcy - 1.2f, 0.48f).color(ck).draw(graphics);
			}

			final int themeIdx = i;
			this.clickZones.add(new ClickZone(dcx - 5.2f, dcy - 5.2f, 10.4f, 10.4f, true, btn -> {
				if (btn == 0) tm.setActiveIndex(themeIdx);
			}));
		}
		MsdfFonts.MEDIUM.draw(graphics, themeName, tx, themeNameY, 5.6f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(cardAlpha).toArgb());
		ty += 18f;

		// Figma Segmented Control: Style (Glass | Matte)
		drawSegmentedRow(graphics, tx, ty, tw, "Style", List.of("Glass", "Matte"), tm.styleMode, theme, cardAlpha, opt -> {
			tm.styleMode = opt;
			tm.backgroundBlur = "Blur".equalsIgnoreCase(tm.backgroundMode) || "Glass".equalsIgnoreCase(opt);
			ClientConfig.markDirty();
		});
		ty += 18.5f;

		// Figma Dropdown: Background (Blur / Dim / None)
		this.bgDropAnim = AnimUtil.damp(this.bgDropAnim, this.bgDropOpen ? 1f : 0f, 14f, dt);
		drawCustomDropdownRow(
			graphics, tx, ty, tw, "Background", tm.backgroundMode,
			List.of("Blur", "Dim", "None"), this.bgDropOpen, this.bgDropAnim, theme, cardAlpha, mouseX, mouseY,
			() -> {
				boolean next = !this.bgDropOpen;
				closeAllDropdowns();
				this.bgDropOpen = next;
			},
			opt -> {
				tm.backgroundMode = opt;
				tm.backgroundBlur = "Blur".equalsIgnoreCase(opt) || ("Glass".equalsIgnoreCase(tm.styleMode) && !"None".equalsIgnoreCase(opt));
				this.bgDropOpen = false;
				ClientConfig.markDirty();
			}
		);
		ty += 18.5f;

		// Figma Dropdown: Open animation (Fade / Scale)
		this.openAnimDropAnim = AnimUtil.damp(this.openAnimDropAnim, this.openAnimDropOpen ? 1f : 0f, 14f, dt);
		drawCustomDropdownRow(
			graphics, tx, ty, tw, "Open animation", tm.openAnimMode,
			List.of("Fade", "Scale"), this.openAnimDropOpen, this.openAnimDropAnim, theme, cardAlpha, mouseX, mouseY,
			() -> {
				boolean next = !this.openAnimDropOpen;
				closeAllDropdowns();
				this.openAnimDropOpen = next;
			},
			opt -> {
				tm.openAnimMode = opt;
				this.openAnimDropOpen = false;
				ClientConfig.markDirty();
			}
		);
		ty += 20f;

		// Figma Sliders (Corner radius, Scale, Animation speed)
		this.cornerRadDisplay = AnimUtil.damp(this.cornerRadDisplay, tm.uiCornerRadius, 16f, dt);
		this.uiScaleDisplay = AnimUtil.damp(this.uiScaleDisplay, tm.uiScale, 16f, dt);
		this.animSpeedDisplay = AnimUtil.damp(this.animSpeedDisplay, tm.animSpeed, 16f, dt);

		drawFigmaSlider(graphics, "th_rad", tx, ty, tw, "Corner radius", this.cornerRadDisplay, 6f, 14f, String.format(Locale.ROOT, "%.1f", tm.uiCornerRadius), theme, cardAlpha, v -> {
			tm.uiCornerRadius = Math.round(v * 2f) * 0.5f;
			ClientConfig.markDirty();
		});
		ty += 19.5f;

		drawFigmaSlider(graphics, "th_scale", tx, ty, tw, "Scale", this.uiScaleDisplay, 0.75f, 1.15f, String.format(Locale.ROOT, "%.2f", tm.uiScale), theme, cardAlpha, v -> {
			tm.uiScale = Math.round(v * 20f) * 0.05f;
			ClientConfig.markDirty();
		});
		ty += 19.5f;

		drawFigmaSlider(graphics, "th_speed", tx, ty, tw, "Animation speed", this.animSpeedDisplay, 0.50f, 2.00f, String.format(Locale.ROOT, "%.2f", tm.animSpeed), theme, cardAlpha, v -> {
			tm.animSpeed = Math.round(v * 20f) * 0.05f;
			ClientConfig.markDirty();
		});

		rightY += themeH + gap;

		float totalH = Math.max(leftY, rightY) - startY + 10f;
		this.maxScroll = Math.max(0f, totalH - h);
		this.scrollTarget = Math.clamp(this.scrollTarget, 0f, this.maxScroll);
		this.scrollCurrent = Math.clamp(this.scrollCurrent, 0f, this.maxScroll);
	}

	private void drawSectionCard(GuiGraphicsExtractor graphics, float x, float y, float w, float h, GuiTheme theme, float fillAlpha, float alpha) {
		Render2D.rect(x, y, w, h)
			.radius(8.0f)
			.color(theme.cardSurface(fillAlpha))
			.border(0.65f, Color4.ofArgb(COL_BORDER_CARD))
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);
	}

	private float drawToolRow(
		GuiGraphicsExtractor graphics, float x, float y, float w,
		String label, String btnLabel, GuiTheme theme, float alpha,
		int mouseX, int mouseY, Runnable onClick
	) {
		float h = 18.5f;
		boolean hov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, x, y, w, h);
		Render2D.rect(x, y, w, h)
			.radius(5.0f)
			.color(hov ? theme.controlActiveSurface().withAlpha(0.75f) : theme.controlSurface().withAlpha(0.75f))
			.alpha(alpha)
			.draw(graphics);
		MsdfFonts.MEDIUM.draw(graphics, label, x + 7f, y + (h - MsdfFonts.MEDIUM.capHeight(6.1f)) * 0.5f, 6.1f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.drawRight(graphics, btnLabel, x + w - 7f, y + (h - MsdfFonts.MEDIUM.capHeight(5.8f)) * 0.5f, 5.8f, theme.primary().mulAlpha((hov ? 1.0f : 0.85f) * alpha).toArgb());
		this.clickZones.add(new ClickZone(x, y, w, h, true, btn -> {
			if (btn == 0) onClick.run();
		}));
		return y + h + 4.5f;
	}

	// =========================================================================
	// UTILS / KEYBINDS / WAYPOINTS / CONFIGS TABS
	// =========================================================================

	private void renderUtilsTab(
		GuiGraphicsExtractor graphics, GuiTheme theme,
		float x, float y, float w, float h, float cardFillAlpha, float alpha, int mouseX, int mouseY
	) {
		float cardAlpha = this.tabFade * alpha;
		float cardH = 104f;
		drawSectionCard(graphics, x, y + 3f, w, cardH, theme, cardFillAlpha, cardAlpha);
		MsdfFonts.MEDIUM.draw(graphics, "Client Utilities", x + 10f, y + 11f, 7.6f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(cardAlpha).toArgb());
		MsdfFonts.MEDIUM.draw(graphics, "Quick access to editors and HUD tools", x + 10f, y + 21f, 5.8f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(cardAlpha).toArgb());

		float tCurY = y + 33f;
		tCurY = drawToolRow(graphics, x + 9f, tCurY, w - 18f, "Редактор прицела", "Открыть", theme, cardAlpha, mouseX, mouseY, () -> {
			if (this.minecraft != null) this.minecraft.gui.setScreen(new CrosshairEditorScreen(this));
		});
		tCurY = drawToolRow(graphics, x + 9f, tCurY, w - 18f, "AltManager", "Аккаунты", theme, cardAlpha, mouseX, mouseY, () -> {
			if (this.minecraft != null) this.minecraft.gui.setScreen(new AltManagerScreen(this));
		});
		drawToolRow(graphics, x + 9f, tCurY, w - 18f, "Позиции HUD", "Сбросить", theme, cardAlpha, mouseX, mouseY, () -> {
			HudDragManager.get().resetAllPositions();
			ClientConfig.markDirty();
			NotificationManager.get().pushInfo("HUD", "Позиции сброшены");
		});
		this.maxScroll = 0f;
		this.scrollTarget = 0f;
	}

	private void renderKeybindsTab(
		GuiGraphicsExtractor graphics, GuiTheme theme,
		float x, float y, float w, float h, float cardFillAlpha, float alpha, int mouseX, int mouseY
	) {
		float cardAlpha = this.tabFade * alpha;
		List<VisualModule> bound = new ArrayList<>();
		for (VisualModule m : ModuleManager.get().getAll()) {
			if (m.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN || this.bindingModule == m) {
				bound.add(m);
			}
		}
		if (bound.isEmpty()) {
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, "Middle-click any module to bind a key", x + w * 0.5f, y + h * 0.44f, 6.8f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(cardAlpha).toArgb());
			this.maxScroll = 0f;
			this.scrollTarget = 0f;
			return;
		}
		float curY = y + 3f - this.scrollCurrent;
		float rowH = 26f;
		float gap = 5f;
		for (VisualModule mod : bound) {
			drawSectionCard(graphics, x, curY, w, rowH, theme, cardFillAlpha, cardAlpha);
			MsdfFonts.MEDIUM.draw(graphics, mod.getName(), x + 10f, curY + (rowH - MsdfFonts.MEDIUM.capHeight(7.2f)) * 0.5f, 7.2f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(cardAlpha).toArgb());

			boolean listening = (this.bindingModule == mod);
			String label = listening ? "..." : mod.getKeyName();
			float bW = Math.max(22f, MsdfFonts.MEDIUM.width(label, 5.8f) + 10f);
			float bH = 14f;
			float bX = x + w - 10f - bW;
			float bY = curY + (rowH - bH) * 0.5f;
			Render2D.rect(bX, bY, bW, bH)
				.radius(3.8f)
				.color(listening ? theme.primary().withAlpha(0.28f) : theme.kbdSurface())
				.alpha(cardAlpha)
				.draw(graphics);
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, label, bX + bW * 0.5f, bY + bH * 0.5f, 5.8f, Color4.ofArgb(listening ? COL_TEXT_PRIMARY : COL_TEXT_STRONG).mulAlpha(cardAlpha).toArgb());

			this.clickZones.add(new ClickZone(x, curY, w, rowH, true, btn -> {
				if (btn == 0 || btn == 2) {
					this.bindingModule = (this.bindingModule == mod) ? null : mod;
				} else if (btn == 1) {
					mod.setKeyCode(GLFW.GLFW_KEY_UNKNOWN);
					ClientConfig.markDirty();
				}
			}));
			curY += rowH + gap;
		}
		float totalH = bound.size() * (rowH + gap) + 10f;
		this.maxScroll = Math.max(0f, totalH - h);
		this.scrollTarget = Math.clamp(this.scrollTarget, 0f, this.maxScroll);
		this.scrollCurrent = Math.clamp(this.scrollCurrent, 0f, this.maxScroll);
	}

	private void renderWaypointsTab(
		GuiGraphicsExtractor graphics, GuiTheme theme,
		float x, float y, float w, float h, float cardFillAlpha, float alpha
	) {
		float cardAlpha = this.tabFade * alpha;
		MsdfFonts.MEDIUM.drawCenteredXY(graphics, "No waypoints saved yet", x + w * 0.5f, y + h * 0.44f, 6.8f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(cardAlpha).toArgb());
		this.maxScroll = 0f;
		this.scrollTarget = 0f;
	}

	private void renderConfigsTab(
		GuiGraphicsExtractor graphics, GuiTheme theme, ThemeManager tm, float dt,
		float x, float y, float w, float h, float cardFillAlpha, float alpha, int mouseX, int mouseY
	) {
		float cardAlpha = this.tabFade * alpha;
		float cfgH = 58f;
		drawSectionCard(graphics, x, y + 3f, w, cfgH, theme, cardFillAlpha, cardAlpha);

		Render2D.rect(x + 9f, y + 11f, w - 18f, 17f)
			.radius(5.0f)
			.color(theme.searchSurface().withAlpha(0.75f))
			.alpha(cardAlpha)
			.draw(graphics);
		Render2D.circle(x + 16f, y + 19.5f, 1.8f).color(theme.primary()).alpha(cardAlpha).draw(graphics);
		MsdfFonts.MEDIUM.draw(graphics, "default", x + 22f, y + 16f, 6.6f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(cardAlpha).toArgb());

		float svW = 32f;
		float svX = x + w - 12f - svW;
		boolean svHov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, svX, y + 13f, svW, 13f);
		Render2D.rect(svX, y + 13f, svW, 13f)
			.radius(3.6f)
			.color(svHov ? theme.controlActiveSurface() : theme.kbdSurface())
			.alpha(cardAlpha)
			.draw(graphics);
		MsdfFonts.MEDIUM.drawCenteredXY(graphics, "Save", svX + svW * 0.5f, y + 19.5f, 5.6f, Color4.ofArgb(svHov ? COL_TEXT_STRONG : COL_TEXT_SECONDARY).mulAlpha(cardAlpha).toArgb());
		this.clickZones.add(new ClickZone(svX, y + 13f, svW, 13f, true, btn -> {
			if (btn == 0) {
				ClientConfig.saveNow();
				NotificationManager.get().pushInfo("Config", "Конфиг сохранён");
			}
		}));

		float botY = y + 36f;
		this.autosaveAnim = AnimUtil.damp(this.autosaveAnim, tm.autosave ? 1f : 0f, 14f, dt);
		drawFigmaToggle(graphics, x + 9f, botY + 1.5f, 16.5f, 9.5f, this.autosaveAnim, theme, cardAlpha);
		MsdfFonts.MEDIUM.draw(graphics, "Autosave", x + 30f, botY + 2.8f, 6.4f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(cardAlpha).toArgb());
		this.clickZones.add(new ClickZone(x + 9f, botY - 1f, 68f, 14f, true, btn -> {
			if (btn == 0) {
				tm.autosave = !tm.autosave;
				ClientConfig.markDirty();
			}
		}));

		String folderTxt = "Open folder";
		float fW = MsdfFonts.MEDIUM.width(folderTxt, 6.2f) + 6f;
		float fX = x + w - 9f - fW;
		boolean fHov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, fX, botY - 1f, fW, 14f);
		MsdfFonts.MEDIUM.drawRight(graphics, folderTxt, x + w - 9f, botY + 2.8f, 6.2f, Color4.lerp(Color4.ofArgb(COL_TEXT_TERTIARY), Color4.ofArgb(COL_TEXT_STRONG), fHov ? 1f : 0f).mulAlpha(cardAlpha).toArgb());
		this.clickZones.add(new ClickZone(fX, botY - 1f, fW, 14f, true, btn -> {
			if (btn == 0) {
				try {
					Util.getPlatform().openPath(ClientConfig.configPath().getParent());
				} catch (Exception ignored) {
				}
			}
		}));

		this.maxScroll = 0f;
		this.scrollTarget = 0f;
	}

	// =========================================================================
	// 2-COLUMN FIXED MODULES GRID (Exact Figma Module Row Cards!)
	// =========================================================================

	private void renderModulesGrid(
		GuiGraphicsExtractor graphics, GuiTheme theme, ThemeManager tm, DesignConfig d, float dt,
		float x, float y, float w, float h, float cardFillAlpha, float alpha, int mouseX, int mouseY, boolean searching
	) {
		List<VisualModule> list;
		if (searching) {
			list = ModuleManager.get().search(this.searchQuery);
		} else if (persistentTab == NavTab.UTILS) {
			list = new ArrayList<>();
			for (VisualModule m : ModuleManager.get().getAll()) {
				if (dev.stormvisuals.client.module.AucHelperModule.isUtilityModule(m)) {
					list.add(m);
				}
			}
		} else if (persistentTab.category != null) {
			list = new ArrayList<>();
			for (VisualModule m : ModuleManager.get().getByCategory(persistentTab.category)) {
				if (!dev.stormvisuals.client.module.AucHelperModule.isUtilityModule(m)) {
					list.add(m);
				}
			}
		} else {
			list = List.of();
		}

		if (list.isEmpty()) {
			String emptyMsg = searching
				? ("No modules matching \"" + this.searchQuery + "\"")
				: "No favorite modules yet — hover a module and click ★";
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, emptyMsg, x + w * 0.5f, y + h * 0.44f, 6.5f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(alpha).toArgb());
			this.maxScroll = 0f;
			this.scrollTarget = 0f;
			return;
		}

		int cols = w >= 200f ? 2 : 1;
		float gapX = 7f;
		float gapY = 6f;
		float colW = (w - gapX * (cols - 1)) / cols;
		float[] colY = new float[cols];
		for (int c = 0; c < cols; c++) {
			colY[c] = y + 3.5f - this.scrollCurrent;
		}

		for (int idx = 0; idx < list.size(); idx++) {
			VisualModule mod = list.get(idx);
			int col = idx % cols; // Fixed columns — never jumps sideways!
			float cx = x + col * (colW + gapX);
			float cy = colY[col];
			float cardH = renderModuleCard(graphics, mod, theme, tm, dt, cx, cy, colW, cardFillAlpha, alpha, mouseX, mouseY);
			colY[col] += cardH + gapY;
		}

		float bottomY = y;
		for (float cy : colY) {
			bottomY = Math.max(bottomY, cy + this.scrollCurrent);
		}
		float totalH = (bottomY - y) + 10f;
		this.maxScroll = Math.max(0f, totalH - h);
		this.scrollTarget = Math.clamp(this.scrollTarget, 0f, this.maxScroll);
		this.scrollCurrent = Math.clamp(this.scrollCurrent, 0f, this.maxScroll);
	}

	private float renderModuleCard(
		GuiGraphicsExtractor graphics, VisualModule mod, GuiTheme theme, ThemeManager tm, float dt,
		float x, float y, float w, float cardFillAlpha, float openAlpha, int mouseX, int mouseY
	) {
		mod.toggleAnim = AnimUtil.damp(mod.toggleAnim, mod.isEnabled() ? 1f : 0f, 14f, dt);
		mod.expandAnim = AnimUtil.damp(mod.expandAnim, mod.isExpanded() ? 1f : 0f, 13f, dt);

		float headerH = 35f;
		float settingsFullH = mod.hasSettings() ? measureSettingsHeight(mod, dt) : 0f;
		float drawnSettingsH = settingsFullH * mod.expandAnim;
		float totalH = headerH + drawnSettingsH;

		boolean inViewport = isInsideContent(mouseX, mouseY);
		boolean hoveredHeader = inViewport && isInside(mouseX, mouseY, x, y, w, headerH);
		mod.hoverAnim = AnimUtil.damp(mod.hoverAnim, hoveredHeader ? 1f : 0f, 13f, dt);

		if (y + totalH < this.contentY - 24f || y > this.contentY + this.contentH + 24f) {
			return totalH;
		}

		float cardAlpha = this.tabFade * openAlpha;

		Color4 cardBg = Color4.lerp(
			theme.cardSurface(cardFillAlpha),
			Color4.ofArgb(theme.cardEnabledBg()).withAlpha(cardFillAlpha),
			mod.toggleAnim
		);
		if (mod.hoverAnim > 0.005f) {
			cardBg = Color4.lerp(cardBg, Color4.WHITE.withAlpha(cardBg.a()), mod.hoverAnim * 0.025f);
		}
		Render2D.rect(x, y, w, totalH)
			.radius(Math.min(9.0f, tm.uiCornerRadius))
			.color(cardBg)
			.border(0.65f, Color4.ofArgb(COL_BORDER_CARD))
			.borderAlign(BorderAlign.INNER)
			.alpha(cardAlpha)
			.draw(graphics);

		// ---- RIGHT INLINE CLUSTER ----
		float swW = 16.5f;
		float swH = 9.5f;
		float swX = x + w - 10f - swW;
		float swY = y + (headerH - swH) * 0.5f;
		drawFigmaToggle(graphics, swX, swY, swW, swH, mod.toggleAnim, theme, cardAlpha);

		float rightEdge = swX - 5f;

		// Keybind Kbd badge — shown ONLY when listening (middle-click) or already bound!
		boolean listening = (this.bindingModule == mod);
		boolean hasBind = mod.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN;
		if (hasBind || listening) {
			String bindLabel = listening ? "..." : mod.getKeyName();
			float bindW = Math.max(13f, MsdfFonts.MEDIUM.width(bindLabel, 5.5f) + 7f);
			float bindH = 11.5f;
			float bindX = rightEdge - bindW;
			float bindY = y + (headerH - bindH) * 0.5f;
			boolean bindHov = inViewport && isInside(mouseX, mouseY, bindX, bindY, bindW, bindH);

			Color4 bindBg = listening
				? theme.primary().withAlpha(0.28f)
				: (bindHov ? theme.controlActiveSurface() : theme.kbdSurface().withAlpha(0.85f));
			Render2D.rect(bindX, bindY, bindW, bindH)
				.radius(3.2f)
				.color(bindBg)
				.alpha(cardAlpha)
				.draw(graphics);

			int bindTxt = listening ? COL_TEXT_PRIMARY : COL_TEXT_PLACEHOLDER;
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, bindLabel, bindX + bindW * 0.5f, bindY + bindH * 0.5f, 5.5f, Color4.ofArgb(bindTxt).mulAlpha(cardAlpha).toArgb());

			this.clickZones.add(new ClickZone(bindX, bindY, bindW, bindH, true, btn -> {
				if (btn == 0) {
					this.bindingModule = (this.bindingModule == mod) ? null : mod;
					this.searchFocused = false;
				}
			}));
			rightEdge = bindX - 4.5f;
		}

		// ---- LEFT TEXT BLOCK ----
		float textX = x + 10f;
		float textLimit = Math.max(textX + 38f, rightEdge);

		int nameCol = Color4.lerp(Color4.ofArgb(COL_TEXT_STRONG), Color4.ofArgb(COL_TEXT_PRIMARY), mod.toggleAnim).mulAlpha(cardAlpha).toArgb();
		MsdfFonts.MEDIUM.drawClippedFade(
			graphics, mod.getName(), textX, y + 7.5f, 7.6f,
			nameCol,
			textX, textLimit, 8f
		);

		String desc = mod.getDescription();
		float descSize = 6.4f;
		float descAreaW = textLimit - textX;
		float overflow = Math.max(0f, MsdfFonts.MEDIUM.width(desc, descSize) - descAreaW);
		if (overflow > 0.5f && hoveredHeader) {
			mod.descHoverTime += dt;
			if (mod.descHoverTime > 0.16f) {
				mod.descScroll = Math.min(overflow + 4f, mod.descScroll + 25f * dt);
			}
		} else {
			mod.descHoverTime = 0f;
			mod.descScroll = AnimUtil.damp(mod.descScroll, 0f, 18f, dt);
		}
		MsdfFonts.MEDIUM.drawClippedFade(
			graphics, desc, textX - mod.descScroll, y + 19.5f, descSize,
			Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(cardAlpha).toArgb(),
			textX, textLimit, 9f
		);

		this.clickZones.add(0, new ClickZone(x, y, w, headerH, true, btn -> {
			if (btn == 0) {
				mod.toggle();
			} else if (btn == 1) {
				mod.toggleExpanded();
			} else if (btn == 2) {
				this.bindingModule = (this.bindingModule == mod) ? null : mod;
				this.searchFocused = false;
			}
		}));

		// ---- EXPANDED SETTINGS SLOT ----
		if (mod.hasSettings() && mod.expandAnim > 0.015f) {
			float drawerY = y + headerH;
			float drawerBottom = y + totalH;
			int clipTop = (int) Math.max(Math.floor(this.contentY), Math.floor(drawerY));
			int clipBot = (int) Math.min(Math.ceil(this.contentY + this.contentH), Math.ceil(drawerBottom));
			if (clipBot > clipTop) {
				graphics.enableScissor((int) Math.floor(x + 1f), clipTop, (int) Math.ceil(x + w - 1f), clipBot);
				try {
					Render2D.rect(x + 8.5f, drawerY, w - 17f, 0.7f)
						.color(theme.dividerColor().mulAlpha(mod.expandAnim * cardAlpha))
						.draw(graphics);
					float slideOff = (1f - mod.expandAnim) * -3.5f;
					float sa = Math.clamp((mod.expandAnim - 0.05f) / 0.95f, 0f, 1f) * cardAlpha;
					renderModuleSettings(graphics, mod, theme, dt, x + 8.5f, drawerY + 6.5f + slideOff, w - 17f, sa, mouseX, mouseY);
				} finally {
					graphics.disableScissor();
				}
			}
		}

		return totalH;
	}

	private float measureSettingsHeight(VisualModule mod, float dt) {
		float h = 9f;
		for (Setting s : mod.getSettings()) {
			if (!s.isVisible()) continue;
			if (s instanceof Setting.BooleanSetting) {
				h += 14.5f;
			} else if (s instanceof Setting.SliderSetting) {
				h += 19.5f;
			} else if (s instanceof Setting.ModeSetting ms) {
				ms.expandAnim = AnimUtil.damp(ms.expandAnim, ms.expanded ? 1f : 0f, 14f, dt);
				h += 18.5f;
			} else if (s instanceof Setting.MultiModeSetting ms) {
				int rows = (int) Math.ceil(ms.getOptions().size() / 2.0);
				h += 10.5f + rows * 14f + 2f;
			} else if (s instanceof Setting.ColorSetting cs) {
				cs.expandAnim = AnimUtil.damp(cs.expandAnim, cs.expanded ? 1f : 0f, 12f, dt);
				h += 15f + 68f * cs.expandAnim;
			} else if (s instanceof Setting.ActionSetting) {
				h += 18.5f;
			}
		}
		return h;
	}

	private void renderModuleSettings(
		GuiGraphicsExtractor graphics, VisualModule mod, GuiTheme theme, float dt,
		float x, float y, float w, float alpha, int mouseX, int mouseY
	) {
		float curY = y;
		boolean inVp = isInsideContent(mouseX, mouseY);
		boolean interactive = mod.expandAnim > 0.45f;

		for (Setting s : mod.getSettings()) {
			if (!s.isVisible()) continue;

			if (s instanceof Setting.BooleanSetting bs) {
				bs.anim = AnimUtil.damp(bs.anim, bs.get() ? 1f : 0f, 15f, dt);
				drawFigmaCheckbox(graphics, x, curY + 0.8f, 9.6f, bs.anim, theme, alpha);
				MsdfFonts.MEDIUM.draw(graphics, bs.getName(), x + 14.5f, curY + 2.0f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
				if (interactive) {
					this.clickZones.add(new ClickZone(x, curY, w, 12.5f, true, btn -> {
						if (btn == 0) bs.toggle();
					}));
				}
				curY += 14.5f;

			} else if (s instanceof Setting.SliderSetting sl) {
				String sliderId = mod.getName() + ":" + sl.getName();
				sl.displayValue = AnimUtil.damp(sl.displayValue, sl.get(), 16f, dt);
				drawFigmaSlider(graphics, sliderId, x, curY, w, sl.getName(), sl.displayValue, sl.getMin(), sl.getMax(), sl.formattedValue(), theme, alpha, interactive ? sl::set : null);
				curY += 19.5f;

			} else if (s instanceof Setting.ModeSetting ms) {
				List<String> modes = ms.getModes();
				if (modes.size() <= 3) {
					drawSegmentedRow(graphics, x, curY, w, ms.getName(), modes, ms.get(), theme, alpha, interactive ? ms::set : null);
				} else {
					MsdfFonts.MEDIUM.draw(graphics, ms.getName(), x, curY + 3.2f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
					String modeTxt = ms.get();
					float pillW = Math.max(54f, MsdfFonts.MEDIUM.width(modeTxt, 5.9f) + 18f);
					float pillH = 14f;
					float pillX = x + w - pillW;
					boolean hov = inVp && interactive && isInside(mouseX, mouseY, pillX, curY, pillW, pillH);

					Render2D.rect(pillX, curY, pillW, pillH)
						.radius(4.6f)
						.color(hov || ms.expanded ? theme.controlActiveSurface().withAlpha(0.85f) : theme.controlSurface().withAlpha(0.82f))
						.alpha(alpha)
						.draw(graphics);
					MsdfFonts.MEDIUM.draw(graphics, modeTxt, pillX + 6.5f, curY + (pillH - MsdfFonts.MEDIUM.capHeight(5.9f)) * 0.5f, 5.9f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());
					drawChevronIcon(graphics, pillX + pillW - 7.5f, curY + pillH * 0.5f, ms.expandAnim, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha));

					if (interactive) {
						this.clickZones.add(new ClickZone(x, curY, w, pillH, true, btn -> {
							if (btn == 0) {
								boolean next = !ms.expanded;
								closeAllDropdowns();
								ms.expanded = next;
							} else if (btn == 1) {
								ms.cycleNext();
							}
						}));
					}
					if (ms.expandAnim > 0.02f && mod.expandAnim > 0.35f) {
						this.pendingDropdowns.add(new PendingDropdown(ms, pillX, curY + pillH + 2.5f, pillW, alpha * mod.expandAnim));
					}
				}
				curY += 18.5f;

			} else if (s instanceof Setting.MultiModeSetting mm) {
				MsdfFonts.MEDIUM.draw(graphics, mm.getName(), x, curY + 0.5f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
				MsdfFonts.MEDIUM.drawRight(graphics, mm.selectedCount() + "/" + mm.getOptions().size(), x + w, curY + 0.5f, 5.7f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(alpha).toArgb());
				curY += 10.5f;

				List<String> opts = mm.getOptions();
				float colW = (w - 4f) * 0.5f;
				for (int j = 0; j < opts.size(); j++) {
					String opt = opts.get(j);
					float cx = x + (j % 2) * (colW + 4f);
					float cy = curY + (j / 2) * 14f;
					boolean on = mm.isEnabled(opt);
					mm.chipAnims[j] = AnimUtil.damp(mm.chipAnims[j], on ? 1f : 0f, 14f, dt);

					drawFigmaCheckbox(graphics, cx, cy + 0.8f, 9.2f, mm.chipAnims[j], theme, alpha);
					int txtCol = Color4.lerp(Color4.ofArgb(COL_TEXT_TERTIARY), Color4.ofArgb(COL_TEXT_STRONG), mm.chipAnims[j]).mulAlpha(alpha).toArgb();
					MsdfFonts.MEDIUM.drawClippedFade(graphics, opt, cx + 13.5f, cy + 1.9f, 5.8f, txtCol, cx + 13.5f, cx + colW, 5f);

					if (interactive) {
						this.clickZones.add(new ClickZone(cx, cy, colW, 12.5f, true, btn -> {
							if (btn == 0) mm.toggle(opt);
						}));
					}
				}
				curY += (int) Math.ceil(opts.size() / 2.0) * 14f + 2f;

			} else if (s instanceof Setting.ColorSetting cs) {
				cs.displayHue = AnimUtil.damp(cs.displayHue, cs.getHue(), 18f, dt);
				cs.displaySat = AnimUtil.damp(cs.displaySat, cs.getSaturation(), 18f, dt);
				cs.displayBri = AnimUtil.damp(cs.displayBri, cs.getBrightness(), 18f, dt);
				cs.displayAlpha = AnimUtil.damp(cs.displayAlpha, cs.getAlpha(), 18f, dt);

				MsdfFonts.MEDIUM.draw(graphics, cs.getName(), x, curY + 2.0f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
				Color4 col = cs.getColor();
				Render2D.circle(x + w - 5f, curY + 5.5f, 4.4f)
					.color(col)
					.border(0.75f, Color4.ofArgb(0x38FFFFFF))
					.alpha(alpha)
					.draw(graphics);
				if (interactive) {
					this.clickZones.add(new ClickZone(x, curY, w, 12f, true, btn -> {
						if (btn == 0 || btn == 1) cs.expanded = !cs.expanded;
					}));
				}
				curY += 15f;

				if (cs.expandAnim > 0.02f) {
					float ca = cs.expandAnim * alpha;
					float padY = curY + 1f;
					float padH = 42f;
					Color4 pureHue = Color4.hsb(cs.displayHue, 1.0f, 1.0f, 1.0f);
					Render2D.rect(x, padY, w, padH)
						.radius(4.5f)
						.cornerColors(Color4.WHITE, pureHue, Color4.BLACK, Color4.BLACK)
						.border(0.6f, Color4.ofArgb(0x18FFFFFF))
						.alpha(ca)
						.draw(graphics);
					Render2D.circle(x + Math.clamp(cs.displaySat, 0f, 1f) * w, padY + (1f - Math.clamp(cs.displayBri, 0f, 1f)) * padH, 3.2f)
						.color(col.withAlpha(1f))
						.border(1.1f, 0xFFFFFFFF)
						.alpha(ca)
						.draw(graphics);

					float barY = padY + padH + 4.5f;
					float barH = 3.8f;
					float segW = w / 3f;
					Render2D.rect(x, barY, segW + 1f, barH).radii(1.9f, 0f, 0f, 1.9f).gradientHorizontal(0xFFFF2244, 0xFF22EE66).alpha(ca).draw(graphics);
					Render2D.rect(x + segW, barY, segW + 1f, barH).gradientHorizontal(0xFF22EE66, 0xFF3366FF).alpha(ca).draw(graphics);
					Render2D.rect(x + segW * 2f, barY, segW, barH).radii(0f, 1.9f, 1.9f, 0f).gradientHorizontal(0xFF3366FF, 0xFFFF2244).alpha(ca).draw(graphics);
					Render2D.circle(x + w * cs.displayHue, barY + barH * 0.5f, 2.8f).color(0xFFFFFFFF).alpha(ca).draw(graphics);

					float aBarY = barY + 9.0f;
					Render2D.rect(x, aBarY, w, 3.2f).radius(1.6f).gradientHorizontal(col.withAlpha(0.15f), col.withAlpha(1f)).alpha(ca).draw(graphics);
					Render2D.circle(x + w * cs.displayAlpha, aBarY + 1.6f, 2.5f).color(0xFFFFFFFF).alpha(ca).draw(graphics);

					if (interactive && cs.expandAnim > 0.5f) {
						this.picker2DZones.add(new Picker2DZone(mod.getName() + ":" + cs.getName() + ":sb", x, padY, w, padH, true, (sx, sy) -> {
							cs.setSaturation(sx);
							cs.setBrightness(1f - sy);
						}));
						this.sliderZones.add(new SliderZone(mod.getName() + ":" + cs.getName() + ":h", x, barY - 3f, w, barH + 6f, 0f, 1f, true, cs::setHue));
						this.sliderZones.add(new SliderZone(mod.getName() + ":" + cs.getName() + ":a", x, aBarY - 3f, w, 8.5f, 0.1f, 1f, true, cs::setAlpha));
					}
					curY += 68f * cs.expandAnim;
				}
			} else if (s instanceof Setting.ActionSetting as) {
				boolean hov = inVp && interactive && isInside(mouseX, mouseY, x, curY, w, 15f);
				as.hoverAnim = AnimUtil.damp(as.hoverAnim, hov ? 1f : 0f, 14f, dt);
				Render2D.rect(x, curY, w, 15f)
					.radius(4.6f)
					.color(Color4.lerp(theme.controlSurface().withAlpha(0.82f), theme.controlActiveSurface(), as.hoverAnim))
					.alpha(alpha)
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(graphics, as.getButtonLabel(), x + w * 0.5f, curY + 7.5f, 6.0f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());
				if (interactive) {
					this.clickZones.add(new ClickZone(x, curY, w, 15f, true, btn -> {
						if (btn == 0) as.trigger();
					}));
				}
				curY += 18.5f;
			}
		}
	}

	// =========================================================================
	// EXACT FIGMA COMPONENTS (Toggle, Checkbox, Slider, Segmented, Dropdown)
	// =========================================================================

	/** Toggle with an accent track and dark thumb when enabled. */
	private static void drawFigmaToggle(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		float anim, GuiTheme theme, float alpha
	) {
		Color4 trackOff = theme.trackSurface();
		Color4 trackOn = theme.primary();
		Render2D.rect(x, y, w, h)
			.radius(h * 0.5f)
			.color(Color4.lerp(trackOff, trackOn, anim))
			.alpha(alpha)
			.draw(graphics);

		float inset = h * 0.17f;
		float knobH = h - inset * 2f;
		float stretch = 3.5f * anim * (1f - anim);
		float knobW = knobH + stretch;
		float travel = w - inset * 2f - knobW;
		float kx = x + inset + travel * anim;

		Color4 knobOff = Color4.ofArgb(COL_TEXT_PLACEHOLDER);
		Color4 knobOn = theme.windowSurface(1.0f);
		Render2D.rect(kx, y + inset, knobW, knobH)
			.radius(knobH * 0.5f)
			.color(Color4.lerp(knobOff, knobOn, anim))
			.alpha(alpha)
			.draw(graphics);
	}

	/** Figma Checkbox: compact rounded 2.6px box, checked = accent fill + dark checkmark! */
	private static void drawFigmaCheckbox(
		GuiGraphicsExtractor graphics, float x, float y, float size,
		float anim, GuiTheme theme, float alpha
	) {
		Color4 bg = Color4.lerp(theme.controlSurface().withAlpha(0.80f), theme.primary(), anim);
		Color4 border = Color4.lerp(theme.chipBorderColor(), theme.primary(), anim);
		Render2D.rect(x, y, size, size)
			.radius(2.6f)
			.color(bg)
			.border(anim < 0.8f ? 0.7f : 0f, border)
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		if (anim > 0.15f) {
			float cx = x + size * 0.5f;
			float cy = y + size * 0.5f;
			float sc = Math.clamp((anim - 0.15f) / 0.85f, 0f, 1f);
			Color4 ck = theme.windowSurface(1.0f).mulAlpha(sc * alpha);
			Render2D.capsule(cx - 2.1f * sc, cy + 0.1f, cx - 0.5f * sc, cy + 1.8f * sc, 0.58f).color(ck).draw(graphics);
			Render2D.capsule(cx - 0.5f * sc, cy + 1.8f * sc, cx + 2.4f * sc, cy - 1.7f * sc, 0.58f).color(ck).draw(graphics);
		}
	}

	/** Slider with a label, value, and accent fill. */
	private void drawFigmaSlider(
		GuiGraphicsExtractor graphics, String id,
		float x, float y, float w,
		String label, float displayVal, float min, float max, String valueText,
		GuiTheme theme, float alpha, @Nullable Consumer<Float> onChange
	) {
		boolean dragging = id.equals(this.activeSliderId);
		MsdfFonts.MEDIUM.draw(graphics, label, x, y + 0.5f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.drawRight(graphics, valueText, x + w, y + 0.5f, 6.2f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());

		float trackY = y + 10.5f;
		float trackH = 2.5f;
		float t = Math.clamp((displayVal - min) / Math.max(max - min, 0.0001f), 0f, 1f);

		Render2D.rect(x, trackY, w, trackH).radius(trackH * 0.5f).color(theme.trackSurface().withAlpha(0.85f)).alpha(alpha).draw(graphics);
		if (t > 0.005f) {
			Render2D.rect(x, trackY, Math.max(trackH, w * t), trackH)
				.radius(trackH * 0.5f)
				.color(theme.primary())
				.alpha(alpha)
				.draw(graphics);
		}
		float thumbR = dragging ? 3.7f : 3.0f;
		Render2D.circle(x + w * t, trackY + trackH * 0.5f, thumbR)
			.color(theme.primary())
			.alpha(alpha)
			.draw(graphics);

		if (onChange != null) {
			this.sliderZones.add(new SliderZone(id, x, trackY - 4.5f, w, trackH + 9f, min, max, true, onChange));
		}
	}

	/** Figma Segmented Control (2 or 3 options): #1C2521 track, #3F4543 active tab, #E6EAE9 / #6B7471 text! */
	private void drawSegmentedRow(
		GuiGraphicsExtractor graphics, float x, float y, float w,
		String label, List<String> options, String selected,
		GuiTheme theme, float alpha, @Nullable Consumer<String> onSelect
	) {
		MsdfFonts.MEDIUM.draw(graphics, label, x, y + 3.2f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());

		int n = Math.max(1, options.size());
		float segW = Math.min(w * 0.62f, n == 2 ? 78f : 102f);
		float segH = 14.0f;
		float segX = x + w - segW;
		float pad = 1.4f;
		float tabW = (segW - pad * 2f) / n;

		Render2D.rect(segX, y, segW, segH)
			.radius(4.6f)
			.color(theme.controlSurface().withAlpha(0.82f))
			.alpha(alpha)
			.draw(graphics);

		for (int i = 0; i < n; i++) {
			String opt = options.get(i);
			boolean active = opt.equalsIgnoreCase(selected);
			float tx = segX + pad + i * tabW;
			if (active) {
				Render2D.rect(tx, y + pad, tabW, segH - pad * 2f)
					.radius(3.5f)
					.color(theme.controlActiveSurface())
					.alpha(alpha)
					.draw(graphics);
			}
			int txtCol = active ? COL_TEXT_STRONG : COL_TEXT_PLACEHOLDER;
			String trunc = MsdfFonts.MEDIUM.truncate(opt, 5.7f, tabW - 3.5f);
			MsdfFonts.MEDIUM.drawCenteredXY(graphics, trunc, tx + tabW * 0.5f, y + segH * 0.5f, 5.7f, Color4.ofArgb(txtCol).mulAlpha(alpha).toArgb());

			if (onSelect != null) {
				this.clickZones.add(new ClickZone(tx, y, tabW, segH, true, btn -> {
					if (btn == 0) onSelect.accept(opt);
				}));
			}
		}
	}

	private void drawCustomDropdownRow(
		GuiGraphicsExtractor graphics, float x, float y, float w,
		String label, String currentValue, List<String> options,
		boolean open, float openAnim, GuiTheme theme, float alpha,
		int mouseX, int mouseY, Runnable onToggle, Consumer<String> onSelect
	) {
		MsdfFonts.MEDIUM.draw(graphics, label, x, y + 3.2f, 6.2f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());

		float pillW = 56f;
		float pillH = 14.0f;
		float pillX = x + w - pillW;
		boolean hov = isInsideContent(mouseX, mouseY) && isInside(mouseX, mouseY, pillX, y, pillW, pillH);

		Render2D.rect(pillX, y, pillW, pillH)
			.radius(4.6f)
			.color(hov || open ? theme.controlActiveSurface().withAlpha(0.85f) : theme.controlSurface().withAlpha(0.82f))
			.alpha(alpha)
			.draw(graphics);
		MsdfFonts.MEDIUM.draw(graphics, currentValue, pillX + 6.5f, y + (pillH - MsdfFonts.MEDIUM.capHeight(5.9f)) * 0.5f, 5.9f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha).toArgb());
		drawChevronIcon(graphics, pillX + pillW - 7.5f, y + pillH * 0.5f, openAnim, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha));

		this.clickZones.add(new ClickZone(pillX, y, pillW, pillH, true, btn -> {
			if (btn == 0) onToggle.run();
		}));

		if (openAnim > 0.02f) {
			this.pendingCustomDropdowns.add(new PendingCustomDropdown(pillX, y + pillH + 2.5f, pillW, currentValue, options, openAnim, alpha, onSelect));
		}
	}

	private void renderPendingDropdowns(GuiGraphicsExtractor graphics, GuiTheme theme, int mouseX, int mouseY) {
		for (PendingDropdown pd : this.pendingDropdowns) {
			Setting.ModeSetting ms = pd.setting;
			drawFloatingDropdownOverlay(graphics, pd.x, pd.y, pd.w, ms.get(), ms.getModes(), ms.expandAnim, pd.alpha, theme, mouseX, mouseY, opt -> {
				ms.set(opt);
				ms.expanded = false;
			});
		}
	}

	private void renderPendingCustomDropdowns(GuiGraphicsExtractor graphics, GuiTheme theme, int mouseX, int mouseY) {
		for (PendingCustomDropdown pd : this.pendingCustomDropdowns) {
			drawFloatingDropdownOverlay(graphics, pd.x, pd.y, pd.w, pd.current, pd.options, pd.expandAnim, pd.alpha, theme, mouseX, mouseY, pd.onSelect);
		}
	}

	private void drawFloatingDropdownOverlay(
		GuiGraphicsExtractor graphics, float x, float y, float w,
		String selected, List<String> options, float expandAnim, float alpha,
		GuiTheme theme, int mouseX, int mouseY, Consumer<String> onSelect
	) {
		float rowH = 13.5f;
		float fullH = options.size() * rowH + 4f;
		float dropH = Math.max(4f, fullH * expandAnim);
		float da = Math.clamp(expandAnim * alpha, 0f, 1f);
		float dropY = (y + fullH > this.height - 6f) ? (y - 16.5f - dropH) : y;

		Render2D.rect(x, dropY, w, dropH)
			.radius(5.2f)
			.color(theme.cardSurface(0.96f))
			.border(0.7f, Color4.ofArgb(0x20FFFFFF))
			.glow(7f, Color4.ofArgb(0x66000000))
			.alpha(da)
			.draw(graphics);

		graphics.enableScissor((int) Math.floor(x - 1f), (int) Math.floor(dropY), (int) Math.ceil(x + w + 1f), (int) Math.ceil(dropY + dropH));
		try {
			for (int i = 0; i < options.size(); i++) {
				String opt = options.get(i);
				float oy = dropY + 2.0f + i * rowH;
				boolean sel = opt.equalsIgnoreCase(selected);
				boolean hov = expandAnim > 0.55f && isInside(mouseX, mouseY, x + 2f, oy, w - 4f, rowH - 1.2f);
				if (sel || hov) {
					Render2D.rect(x + 2f, oy, w - 4f, rowH - 1.2f)
						.radius(3.4f)
						.color(sel ? theme.controlActiveSurface() : theme.controlSurface())
						.alpha(da)
						.draw(graphics);
				}
				MsdfFonts.MEDIUM.draw(
					graphics, opt, x + 6.5f, oy + (rowH - 1.2f - MsdfFonts.MEDIUM.capHeight(5.9f)) * 0.5f, 5.9f,
					Color4.ofArgb(sel ? COL_TEXT_PRIMARY : (hov ? COL_TEXT_STRONG : COL_TEXT_SECONDARY)).mulAlpha(da).toArgb()
				);
				if (sel) {
					float ckx = x + w - 7.5f;
					float cky = oy + (rowH - 1.2f) * 0.5f;
					Color4 ck = theme.primary().mulAlpha(da);
					Render2D.capsule(ckx - 1.7f, cky, ckx - 0.4f, cky + 1.3f, 0.48f).color(ck).draw(graphics);
					Render2D.capsule(ckx - 0.4f, cky + 1.3f, ckx + 1.8f, cky - 1.3f, 0.48f).color(ck).draw(graphics);
				}
				if (expandAnim > 0.55f) {
					this.overlayClickZones.add(new ClickZone(x + 2f, oy, w - 4f, rowH - 1f, false, btn -> {
						if (btn == 0) onSelect.accept(opt);
					}));
				}
			}
		} finally {
			graphics.disableScissor();
		}
		if (expandAnim > 0.55f) {
			this.overlayClickZones.add(0, new ClickZone(x, dropY, w, dropH, false, btn -> {}));
		}
	}

	private static void drawChevronIcon(GuiGraphicsExtractor graphics, float cx, float cy, float openAnim, Color4 color) {
		float halfW = 2.4f;
		float dy = 1.3f * (1f - 2f * openAnim);
		Render2D.capsule(cx - halfW, cy - dy * 0.55f, cx, cy + dy * 0.75f, 0.58f).color(color).draw(graphics);
		Render2D.capsule(cx, cy + dy * 0.75f, cx + halfW, cy - dy * 0.55f, 0.58f).color(color).draw(graphics);
	}

	private void closeAllDropdowns() {
		this.bgDropOpen = false;
		this.openAnimDropOpen = false;
		for (VisualModule m : ModuleManager.get().getAll()) {
			for (Setting s : m.getSettings()) {
				if (s instanceof Setting.ModeSetting ms) {
					ms.expanded = false;
				}
			}
		}
	}

	private static String resolvePlayerName(@Nullable Minecraft mc) {
		if (mc != null && mc.player != null) {
			return mc.player.getName().getString();
		}
		return AltManager.get().getCurrentUsername();
	}

	private static String initialsOf(String name) {
		if (name == null || name.isBlank()) return "ST";
		String clean = name.trim();
		return clean.length() >= 2 ? clean.substring(0, 2).toUpperCase(Locale.ROOT) : clean.toUpperCase(Locale.ROOT);
	}

	private static String timeGreeting() {
		int h = LocalTime.now().getHour();
		if (h >= 5 && h < 12) return "Good morning";
		if (h >= 12 && h < 18) return "Good afternoon";
		if (h >= 18 && h < 23) return "Good evening";
		return "Good night";
	}

	// =========================================================================
	// INPUT
	// =========================================================================

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("ClickGUI.click", () -> {
			double mx = event.x();
			double my = event.y();
			int btn = event.button();
			this.searchFocused = false;

			for (int i = this.overlayClickZones.size() - 1; i >= 0; i--) {
				ClickZone z = this.overlayClickZones.get(i);
				if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
					z.onClick.accept(btn);
					return true;
				}
			}

			if (btn == 0) {
				for (Picker2DZone p : this.picker2DZones) {
					if (p.inContent && !isInsideContent(mx, my)) continue;
					if (isInside(mx, my, p.x, p.y, p.w, p.h)) {
						closeAllDropdowns();
						this.activePicker2DId = p.id;
						applyPicker2D(p, mx, my);
						return true;
					}
				}
				for (SliderZone s : this.sliderZones) {
					if (s.inContent && !isInsideContent(mx, my)) continue;
					if (isInside(mx, my, s.x - 4f, s.y, s.w + 8f, s.h)) {
						closeAllDropdowns();
						this.activeSliderId = s.id;
						applySlider(s, mx);
						return true;
					}
				}
			}

			for (int i = this.clickZones.size() - 1; i >= 0; i--) {
				ClickZone z = this.clickZones.get(i);
				if (z.inContent && !isInsideContent(mx, my)) continue;
				if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
					z.onClick.accept(btn);
					return true;
				}
			}

			closeAllDropdowns();

			if (btn == 0 && isInside(mx, my, this.winX, this.winY, this.winW, 44f)) {
				if (doubleClick) {
					this.dragOffsetX = 0f;
					this.dragOffsetY = 0f;
				} else {
					this.draggingWindow = true;
					this.dragGrabX = (float) mx - this.dragOffsetX;
					this.dragGrabY = (float) my - this.dragOffsetY;
				}
				return true;
			}

			if (this.bindingModule != null) {
				this.bindingModule = null;
				return true;
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return SafeRenderGuard.runInput("ClickGUI.drag", () -> {
			if (this.activePicker2DId != null && event.button() == 0) {
				for (Picker2DZone p : this.picker2DZones) {
					if (p.id.equals(this.activePicker2DId)) {
						applyPicker2D(p, event.x(), event.y());
						return true;
					}
				}
			}
			if (this.activeSliderId != null && event.button() == 0) {
				for (SliderZone s : this.sliderZones) {
					if (s.id.equals(this.activeSliderId)) {
						applySlider(s, event.x());
						return true;
					}
				}
			}
			if (this.draggingWindow && event.button() == 0) {
				this.dragOffsetX = (float) event.x() - this.dragGrabX;
				this.dragOffsetY = (float) event.y() - this.dragGrabY;
				return true;
			}
			return super.mouseDragged(event, dx, dy);
		}, false);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0) {
			this.activeSliderId = null;
			this.activePicker2DId = null;
			this.draggingWindow = false;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (isInsideContent(mouseX, mouseY) && this.maxScroll > 0f) {
			this.scrollTarget = Math.clamp(this.scrollTarget - (float) scrollY * 28f, 0f, this.maxScroll);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return SafeRenderGuard.runInput("ClickGUI.key", () -> {
			int key = event.key();
			if (this.bindingModule != null) {
				if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
					this.bindingModule.setKeyCode(GLFW.GLFW_KEY_UNKNOWN);
				} else {
					this.bindingModule.setKeyCode(key);
				}
				this.bindingModule = null;
				return true;
			}
			if (key == GLFW.GLFW_KEY_F9) {
				LiveAssetReloader.reloadAllNow();
				return true;
			}
			if (key == GLFW.GLFW_KEY_F && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
				this.searchFocused = true;
				return true;
			}
			if (this.searchFocused) {
				if (key == GLFW.GLFW_KEY_ESCAPE) {
					this.searchFocused = false;
					return true;
				}
				if (key == GLFW.GLFW_KEY_BACKSPACE && !this.searchQuery.isEmpty()) {
					this.searchQuery = this.searchQuery.substring(0, this.searchQuery.length() - 1);
					this.scrollTarget = 0f;
					return true;
				}
			}
			if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) {
				onClose();
				return true;
			}
			return super.keyPressed(event);
		}, false);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		return SafeRenderGuard.runInput("ClickGUI.char", () -> {
			if (this.bindingModule != null) return true;
			if (this.searchFocused && event.isAllowedChatCharacter() && this.searchQuery.length() < 28) {
				this.searchQuery += event.codepointAsString();
				this.scrollTarget = 0f;
				return true;
			}
			return super.charTyped(event);
		}, false);
	}

	private static void applySlider(SliderZone s, double mouseX) {
		float t = (float) Math.clamp((mouseX - s.x) / Math.max(s.w, 1f), 0.0, 1.0);
		s.onChange.accept(s.min + (s.max - s.min) * t);
	}

	private static void applyPicker2D(Picker2DZone p, double mouseX, double mouseY) {
		float sx = (float) Math.clamp((mouseX - p.x) / Math.max(p.w, 1f), 0.0, 1.0);
		float sy = (float) Math.clamp((mouseY - p.y) / Math.max(p.h, 1f), 0.0, 1.0);
		p.onChange.accept(sx, sy);
	}

	private boolean isInsideContent(double mx, double my) {
		return isInside(mx, my, this.contentX - 2f, this.contentY - 2f, this.contentW + 4f, this.contentH + 4f);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	private record ClickZone(float x, float y, float w, float h, boolean inContent, Consumer<Integer> onClick) {
	}

	private record PendingDropdown(Setting.ModeSetting setting, float x, float y, float w, float alpha) {
	}

	private record PendingCustomDropdown(float x, float y, float w, String current, List<String> options, float expandAnim, float alpha, Consumer<String> onSelect) {
	}

	private record SliderZone(String id, float x, float y, float w, float h, float min, float max, boolean inContent, Consumer<Float> onChange) {
	}

	private record Picker2DZone(String id, float x, float y, float w, float h, boolean inContent, java.util.function.BiConsumer<Float, Float> onChange) {
	}
}
