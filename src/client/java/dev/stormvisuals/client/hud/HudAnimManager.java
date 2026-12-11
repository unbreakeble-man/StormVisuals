package dev.stormvisuals.client.hud;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.icon.PngIcon;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Centralized, HotSwap-safe animation state manager for all HUD widgets.
 *
 * <p>Provides symmetric entrance and exit animations (fade + subtle scale / slide)
 * for every HUD widget when toggled on/off or when dynamic content appears/disappears,
 * as well as smooth per-row exit animations for list cards (Potions, Cooldowns, Hotkeys).</p>
 */
public final class HudAnimManager {
	private static final float EPSILON = 0.015f;

	private static final Map<String, Float> widgetAnims = new HashMap<>();
	private static final Map<String, Float> widgetAlphas = new HashMap<>();
	private static final Map<String, LinkedHashMap<String, AnimatedCardRow>> cardRows = new HashMap<>();

	private HudAnimManager() {
	}

	/**
	 * Advances a widget's entrance/exit animation toward 1.0 (visible) or 0.0 (hidden).
	 */
	public static float stepWidget(String key, boolean visible, float dt) {
		float prev = widgetAnims.getOrDefault(key, 0f);
		float target = visible ? 1f : 0f;
		float speed = visible ? 12.5f : 14.5f;
		float next = AnimUtil.damp(prev, target, speed, dt);
		if (!visible && next <= EPSILON) {
			next = 0f;
		} else if (visible && next >= 0.998f) {
			next = 1f;
		}
		widgetAnims.put(key, next);
		widgetAlphas.put(key, next);
		return next;
	}

	/**
	 * Records the live alpha of widgets that manage their own fade (e.g. TargetHUD, MusicHUD, cards)
	 * so metaball bridges and global HUD hide transitions stay in sync.
	 */
	public static void setWidgetAlpha(String key, float alpha) {
		float clamped = Math.clamp(alpha, 0f, 1f);
		if (clamped <= EPSILON) {
			widgetAlphas.put(key, 0f);
		} else {
			widgetAlphas.put(key, clamped);
		}
	}

	public static float getWidgetAlpha(String key) {
		if (key == null || key.isEmpty()) {
			return 1f;
		}
		return widgetAlphas.getOrDefault(key, 1f);
	}

	/**
	 * Returns true if any HUD widget is still visible or playing its exit animation.
	 */
	public static boolean hasAnyActiveWidget() {
		for (float a : widgetAlphas.values()) {
			if (a > EPSILON) {
				return true;
			}
		}
		for (float a : widgetAnims.values()) {
			if (a > EPSILON) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Applies a centered scale transform for entrance/exit animations when alpha < 1.
	 * Must be paired with {@link #popScale(GuiGraphicsExtractor, boolean)} in a finally block.
	 */
	public static boolean pushScale(GuiGraphicsExtractor graphics, float cx, float cy, float alpha, float minScale) {
		if (alpha >= 0.995f) {
			return false;
		}
		float s = minScale + (1f - minScale) * Math.clamp(alpha, 0f, 1f);
		graphics.pose().pushMatrix();
		graphics.pose().translate(cx, cy);
		graphics.pose().scale(s, s);
		graphics.pose().translate(-cx, -cy);
		return true;
	}

	public static void popScale(GuiGraphicsExtractor graphics, boolean pushed) {
		if (pushed) {
			graphics.pose().popMatrix();
		}
	}

	public static int withAlpha(int argb, float alpha) {
		int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * alpha), 0, 255);
		return (a << 24) | (argb & 0x00FFFFFF);
	}

	// =========================================================================
	// Per-row entrance + exit state for Pill List Cards (Potions / Cooldowns / Hotkeys)
	// =========================================================================

	public static final class AnimatedCardRow {
		public final String name;
		public String badge;
		public Color4 dotColor;
		public PngIcon icon;
		public ItemStack itemStack;
		public Identifier effectSprite;
		public boolean urgent;
		public float anim;
		public boolean active;

		public AnimatedCardRow(
			String name, String badge, Color4 dotColor,
			PngIcon icon, ItemStack itemStack, Identifier effectSprite, boolean urgent
		) {
			this.name = name;
			this.badge = badge;
			this.dotColor = dotColor;
			this.icon = icon;
			this.itemStack = itemStack;
			this.effectSprite = effectSprite;
			this.urgent = urgent;
			this.anim = 0f;
			this.active = true;
		}
	}

	/**
	 * Updates cached animated rows for a list card.
	 *
	 * <p>When {@code cardActive} is true, incoming rows animate 0 -> 1 while removed rows
	 * stay in place and smoothly animate 1 -> 0 until removed. When {@code cardActive} is false
	 * (the entire card is fading out), existing rows are preserved as a snapshot so the whole
	 * card plays a clean reverse scale + fade exit animation.</p>
	 */
	public static List<AnimatedCardRow> updateCardRows(
		String widgetKey,
		List<AnimatedCardRow> incoming,
		boolean cardActive,
		float dt
	) {
		LinkedHashMap<String, AnimatedCardRow> map = cardRows.computeIfAbsent(widgetKey, k -> new LinkedHashMap<>());

		if (cardActive) {
			for (AnimatedCardRow existing : map.values()) {
				existing.active = false;
			}
			for (AnimatedCardRow inc : incoming) {
				AnimatedCardRow existing = map.get(inc.name);
				if (existing != null) {
					existing.badge = inc.badge;
					existing.dotColor = inc.dotColor;
					existing.icon = inc.icon;
					existing.itemStack = inc.itemStack;
					existing.effectSprite = inc.effectSprite;
					existing.urgent = inc.urgent;
					existing.active = true;
				} else {
					inc.anim = 0f;
					inc.active = true;
					map.put(inc.name, inc);
				}
			}

			Iterator<Map.Entry<String, AnimatedCardRow>> it = map.entrySet().iterator();
			while (it.hasNext()) {
				AnimatedCardRow row = it.next().getValue();
				if (row.active) {
					row.anim = AnimUtil.damp(row.anim, 1f, 12.5f, dt);
				} else {
					row.anim = AnimUtil.damp(row.anim, 0f, 14.5f, dt);
					if (row.anim <= EPSILON) {
						it.remove();
					}
				}
			}
		}

		return new ArrayList<>(map.values());
	}

	public static void clearCardRows(String widgetKey) {
		LinkedHashMap<String, AnimatedCardRow> map = cardRows.get(widgetKey);
		if (map != null) {
			map.clear();
		}
	}
}
