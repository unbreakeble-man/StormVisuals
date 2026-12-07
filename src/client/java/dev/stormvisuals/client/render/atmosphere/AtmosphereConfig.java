package dev.stormvisuals.client.render.atmosphere;

import dev.stormvisuals.client.module.Category;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;

import java.util.List;

/**
 * Upgraded v2 Atmosphere module configuration supporting both Rain (puddles, ripples, wet footprints, storm sky)
 * and Snow (3D trampleable snowdrifts, snowflakes, winter sky) with HotSwap-safe registration.
 */
public final class AtmosphereConfig {
	private static volatile AtmosphereConfig INSTANCE;

	public final VisualModule module;
	public final Setting.ModeSetting style;
	public final Setting.ModeSetting trigger;
	public final Setting.SliderSetting intensity;
	public final Setting.SliderSetting wind;
	public final Setting.BooleanSetting groundEffect;
	public final Setting.SliderSetting coverage;
	public final Setting.SliderSetting reflections;
	public final Setting.BooleanSetting ripples;
	public final Setting.BooleanSetting footprints;
	public final Setting.BooleanSetting skyAtmosphere;
	public final Setting.SliderSetting radius;
	public final Setting.ColorSetting accentColor;

	private AtmosphereConfig() {
		this.module = new VisualModule(
			"Atmosphere",
			"Атмосфера: дождь с лужами, бликами и небом, либо снег с притаптываемыми сугробами и следами",
			Category.WORLD,
			true
		);
		this.style = this.module.addSetting(new Setting.ModeSetting("Style", "Rain", "Rain", "Snow"));
		this.trigger = this.module.addSetting(new Setting.ModeSetting("Trigger", "Always", "Always", "In Weather"));
		this.intensity = this.module.addSetting(new Setting.SliderSetting("Intensity", 1.25f, 0.25f, 2.50f, 0.05f, "x"));
		this.wind = this.module.addSetting(new Setting.SliderSetting("Wind", 0.42f, 0.0f, 1.0f, 0.05f, ""));
		this.groundEffect = this.module.addSetting(new Setting.BooleanSetting("Ground Layer", true));
		this.coverage = this.module.addSetting(
			new Setting.SliderSetting("Coverage", 0.85f, 0.15f, 1.0f, 0.05f, "").visibleWhen(this.groundEffect::get)
		);
		this.reflections = this.module.addSetting(
			new Setting.SliderSetting("Reflections", 0.78f, 0.0f, 1.0f, 0.05f, "")
				.visibleWhen(() -> this.groundEffect.get() && this.style.is("Rain"))
		);
		this.ripples = this.module.addSetting(
			new Setting.BooleanSetting("Ripples", true)
				.visibleWhen(() -> this.groundEffect.get() && this.style.is("Rain"))
		);
		this.footprints = this.module.addSetting(
			new Setting.BooleanSetting("Footprints", true).visibleWhen(this.groundEffect::get)
		);
		this.skyAtmosphere = this.module.addSetting(new Setting.BooleanSetting("Sky & Mood", true));
		this.radius = this.module.addSetting(new Setting.SliderSetting("Radius", 16f, 8f, 24f, 1f, "b"));
		this.accentColor = this.module.addSetting(
			new Setting.ColorSetting("Weather Tint", 0.58f, 0.16f, 0.96f, 0.88f)
		);
	}

	public static AtmosphereConfig get() {
		AtmosphereConfig inst = INSTANCE;
		if (inst == null) {
			synchronized (AtmosphereConfig.class) {
				inst = INSTANCE;
				if (inst == null) {
					inst = new AtmosphereConfig();
					INSTANCE = inst;
				}
			}
		}
		return inst;
	}

	public boolean isSnow() {
		return this.style.is("Snow");
	}

	/**
	 * Replaces any older Atmosphere module entry in ModuleManager's list in-place while preserving
	 * the user's enabled state, keybind, and favorite flag — zero JVM restart required.
	 */
	public static void syncIntoModules(List<VisualModule> modules) {
		if (modules == null) {
			return;
		}
		AtmosphereConfig cfg = get();
		for (int i = 0; i < modules.size(); i++) {
			if (modules.get(i) == cfg.module) {
				return;
			}
		}
		synchronized (modules) {
			for (int i = 0; i < modules.size(); i++) {
				VisualModule existing = modules.get(i);
				if (existing == cfg.module) {
					return;
				}
				if ("Atmosphere".equals(existing.getName())) {
					cfg.module.setEnabledSilent(existing.isEnabled());
					cfg.module.setKeyCodeSilent(existing.getKeyCode());
					cfg.module.setFavoriteSilent(existing.isFavorite());
					modules.set(i, cfg.module);
					return;
				}
			}
			modules.add(cfg.module);
		}
	}
}
