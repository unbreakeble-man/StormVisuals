package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.config.ClientConfig;
import net.minecraft.client.Minecraft;

import java.util.List;

/** Separate from the in-world FPS Lock and the user's video options. */
public final class MenuFrameRate {
	public static final List<Integer> PRESETS = List.of(60, 90, 120, 144, 165, 240);
	private static int limit = 60;

	private MenuFrameRate() {}

	public static int get() {
		return limit;
	}

	public static void restore(int value) {
		limit = PRESETS.contains(value) ? value : 60;
	}

	public static void select(int value) {
		restore(value);
		ClientConfig.markDirty();
	}

	static void apply() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level != null || !mc.isWindowActive() || mc.getWindow().isIconified()) return;
		// runTick sets the menu cap just before extraction and reads it again after drawing.
		// Keep the visible menu smooth even when the mouse has been idle for a minute.
		mc.gameRenderer.gameRenderState().framerateLimit = limit;
	}
}
