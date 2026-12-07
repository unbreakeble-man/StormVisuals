package dev.stormvisuals.client.hotswap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.render.Color4;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Live hot-reloadable design token config stored in {@code config/stormvisuals_design.json}.
 * <p>
 * Edit any number or hex color and save — changes apply in-game in < 150ms without restarting!
 * Invalid JSON edits are safely ignored with a toast notification so Minecraft never crashes.
 */
public final class DesignConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static volatile DesignConfig instance = new DesignConfig();

	// ---- ClickGUI Geometry ----
	public float clickGuiWidthPct = 0.62f;
	public float clickGuiMinW = 388f;
	public float clickGuiMaxW = 492f;
	public float clickGuiHeightPct = 0.64f;
	public float clickGuiMinH = 254f;
	public float clickGuiMaxH = 324f;
	public float sidebarWidthPct = 0.238f;
	public float sidebarMinW = 106f;
	public float sidebarMaxW = 120f;
	public float headerHeight = 40f;
	public float cardHeaderHeight = 38.5f;
	public float cardCornerRadius = 9.0f;

	// ---- Opacity & Optional Hex Color Overrides ("" = use active Theme) ----
	public float bodyAlphaBlur = 0.95f;
	public float sidebarAlphaBlur = 0.95f;
	public float cardAlpha = 0.92f;
	public float cardEnabledAlpha = 0.96f;
	public String bodyColorOverride = "#0D0D0F";
	public String sidebarColorOverride = "#080809";
	public String cardColorOverride = "#131316";
	public String cardEnabledColorOverride = "#18181C";

	// ---- Switches ----
	public float switchWidth = 19.5f;
	public float switchHeight = 10.6f;
	public float miniSwitchWidth = 16.8f;
	public float miniSwitchHeight = 9.2f;
	public float switchInsetRatio = 0.15f;

	// ---- Typography ----
	public float moduleNameFontSize = 8.9f;
	public float moduleDescFontSize = 7.0f;
	public float descFadeWidth = 16.0f;
	public float sidebarFontSize = 8.4f;

	// ---- HUD Island & Blur ----
	public float islandHeight = 17.5f;
	public float islandBottomRadius = 8.0f;
	public float islandFontSize = 7.5f;
	public float islandIconSize = 8.2f;
	public float islandPadX = 8.5f;
	public float islandItemGap = 8.5f;
	public float hudBlurAlpha = 0.80f;

	// ---- Animation Speeds ----
	public float openSpeed = 3.8f;
	public float switchSpeed = 11.5f;
	public float expandSpeed = 9.5f;
	public float scrollSpeed = 13.5f;
	public float marqueeSpeedPx = 40.0f;

	public static DesignConfig get() {
		return instance;
	}

	public static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("stormvisuals_design.json");
	}

	public static void loadOrCreate(boolean notifyToast) {
		Path path = configPath();
		try {
			Files.createDirectories(path.getParent());
			if (!Files.exists(path)) {
				DesignConfig defaults = new DesignConfig();
				Files.writeString(path, GSON.toJson(defaults), StandardCharsets.UTF_8);
				instance = defaults;
				StormVisualsClient.LOGGER.info("Created live design config: {}", path);
				return;
			}
			String raw = Files.readString(path, StandardCharsets.UTF_8);
			DesignConfig parsed = GSON.fromJson(raw, DesignConfig.class);
			if (parsed == null) {
				throw new IllegalArgumentException("Empty JSON");
			}
			parsed.sanitize();
			instance = parsed;
			if (notifyToast) {
				SafeRenderGuard.showToast("HotSwap: stormvisuals_design.json", false);
			}
		} catch (Exception e) {
			StormVisualsClient.LOGGER.warn("Invalid stormvisuals_design.json (keeping previous): {}", e.getMessage());
			if (notifyToast) {
				SafeRenderGuard.showToast("JSON error in design.json (kept previous)", true);
			}
		}
	}

	private void sanitize() {
		this.clickGuiWidthPct = Math.clamp(this.clickGuiWidthPct, 0.35f, 0.95f);
		this.clickGuiHeightPct = Math.clamp(this.clickGuiHeightPct, 0.35f, 0.95f);
		this.clickGuiMinW = Math.clamp(this.clickGuiMinW, 260f, 800f);
		this.clickGuiMaxW = Math.max(this.clickGuiMinW, Math.clamp(this.clickGuiMaxW, 300f, 1000f));
		this.clickGuiMinH = Math.clamp(this.clickGuiMinH, 180f, 700f);
		this.clickGuiMaxH = Math.max(this.clickGuiMinH, Math.clamp(this.clickGuiMaxH, 220f, 900f));
		this.bodyAlphaBlur = Math.clamp(this.bodyAlphaBlur, 0.1f, 1.0f);
		this.sidebarAlphaBlur = Math.clamp(this.sidebarAlphaBlur, 0.1f, 1.0f);
		this.cardAlpha = Math.clamp(this.cardAlpha, 0.1f, 1.0f);
		this.cardEnabledAlpha = Math.clamp(this.cardEnabledAlpha, 0.1f, 1.0f);
		this.switchWidth = Math.clamp(this.switchWidth, 12f, 36f);
		this.switchHeight = Math.clamp(this.switchHeight, 7f, 20f);
		this.miniSwitchWidth = Math.clamp(this.miniSwitchWidth, 10f, 30f);
		this.miniSwitchHeight = Math.clamp(this.miniSwitchHeight, 6f, 16f);
		this.switchInsetRatio = Math.clamp(this.switchInsetRatio, 0.08f, 0.30f);
		this.islandHeight = Math.clamp(this.islandHeight, 12f, 32f);
		this.hudBlurAlpha = Math.clamp(this.hudBlurAlpha, 0.1f, 1.0f);
		this.openSpeed = Math.clamp(this.openSpeed, 1f, 20f);
		this.switchSpeed = Math.clamp(this.switchSpeed, 2f, 30f);
		this.expandSpeed = Math.clamp(this.expandSpeed, 2f, 30f);
		this.scrollSpeed = Math.clamp(this.scrollSpeed, 2f, 30f);
	}

	/** Resolves an optional "#RRGGBB" or "#AARRGGBB" override, falling back cleanly to theme color. */
	public static Color4 resolveColor(String hexOverride, int themeArgb, float alpha) {
		if (hexOverride != null && !hexOverride.isBlank()) {
			try {
				String clean = hexOverride.trim().replace("#", "");
				if (clean.length() == 6) {
					int rgb = Integer.parseInt(clean, 16);
					return Color4.ofRgb(rgb, alpha);
				} else if (clean.length() == 8) {
					int argb = (int) Long.parseLong(clean, 16);
					return Color4.ofArgb(argb);
				}
			} catch (NumberFormatException ignored) {
			}
		}
		return Color4.ofArgb(themeArgb).withAlpha(alpha);
	}
}
