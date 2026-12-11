package dev.stormvisuals.client.render.debris;

import dev.stormvisuals.client.module.Category;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

import java.util.List;

/**
 * Модуль для перекраски древних обломков (Ancient Debris) в выбранный цвет.
 */
public final class AncientDebrisModule {
	private static VisualModule module;
	private static Setting.ColorSetting colorSetting;

	private static boolean lastEnabled = false;
	private static int lastArgb = 0;

	private AncientDebrisModule() {
	}

	public static synchronized void ensureRegistered(List<VisualModule> modules) {
		if (module != null) {
			return;
		}
		module = new VisualModule(
			"AncientDebris",
			"Перекрашивает древние обломки в выбранный цвет",
			Category.RENDER,
			false
		);
		colorSetting = module.addSetting(new Setting.ColorSetting("Color", 0.55f, 0.85f, 1.0f, 1.0f));
		modules.add(module);
	}

	public static boolean isEnabled() {
		return module != null && module.isEnabled();
	}

	public static int getColorArgb() {
		// Перекраска выполняется напрямую в атласе текстур (AncientDebrisAtlasUpdater),
		// поэтому для ванильного ModelBlockRendererMixin возвращаем нейтральный белый цвет,
		// чтобы избежать двойного затемнения без Sodium.
		return 0xFFFFFFFF;
	}

	/**
	 * Отслеживает изменение состояния модуля или цвета и обновляет спрайты в атласе.
	 */
	public static void tick(Minecraft mc) {
		if (module == null || colorSetting == null) {
			return;
		}
		boolean enabled = module.isEnabled();
		int argb = colorSetting.getColor().toArgb();
		lastEnabled = enabled;
		lastArgb = argb;
		AncientDebrisAtlasUpdater.tick(mc, enabled, argb);
	}
}
