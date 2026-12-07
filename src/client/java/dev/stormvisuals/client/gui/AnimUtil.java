package dev.stormvisuals.client.gui;

/**
 * Frame-rate independent smooth animation helpers (60 / 144 / 240+ FPS identical feel).
 */
public final class AnimUtil {
	private AnimUtil() {
	}

	/**
	 * Frame-rate independent exponential damping: smoothly approaches {@code target}
	 * with zero frame-rate dependency or overshoot jitter.
	 */
	public static float damp(float current, float target, float speed, float dt) {
		float diff = target - current;
		if (Math.abs(diff) < 0.0005f) {
			return target;
		}
		float factor = 1.0f - (float) Math.exp(-speed * dt);
		return current + diff * factor;
	}

	public static float easeOutCubic(float t) {
		float inv = 1.0f - Math.clamp(t, 0f, 1f);
		return 1.0f - inv * inv * inv;
	}

	public static float easeOutQuint(float t) {
		float inv = 1.0f - Math.clamp(t, 0f, 1f);
		float inv2 = inv * inv;
		return 1.0f - inv2 * inv2 * inv;
	}
}
