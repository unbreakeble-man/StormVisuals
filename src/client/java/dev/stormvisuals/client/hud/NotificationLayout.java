package dev.stormvisuals.client.hud;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.render.font.MsdfFonts;

/** Only the chat sample shares its background between successive messages. */
final class NotificationLayout {
	private static float previewWidth;

	private NotificationLayout() {}

	static float width(String title, String detail, float min, float max, boolean preview, float dt) {
		float text = MsdfFonts.SEMIBOLD.width(title, 7.5f);
		if (detail != null) text += 6f + MsdfFonts.MEDIUM.width(detail, 6.6f);
		float target = Math.clamp((float) Math.ceil(text + 44f), min, max);
		if (!preview) return target;
		previewWidth = AnimUtil.damp(Math.clamp(previewWidth, min, max), target, 28f, dt);
		return previewWidth;
	}

	static void reset() {
		previewWidth = 0f;
	}
}
