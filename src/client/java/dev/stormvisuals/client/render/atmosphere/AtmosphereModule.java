package dev.stormvisuals.client.render.atmosphere;

import dev.stormvisuals.client.module.Category;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;

import java.util.List;

/**
 * Self-contained module definition & settings for Atmosphere (rain, puddles, reflections, wall runoff).
 * Kept in its own class so registering it from ModuleManager requires zero schema changes for HotSwap.
 */
public final class AtmosphereModule {
	private static volatile AtmosphereModule INSTANCE;

	public final VisualModule module;
	public final Setting.ModeSetting trigger;
	public final Setting.BooleanSetting rain;
	public final Setting.SliderSetting rainDensity;
	public final Setting.SliderSetting wind;
	public final Setting.BooleanSetting puddles;
	public final Setting.SliderSetting wetness;
	public final Setting.SliderSetting reflections;
	public final Setting.BooleanSetting wallStreams;
	public final Setting.BooleanSetting ripples;
	public final Setting.SliderSetting radius;
	public final Setting.ColorSetting rainColor;

	private AtmosphereModule() {
		this.module = new VisualModule(
			"Atmosphere",
			"Атмосферный дождь, лужи с отражениями и бликами на любых блоках, стекание по стенам",
			Category.WORLD,
			true
		);
		this.trigger = this.module.addSetting(new Setting.ModeSetting("Trigger", "Always", "Always", "In Rain"));
		this.rain = this.module.addSetting(new Setting.BooleanSetting("Rain", true));
		this.rainDensity = this.module.addSetting(
			new Setting.SliderSetting("Rain Density", 1.1f, 0.2f, 2.5f, 0.1f, "x").visibleWhen(this.rain::get)
		);
		this.wind = this.module.addSetting(new Setting.SliderSetting("Wind", 0.35f, 0.0f, 1.0f, 0.05f, ""));
		this.puddles = this.module.addSetting(new Setting.BooleanSetting("Puddles", true));
		this.wetness = this.module.addSetting(
			new Setting.SliderSetting("Wetness", 0.85f, 0.10f, 1.0f, 0.05f, "").visibleWhen(this.puddles::get)
		);
		this.reflections = this.module.addSetting(
			new Setting.SliderSetting("Reflections", 0.82f, 0.0f, 1.0f, 0.05f, "").visibleWhen(this.puddles::get)
		);
		this.wallStreams = this.module.addSetting(
			new Setting.BooleanSetting("Wall Streams", true).visibleWhen(this.puddles::get)
		);
		this.ripples = this.module.addSetting(
			new Setting.BooleanSetting("Ripples", true).visibleWhen(this.puddles::get)
		);
		this.radius = this.module.addSetting(new Setting.SliderSetting("Radius", 16f, 8f, 24f, 1f, "b"));
		this.rainColor = this.module.addSetting(
			new Setting.ColorSetting("Rain Color", 0.58f, 0.18f, 0.96f, 0.82f)
		);
	}

	public static AtmosphereModule get() {
		AtmosphereModule inst = INSTANCE;
		if (inst == null) {
			synchronized (AtmosphereModule.class) {
				inst = INSTANCE;
				if (inst == null) {
					inst = new AtmosphereModule();
					INSTANCE = inst;
				}
			}
		}
		return inst;
	}

	/**
	 * HotSwap-safe registration into ModuleManager's module list without adding fields to ModuleManager.
	 */
	public static void ensureRegistered(List<VisualModule> modules) {
		AtmosphereConfig.syncIntoModules(modules);
	}
}
