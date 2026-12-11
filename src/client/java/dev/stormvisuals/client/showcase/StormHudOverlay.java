package dev.stormvisuals.client.showcase;

import com.mojang.blaze3d.platform.InputConstants;
import dev.stormvisuals.client.crosshair.CrosshairConfig;
import dev.stormvisuals.client.crosshair.CrosshairEditorScreen;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.RollingNumberText;
import dev.stormvisuals.client.gui.StormClickGuiScreen;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.hud.HudAnimManager;
import dev.stormvisuals.client.hud.HudDragManager;
import dev.stormvisuals.client.hud.HudDragManager.HudWidgetId;
import dev.stormvisuals.client.hud.HudDragManager.WidgetState;
import dev.stormvisuals.client.hud.HudMetaballConnector;
import dev.stormvisuals.client.hud.NotificationManager;
import dev.stormvisuals.client.hud.TpsTracker;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.mixin.BossHealthOverlayAccessor;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.module.VisualModule;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.GradientMode;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.IconManager;
import dev.stormvisuals.client.render.icon.Icons;
import dev.stormvisuals.client.render.icon.PngIcon;
import dev.stormvisuals.client.render.visuals.TargetEspRenderer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Compact, borderless, shadow-free Gaussian-blurred HUD overlays:
 * Half-Island Watermark with Lucide PNG icons, ArrayList, Keystrokes, TargetHUD, and Crosshair.
 */
public final class StormHudOverlay {
	private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
	private static long lastFrameNanos = 0L;
	private static final float[] keyAnims = new float[5]; // W, A, S, D, SPACE
	private static float potionsFade = 0f;
	private static float cooldownsFade = 0f;
	private static float hotkeysFade = 0f;
	private static LivingEntity lastTarget = null;
	private static long lastTargetSeenNanos = 0L;
	private static float targetHudFade = 0f;
	private static float targetHpRatioAnim = 1f;
	private static float targetHpValAnim = 20f;
	private static float targetHudWidthAnim = 104f;
	private static float crosshairSpreadAnim = 0f;
	private static float coordsWidthAnim = 110f;
	private static int lastCoordX = Integer.MIN_VALUE;
	private static int lastCoordY = Integer.MIN_VALUE;
	private static int lastCoordZ = Integer.MIN_VALUE;
	private static String cachedCoordXStr = "0";
	private static String cachedCoordYStr = "0";
	private static String cachedCoordZStr = "0";
	private static RollingNumberText rollCoordX;
	private static RollingNumberText rollCoordY;
	private static RollingNumberText rollCoordZ;
	private static float bpsWidthAnim = 74f;
	private static double lastBpsPosX = Double.NaN;
	private static double lastBpsPosZ = Double.NaN;
	private static float bpsSmoothed = 0f;
	private static int lastBpsHundredths = -1;
	private static String cachedBpsNumStr = "0.00 b/s";
	private static RollingNumberText rollWmFps;
	private static RollingNumberText rollWmPing;
	private static RollingNumberText rollWmTps;
	private static RollingNumberText rollWmTime;
	private static RollingNumberText rollTargetHp;
	private static final Map<String, Float> rowAnims = new HashMap<>();
	private static final Map<HudWidgetId, Float> cardWidthAnims = new EnumMap<>(HudWidgetId.class);
	private static float lastIslandX = 0f;
	private static float lastIslandY = 0f;
	private static float lastIslandW = 0f;
	private static float lastIslandH = 0f;
	private static boolean islandRenderedThisFrame = false;
	private static float bossBarAnim = 0f;
	private static float bossBarWidthAnim = 160f;
	private static float bossBarHeightAnim = 30f;
	private static final Map<UUID, Float> bossProgressAnims = new HashMap<>();
	private static List<BossBarSnapshot> lastBossSnapshots = List.of();

	private StormHudOverlay() {
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.gui.hud.isHidden() || mc.gui.screen() instanceof StormShowcaseScreen) {
			return;
		}
		if (ShowcaseState.get().hudOverlayEnabled || HudAnimManager.hasAnyActiveWidget()) {
			float pt = deltaTracker.getGameTimeDeltaPartialTick(true);
			SafeRenderGuard.run("HUD", () -> renderSafe(graphics, mc, pt));
		}
		// Render HotSwap status toast in-game (screens render their own on top)
		if (!(mc.gui.screen() instanceof StormClickGuiScreen)) {
			SafeRenderGuard.renderStatusOverlay(graphics);
		}
	}

	private static void renderSafe(GuiGraphicsExtractor graphics, Minecraft mc, float partialTick) {
		long now = System.nanoTime();
		float dt = lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		float guiW = graphics.guiWidth();
		float guiH = graphics.guiHeight();
		GuiTheme theme = ThemeManager.get().active();
		ThemeManager tm = ThemeManager.get();
		ModuleManager mm = ModuleManager.get();
		DesignConfig d = DesignConfig.get();

		HudDragManager drag = HudDragManager.get();
		drag.beginFrame(guiW, guiH, dt);

		HudMetaballConnector metaball = HudMetaballConnector.get();
		metaball.beginFrame();
		metaball.renderConnections(graphics, drag, theme, tm, d, dt);

		islandRenderedThisFrame = false;
		renderWatermarkIsland(graphics, mc, theme, tm, mm, d, drag, guiW, guiH, dt);
		renderBossBar(graphics, mc, theme, tm, d, guiW, dt);
		renderArrayList(graphics, theme, tm, mm, d, drag, guiW, guiH, dt);
		renderKeystrokes(graphics, mc, theme, tm, mm, d, drag, guiW, guiH, dt);
		renderTargetHud(graphics, mc, theme, tm, mm, d, drag, guiW, guiH, time, dt);
		dev.stormvisuals.client.media.MusicHudRenderer.render(graphics, mc, theme, tm, d, drag, guiW, guiH, dt);
		renderCoordsHud(graphics, mc, theme, tm, d, drag, guiW, guiH, dt);
		renderBpsHud(graphics, mc, theme, tm, d, drag, guiW, guiH, dt);
		renderPotions(graphics, mc, theme, tm, d, drag, guiW, guiH, dt);
		renderCooldowns(graphics, mc, theme, tm, d, drag, guiW, guiH, dt);
		renderHotkeys(graphics, mc, theme, tm, mm, d, drag, guiW, guiH, dt);
		if (ShowcaseState.get().hudOverlayEnabled && mm.customCrosshair != null && mm.customCrosshair.isEnabled() && mc.gui.screen() == null) {
			renderCrosshair(graphics, mc, mm, dt);
		}
		NotificationManager.get().render(graphics, theme, tm, mm, d, drag, guiW, guiH, dt, mc.gui.screen() instanceof ChatScreen);

		drag.renderSelectionOverlay(graphics, theme, guiW, guiH, dt);
		dev.stormvisuals.client.hud.HudWidgetSettings.get().render(graphics, theme, tm, d, guiW, guiH, dt);

		if (drag.isSnappedCenterX()) {
			Render2D.rect(guiW * 0.5f - 0.5f, 0f, 1f, guiH)
				.color(theme.primary().withAlpha(0.28f))
				.draw(graphics);
		}
	}

	private static void drawPillBackground(
		GuiGraphicsExtractor graphics, ThemeManager tm, Color4 bg,
		float x, float y, float width, float height, float highlight
	) {
		float radius = 7f;
		Color4 surface = Color4.lerp(bg, Color4.WHITE.withAlpha(bg.a()), highlight * 0.05f);
		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, x, y, width, height, radius, surface, 1f);
		} else {
			Render2D.rect(x, y, width, height).radius(radius).color(surface).draw(graphics);
		}
	}

	private static void renderCoordsHud(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean enabled = ShowcaseState.get().hudOverlayEnabled && ModuleManager.get().coordsHud().isEnabled() && mc.player != null;
		float anim = HudAnimManager.stepWidget("COORDS_HUD", enabled, dt);
		if (anim <= 0.015f) return;
		if (rollCoordX == null) rollCoordX = new RollingNumberText(6.2f);
		if (rollCoordY == null) rollCoordY = new RollingNumberText(6.2f);
		if (rollCoordZ == null) rollCoordZ = new RollingNumberText(6.2f);

		if (mc.player != null) {
			int bx = (int) Math.floor(mc.player.getX());
			int by = (int) Math.floor(mc.player.getY());
			int bz = (int) Math.floor(mc.player.getZ());
			if (bx != lastCoordX) {
				lastCoordX = bx;
				cachedCoordXStr = Integer.toString(bx);
			}
			if (by != lastCoordY) {
				lastCoordY = by;
				cachedCoordYStr = Integer.toString(by);
			}
			if (bz != lastCoordZ) {
				lastCoordZ = bz;
				cachedCoordZStr = Integer.toString(bz);
			}
		}
		rollCoordX.update(cachedCoordXStr, dt);
		rollCoordY.update(cachedCoordYStr, dt);
		rollCoordZ.update(cachedCoordZStr, dt);

		float labelSize = 7.2f;
		float valSize = 7.0f;
		float iconSize = 8.5f;
		float padL = 6.5f;
		float padR = 7.0f;
		float iconGap = 5.0f;
		float kvGap = 1.5f;
		float axisGap = 6.0f;

		float lxW = MsdfFonts.SEMIBOLD.width("X:", labelSize);
		float lyW = MsdfFonts.SEMIBOLD.width("Y:", labelSize);
		float lzW = MsdfFonts.SEMIBOLD.width("Z:", labelSize);
		float vxW = rollCoordX.width(MsdfFonts.MEDIUM, valSize);
		float vyW = rollCoordY.width(MsdfFonts.MEDIUM, valSize);
		float vzW = rollCoordZ.width(MsdfFonts.MEDIUM, valSize);

		float desiredW = padL + iconSize + iconGap
			+ lxW + kvGap + vxW + axisGap
			+ lyW + kvGap + vyW + axisGap
			+ lzW + kvGap + vzW + padR;
		coordsWidthAnim = AnimUtil.damp(coordsWidthAnim, desiredW, 14f, dt);

		float h = 16f;
		WidgetState st = drag.updateWidget(
			"COORDS_HUD",
			10f, Math.max(10f, guiH - h - 66f),
			coordsWidthAnim, h, guiW, guiH, dt
		);
		float alpha = Math.clamp(anim, 0f, 1f);
		float highlight = Math.max(st.hoverAnim * 0.55f, st.dragAnim);
		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.94f);
		Color4 surface = Color4.lerp(bg, Color4.WHITE.withAlpha(bg.a()), highlight * 0.05f);

		boolean scaled = HudAnimManager.pushScale(graphics, st.renderX + coordsWidthAnim * 0.5f, st.renderY + h * 0.5f, alpha, 0.90f);
		try {
			drawHudSurface(graphics, tm, st.renderX, st.renderY, coordsWidthAnim, h, 7f, 7f, 7f, 7f, surface, alpha);

			float cx = st.renderX + padL;
			float midY = st.renderY + h * 0.5f;
			IconManager.get().of("waypoints").draw(graphics, cx, midY - iconSize * 0.5f, iconSize, iconSize, theme.primary().mulAlpha(alpha).toArgb());
			cx += iconSize + iconGap;

			float labelY = midY - MsdfFonts.SEMIBOLD.capHeight(labelSize) * 0.5f;
			float valY = midY - MsdfFonts.MEDIUM.capHeight(valSize) * 0.5f;
			int labelCol = HudAnimManager.withAlpha(0xFFFFFFFF, alpha);
			int valCol = HudAnimManager.withAlpha(0xFFCCD5E2, alpha);

			MsdfFonts.SEMIBOLD.draw(graphics, "X:", cx, labelY, labelSize, labelCol);
			cx += lxW + kvGap;
			rollCoordX.draw(graphics, MsdfFonts.MEDIUM, cx, valY, valSize, valCol);
			cx += vxW + axisGap;

			MsdfFonts.SEMIBOLD.draw(graphics, "Y:", cx, labelY, labelSize, labelCol);
			cx += lyW + kvGap;
			rollCoordY.draw(graphics, MsdfFonts.MEDIUM, cx, valY, valSize, valCol);
			cx += vyW + axisGap;

			MsdfFonts.SEMIBOLD.draw(graphics, "Z:", cx, labelY, labelSize, labelCol);
			cx += lzW + kvGap;
			rollCoordZ.draw(graphics, MsdfFonts.MEDIUM, cx, valY, valSize, valCol);
		} finally {
			HudAnimManager.popScale(graphics, scaled);
		}
	}

	private static void renderBpsHud(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean enabled = ShowcaseState.get().hudOverlayEnabled && ModuleManager.get().bpsHud().isEnabled() && mc.player != null;
		float anim = HudAnimManager.stepWidget("BPS_HUD", enabled, dt);
		if (anim <= 0.015f) return;

		if (mc.player != null) {
			double px = mc.player.getX();
			double pz = mc.player.getZ();
			float rawBps = 0f;
			if (!Double.isNaN(lastBpsPosX) && !Double.isNaN(lastBpsPosZ) && dt > 0.0004f) {
				double dx = px - lastBpsPosX;
				double dz = pz - lastBpsPosZ;
				double dist = Math.hypot(dx, dz);
				// Ignore teleports / dimension jumps
				if (dist < 15.0) {
					rawBps = (float) (dist / dt);
				}
			}
			lastBpsPosX = px;
			lastBpsPosZ = pz;

			bpsSmoothed = AnimUtil.damp(bpsSmoothed, rawBps, 10f, dt);
			if (bpsSmoothed < 0.01f) bpsSmoothed = 0f;
			int hundredths = Math.round(bpsSmoothed * 100f);
			if (hundredths != lastBpsHundredths) {
				lastBpsHundredths = hundredths;
				int whole = hundredths / 100;
				int frac = hundredths % 100;
				cachedBpsNumStr = whole + (frac < 10 ? ".0" : ".") + frac;
			}
		}

		float labelSize = 7.2f;
		float valSize = 7.0f;
		float iconSize = 8.5f;
		float padL = 6.5f;
		float padR = 7.0f;
		float iconGap = 5.0f;
		float labelGap = 6.0f;

		String bpsDisplay = cachedBpsNumStr.endsWith("b/s")
			? cachedBpsNumStr.substring(0, cachedBpsNumStr.length() - 3).trim() + StormLang.t("hud.bps_unit")
			: cachedBpsNumStr + StormLang.t("hud.bps_unit");
		float labelW = MsdfFonts.SEMIBOLD.width("BPS", labelSize);
		float valW = MsdfFonts.MEDIUM.width(bpsDisplay, valSize);
		float desiredW = Math.max(72f, padL + iconSize + iconGap + labelW + labelGap + valW + padR);
		bpsWidthAnim = AnimUtil.damp(bpsWidthAnim, desiredW, 14f, dt);

		float h = 16f;
		WidgetState st = drag.updateWidget(
			"BPS_HUD",
			10f, Math.max(10f, guiH - h - 86f),
			bpsWidthAnim, h, guiW, guiH, dt
		);
		float alpha = Math.clamp(anim, 0f, 1f);
		float highlight = Math.max(st.hoverAnim * 0.55f, st.dragAnim);
		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.94f);
		Color4 surface = Color4.lerp(bg, Color4.WHITE.withAlpha(bg.a()), highlight * 0.05f);

		boolean scaled = HudAnimManager.pushScale(graphics, st.renderX + bpsWidthAnim * 0.5f, st.renderY + h * 0.5f, alpha, 0.90f);
		try {
			drawHudSurface(graphics, tm, st.renderX, st.renderY, bpsWidthAnim, h, 7f, 7f, 7f, 7f, surface, alpha);

			float cx = st.renderX + padL;
			float midY = st.renderY + h * 0.5f;
			IconManager.get().of("fps").draw(graphics, cx, midY - iconSize * 0.5f, iconSize, iconSize, theme.primary().mulAlpha(alpha).toArgb());
			cx += iconSize + iconGap;

			float labelY = midY - MsdfFonts.SEMIBOLD.capHeight(labelSize) * 0.5f;
			float valY = midY - MsdfFonts.MEDIUM.capHeight(valSize) * 0.5f;

			MsdfFonts.SEMIBOLD.draw(graphics, "BPS", cx, labelY, labelSize, HudAnimManager.withAlpha(0xFFFFFFFF, alpha));
			MsdfFonts.MEDIUM.draw(graphics, bpsDisplay, st.renderX + bpsWidthAnim - padR - valW, valY, valSize, HudAnimManager.withAlpha(0xFFCCD5E2, alpha));
		} finally {
			HudAnimManager.popScale(graphics, scaled);
		}
	}

	private static void drawHudSurface(
		GuiGraphicsExtractor graphics, ThemeManager tm,
		float x, float y, float w, float h,
		float rTL, float rTR, float rBR, float rBL,
		Color4 tint, float alpha
	) {
		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, x, y, w, h, rTL, rTR, rBR, rBL, tint, alpha);
		} else {
			Render2D.rect(x, y, w, h)
				.radii(rTL, rTR, rBR, rBL)
				.color(tint)
				.alpha(alpha)
				.draw(graphics);
		}
	}

	// =========================================================================
	// COMPACT TOP-CENTER HALF-ISLAND WATERMARK (With Icons + Blur, Borderless!)
	// =========================================================================

	private static void renderWatermarkIsland(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, ModuleManager mm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean wmEnabled = ShowcaseState.get().hudOverlayEnabled && mm.watermark.isEnabled();
		float anim = HudAnimManager.stepWidget("WATERMARK", wmEnabled, dt);
		if (anim <= 0.015f) {
			return;
		}
		if (rollWmFps == null) rollWmFps = new RollingNumberText(6.2f);
		if (rollWmPing == null) rollWmPing = new RollingNumberText(6.2f);
		if (rollWmTps == null) rollWmTps = new RollingNumberText(6.2f);
		if (rollWmTime == null) rollWmTime = new RollingNumberText(6.2f);

		List<IslandItem> items = new ArrayList<>(5);
		Color4 unifiedIcon = theme.primary();
		int textCol = 0xFFE8EDF5;

		if (mm.watermarkFps.get()) {
			rollWmFps.update(Integer.toString(mc.getFps()), dt);
			items.add(new IslandItem(Icons.FPS, "FPS ", rollWmFps, "", unifiedIcon, textCol, false));
		}
		if (mm.watermarkPing.get()) {
			rollWmPing.update(Integer.toString(getPlayerPing(mc)), dt);
			items.add(new IslandItem(Icons.PING, "Ping ", rollWmPing, "ms", unifiedIcon, textCol, false));
		}
		if (mm.watermarkTps.get()) {
			rollWmTps.update(String.format(Locale.ROOT, "%.1f", TpsTracker.getTps()), dt);
			items.add(new IslandItem(Icons.TPS, "TPS ", rollWmTps, "", unifiedIcon, textCol, false));
		}
		if (mm.watermarkTime.get()) {
			rollWmTime.update(LocalTime.now().format(TIME_FMT), dt);
			items.add(new IslandItem(Icons.CLOCK, StormLang.t("hud.wm_time"), rollWmTime, "", unifiedIcon, textCol, false));
		}
		if (mm.watermarkIp.get()) {
			items.add(new IslandItem(Icons.SERVER, "IP " + getServerIp(mc), null, "", unifiedIcon, textCol, false));
		}
		if (items.isEmpty()) {
			rollWmFps.update(Integer.toString(mc.getFps()), dt);
			items.add(new IslandItem(Icons.FPS, "FPS ", rollWmFps, "", unifiedIcon, textCol, false));
		}

		float fontSize = d.islandFontSize;
		float iconSize = d.islandIconSize;
		float iconTextGap = 3.2f;
		float padX = d.islandPadX;
		float itemGap = d.islandItemGap;

		float contentW = 0f;
		for (int i = 0; i < items.size(); i++) {
			IslandItem it = items.get(i);
			var font = it.bold ? MsdfFonts.SEMIBOLD : MsdfFonts.MEDIUM;
			float itemW = font.width(it.prefix, fontSize);
			if (it.roll != null) {
				itemW += it.roll.width(font, fontSize);
			}
			if (!it.suffix.isEmpty()) {
				itemW += font.width(it.suffix, fontSize);
			}
			contentW += iconSize + iconTextGap + itemW;
			if (i < items.size() - 1) {
				contentW += itemGap;
			}
		}

		float w = contentW + padX * 2f;
		float h = d.islandHeight;
		float defaultX = (guiW - w) * 0.5f;
		float defaultY = -1.5f;

		WidgetState st = drag.updateWidget(HudWidgetId.WATERMARK, defaultX, defaultY, w, h, guiW, guiH, dt);
		float ease = AnimUtil.easeOutCubic(anim);
		float alpha = Math.clamp(anim * 1.15f, 0f, 1f);
		float x = st.renderX;
		boolean topDocked = st.topDockAnim > 0.5f;
		float y = topDocked ? (st.renderY - (1f - ease) * (h + 4f)) : st.renderY;

		lastIslandX = x;
		lastIslandY = y;
		lastIslandW = w;
		lastIslandH = h;
		islandRenderedThisFrame = alpha > 0.05f;

		float bottomR = d.islandBottomRadius;
		float topR = bottomR * (1.0f - st.topDockAnim);

		boolean scaled = !topDocked && HudAnimManager.pushScale(graphics, x + w * 0.5f, y + h * 0.5f, ease, 0.90f);
		try {
			Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.92f);
			drawHudSurface(graphics, tm, x, y, w, h, topR, topR, bottomR, bottomR, bg, alpha);

			// Subtle highlight tint ONLY while actively hovering/dragging in Chat
			float chatHl = Math.max(st.hoverAnim * 0.55f, st.dragAnim);
			if (chatHl > 0.02f) {
				Render2D.rect(x, y, w, h)
					.radii(topR, topR, bottomR, bottomR)
					.color(theme.primary().withAlpha(0.10f * chatHl * alpha))
					.draw(graphics);
			}

			float visibleTop = Math.max(0f, y);
			float visibleH = Math.max(1f, (y + h) - visibleTop);
			float centerY = topDocked ? (y + h * 0.5f + 0.5f) : (visibleTop + visibleH * 0.5f);
			float textY = centerY - MsdfFonts.MEDIUM.capHeight(fontSize) * 0.5f - 0.15f;

			float cursorX = x + padX;
			for (int i = 0; i < items.size(); i++) {
				IslandItem it = items.get(i);
				var font = it.bold ? MsdfFonts.SEMIBOLD : MsdfFonts.MEDIUM;
				int tc = HudAnimManager.withAlpha(it.textColor, alpha);
				it.icon.drawCentered(graphics, cursorX + iconSize * 0.5f, centerY, iconSize, it.iconColor.mulAlpha(alpha));
				cursorX += iconSize + iconTextGap;
				if (!it.prefix.isEmpty()) {
					font.draw(graphics, it.prefix, cursorX, textY, fontSize, tc);
					cursorX += font.width(it.prefix, fontSize);
				}
				if (it.roll != null) {
					it.roll.draw(graphics, font, cursorX, textY, fontSize, tc);
					cursorX += it.roll.width(font, fontSize);
				}
				if (!it.suffix.isEmpty()) {
					font.draw(graphics, it.suffix, cursorX, textY, fontSize, tc);
					cursorX += font.width(it.suffix, fontSize);
				}
				cursorX += itemGap;
			}
		} finally {
			HudAnimManager.popScale(graphics, scaled);
		}
	}

	// =========================================================================
	// CUSTOM ISLAND-CONNECTED BOSSBAR (Smooth Connect/Disconnect Bridge)
	// =========================================================================

	private record BossBarSnapshot(
		UUID id,
		String name,
		float progress,
		BossEvent.BossBarColor color,
		BossEvent.BossBarOverlay overlay
	) {
	}

	private static void renderBossBar(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, DesignConfig d,
		float guiW, float dt
	) {
		boolean moduleEnabled = ShowcaseState.get().hudOverlayEnabled && ModuleManager.get().bossBarHud().isEnabled();
		List<BossBarSnapshot> current = List.of();
		Map<UUID, net.minecraft.network.chat.Component> currentComponents = new HashMap<>();
		if (moduleEnabled && mc.gui != null && mc.gui.hud != null && mc.gui.hud.getBossOverlay() != null) {
			Map<UUID, LerpingBossEvent> events = ((BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay()).stormvisuals$getEvents();
			if (events != null && !events.isEmpty()) {
				List<BossBarSnapshot> collected = new ArrayList<>(Math.min(4, events.size()));
				for (LerpingBossEvent ev : events.values()) {
					if (collected.size() >= 4) {
						break;
					}
					net.minecraft.network.chat.Component comp = ev.getName();
					String title = comp != null ? comp.getString().trim() : "";
					if (title.isEmpty()) {
						title = "Boss";
					}
					if (comp != null) {
						currentComponents.put(ev.getId(), comp);
					}
					collected.add(new BossBarSnapshot(
						ev.getId(),
						title,
						Math.clamp(ev.getProgress(), 0f, 1f),
						ev.getColor(),
						ev.getOverlay()
					));
				}
				current = collected;
			}
		}

		boolean hasBoss = !current.isEmpty();
		if (hasBoss) {
			lastBossSnapshots = current;
		}

		bossBarAnim = AnimUtil.damp(bossBarAnim, hasBoss ? 1f : 0f, hasBoss ? 10.5f : 12.0f, dt);
		HudAnimManager.setWidgetAlpha("BOSS_BAR", bossBarAnim);
		if (bossBarAnim < 0.01f && !hasBoss) {
			bossProgressAnims.clear();
			dev.stormvisuals.client.hud.BossBarProgressSmoother.clear();
			lastBossSnapshots = List.of();
			return;
		}

		List<BossBarSnapshot> list = hasBoss ? current : lastBossSnapshots;
		if (list.isEmpty()) {
			return;
		}

		float fontSize = 6.5f;
		float barPadX = 7.0f;
		float barPadY = 3.2f;
		float barH = 3.2f;
		float barR = barH * 0.5f;
		float barRowGap = 3.0f;

		// Tier 1: Slim BossBar pill (vanilla 182px bar + 7px side padding = 196px)
		float desiredBarPillW = 196f;
		float desiredBarPillH = barPadY * 2f + list.size() * barH + Math.max(0, list.size() - 1) * barRowGap;

		// Tier 2: Separate compact Text pill fitted to the bossbar text width
		float textPadX = 8.0f;
		float textPadY = 2.2f;
		float textLineH = 7.8f;
		float textLineGap = 2.0f;
		float maxTextW = 240f;
		float desiredTextPillW = 54f;
		for (BossBarSnapshot snap : list) {
			float nameW = MsdfFonts.SEMIBOLD.width(snap.name, fontSize);
			desiredTextPillW = Math.max(desiredTextPillW, textPadX * 2f + nameW);
		}
		desiredTextPillW = Math.clamp(desiredTextPillW, 54f, maxTextW);
		float textPillW = dev.stormvisuals.client.hud.BossBarProgressSmoother.smoothTextWidth(desiredTextPillW, dt);
		float textPillH = textPadY * 2f + list.size() * textLineH + Math.max(0, list.size() - 1) * textLineGap;

		bossBarWidthAnim = AnimUtil.damp(bossBarWidthAnim, desiredBarPillW, 12f, dt);
		bossBarHeightAnim = AnimUtil.damp(bossBarHeightAnim, desiredBarPillH, 12f, dt);

		float ease = AnimUtil.easeOutCubic(bossBarAnim);
		float alpha = Math.clamp(bossBarAnim * 1.25f, 0f, 1f);
		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.92f);

		float centerX;
		float bossX;
		float bossY;
		if (islandRenderedThisFrame) {
			centerX = lastIslandX + lastIslandW * 0.5f;
			float islandBottom = lastIslandY + lastIslandH;
			float bridgeGap = 0.0f * ease;
			bossX = centerX - bossBarWidthAnim * 0.5f;
			float startY = islandBottom - bossBarHeightAnim * 0.45f;
			float targetY = islandBottom + bridgeGap;
			bossY = startY + (targetY - startY) * ease;
		} else {
			centerX = guiW * 0.5f;
			bossX = centerX - bossBarWidthAnim * 0.5f;
			bossY = -bossBarHeightAnim + (4f + bossBarHeightAnim) * ease;
		}

		// Separate Text pill positioned right underneath the BossBar pill
		float textGap = -1.5f * ease;
		float textPillX = centerX - textPillW * 0.5f;
		float textStartY = bossY + bossBarHeightAnim - textPillH * 0.55f;
		float textTargetY = bossY + bossBarHeightAnim + textGap;
		float textPillY = textStartY + (textTargetY - textStartY) * ease;

		float barPillRad = 5.0f;
		float textPillRad = 5.5f;

		// Draw BossBar pill + register for metaball connection with Watermark & Text pill
		drawHudSurface(graphics, tm, bossX, bossY, bossBarWidthAnim, bossBarHeightAnim, barPillRad, barPillRad, barPillRad, barPillRad, bg, alpha);
		HudMetaballConnector.get().registerExtra("BOSS_BAR", bossX, bossY, bossBarWidthAnim, bossBarHeightAnim, barPillRad, alpha);

		// Draw separate Text pill + register for metaball connection with BossBar pill
		drawHudSurface(graphics, tm, textPillX, textPillY, textPillW, textPillH, textPillRad, textPillRad, textPillRad, textPillRad, bg, alpha);
		HudMetaballConnector.get().registerExtra("BOSS_BAR_TEXT", textPillX, textPillY, textPillW, textPillH, textPillRad, alpha);

		int defaultTitleColor = withAlpha(0xFFEFF4FC, alpha);
		float barW = Math.max(20f, bossBarWidthAnim - barPadX * 2f);
		float maxTextContentW = Math.max(20f, textPillW - textPadX * 2f);

		float curBarY = bossY + barPadY;
		float curTextY = textPillY + textPadY - 0.3f;
		for (int i = 0; i < list.size(); i++) {
			BossBarSnapshot snap = list.get(i);
			float prog = dev.stormvisuals.client.hud.BossBarProgressSmoother.update(snap.id, snap.progress, dt);

			float barX = bossX + barPadX;

			// Track (continuous, no notches)
			Render2D.rect(barX, curBarY, barW, barH)
				.radius(barR)
				.color(new Color4(0.06f, 0.08f, 0.12f, 0.58f * alpha))
				.draw(graphics);

			// Fill
			if (prog > 0.004f) {
				float fillW = Math.max(barH, barW * prog);
				Color4 cLeft = bossBarColorLeft(snap.color, theme).withAlpha(alpha);
				Color4 cRight = bossBarColorRight(snap.color, theme).withAlpha(alpha);
				Render2D.rect(barX, curBarY, fillW, barH)
					.radius(barR)
					.gradientHorizontal(cLeft, cRight)
					.draw(graphics);
			}

			// Colored boss name centered inside the separate Text pill
			net.minecraft.network.chat.Component comp = currentComponents.get(snap.id);
			if (comp != null) {
				List<String> segTexts = new ArrayList<>();
				List<Integer> segColors = new ArrayList<>();
				comp.visit((style, str) -> {
					if (str != null && !str.isEmpty()) {
						int rgb = style.getColor() != null ? (0xFF000000 | style.getColor().getValue()) : 0xFFEFF4FC;
						segTexts.add(str);
						segColors.add(withAlpha(rgb, alpha));
					}
					return java.util.Optional.empty();
				}, net.minecraft.network.chat.Style.EMPTY);

				float totalW = 0f;
				for (String s : segTexts) {
					totalW += MsdfFonts.SEMIBOLD.width(s, fontSize);
				}
				if (totalW <= maxTextContentW + 1.5f && !segTexts.isEmpty()) {
					float tx = textPillX + (textPillW - totalW) * 0.5f;
					for (int sIdx = 0; sIdx < segTexts.size(); sIdx++) {
						String seg = segTexts.get(sIdx);
						MsdfFonts.SEMIBOLD.draw(graphics, seg, tx, curTextY, fontSize, segColors.get(sIdx));
						tx += MsdfFonts.SEMIBOLD.width(seg, fontSize);
					}
				} else {
					String displayName = truncateBossName(snap.name, fontSize, maxTextContentW);
					float nameW = MsdfFonts.SEMIBOLD.width(displayName, fontSize);
					int col = !segColors.isEmpty() ? segColors.get(0) : defaultTitleColor;
					MsdfFonts.SEMIBOLD.draw(graphics, displayName, textPillX + (textPillW - nameW) * 0.5f, curTextY, fontSize, col);
				}
			} else {
				String displayName = truncateBossName(snap.name, fontSize, maxTextContentW);
				float nameW = MsdfFonts.SEMIBOLD.width(displayName, fontSize);
				MsdfFonts.SEMIBOLD.draw(graphics, displayName, textPillX + (textPillW - nameW) * 0.5f, curTextY, fontSize, defaultTitleColor);
			}

			curBarY += barH + barRowGap;
			curTextY += textLineH + textLineGap;
		}
	}

	private static String truncateBossName(String name, float fontSize, float maxW) {
		if (MsdfFonts.SEMIBOLD.width(name, fontSize) <= maxW) {
			return name;
		}
		String ellipsis = "...";
		float ellW = MsdfFonts.SEMIBOLD.width(ellipsis, fontSize);
		int end = name.length();
		while (end > 1 && MsdfFonts.SEMIBOLD.width(name.substring(0, end), fontSize) + ellW > maxW) {
			end--;
		}
		return name.substring(0, end) + ellipsis;
	}

	private static int withAlpha(int argb, float alpha) {
		int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * alpha), 0, 255);
		return (a << 24) | (argb & 0x00FFFFFF);
	}

	private static Color4 bossBarColorLeft(BossEvent.BossBarColor color, GuiTheme theme) {
		if (color == null) {
			return theme.primary();
		}
		return switch (color) {
			case PINK -> new Color4(0.95f, 0.42f, 0.72f, 1f);
			case BLUE -> new Color4(0.32f, 0.62f, 0.98f, 1f);
			case RED -> new Color4(0.94f, 0.30f, 0.36f, 1f);
			case GREEN -> new Color4(0.28f, 0.84f, 0.54f, 1f);
			case YELLOW -> new Color4(0.96f, 0.78f, 0.26f, 1f);
			case PURPLE -> new Color4(0.68f, 0.42f, 0.96f, 1f);
			case WHITE -> new Color4(0.84f, 0.88f, 0.96f, 1f);
		};
	}

	private static Color4 bossBarColorRight(BossEvent.BossBarColor color, GuiTheme theme) {
		if (color == null) {
			return theme.secondary();
		}
		return switch (color) {
			case PINK -> new Color4(1.00f, 0.62f, 0.86f, 1f);
			case BLUE -> new Color4(0.54f, 0.82f, 1.00f, 1f);
			case RED -> new Color4(1.00f, 0.52f, 0.46f, 1f);
			case GREEN -> new Color4(0.52f, 0.96f, 0.70f, 1f);
			case YELLOW -> new Color4(1.00f, 0.90f, 0.48f, 1f);
			case PURPLE -> new Color4(0.86f, 0.62f, 1.00f, 1f);
			case WHITE -> new Color4(1.00f, 1.00f, 1.00f, 1f);
		};
	}

	private static int getPlayerPing(Minecraft mc) {
		ClientPacketListener conn = mc.getConnection();
		if (conn != null && mc.player != null) {
			PlayerInfo info = conn.getPlayerInfo(mc.player.getUUID());
			if (info != null) {
				return Math.max(0, info.getLatency());
			}
		}
		return 0;
	}

	private static String getServerIp(Minecraft mc) {
		ServerData server = mc.getCurrentServer();
		if (server != null && server.ip != null && !server.ip.isBlank()) {
			return server.ip;
		}
		return StormLang.t("hud.wm_singleplayer");
	}

	// =========================================================================
	// ARRAYLIST (Blurred, Borderless, Shadow-Free, Draggable in Chat)
	// =========================================================================

	private static void renderArrayList(
		GuiGraphicsExtractor graphics, GuiTheme theme, ThemeManager tm, ModuleManager mm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean listEnabled = ShowcaseState.get().hudOverlayEnabled && mm.arrayList.isEnabled();
		List<VisualModule> active = new ArrayList<>();
		float maxAnim = 0f;
		for (VisualModule m : mm.getAll()) {
			boolean targetOn = listEnabled && m.isEnabled();
			m.arrayAnim = AnimUtil.damp(m.arrayAnim, targetOn ? 1f : 0f, targetOn ? 12f : 14f, dt);
			if (m.arrayAnim > 0.02f) {
				active.add(m);
				if (m.arrayAnim > maxAnim) {
					maxAnim = m.arrayAnim;
				}
			}
		}
		HudAnimManager.setWidgetAlpha("ARRAYLIST", maxAnim);
		if (active.isEmpty()) {
			return;
		}

		float fontSize = 7.9f;
		if (mm.arrayListSort.is("Length")) {
			active.sort(Comparator.comparingDouble((VisualModule m) -> MsdfFonts.SEMIBOLD.width(StormLang.moduleName(m.getName()), fontSize)).reversed());
		} else {
			active.sort(Comparator.comparing(VisualModule::getName));
		}

		float spacing = mm.arrayListSpacing.get();
		float itemH = 14.5f;
		float maxW = 48f;
		float totalH = 0f;
		for (VisualModule m : active) {
			maxW = Math.max(maxW, MsdfFonts.SEMIBOLD.width(StormLang.moduleName(m.getName()), fontSize) + 12f);
			totalH += (itemH + spacing) * m.arrayAnim;
		}
		totalH = Math.max(itemH, totalH - spacing);

		WidgetState st = drag.updateWidget(HudWidgetId.ARRAYLIST, guiW - maxW - 10f, 10f, maxW, totalH, guiW, guiH, dt);
		boolean alignRight = (st.renderX + maxW * 0.5f) > guiW * 0.5f;

		float chatHl = Math.max(st.hoverAnim * 0.5f, st.dragAnim);
		if (chatHl > 0.02f) {
			Render2D.rect(st.renderX - 3f, st.renderY - 3f, maxW + 6f, totalH + 6f)
				.radius(7f)
				.color(theme.primary().withAlpha(0.08f * chatHl))
				.draw(graphics);
		}

		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? Math.max(0.1f, d.hudBlurAlpha - 0.02f) : 0.88f);
		float curY = st.renderY;
		for (int i = 0; i < active.size(); i++) {
			VisualModule mod = active.get(i);
			float a = mod.arrayAnim;
			String name = StormLang.moduleName(mod.getName());
			float w = MsdfFonts.SEMIBOLD.width(name, fontSize) + 12f;
			float slide = (1f - a) * 10f;
			float x = alignRight ? (st.renderX + maxW - w + slide) : (st.renderX - slide);

			float t = (float) i / Math.max(1, active.size());
			Color4 accent = Color4.lerp(theme.primary(), theme.secondary(), t);

			drawHudSurface(graphics, tm, x, curY, w, itemH, 5.5f, 5.5f, 5.5f, 5.5f, bg, a);

			MsdfFonts.SEMIBOLD.draw(
				graphics, name, x + 6f,
				curY + (itemH - MsdfFonts.SEMIBOLD.capHeight(fontSize)) * 0.5f,
				fontSize, Color4.lerp(Color4.WHITE, accent, 0.22f).withAlpha(a).toArgb()
			);
			curY += (itemH + spacing) * a;
		}
	}

	// =========================================================================
	// KEYSTROKES (Blurred, Borderless, Shadow-Free, Draggable in Chat)
	// =========================================================================

	private static void renderKeystrokes(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, ModuleManager mm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean enabled = ShowcaseState.get().hudOverlayEnabled && mm.keystrokes.isEnabled();
		float anim = HudAnimManager.stepWidget("KEYSTROKES", enabled, dt);
		if (anim <= 0.015f) {
			return;
		}
		boolean[] pressed = new boolean[5];
		if (enabled && mc.getWindow() != null && mc.gui.screen() == null) {
			pressed[0] = InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_W);
			pressed[1] = InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_A);
			pressed[2] = InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_S);
			pressed[3] = InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_D);
			pressed[4] = InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_SPACE);
		}
		for (int i = 0; i < 5; i++) {
			keyAnims[i] = AnimUtil.damp(keyAnims[i], pressed[i] ? 1f : 0f, 16f, dt);
		}

		float sz = 20f;
		float gap = 3f;
		boolean showSpace = mm.keystrokesSpace.get();
		float boxW = sz * 3f + gap * 2f;
		float boxH = showSpace ? (sz * 2f + gap * 2f + 14f) : (sz * 2f + gap);

		WidgetState st = drag.updateWidget(HudWidgetId.KEYSTROKES, 10f, 10f, boxW, boxH, guiW, guiH, dt);
		float baseX = st.renderX;
		float baseY = st.renderY;
		float rad = mm.keystrokesRadius.get();
		float alpha = mm.keystrokesAlpha.get() / 100f;

		boolean scaled = HudAnimManager.pushScale(graphics, baseX + boxW * 0.5f, baseY + boxH * 0.5f, anim, 0.90f);
		try {
			float chatHl = Math.max(st.hoverAnim * 0.5f, st.dragAnim);
			if (chatHl > 0.02f) {
				Render2D.rect(baseX - 3f, baseY - 3f, boxW + 6f, boxH + 6f)
					.radius(rad + 2f)
					.color(theme.primary().withAlpha(0.08f * chatHl * anim))
					.draw(graphics);
			}

			drawKeyCap(graphics, "W", baseX + sz + gap, baseY, sz, sz, rad, alpha, keyAnims[0], theme, tm, d);
			drawKeyCap(graphics, "A", baseX, baseY + sz + gap, sz, sz, rad, alpha, keyAnims[1], theme, tm, d);
			drawKeyCap(graphics, "S", baseX + sz + gap, baseY + sz + gap, sz, sz, rad, alpha, keyAnims[2], theme, tm, d);
			drawKeyCap(graphics, "D", baseX + (sz + gap) * 2f, baseY + sz + gap, sz, sz, rad, alpha, keyAnims[3], theme, tm, d);

			if (showSpace) {
				drawKeyCap(graphics, StormLang.t("hud.space"), baseX, baseY + (sz + gap) * 2f, boxW, 14f, rad, alpha, keyAnims[4], theme, tm, d);
			}
		} finally {
			HudAnimManager.popScale(graphics, scaled);
		}
	}

	private static void drawKeyCap(
		GuiGraphicsExtractor graphics, String label,
		float x, float y, float w, float h, float radius, float alpha, float pressAnim,
		GuiTheme theme, ThemeManager tm, DesignConfig d
	) {
		float widgetAlpha = HudAnimManager.getWidgetAlpha("KEYSTROKES");
		Color4 idleBg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), alpha);
		Color4 tint = Color4.lerp(idleBg, theme.primary().withAlpha(Math.min(1f, alpha + 0.14f)), pressAnim);
		drawHudSurface(graphics, tm, x, y, w, h, radius, radius, radius, radius, tint, widgetAlpha);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, label.length() > 1 ? 6.8f : 8.0f, HudAnimManager.withAlpha(0xFFF8FAFC, widgetAlpha));
	}

	// =========================================================================
	// TARGET HUD (Real Mob/Player Target, Avatar Left, HP Ring Right, Gear Bar Below)
	// =========================================================================

	private static void renderTargetHud(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, ModuleManager mm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float time, float dt
	) {
		boolean moduleEnabled = ShowcaseState.get().hudOverlayEnabled && mm.targetHud.isEnabled();
		boolean chatOpen = mc.gui.screen() instanceof ChatScreen;
		long now = System.nanoTime();

		// Track hovered LivingEntity (player or mob) under crosshair
		boolean hasActiveTarget = false;
		if (moduleEnabled) {
			if (mc.crosshairPickEntity instanceof LivingEntity living && living.isAlive()) {
				lastTarget = living;
				lastTargetSeenNanos = now;
				hasActiveTarget = true;
			} else if (lastTarget != null && lastTarget.isAlive() && !lastTarget.isRemoved() && (now - lastTargetSeenNanos) <= 2_000_000_000L) {
				hasActiveTarget = true;
			} else if (chatOpen && mc.player != null) {
				lastTarget = mc.player;
				hasActiveTarget = true;
			}
		}

		targetHudFade = AnimUtil.damp(targetHudFade, hasActiveTarget ? 1f : 0f, hasActiveTarget ? 13f : 15f, dt);
		HudAnimManager.setWidgetAlpha("TARGET_HUD", targetHudFade);
		if (targetHudFade <= 0.02f || lastTarget == null) {
			if (!hasActiveTarget) {
				lastTarget = null;
			}
			return;
		}
		LivingEntity target = lastTarget;

		float alpha = targetHudFade;
		float maxHp = Math.max(1f, target.getMaxHealth());
		float realHp = Math.max(0f, target.getHealth());
		float absorption = Math.max(0f, target.getAbsorptionAmount());
		float hpRatio = Math.clamp(realHp / maxHp, 0f, 1f);

		targetHpRatioAnim = AnimUtil.damp(targetHpRatioAnim, hpRatio, 13f, dt);
		targetHpValAnim = AnimUtil.damp(targetHpValAnim, realHp + absorption, 13f, dt);

		// Collect non-empty equipment: Helmet, Chestplate, Leggings, Boots, Main Hand, Off Hand
		ItemStack[] allGear = {
			target.getItemBySlot(EquipmentSlot.HEAD),
			target.getItemBySlot(EquipmentSlot.CHEST),
			target.getItemBySlot(EquipmentSlot.LEGS),
			target.getItemBySlot(EquipmentSlot.FEET),
			target.getMainHandItem(),
			target.getOffhandItem()
		};
		List<ItemStack> gear = new ArrayList<>(6);
		for (ItemStack s : allGear) {
			if (!s.isEmpty()) {
				gear.add(s);
			}
		}
		boolean hasGear = !gear.isEmpty();

		String name = target.getName().getString();
		String hpText = absorption > 0.1f
			? String.format(Locale.ROOT, "HP %.1f +%.0f", realHp, absorption)
			: String.format(Locale.ROOT, "HP %.1f / %.0f", realHp, maxHp);

		float avSize = 19f;
		float ringR = 8.8f;
		float textBlockW = Math.max(
			MsdfFonts.SEMIBOLD.width(name, 7.6f),
			MsdfFonts.MEDIUM.width(hpText, 6.4f)
		);
		float desiredW = Math.clamp(5.5f + avSize + 6.0f + textBlockW + 8.0f + (ringR * 2f) + 6.0f, 82f, 152f);
		targetHudWidthAnim = AnimUtil.damp(targetHudWidthAnim, desiredW, 14f, dt);

		float w = targetHudWidthAnim;
		float mainH = 29f;
		float gearGap = 2.5f;
		float gearH = hasGear ? 16.0f : 0f;
		float totalH = mainH + (hasGear ? (gearGap + gearH) : 0f);

		WidgetState st = drag.updateWidget(HudWidgetId.TARGET_HUD, guiW * 0.5f + 22f, guiH * 0.5f + 28f, w, totalH, guiW, guiH, dt);
		float x = st.renderX;
		float y = st.renderY;
		float rad = 8.0f;

		boolean scalingTarget = alpha < 0.995f;
		if (scalingTarget) {
			float scale = 0.90f + 0.10f * alpha;
			float cx = x + w * 0.5f;
			float cy = y + totalH * 0.5f;
			graphics.pose().pushMatrix();
			graphics.pose().translate(cx, cy);
			graphics.pose().scale(scale, scale);
			graphics.pose().translate(-cx, -cy);
		}
		try {

		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.92f);
		drawHudSurface(graphics, tm, x, y, w, mainH, rad, rad, rad, rad, bg, alpha);

		float chatHl = Math.max(st.hoverAnim * 0.55f, st.dragAnim);
		if (chatHl > 0.02f) {
			Render2D.rect(x, y, w, mainH).radius(rad).color(theme.primary().withAlpha(0.10f * chatHl * alpha)).draw(graphics);
		}

		// ---- LEFT: TRUE GPU SDF-ROUNDED 2D FACE ----
		float avX = x + 5.5f;
		float avY = y + (mainH - avSize) * 0.5f;
		float avRad = 5.0f;

		if (target instanceof AbstractClientPlayer player) {
			Identifier skinTex = player.getSkin().body().texturePath();
			Render2D.roundedTexture(graphics, skinTex, avX, avY, avSize, avSize, avRad, 8f / 64f, 8f / 64f, 16f / 64f, 16f / 64f, alpha);
			Render2D.roundedTexture(graphics, skinTex, avX, avY, avSize, avSize, avRad, 40f / 64f, 8f / 64f, 48f / 64f, 16f / 64f, alpha);
		} else {
			MobFace face = resolveMobFace(target.getType());
			if (face != null) {
				Render2D.roundedTexture(
					graphics, face.tex, avX, avY, avSize, avSize, avRad,
					face.u / face.tw, face.v / face.th,
					(face.u + face.rw) / face.tw, (face.v + face.rh) / face.th,
					alpha
				);
			} else {
				Icons.USER.drawCentered(graphics, avX + avSize * 0.5f, avY + avSize * 0.5f, 12f, theme.primary().mulAlpha(alpha));
			}
		}

		// ---- RIGHT: COMPACT DYNAMICALLY-SPACED CIRCULAR HP INDICATOR ----
		float ringCx = x + w - 6.0f - ringR;
		float ringCy = y + mainH * 0.5f;

		// Dynamic HP color: 0% Red -> 50% Amber -> 100% Green
		Color4 hpRed = Color4.ofArgb(0xFFEF4444);
		Color4 hpMid = Color4.ofArgb(0xFFF59E0B);
		Color4 hpGreen = Color4.ofArgb(0xFF22C55E);
		Color4 hpCol = targetHpRatioAnim >= 0.5f
			? Color4.lerp(hpMid, hpGreen, (targetHpRatioAnim - 0.5f) * 2f)
			: Color4.lerp(hpRed, hpMid, targetHpRatioAnim * 2f);
		Color4 hpColLight = Color4.lerp(hpCol, Color4.WHITE, 0.28f);

		Render2D.ring(ringCx, ringCy, ringR, 2.0f)
			.color(Color4.ofArgb(0x22FFFFFF))
			.alpha(alpha)
			.draw(graphics);
		if (targetHpRatioAnim > 0.01f) {
			Render2D.arc(ringCx, ringCy, ringR, -90f, 360f * targetHpRatioAnim, 2.2f)
				.gradientMode(GradientMode.CONIC)
				.cornerColors(hpCol, hpColLight, hpCol, hpColLight)
				.roundCaps(true)
				.alpha(alpha)
				.draw(graphics);
		}
		if (rollTargetHp == null) rollTargetHp = new RollingNumberText(6.5f);
		rollTargetHp.update(Integer.toString(Math.round(targetHpValAnim)), dt);
		float hpNumW = rollTargetHp.width(MsdfFonts.BOLD, 6.2f);
		float hpNumH = MsdfFonts.BOLD.capHeight(6.2f);
		rollTargetHp.draw(
			graphics, MsdfFonts.BOLD,
			ringCx - hpNumW * 0.5f, ringCy - hpNumH * 0.5f,
			6.2f, Color4.WHITE.mulAlpha(alpha).toArgb()
		);

		// ---- CENTER: NAME + REAL HP TEXT ----
		float textX = avX + avSize + 6.0f;
		float textClipR = ringCx - ringR - 5.5f;
		MsdfFonts.SEMIBOLD.drawClippedFade(
			graphics, name, textX, y + 6.5f, 7.6f,
			Color4.ofArgb(0xFFF8FAFC).mulAlpha(alpha).toArgb(),
			textX, textClipR, 9f
		);

		MsdfFonts.MEDIUM.drawClippedFade(
			graphics, hpText, textX, y + 16.5f, 6.4f,
			Color4.ofArgb(absorption > 0.1f ? 0xFFFACC15 : 0xFF94A3B8).mulAlpha(alpha).toArgb(),
			textX, textClipR, 7f
		);

		// ---- BOTTOM CENTERED CRISP ARMOR & HANDS BAR ----
		if (hasGear) {
			float gy = y + mainH + gearGap;
			float itemSize = 12f; // clean 0.75x of 16x16 for razor-sharp pixel rendering
			float itemGap = 2.0f;
			float gearPadX = 5.5f;
			float itemsTotalW = gear.size() * itemSize + (gear.size() - 1) * itemGap;
			float gearW = itemsTotalW + gearPadX * 2f;
			float gearX = x + (w - gearW) * 0.5f;

			drawHudSurface(graphics, tm, gearX, gy, gearW, gearH, 6.5f, 6.5f, 6.5f, 6.5f, bg, alpha);
			if (chatHl > 0.02f) {
				Render2D.rect(gearX, gy, gearW, gearH).radius(6.5f).color(theme.primary().withAlpha(0.10f * chatHl * alpha)).draw(graphics);
			}

			float startX = gearX + (gearW - itemsTotalW) * 0.5f;
			int itemY = Math.round(gy + (gearH - itemSize) * 0.5f);
			for (int i = 0; i < gear.size(); i++) {
				int ix = Math.round(startX + i * (itemSize + itemGap));
				graphics.pose().pushMatrix();
				graphics.pose().translate(ix, itemY);
				graphics.pose().scale(0.75f, 0.75f);
				graphics.item(gear.get(i), 0, 0);
				graphics.pose().popMatrix();
			}
		}
		} finally {
			if (scalingTarget) {
				graphics.pose().popMatrix();
			}
		}
	}

	// =========================================================================
	// CUSTOM PIXEL CROSSHAIR (Auto-Dynamic for ANY shape + Vanilla 1px Offset)
	// =========================================================================

	private static void renderCrosshair(GuiGraphicsExtractor graphics, Minecraft mc, ModuleManager mm, float dt) {
		dev.stormvisuals.client.crosshair.CrosshairRenderer.renderHud(graphics, mc, mm, dt);
	}

	// =========================================================================
	// POTIONS, COOLDOWNS & HOTKEYS CARDS (Blurred, Borderless, Pill Badges)
	// =========================================================================

	private static void renderPotions(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean enabled = ShowcaseState.get().hudOverlayEnabled && ModuleManager.get().potionsHud.isEnabled();
		boolean chatOpen = mc.gui.screen() instanceof ChatScreen;
		List<CardRow> rows = new ArrayList<>();

		if (enabled && mc.player != null) {
			for (MobEffectInstance eff : mc.player.getActiveEffects()) {
				Identifier effectId = eff.getEffect().unwrapKey().map(k -> k.identifier()).orElse(null);
				String path = effectId != null ? effectId.getPath() : "";
				String name = translateEffectRu(path, eff.getEffect().value().getDisplayName().getString());
				int amp = eff.getAmplifier();
				if (amp > 0) {
					name = name + " " + toRoman(amp + 1);
				}
				int ticks = eff.getDuration();
				String badge = eff.isInfiniteDuration() ? "∞" : formatTicks(ticks);
				boolean low = !eff.isInfiniteDuration() && ticks < 200;
				int rgb = eff.getEffect().value().getColor();
				Color4 dot = Color4.ofRgb(rgb, 1f);
				Identifier sprite = effectId != null
					? Identifier.fromNamespaceAndPath(effectId.getNamespace(), "mob_effect/" + effectId.getPath())
					: null;
				rows.add(new CardRow(name, badge, dot, null, null, sprite, low));
			}
		}

		if (enabled && rows.isEmpty() && chatOpen) {
			rows.add(new CardRow(StormLang.t("hud.preview_strength"), "1:04", Color4.ofArgb(0xFFEF4444), null, null, Identifier.withDefaultNamespace("mob_effect/strength"), false));
			rows.add(new CardRow(StormLang.t("hud.preview_speed"), "1:04", Color4.ofArgb(0xFF38BDF8), null, null, Identifier.withDefaultNamespace("mob_effect/speed"), false));
		}

		boolean hasContent = enabled && !rows.isEmpty();
		potionsFade = AnimUtil.damp(potionsFade, hasContent ? 1f : 0f, hasContent ? 12f : 14f, dt);
		HudAnimManager.setWidgetAlpha(HudWidgetId.POTIONS.name(), potionsFade);
		if (potionsFade <= 0.015f && !hasContent) {
			HudAnimManager.clearCardRows(HudWidgetId.POTIONS.name());
			return;
		}

		renderPillListCard(
			graphics, HudWidgetId.POTIONS, StormLang.t("hud.potions"), Icons.STUDIO, rows,
			10f, 82f, guiW, guiH, theme, tm, d, drag, dt, potionsFade
		);
	}

	private static void renderCooldowns(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean enabled = ShowcaseState.get().hudOverlayEnabled && ModuleManager.get().cooldownsHud.isEnabled();
		boolean chatOpen = mc.gui.screen() instanceof ChatScreen;
		List<CardRow> rows = new ArrayList<>();

		if (enabled && mc.player != null) {
			Set<Item> checked = new LinkedHashSet<>();
			var inv = mc.player.getInventory();
			for (int i = 0; i < inv.getContainerSize(); i++) {
				ItemStack st = inv.getItem(i);
				if (!st.isEmpty()) {
					checked.add(st.getItem());
				}
			}
			checked.add(Items.ENDER_PEARL);
			checked.add(Items.GOLDEN_APPLE);
			checked.add(Items.ENCHANTED_GOLDEN_APPLE);
			checked.add(Items.CHORUS_FRUIT);
			checked.add(Items.SHIELD);
			checked.add(Items.WIND_CHARGE);

			var cd = mc.player.getCooldowns();
			for (Item item : checked) {
				ItemStack stack = new ItemStack(item);
				float pct = cd.getCooldownPercent(stack, 0f);
				if (pct > 0.005f) {
					String name = translateItemRu(item, stack.getHoverName().getString());
					String badge = Math.round(pct * 100f) + "%";
					rows.add(new CardRow(name, badge, Color4.ofArgb(0xFFB4BDCB), null, stack, null, pct < 0.2f));
				}
			}
		}

		if (enabled && rows.isEmpty() && chatOpen) {
			rows.add(new CardRow(StormLang.t("hud.preview_pearl"), "4.2s", Color4.ofArgb(0xFF22D3EE), null, new ItemStack(Items.ENDER_PEARL), null, false));
			rows.add(new CardRow(StormLang.t("hud.preview_gapple"), "1.8s", Color4.ofArgb(0xFFFACC15), null, new ItemStack(Items.GOLDEN_APPLE), null, false));
		}

		boolean hasContent = enabled && !rows.isEmpty();
		cooldownsFade = AnimUtil.damp(cooldownsFade, hasContent ? 1f : 0f, hasContent ? 12f : 14f, dt);
		HudAnimManager.setWidgetAlpha(HudWidgetId.COOLDOWNS.name(), cooldownsFade);
		if (cooldownsFade <= 0.015f && !hasContent) {
			HudAnimManager.clearCardRows(HudWidgetId.COOLDOWNS.name());
			return;
		}

		renderPillListCard(
			graphics, HudWidgetId.COOLDOWNS, StormLang.t("hud.cooldowns"), Icons.CLOCK, rows,
			10f, 146f, guiW, guiH, theme, tm, d, drag, dt, cooldownsFade
		);
	}

	private static void renderHotkeys(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ThemeManager tm, ModuleManager mm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean enabled = ShowcaseState.get().hudOverlayEnabled && mm.hotkeysHud.isEnabled();
		boolean chatOpen = mc.gui.screen() instanceof ChatScreen;
		List<CardRow> rows = new ArrayList<>();
		Color4 iconColor = theme.primary();

		if (enabled) {
			for (VisualModule mod : mm.getAll()) {
				if (mod.isEnabled() && mod.getKeyCode() != GLFW.GLFW_KEY_UNKNOWN) {
					rows.add(new CardRow(StormLang.moduleName(mod.getName()), mod.getKeyName(), iconColor, Icons.BIND, null, null, false));
				}
			}

			if (rows.isEmpty() && chatOpen) {
				rows.add(new CardRow(StormLang.moduleName("TargetESP"), "R", iconColor, Icons.BIND, null, null, false));
				rows.add(new CardRow(StormLang.moduleName("Fullbright"), "V", iconColor, Icons.BIND, null, null, false));
			}
		}

		boolean hasContent = enabled && !rows.isEmpty();
		hotkeysFade = AnimUtil.damp(hotkeysFade, hasContent ? 1f : 0f, hasContent ? 12f : 14f, dt);
		HudAnimManager.setWidgetAlpha(HudWidgetId.HOTKEYS.name(), hotkeysFade);
		if (hotkeysFade <= 0.015f && !hasContent) {
			HudAnimManager.clearCardRows(HudWidgetId.HOTKEYS.name());
			return;
		}

		renderPillListCard(
			graphics, HudWidgetId.HOTKEYS, StormLang.t("hud.hotkeys"), Icons.BIND, rows,
			10f, 210f, guiW, guiH, theme, tm, d, drag, dt, hotkeysFade
		);
	}

	private static void renderPillListCard(
		GuiGraphicsExtractor graphics,
		HudWidgetId widgetId,
		String title,
		PngIcon headerIcon,
		List<CardRow> rows,
		float defaultX, float defaultY,
		float guiW, float guiH,
		GuiTheme theme, ThemeManager tm, DesignConfig d,
		HudDragManager drag, float dt, float alpha
	) {
		float titleSize = 7.7f;
		float rowFontSize = 7.0f;
		float badgeFontSize = 6.4f;
		float padX = 6.5f;
		float headerH = 15.0f;
		float rowH = 12.6f;
		float bottomPad = 4.0f;

		List<HudAnimManager.AnimatedCardRow> incoming = new ArrayList<>(rows.size());
		for (int i = 0; i < rows.size(); i++) {
			CardRow r = rows.get(i);
			incoming.add(new HudAnimManager.AnimatedCardRow(
				r.name, r.badge, r.dotColor, r.icon, r.itemStack, r.effectSprite, r.urgent
			));
		}
		List<HudAnimManager.AnimatedCardRow> displayRows = HudAnimManager.updateCardRows(
			widgetId.name(), incoming, !rows.isEmpty(), dt
		);
		// Retain legacy lambda for HotSwap binary compatibility
		String prefix = widgetId.name() + ":";
		rowAnims.keySet().removeIf(k -> {
			if (!k.startsWith(prefix)) return false;
			for (CardRow r : rows) {
				if (k.equals(prefix + r.name)) return false;
			}
			return true;
		});
		if (displayRows.isEmpty()) {
			return;
		}

		float maxRowW = MsdfFonts.SEMIBOLD.width(title, titleSize) + 16f;
		float animatedRowsH = 0f;
		for (int i = 0; i < displayRows.size(); i++) {
			HudAnimManager.AnimatedCardRow r = displayRows.get(i);
			animatedRowsH += rowH * r.anim;

			float nameW = MsdfFonts.MEDIUM.width(r.name, rowFontSize);
			float badgeW = Math.max(18f, MsdfFonts.SEMIBOLD.width(r.badge, badgeFontSize) + 6.0f);
			float needed = 10.5f + nameW + 5.0f + badgeW;
			maxRowW = Math.max(maxRowW, needed);
		}

		float targetW = Math.clamp(maxRowW + padX * 2f, 76f, 134f);
		float prevW = cardWidthAnims.getOrDefault(widgetId, targetW);
		float w = AnimUtil.damp(prevW, targetW, 13f, dt);
		cardWidthAnims.put(widgetId, w);
		float h = headerH + animatedRowsH + bottomPad;

		WidgetState st = drag.updateWidget(widgetId, defaultX, defaultY, w, h, guiW, guiH, dt);
		float x = st.renderX;
		float y = st.renderY;
		float rad = 8.5f;

		boolean scalingCard = alpha < 0.995f;
		if (scalingCard) {
			float scale = 0.90f + 0.10f * alpha;
			float cx = x + w * 0.5f;
			float cy = y + h * 0.5f;
			graphics.pose().pushMatrix();
			graphics.pose().translate(cx, cy);
			graphics.pose().scale(scale, scale);
			graphics.pose().translate(-cx, -cy);
		}
		try {

		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.92f);
		drawHudSurface(graphics, tm, x, y, w, h, rad, rad, rad, rad, bg, alpha);

		float chatHl = Math.max(st.hoverAnim * 0.5f, st.dragAnim);
		if (chatHl > 0.02f) {
			Render2D.rect(x, y, w, h)
				.radius(rad)
				.color(theme.primary().withAlpha(0.10f * chatHl * alpha))
				.draw(graphics);
		}

		// Header title + unified header icon (no divider line!)
		MsdfFonts.SEMIBOLD.draw(
			graphics, title, x + padX,
			y + (headerH - MsdfFonts.SEMIBOLD.capHeight(titleSize)) * 0.5f + 0.5f,
			titleSize, Color4.ofArgb(0xFFF1F5F9).mulAlpha(alpha).toArgb()
		);
		if (headerIcon != null) {
			headerIcon.drawCentered(
				graphics, x + w - padX - 4f, y + headerH * 0.5f + 0.5f,
				8.0f, theme.primary().mulAlpha(alpha)
			);
		}

		float curY = y + headerH + 1.0f;
		for (int i = 0; i < displayRows.size(); i++) {
			HudAnimManager.AnimatedCardRow r = displayRows.get(i);
			float ra = r.anim;
			float rowAlpha = alpha * ra;
			if (rowAlpha <= 0.02f) {
				curY += rowH * ra;
				continue;
			}
			float slideX = (1f - ra) * -6.5f;
			float midY = curY + (rowH * ra) * 0.5f;

			// Left indicator (Vanilla MobEffect sprite / Item sprite / PNG icon / Colored dot)
			if (r.effectSprite != null) {
				graphics.blitSprite(
					RenderPipelines.GUI_TEXTURED,
					r.effectSprite,
					Math.round(x + padX - 0.5f + slideX),
					Math.round(midY - 4.5f),
					9, 9,
					Color4.WHITE.withAlpha(rowAlpha).toArgb()
				);
			} else if (r.itemStack != null) {
				graphics.pose().pushMatrix();
				graphics.pose().translate(Math.round(x + padX - 1f + slideX), Math.round(midY - 4.5f));
				graphics.pose().scale(0.56f, 0.56f);
				graphics.item(r.itemStack, 0, 0);
				graphics.pose().popMatrix();
			} else if (r.icon != null) {
				r.icon.drawCentered(graphics, x + padX + 4f + slideX, midY, 7.6f, r.dotColor.mulAlpha(rowAlpha));
			} else {
				Render2D.circle(x + padX + 3.5f + slideX, midY, 2.4f * ra)
					.color(r.dotColor)
					.alpha(rowAlpha)
					.draw(graphics);
			}

			// Right pill badge
			float badgeW = Math.max(18f, MsdfFonts.SEMIBOLD.width(r.badge, badgeFontSize) + 6.0f);
			float badgeH = 9.8f;
			float badgeX = x + w - padX - badgeW - slideX * 0.5f;
			float badgeY = midY - badgeH * 0.5f;

			Color4 pillBg = r.urgent
				? Color4.ofArgb(0x36EF4444)
				: Color4.ofArgb(0x1AFFFFFF);
			int pillText = r.urgent ? 0xFFFCA5A5 : 0xFFE2E8F0;

			Render2D.rect(badgeX, badgeY, badgeW, badgeH)
				.radius(3.8f)
				.color(pillBg)
				.alpha(rowAlpha)
				.draw(graphics);

			MsdfFonts.SEMIBOLD.drawCenteredXY(
				graphics, r.badge, badgeX + badgeW * 0.5f, midY,
				badgeFontSize, Color4.ofArgb(pillText).mulAlpha(rowAlpha).toArgb()
			);

			// Name with smooth edge fade before pill
			float nameX = x + padX + 10.5f + slideX;
			float nameY = midY - MsdfFonts.MEDIUM.capHeight(rowFontSize) * 0.5f;
			MsdfFonts.MEDIUM.drawClippedFade(
				graphics, r.name, nameX, nameY,
				rowFontSize, Color4.ofArgb(0xFFDCE3EE).mulAlpha(rowAlpha).toArgb(),
				nameX, badgeX - 3.5f, 8f
			);

			curY += rowH * ra;
		}
		} finally {
			if (scalingCard) {
				graphics.pose().popMatrix();
			}
		}
	}

	private static String formatTicks(int ticks) {
		int totalSec = Math.max(0, ticks / 20);
		int min = totalSec / 60;
		int sec = totalSec % 60;
		return min + ":" + (sec < 10 ? "0" : "") + sec;
	}

	private static String toRoman(int n) {
		return switch (n) {
			case 1 -> "I";
			case 2 -> "II";
			case 3 -> "III";
			case 4 -> "IV";
			case 5 -> "V";
			default -> String.valueOf(n);
		};
	}

	private static String translateItemRu(Item item, String fallback) {
		return StormLang.itemName(item, fallback);
	}

	private static String translateEffectRu(String path, String fallback) {
		return StormLang.effectName(path, fallback);
	}

	private static MobFace resolveMobFace(EntityType<?> type) {
		String id = EntityType.getKey(type).getPath();
		return switch (id) {
			case "slime" -> mobFace("textures/entity/slime/slime.png", 8, 8, 8, 8, 64, 32);
			case "magma_cube" -> mobFace("textures/entity/slime/magmacube.png", 8, 8, 8, 8, 64, 32);
			case "zombie" -> mobFace("textures/entity/zombie/zombie.png", 8, 8, 8, 8, 64, 64);
			case "husk" -> mobFace("textures/entity/zombie/husk.png", 8, 8, 8, 8, 64, 64);
			case "drowned" -> mobFace("textures/entity/zombie/drowned.png", 8, 8, 8, 8, 64, 64);
			case "zombified_piglin" -> mobFace("textures/entity/piglin/zombified_piglin.png", 8, 8, 8, 8, 64, 64);
			case "piglin" -> mobFace("textures/entity/piglin/piglin.png", 8, 8, 8, 8, 64, 64);
			case "piglin_brute" -> mobFace("textures/entity/piglin/piglin_brute.png", 8, 8, 8, 8, 64, 64);
			case "skeleton" -> mobFace("textures/entity/skeleton/skeleton.png", 8, 8, 8, 8, 64, 32);
			case "stray" -> mobFace("textures/entity/skeleton/stray.png", 8, 8, 8, 8, 64, 32);
			case "wither_skeleton" -> mobFace("textures/entity/skeleton/wither_skeleton.png", 8, 8, 8, 8, 64, 32);
			case "creeper" -> mobFace("textures/entity/creeper/creeper.png", 8, 8, 8, 8, 64, 32);
			case "enderman" -> mobFace("textures/entity/enderman/enderman.png", 8, 8, 8, 8, 64, 32);
			case "spider" -> mobFace("textures/entity/spider/spider.png", 40, 12, 8, 8, 64, 32);
			case "cave_spider" -> mobFace("textures/entity/spider/cave_spider.png", 40, 12, 8, 8, 64, 32);
			case "pig" -> mobFace("textures/entity/pig/temperate_pig.png", 8, 8, 8, 8, 64, 64);
			case "cow" -> mobFace("textures/entity/cow/temperate_cow.png", 6, 6, 8, 8, 64, 64);
			case "sheep" -> mobFace("textures/entity/sheep/sheep.png", 8, 8, 6, 6, 64, 32);
			case "chicken" -> mobFace("textures/entity/chicken/temperate_chicken.png", 2, 3, 4, 6, 64, 32);
			case "villager" -> mobFace("textures/entity/villager/villager.png", 8, 8, 8, 10, 64, 64);
			case "wandering_trader" -> mobFace("textures/entity/wandering_trader.png", 8, 8, 8, 10, 64, 64);
			case "pillager" -> mobFace("textures/entity/illager/pillager.png", 8, 8, 8, 10, 64, 64);
			case "vindicator" -> mobFace("textures/entity/illager/vindicator.png", 8, 8, 8, 10, 64, 64);
			case "evoker" -> mobFace("textures/entity/illager/evoker.png", 8, 8, 8, 10, 64, 64);
			case "witch" -> mobFace("textures/entity/witch.png", 8, 8, 8, 10, 64, 128);
			case "iron_golem" -> mobFace("textures/entity/iron_golem/iron_golem.png", 8, 8, 8, 10, 128, 128);
			case "blaze" -> mobFace("textures/entity/blaze.png", 8, 8, 8, 8, 64, 32);
			case "ghast" -> mobFace("textures/entity/ghast/ghast.png", 16, 16, 16, 16, 64, 32);
			case "warden" -> mobFace("textures/entity/warden/warden.png", 16, 48, 16, 16, 128, 128);
			default -> null;
		};
	}

	private static MobFace mobFace(String path, float u, float v, int rw, int rh, int tw, int th) {
		return new MobFace(Identifier.withDefaultNamespace(path), u, v, rw, rh, tw, th);
	}

	private record MobFace(Identifier tex, float u, float v, int rw, int rh, int tw, int th) {
	}

	private record IslandItem(
		PngIcon icon, String prefix, RollingNumberText roll, String suffix,
		Color4 iconColor, int textColor, boolean bold
	) {
	}

	private record CardRow(String name, String badge, Color4 dotColor, PngIcon icon, ItemStack itemStack, Identifier effectSprite, boolean urgent) {
	}
}
