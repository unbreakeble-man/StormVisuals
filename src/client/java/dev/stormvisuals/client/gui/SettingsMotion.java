package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.render.Color4;

/** Transient ClickGUI state. Saved theme choices always use the exact target colors. */
final class SettingsMotion {
	private static final float[] selection = new float[CustomAccent.INDEX + 1];
	private static final float[][] hover = {new float[3], new float[2], new float[3], new float[2], new float[6]};
	private static final float[] sliders = new float[3];
	private static GuiTheme from, target, current;
	private static float elapsed, phase, dt;
	static float expansion, customHover;
	static float hue, saturation, value;

	private SettingsMotion() {}

	static GuiTheme step(ThemeManager tm, float delta, boolean firstFrame) {
		dt = delta;
		GuiTheme next = tm.active();
		int active = tm.getActiveIndex();
		if (firstFrame || current == null) {
			current = target = next;
			from = null;
			phase = CustomAccent.expanded ? 1f : 0f;
			customHover = 0f;
			for (float[] row : hover) java.util.Arrays.fill(row, 0f);
			java.util.Arrays.fill(sliders, 0f);
			java.util.Arrays.fill(selection, 0f);
			selection[active] = 1f;
		}
		phase = Math.clamp(phase + (CustomAccent.expanded ? delta / 0.24f : -delta / 0.19f), 0f, 1f);
		expansion = phase * phase * (3f - 2f * phase);
		for (int i = 0; i < selection.length; i++) {
			selection[i] = AnimUtil.damp(selection[i], i == active ? 1f : 0f, 20f, dt);
		}
		if (target != next) {
			from = current;
			target = next;
			elapsed = 0f;
		}
		if (from != null) {
			// Retarget from the last displayed color, including rapid swatch clicks.
			elapsed += delta;
			float duration = from.id().equals(target.id()) ? 0.09f : 0.26f;
			if (elapsed >= duration) {
				current = target;
				from = null;
			} else {
				float t = AnimUtil.easeOutCubic(elapsed / duration);
				current = new GuiTheme(target.id(), target.name(), target.styleTag(),
					mix(from.accent1(), target.accent1(), t), mix(from.accent2(), target.accent2(), t),
					mix(from.accent3(), target.accent3(), t), mix(from.accent4(), target.accent4(), t),
					mix(from.windowTop(), target.windowTop(), t), mix(from.windowBottom(), target.windowBottom(), t),
					mix(from.sidebarBg(), target.sidebarBg(), t), mix(from.cardBg(), target.cardBg(), t),
					mix(from.cardEnabledBg(), target.cardEnabledBg(), t));
			}
		}
		return current;
	}

	private static int mix(int a, int b, float t) {
		return Color4.lerp(Color4.ofArgb(a), Color4.ofArgb(b), t).toArgb();
	}

	static float selected(int index) {
		return selection[index];
	}

	static float hover(int row, int i, boolean over) {
		return hover[row][i] = AnimUtil.damp(hover[row][i], over ? 1f : 0f, 22f, dt);
	}

	static float slider(int i, boolean over) {
		return sliders[i] = AnimUtil.damp(sliders[i], over ? 1f : 0f, 22f, dt);
	}

	static void picker(float h, float s, float v) {
		if (expansion < 0.1f) {
			hue = h;
			saturation = s;
			value = v;
		} else {
			hue = AnimUtil.damp(hue, h, 42f, dt);
			saturation = AnimUtil.damp(saturation, s, 42f, dt);
			value = AnimUtil.damp(value, v, 42f, dt);
		}
	}
}
