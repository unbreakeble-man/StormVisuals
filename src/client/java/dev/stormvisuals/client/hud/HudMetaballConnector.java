package dev.stormvisuals.client.hud;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Automatic proximity-based liquid metaball connector for all HUD widgets.
 *
 * <p>Whenever any two HUD elements approach each other (horizontally, vertically, or diagonally),
 * this manager smoothly animates a GPU SDF smooth-union ({@code smin}) bridge between them,
 * forming organic concave fillets that seamlessly connect and disconnect.</p>
 */
public final class HudMetaballConnector {
	private static final HudMetaballConnector INSTANCE = new HudMetaballConnector();

	/** Maximum edge-to-edge distance (in GUI pixels) at which two widgets start connecting. */
	private static final float CONNECT_RANGE = 26.0f;
	/** Maximum SDF smooth-union radius k (controls the curvature of the concave liquid fillet). */
	private static final float MAX_SMOOTH_K = 22.0f;

	public record Node(String key, float x, float y, float w, float h, float radius, float alpha) {
	}

	private final List<Node> prevExtraNodes = new ArrayList<>(4);
	private final List<Node> nextExtraNodes = new ArrayList<>(4);
	private final Map<String, Float> pairAnims = new HashMap<>();

	private HudMetaballConnector() {
	}

	public static HudMetaballConnector get() {
		return INSTANCE;
	}

	/**
	 * Registers a non-HudDragManager HUD element (such as BossBar) for the current frame
	 * so it participates in automatic liquid metaball connections with all other widgets.
	 */
	public void registerExtra(String key, float x, float y, float w, float h, float radius, float alpha) {
		if (alpha <= 0.02f || w <= 1f || h <= 1f) {
			return;
		}
		this.nextExtraNodes.add(new Node(key, x, y, w, h, radius, alpha));
	}

	/**
	 * Advances extra-node double-buffering at the start of a HUD frame.
	 */
	public void beginFrame() {
		this.prevExtraNodes.clear();
		this.prevExtraNodes.addAll(this.nextExtraNodes);
		this.nextExtraNodes.clear();
	}

	/**
	 * Renders smooth liquid metaball bridges behind all HUD widgets based on proximity.
	 */
	public void renderConnections(
		GuiGraphicsExtractor graphics,
		HudDragManager drag,
		GuiTheme theme,
		ThemeManager tm,
		DesignConfig d,
		float dt
	) {
		List<HudDragManager.WidgetState> dragged = drag.getPrevFrameWidgets();
		int total = dragged.size() + this.prevExtraNodes.size();
		if (total < 2) {
			this.pairAnims.clear();
			return;
		}

		HudWidgetSettings settings = HudWidgetSettings.get();
		List<Node> nodes = new ArrayList<>(total);
		for (HudDragManager.WidgetState st : dragged) {
			if (st.width <= 1f || st.height <= 1f || !settings.isConnectAllowed(st.key())) {
				continue;
			}
			float widgetAlpha = HudAnimManager.getWidgetAlpha(st.key());
			if (widgetAlpha <= 0.02f) {
				continue;
			}
			float radius = defaultRadiusFor(st, d);
			nodes.add(new Node(st.key(), st.renderX, st.renderY, st.width, st.height, radius, widgetAlpha));
		}
		for (Node extra : this.prevExtraNodes) {
			if (settings.isConnectAllowed(extra.key)) {
				nodes.add(extra);
			}
		}

		if (nodes.size() < 2) {
			this.pairAnims.clear();
			return;
		}

		Color4 bg = DesignConfig.resolveColor(
			d.bodyColorOverride,
			theme.windowTop(),
			tm.backgroundBlur ? d.hudBlurAlpha : 0.92f
		);

		Set<String> activePairs = new HashSet<>();
		int n = nodes.size();
		for (int i = 0; i < n; i++) {
			Node a = nodes.get(i);
			for (int j = i + 1; j < n; j++) {
				Node b = nodes.get(j);
				String pairKey = a.key.compareTo(b.key) <= 0
					? (a.key + "|" + b.key)
					: (b.key + "|" + a.key);

				float dist = edgeDistance(a, b);
				float target = 0f;
				if (dist < CONNECT_RANGE) {
					float u = Math.clamp(1.0f - (dist / CONNECT_RANGE), 0f, 1f);
					// Smooth Hermite curve for organic snap-in / pull-apart feel
					target = u * u * (3f - 2f * u);
				}

				float prev = this.pairAnims.getOrDefault(pairKey, 0f);
				if (target <= 0.001f && prev <= 0.005f) {
					continue;
				}

				float speed = target > prev ? 12.5f : 14.5f;
				float anim = AnimUtil.damp(prev, target, speed, dt);
				if (anim > 0.005f) {
					this.pairAnims.put(pairKey, anim);
					activePairs.add(pairKey);

					float k = MAX_SMOOTH_K * anim;
					float pairAlpha = Math.min(a.alpha, b.alpha) * Math.clamp(anim * 1.35f, 0f, 1f);
					if (k > 0.35f && pairAlpha > 0.01f) {
						Render2D.metaballBridge(
							graphics,
							a.x, a.y, a.w, a.h, a.radius,
							b.x, b.y, b.w, b.h, b.radius,
							k,
							bg,
							pairAlpha,
							tm.backgroundBlur
						);
					}
				}
			}
		}

		this.pairAnims.keySet().retainAll(activePairs);
	}

	private static float edgeDistance(Node a, Node b) {
		float dx = Math.max(0f, Math.max(a.x - (b.x + b.w), b.x - (a.x + a.w)));
		float dy = Math.max(0f, Math.max(a.y - (b.y + b.h), b.y - (a.y + a.h)));
		return (float) Math.hypot(dx, dy);
	}

	private static float defaultRadiusFor(HudDragManager.WidgetState st, DesignConfig d) {
		if (st.id == HudDragManager.HudWidgetId.WATERMARK) {
			return d.islandBottomRadius;
		}
		return 7.5f;
	}
}
