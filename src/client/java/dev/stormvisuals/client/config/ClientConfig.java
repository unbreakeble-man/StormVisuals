package dev.stormvisuals.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.gui.CustomAccent;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.gui.menu.MenuFrameRate;
import dev.stormvisuals.client.hud.HudDragManager;
import dev.stormvisuals.client.hud.HudDragManager.HudWidgetId;
import dev.stormvisuals.client.hud.HudDragManager.WidgetState;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Full persistent client configuration saving &amp; restoring:
 * <ul>
 *     <li>All HUD widget positions ({@link HudDragManager})</li>
 *     <li>All modules: enabled state, keybind, and every setting value</li>
 *     <li>Theme / UI preferences ({@link ThemeManager})</li>
 * </ul>
 * Saved automatically to {@code config/stormvisuals_config.json} with debounced auto-save
 * plus immediate flush on GUI close and client shutdown.
 */
public final class ClientConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static volatile boolean loading = false;
	private static volatile boolean dirty = false;
	private static volatile long lastDirtyNanos = 0L;

	private ClientConfig() {
	}

	public static void markDirty() {
		if (!loading) {
			dirty = true;
			lastDirtyNanos = System.nanoTime();
		}
	}

	/** Called each client tick: flushes pending changes ~0.7s after last edit (when Autosave is ON). */
	public static void tickAutoSave() {
		if (ThemeManager.get().autosave && dirty && (System.nanoTime() - lastDirtyNanos) >= 700_000_000L) {
			saveNow();
		}
	}

	public static Path configPath() {
		Minecraft mc = Minecraft.getInstance();
		Path base = (mc != null && mc.gameDirectory != null) ? mc.gameDirectory.toPath() : Path.of(".");
		return base.resolve("config").resolve("stormvisuals_config.json");
	}

	public static synchronized void load() {
		loading = true;
		try {
			Path p = configPath();
			if (!Files.exists(p)) {
				return;
			}
			String json = Files.readString(p, StandardCharsets.UTF_8);
			JsonObject root = JsonParser.parseString(json).getAsJsonObject();
			ConfigData data = GSON.fromJson(root, ConfigData.class);
			if (data == null) {
				return;
			}

			// 1. Restore Theme preferences
			if (data.ui != null) {
				ThemeManager tm = ThemeManager.get();
				// Keep the live UiData schema stable for HotSwap and Gson's cached adapters.
				var fps = root.getAsJsonObject("ui").get("menuFps");
				MenuFrameRate.restore(fps != null && fps.isJsonPrimitive() && fps.getAsJsonPrimitive().isNumber()
					? fps.getAsInt() : 60);
				var color = root.getAsJsonObject("ui").get("customAccent");
				if (color != null && color.isJsonPrimitive() && color.getAsJsonPrimitive().isNumber()) {
					CustomAccent.restore(color.getAsInt());
				}
				tm.setActiveIndexSilent(data.ui.themeIndex);
				tm.uiCornerRadius = Math.clamp(data.ui.cornerRadius, 6f, 18f);
				tm.glowStrength = Math.clamp(data.ui.glowStrength, 0f, 1f);
				tm.animateAccents = data.ui.animateAccents;
				tm.backgroundBlur = data.ui.backgroundBlur;
				if (data.ui.styleMode != null) tm.styleMode = data.ui.styleMode;
				if (data.ui.openAnimMode != null) tm.openAnimMode = data.ui.openAnimMode;
				if (data.ui.backgroundMode != null) tm.backgroundMode = data.ui.backgroundMode;
				if (data.ui.uiScale >= 0.75f && data.ui.uiScale <= 1.20f) tm.uiScale = Math.min(1.15f, data.ui.uiScale);
				if (data.ui.animSpeed >= 0.45f && data.ui.animSpeed <= 2.20f) tm.animSpeed = data.ui.animSpeed;
				tm.autosave = data.ui.autosave;
			}

			// 2. Restore HUD widget positions
			if (data.hud != null) {
				HudDragManager drag = HudDragManager.get();
				for (Map.Entry<String, HudPos> entry : data.hud.entrySet()) {
					String key = entry.getKey();
					HudPos pos = entry.getValue();
					if (key != null && !key.isEmpty() && pos != null && pos.custom) {
						WidgetState w = drag.state(key);
						if (w != null) {
							w.customPosition = true;
							w.targetX = pos.x;
							w.targetY = pos.y;
							w.renderX = pos.x;
							w.renderY = pos.y;
							w.initialized = true;
						}
					}
				}
			}

			// 3. Restore all Modules + Keybinds + Settings
			if (data.modules != null) {
				for (VisualModule mod : ModuleManager.get().getAll()) {
					ModuleData md = data.modules.get(mod.getName());
					if (md == null && "TargetESP".equals(mod.getName())) {
						md = data.modules.get("TargetCircle");
					}
					if (md == null) continue;
					mod.setEnabledSilent(md.enabled);
					mod.setKeyCodeSilent(md.keyCode);
					mod.setFavoriteSilent(md.favorite);

					if (md.settings != null) {
						for (Setting s : mod.getSettings()) {
							SettingData sd = md.settings.get(s.getName());
							if (sd == null) continue;
							if (s instanceof Setting.BooleanSetting bs && sd.boolVal != null) {
								bs.set(sd.boolVal);
								bs.anim = bs.get() ? 1f : 0f;
							} else if (s instanceof Setting.SliderSetting sl && sd.numVal != null) {
								sl.set(sd.numVal);
								sl.displayValue = sl.get();
							} else if (s instanceof Setting.ModeSetting ms && sd.strVal != null) {
								ms.set(sd.strVal);
								ms.changeAnim = 1f;
							} else if (s instanceof Setting.MultiModeSetting mm && sd.listVal != null) {
								mm.setSelected(sd.listVal);
							} else if (s instanceof Setting.ColorSetting cs && sd.hsba != null && sd.hsba.length == 4) {
								cs.setHue(sd.hsba[0]);
								cs.setSaturation(sd.hsba[1]);
								cs.setBrightness(sd.hsba[2]);
								cs.setAlpha(sd.hsba[3]);
								cs.displayHue = cs.getHue();
								cs.displaySat = cs.getSaturation();
								cs.displayBri = cs.getBrightness();
								cs.displayAlpha = cs.getAlpha();
							}
						}
					}
				}
			}
			StormVisualsClient.LOGGER.info("StormVisuals config loaded from {}", p.toAbsolutePath());
		} catch (Exception e) {
			StormVisualsClient.LOGGER.error("Failed to load StormVisuals config", e);
		} finally {
			loading = false;
			dirty = false;
		}
	}

	public static synchronized void saveNow() {
		if (loading) {
			return;
		}
		try {
			ConfigData data = new ConfigData();

			// 1. Theme preferences
			ThemeManager tm = ThemeManager.get();
			data.ui = new UiData();
			data.ui.themeIndex = tm.getActiveIndex();
			data.ui.cornerRadius = tm.uiCornerRadius;
			data.ui.glowStrength = tm.glowStrength;
			data.ui.animateAccents = tm.animateAccents;
			data.ui.backgroundBlur = tm.backgroundBlur;
			data.ui.styleMode = tm.styleMode;
			data.ui.openAnimMode = tm.openAnimMode;
			data.ui.backgroundMode = tm.backgroundMode;
			data.ui.uiScale = tm.uiScale;
			data.ui.animSpeed = tm.animSpeed;
			data.ui.autosave = tm.autosave;

			// 2. HUD positions
			HudDragManager drag = HudDragManager.get();
			data.hud = new LinkedHashMap<>();
			for (Map.Entry<String, WidgetState> entry : drag.allStates().entrySet()) {
				WidgetState w = entry.getValue();
				if (w != null && w.customPosition) {
					HudPos pos = new HudPos();
					pos.custom = true;
					pos.x = w.targetX;
					pos.y = w.targetY;
					data.hud.put(entry.getKey(), pos);
				}
			}

			// 3. Modules + Keybinds + Settings
			data.modules = new LinkedHashMap<>();
			for (VisualModule mod : ModuleManager.get().getAll()) {
				ModuleData md = new ModuleData();
				md.enabled = mod.isEnabled();
				md.keyCode = mod.getKeyCode();
				md.favorite = mod.isFavorite();
				md.settings = new LinkedHashMap<>();
				for (Setting s : mod.getSettings()) {
					if (s instanceof Setting.BooleanSetting bs) {
						SettingData sd = new SettingData();
						sd.boolVal = bs.get();
						md.settings.put(s.getName(), sd);
					} else if (s instanceof Setting.SliderSetting sl) {
						SettingData sd = new SettingData();
						sd.numVal = sl.get();
						md.settings.put(s.getName(), sd);
					} else if (s instanceof Setting.ModeSetting ms) {
						SettingData sd = new SettingData();
						sd.strVal = ms.get();
						md.settings.put(s.getName(), sd);
					} else if (s instanceof Setting.MultiModeSetting mm) {
						SettingData sd = new SettingData();
						List<String> sel = new ArrayList<>();
						for (String opt : mm.getOptions()) {
							if (mm.isEnabled(opt)) sel.add(opt);
						}
						sd.listVal = sel;
						md.settings.put(s.getName(), sd);
					} else if (s instanceof Setting.ColorSetting cs) {
						SettingData sd = new SettingData();
						sd.hsba = new float[] { cs.getHue(), cs.getSaturation(), cs.getBrightness(), cs.getAlpha() };
						md.settings.put(s.getName(), sd);
					}
				}
				data.modules.put(mod.getName(), md);
			}

			Path p = configPath();
			Files.createDirectories(p.getParent());
			JsonObject root = GSON.toJsonTree(data).getAsJsonObject();
			root.getAsJsonObject("ui").addProperty("menuFps", MenuFrameRate.get());
			root.getAsJsonObject("ui").addProperty("customAccent", CustomAccent.rgb());
			Files.writeString(p, GSON.toJson(root), StandardCharsets.UTF_8);
			dirty = false;
		} catch (Exception e) {
			StormVisualsClient.LOGGER.error("Failed to save StormVisuals config", e);
		}
	}

	private static final class ConfigData {
		UiData ui;
		Map<String, HudPos> hud;
		Map<String, ModuleData> modules;
	}

	private static final class UiData {
		int themeIndex = 4;
		float cornerRadius = 12f;
		float glowStrength = 0f;
		boolean animateAccents = false;
		boolean backgroundBlur = true;
		String styleMode = "Glass";
		String openAnimMode = "Fade";
		String backgroundMode = "Blur";
		float uiScale = 1.00f;
		float animSpeed = 1.00f;
		boolean autosave = true;
	}

	private static final class HudPos {
		boolean custom;
		float x;
		float y;
	}

	private static final class ModuleData {
		boolean enabled;
		int keyCode;
		boolean favorite;
		Map<String, SettingData> settings;
	}

	private static final class SettingData {
		Boolean boolVal;
		Float numVal;
		String strVal;
		List<String> listVal;
		float[] hsba;
	}
}
