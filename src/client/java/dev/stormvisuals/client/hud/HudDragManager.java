package dev.stormvisuals.client.hud;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Manages silky, sub-pixel, spring-damped floating drag positions for every HUD widget
 * while {@link ChatScreen} is open.
 *
 * <p>Widgets are stored by stable {@link String} key (HotSwap-safe even when new widgets
 * are added without restarting the JVM) and picked strictly in reverse paint order so
 * overlapping widgets only ever grab the single topmost element.</p>
 */
public final class HudDragManager {
	public enum HudWidgetId {
		WATERMARK,
		ARRAYLIST,
		KEYSTROKES,
		TARGET_HUD,
		MUSIC_HUD,
		COORDS_HUD,
		BPS_HUD,
		POTIONS,
		COOLDOWNS,
		HOTKEYS,
		NOTIFICATIONS
	}

	public static final class WidgetState {
		@Nullable
		public final HudWidgetId id;
		@Nullable
		public final String key;
		public boolean customPosition = false;
		public boolean initialized = false;

		public float targetX, targetY;
		public float renderX, renderY;
		public float width, height;
		public boolean visibleThisFrame = false;

		public float hoverAnim = 0f;
		public float dragAnim = 0f;
		public float selectAnim = 0f;
		/** 1.0 when docked cleanly as a half-island at the top bezel, 0.0 when floating freely. */
		public float topDockAnim = 1f;

		/** Snapshot of render position when a multi-widget group drag starts. */
		public float groupStartX = 0f;
		public float groupStartY = 0f;

		WidgetState(HudWidgetId id) {
			this.id = id;
			this.key = id != null ? id.name() : "";
		}

		WidgetState(String key, @Nullable HudWidgetId id) {
			this.id = id;
			this.key = key;
		}

		public String key() {
			if (this.key != null && !this.key.isEmpty()) {
				return this.key;
			}
			return this.id != null ? this.id.name() : "";
		}

		public boolean contains(double mx, double my) {
			return this.visibleThisFrame
				&& mx >= this.renderX - 2f && mx <= this.renderX + this.width + 2f
				&& my >= Math.max(0f, this.renderY) - 2f && my <= this.renderY + this.height + 2f;
		}

		public boolean intersects(float rx, float ry, float rw, float rh) {
			if (!this.visibleThisFrame) return false;
			float x1 = this.renderX;
			float y1 = Math.max(0f, this.renderY);
			float x2 = this.renderX + this.width;
			float y2 = this.renderY + this.height;
			return x2 >= rx && x1 <= rx + rw && y2 >= ry && y1 <= ry + rh;
		}
	}

	private static final HudDragManager INSTANCE = new HudDragManager();
	private static final float MARQUEE_THRESHOLD = 3.5f;
	private static final float GROUP_BOX_PAD = 4.0f;
	private static final String[] CACHED_GROUP_COUNTS = {
		"0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16"
	};

	/** Legacy enum map retained for HotSwap binary compatibility with pre-existing singleton instances. */
	private Map<HudWidgetId, WidgetState> widgets = new HashMap<>();
	/** Primary HotSwap-safe widget store keyed by stable string ID. */
	private Map<String, WidgetState> widgetsByKey = new LinkedHashMap<>();
	private List<WidgetState> currentFrameOrder = new ArrayList<>(12);
	private List<WidgetState> prevFrameOrder = new ArrayList<>(12);
	private Set<WidgetState> selectedWidgets = new LinkedHashSet<>();
	private Set<WidgetState> marqueeBaseSelection = new LinkedHashSet<>();

	@Nullable
	private WidgetState dragging = null;
	private boolean draggingGroup = false;
	@Nullable
	private WidgetState hoveredTopWidget = null;
	private float grabOffsetX = 0f;
	private float grabOffsetY = 0f;
	private boolean snappedCenterX = false;

	// Group drag state
	private float groupDragStartMouseX = 0f;
	private float groupDragStartMouseY = 0f;
	private float groupInitMinX = 0f;
	private float groupInitMinY = 0f;
	private float groupInitMaxX = 0f;
	private float groupInitMaxY = 0f;

	// Marquee box-selection state
	private boolean marqueeArmed = false;
	private boolean marqueeDragging = false;
	private float marqueeStartX = 0f;
	private float marqueeStartY = 0f;
	private float marqueeCurX = 0f;
	private float marqueeCurY = 0f;
	private float lastMarqueeX = 0f;
	private float lastMarqueeY = 0f;
	private float lastMarqueeW = 0f;
	private float lastMarqueeH = 0f;
	private float marqueeAlpha = 0f;

	// Smooth animated group enclosure state
	private float groupBoxAlpha = 0f;
	private float animGroupX = 0f;
	private float animGroupY = 0f;
	private float animGroupW = 0f;
	private float animGroupH = 0f;
	private boolean animGroupInitialized = false;
	private int lastGroupCount = 0;

	private boolean frameChatOpen = false;
	private float frameGuiW = 960f;
	private float frameGuiH = 540f;
	private double frameMouseX = -9999.0;
	private double frameMouseY = -9999.0;
	private boolean frameLeftDown = false;
	private boolean frameRightDown = false;
	private boolean frameShiftDown = false;
	private boolean prevLeftDown = false;
	private boolean prevRightDown = false;
	private boolean blockDragUntilRelease = false;

	private HudDragManager() {
		for (HudWidgetId id : HudWidgetId.values()) {
			WidgetState ws = new WidgetState(id.name(), id);
			this.widgets.put(id, ws);
			this.widgetsByKey.put(id.name(), ws);
		}
	}

	private Map<String, WidgetState> keyMap() {
		if (this.widgetsByKey == null) {
			this.widgetsByKey = new LinkedHashMap<>();
			if (this.widgets != null) {
				for (Map.Entry<HudWidgetId, WidgetState> e : this.widgets.entrySet()) {
					if (e.getKey() != null && e.getValue() != null) {
						this.widgetsByKey.put(e.getKey().name(), e.getValue());
					}
				}
				this.widgets.remove(null);
			}
		}
		return this.widgetsByKey;
	}

	private List<WidgetState> currentOrder() {
		if (this.currentFrameOrder == null) {
			this.currentFrameOrder = new ArrayList<>(12);
		}
		return this.currentFrameOrder;
	}

	private List<WidgetState> prevOrder() {
		if (this.prevFrameOrder == null) {
			this.prevFrameOrder = new ArrayList<>(12);
		}
		return this.prevFrameOrder;
	}

	private Set<WidgetState> selectedSet() {
		if (this.selectedWidgets == null) {
			this.selectedWidgets = new LinkedHashSet<>();
		}
		return this.selectedWidgets;
	}

	private Set<WidgetState> baseSelectionSet() {
		if (this.marqueeBaseSelection == null) {
			this.marqueeBaseSelection = new LinkedHashSet<>();
		}
		return this.marqueeBaseSelection;
	}

	private List<WidgetState> hitTestOrder() {
		List<WidgetState> cur = currentOrder();
		return cur.isEmpty() ? prevOrder() : cur;
	}

	@Nullable
	private WidgetState findTopmostAt(List<WidgetState> order, double mx, double my) {
		for (int i = order.size() - 1; i >= 0; i--) {
			WidgetState w = order.get(i);
			if (w != null && w.contains(mx, my)) {
				return w;
			}
		}
		return null;
	}

	private boolean isInsideSelectedGroupBox(double mx, double my) {
		Set<WidgetState> sel = selectedSet();
		if (sel.size() < 2) return false;
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		int visibleCount = 0;
		for (WidgetState w : sel) {
			if (w != null && w.visibleThisFrame) {
				minX = Math.min(minX, w.renderX);
				minY = Math.min(minY, Math.max(0f, w.renderY));
				maxX = Math.max(maxX, w.renderX + w.width);
				maxY = Math.max(maxY, w.renderY + w.height);
				visibleCount++;
			}
		}
		if (visibleCount < 2) return false;
		return mx >= minX - GROUP_BOX_PAD && mx <= maxX + GROUP_BOX_PAD
			&& my >= minY - GROUP_BOX_PAD && my <= maxY + GROUP_BOX_PAD;
	}

	private void startGroupDrag(double mx, double my, @Nullable WidgetState anchor) {
		Set<WidgetState> sel = selectedSet();
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		WidgetState first = anchor;
		for (WidgetState w : sel) {
			if (w != null && w.visibleThisFrame) {
				if (first == null) first = w;
				w.groupStartX = w.renderX;
				w.groupStartY = w.renderY;
				w.customPosition = true;
				minX = Math.min(minX, w.renderX);
				minY = Math.min(minY, Math.max(0f, w.renderY));
				maxX = Math.max(maxX, w.renderX + w.width);
				maxY = Math.max(maxY, w.renderY + w.height);
			}
		}
		if (first == null || minX > maxX) return;
		this.dragging = first;
		this.draggingGroup = true;
		this.groupDragStartMouseX = (float) mx;
		this.groupDragStartMouseY = (float) my;
		this.groupInitMinX = minX;
		this.groupInitMinY = minY;
		this.groupInitMaxX = maxX;
		this.groupInitMaxY = maxY;
	}

	private void updateGroupDragPositions(double mx, double my, float guiW, float guiH) {
		float groupW = Math.max(1f, this.groupInitMaxX - this.groupInitMinX);
		float groupH = Math.max(1f, this.groupInitMaxY - this.groupInitMinY);
		float rawMinX = this.groupInitMinX + ((float) mx - this.groupDragStartMouseX);
		float rawMinY = this.groupInitMinY + ((float) my - this.groupDragStartMouseY);

		// Soft magnetic horizontal center snap for the whole selected group
		float centerMinX = (guiW - groupW) * 0.5f;
		if (Math.abs(rawMinX - centerMinX) < 5.0f) {
			rawMinX = centerMinX;
			this.snappedCenterX = true;
		} else {
			this.snappedCenterX = false;
		}

		float clampedMinX = Math.clamp(rawMinX, 2f, Math.max(2f, guiW - groupW - 2f));
		float clampedMinY = Math.clamp(rawMinY, 2f, Math.max(2f, guiH - groupH - 2f));
		float finalDx = clampedMinX - this.groupInitMinX;
		float finalDy = clampedMinY - this.groupInitMinY;

		for (WidgetState w : selectedSet()) {
			if (w != null && w.visibleThisFrame) {
				w.targetX = w.groupStartX + finalDx;
				w.targetY = w.groupStartY + finalDy;
				w.customPosition = true;
			}
		}
	}

	private void armMarquee(double mx, double my, boolean shiftDown) {
		this.marqueeArmed = true;
		this.marqueeDragging = false;
		this.marqueeStartX = (float) mx;
		this.marqueeStartY = (float) my;
		this.marqueeCurX = (float) mx;
		this.marqueeCurY = (float) my;
		Set<WidgetState> base = baseSelectionSet();
		base.clear();
		if (shiftDown) {
			base.addAll(selectedSet());
		}
	}

	private boolean isChatInputArea(double my) {
		return my >= this.frameGuiH - 18f;
	}

	public static HudDragManager get() {
		return INSTANCE;
	}

	/** Returns the list of HUD widgets that were visible on the previous frame (in paint order). */
	public List<WidgetState> getPrevFrameWidgets() {
		return this.prevFrameOrder;
	}

	public WidgetState state(HudWidgetId id) {
		if (id == null) {
			return state("__UNKNOWN__");
		}
		return state(id.name(), id);
	}

	public WidgetState state(String key) {
		return state(key, resolveEnum(key));
	}

	private WidgetState state(String key, @Nullable HudWidgetId id) {
		Map<String, WidgetState> map = keyMap();
		WidgetState existing = map.get(key);
		if (existing != null) {
			return existing;
		}
		WidgetState created = new WidgetState(key, id);
		map.put(key, created);
		return created;
	}

	@Nullable
	private static HudWidgetId resolveEnum(String key) {
		if (key == null || key.isEmpty()) return null;
		for (HudWidgetId id : HudWidgetId.values()) {
			if (id != null && id.name().equals(key)) {
				return id;
			}
		}
		return null;
	}

	public Map<String, WidgetState> allStates() {
		return keyMap();
	}

	public void resetAllPositions() {
		for (WidgetState ws : keyMap().values()) {
			if (ws != null) {
				ws.customPosition = false;
			}
		}
		selectedSet().clear();
		this.dragging = null;
		this.draggingGroup = false;
		this.marqueeArmed = false;
		this.marqueeDragging = false;
		this.snappedCenterX = false;
	}

	public boolean isDragging() {
		return this.dragging != null;
	}

	public boolean isSnappedCenterX() {
		return this.dragging != null && this.snappedCenterX;
	}

	public void beginFrame() {
		Minecraft mc = Minecraft.getInstance();
		float guiW = (mc != null && mc.getWindow() != null) ? mc.getWindow().getGuiScaledWidth() : this.frameGuiW;
		float guiH = (mc != null && mc.getWindow() != null) ? mc.getWindow().getGuiScaledHeight() : this.frameGuiH;
		beginFrame(guiW, guiH, 0.016f);
	}

	public void beginFrame(float guiW, float guiH, float dt) {
		this.frameGuiW = guiW;
		this.frameGuiH = guiH;

		// 1. Snapshot last completed frame's paint order (bottom-to-top) while visibleThisFrame is still valid
		List<WidgetState> cur = currentOrder();
		List<WidgetState> prev = prevOrder();
		prev.clear();
		prev.addAll(cur);

		// 2. Poll mouse & chat state once per frame and resolve strictly the single topmost hovered/grabbed widget
		Minecraft mc = Minecraft.getInstance();
		boolean chatOpen = mc != null && mc.gui.screen() instanceof ChatScreen;
		this.frameChatOpen = chatOpen;

		double mx = -9999.0;
		double my = -9999.0;
		boolean leftDown = false;
		boolean rightDown = false;
		boolean shiftDown = false;
		if (chatOpen && mc.getWindow() != null) {
			mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
			my = mc.mouseHandler.getScaledYPos(mc.getWindow());
			long winHandle = mc.getWindow().handle();
			leftDown = GLFW.glfwGetMouseButton(winHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
			rightDown = GLFW.glfwGetMouseButton(winHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
			shiftDown = GLFW.glfwGetKey(winHandle, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
				|| GLFW.glfwGetKey(winHandle, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
		}
		this.frameMouseX = mx;
		this.frameMouseY = my;
		this.frameLeftDown = leftDown;
		this.frameRightDown = rightDown;
		this.frameShiftDown = shiftDown;

		if (!leftDown) {
			this.blockDragUntilRelease = false;
		}

		if (!chatOpen) {
			if (this.dragging != null) {
				dev.stormvisuals.client.config.ClientConfig.markDirty();
			}
			this.dragging = null;
			this.draggingGroup = false;
			this.hoveredTopWidget = null;
			this.snappedCenterX = false;
			this.marqueeArmed = false;
			this.marqueeDragging = false;
			this.marqueeAlpha = 0f;
			selectedSet().clear();
			baseSelectionSet().clear();
			this.prevLeftDown = false;
			this.prevRightDown = false;
			this.blockDragUntilRelease = false;
		} else {
			Set<WidgetState> sel = selectedSet();
			// Prune hidden/disabled widgets from active selection
			sel.removeIf(w -> w == null || !w.visibleThisFrame);

			if (this.dragging != null && !leftDown) {
				this.dragging = null;
				this.draggingGroup = false;
				this.snappedCenterX = false;
				dev.stormvisuals.client.config.ClientConfig.markDirty();
			}

			// Always scan in reverse paint order so ONLY the single topmost widget under the cursor reacts
			WidgetState top = findTopmostAt(prev, mx, my);
			this.hoveredTopWidget = this.marqueeDragging ? null : top;

			boolean leftJustPressed = leftDown && !this.prevLeftDown;
			boolean rightJustPressed = rightDown && !this.prevRightDown;

			if (leftJustPressed && this.dragging == null && !this.blockDragUntilRelease && !this.marqueeArmed) {
				if (top != null) {
					if (shiftDown) {
						if (!sel.remove(top)) {
							sel.add(top);
						}
					} else if (sel.size() >= 2 && sel.contains(top)) {
						startGroupDrag(mx, my, top);
					} else {
						sel.clear();
						this.dragging = top;
						this.draggingGroup = false;
						this.grabOffsetX = (float) mx - top.renderX;
						this.grabOffsetY = (float) my - top.renderY;
						top.customPosition = true;
					}
				} else if (!shiftDown && isInsideSelectedGroupBox(mx, my)) {
					startGroupDrag(mx, my, null);
				} else if (!isChatInputArea(my)) {
					armMarquee(mx, my, shiftDown);
				}
			} else if (rightJustPressed && !this.marqueeDragging) {
				if (top != null) {
					HudWidgetSettings.get().openFor(top, (float) mx, (float) my, guiW, guiH);
				} else {
					HudWidgetSettings.get().close();
				}
			}

			// Active marquee drag update
			if (this.marqueeArmed) {
				if (leftDown) {
					this.marqueeCurX = Math.clamp((float) mx, 0f, guiW);
					this.marqueeCurY = Math.clamp((float) my, 0f, guiH);
					float dx = Math.abs(this.marqueeCurX - this.marqueeStartX);
					float dy = Math.abs(this.marqueeCurY - this.marqueeStartY);
					if (!this.marqueeDragging && (dx > MARQUEE_THRESHOLD || dy > MARQUEE_THRESHOLD)) {
						this.marqueeDragging = true;
					}
					if (this.marqueeDragging) {
						float rx = Math.min(this.marqueeStartX, this.marqueeCurX);
						float ry = Math.min(this.marqueeStartY, this.marqueeCurY);
						float rw = dx;
						float rh = dy;
						this.lastMarqueeX = rx;
						this.lastMarqueeY = ry;
						this.lastMarqueeW = rw;
						this.lastMarqueeH = rh;

						sel.clear();
						sel.addAll(baseSelectionSet());
						for (WidgetState w : prev) {
							if (w != null && w.intersects(rx, ry, rw, rh)) {
								sel.add(w);
							}
						}
					}
				} else {
					if (!this.marqueeDragging && !shiftDown) {
						sel.clear();
					}
					this.marqueeArmed = false;
					this.marqueeDragging = false;
					baseSelectionSet().clear();
				}
			}

			// Active group drag update (unified delta keeps relative layout intact!)
			if (this.draggingGroup && this.dragging != null && leftDown) {
				updateGroupDragPositions(mx, my, guiW, guiH);
			}

			this.prevLeftDown = leftDown;
			this.prevRightDown = rightDown;
		}

		// 3. Reset per-frame visibility & paint order before widgets draw for the new frame
		cur.clear();
		for (WidgetState w : keyMap().values()) {
			w.visibleThisFrame = false;
		}
	}

	/**
	 * Updates layout defaults, sub-pixel mouse tracking, magnetic snapping,
	 * and silky exponential position damping for a HUD widget each render frame.
	 */
	public WidgetState updateWidget(
		HudWidgetId id,
		float defaultX, float defaultY,
		float width, float height,
		float guiW, float guiH,
		float dt
	) {
		String key = id != null ? id.name() : "__UNKNOWN__";
		return updateWidgetInternal(key, id, defaultX, defaultY, width, height, guiW, guiH, dt);
	}

	public WidgetState updateWidget(
		String key,
		float defaultX, float defaultY,
		float width, float height,
		float guiW, float guiH,
		float dt
	) {
		return updateWidgetInternal(key, resolveEnum(key), defaultX, defaultY, width, height, guiW, guiH, dt);
	}

	private WidgetState updateWidgetInternal(
		String key,
		@Nullable HudWidgetId id,
		float defaultX, float defaultY,
		float width, float height,
		float guiW, float guiH,
		float dt
	) {
		WidgetState w = state(key, id);
		w.width = width;
		w.height = height;
		w.visibleThisFrame = true;

		// Record exact paint order (bottom -> top) so hit-testing always picks the topmost widget
		List<WidgetState> cur = currentOrder();
		cur.remove(w);
		cur.add(w);

		if (!w.initialized) {
			w.targetX = defaultX;
			w.targetY = defaultY;
			w.renderX = defaultX;
			w.renderY = defaultY;
			w.initialized = true;
		} else if (!w.customPosition && this.dragging != w) {
			// Keep default-positioned elements smoothly aligned (e.g. Watermark centered as width changes!)
			w.targetX = defaultX;
			w.targetY = defaultY;
		}

		boolean isWatermark = "WATERMARK".equals(key);
		boolean isNotifications = "NOTIFICATIONS".equals(key);
		boolean inSelectedGroup = this.frameChatOpen && selectedSet().contains(w);
		boolean groupDragged = this.draggingGroup && inSelectedGroup;

		if (groupDragged) {
			// Group target positions are already computed as a unified clamped block in beginFrame()
			w.customPosition = true;
		} else if (this.dragging == w) {
			if (!this.frameChatOpen || !this.frameLeftDown) {
				this.dragging = null;
				this.draggingGroup = false;
				this.snappedCenterX = false;
				dev.stormvisuals.client.config.ClientConfig.markDirty();
			} else {
				float rawX = (float) this.frameMouseX - this.grabOffsetX;
				float rawY = (float) this.frameMouseY - this.grabOffsetY;

				// Soft magnetic horizontal center snap (within 5px of screen center)
				float centerX = (guiW - width) * 0.5f;
				if (Math.abs(rawX - centerX) < 5.0f) {
					rawX = centerX;
					this.snappedCenterX = true;
				} else {
					this.snappedCenterX = false;
				}

				// Soft magnetic top-bezel dock snap for Watermark half-island
				if (isWatermark && rawY < 6.0f) {
					rawY = -1.5f;
				}

				w.targetX = Math.clamp(rawX, 2f, Math.max(2f, guiW - width - 2f));
				w.targetY = rawY;
				w.customPosition = true;
			}
		} else {
			// Keep custom-placed widgets safely inside window if resized
			w.targetX = Math.clamp(w.targetX, 2f, Math.max(2f, guiW - width - 2f));
		}

		float minY = isWatermark ? -1.5f : 2f;
		float targetY = groupDragged
			? w.targetY
			: Math.clamp(w.targetY, minY, Math.max(minY, guiH - height - 2f));
		// A growing notification stack can shift into view without moving its saved position.
		if (!isNotifications || this.dragging == w || groupDragged) {
			w.targetY = targetY;
		}

		// Silky fluid floating inertia! (Never snaps rigidly pixel-by-pixel!)
		boolean activeDrag = (this.dragging == w) || groupDragged;
		float followSpeed = activeDrag ? 14.5f : 11.0f;
		w.renderX = AnimUtil.damp(w.renderX, w.targetX, followSpeed, dt);
		w.renderY = AnimUtil.damp(w.renderY, targetY, followSpeed, dt);

		boolean hovered = this.frameChatOpen
			&& (activeDrag || (this.dragging == null && (this.hoveredTopWidget == w || inSelectedGroup)));
		w.hoverAnim = AnimUtil.damp(w.hoverAnim, hovered ? 1f : 0f, 12f, dt);
		w.dragAnim = AnimUtil.damp(w.dragAnim, activeDrag ? 1f : 0f, 13f, dt);
		w.selectAnim = AnimUtil.damp(w.selectAnim, inSelectedGroup ? 1f : 0f, 8.0f, dt);

		boolean dockedTop = isWatermark && w.targetY <= 2.5f;
		w.topDockAnim = AnimUtil.damp(w.topDockAnim, dockedTop ? 1f : 0f, 12f, dt);

		return w;
	}

	/**
	 * Renders marquee box-selection rectangle, soft white per-widget tint inside each selected rect,
	 * and smoothly animated white group enclosure while {@link ChatScreen} is open. Zero per-frame allocations.
	 */
	public void renderSelectionOverlay(GuiGraphicsExtractor graphics, GuiTheme theme, float guiW, float guiH, float dt) {
		this.marqueeAlpha = AnimUtil.damp(this.marqueeAlpha, (this.frameChatOpen && this.marqueeDragging) ? 1f : 0f, 11.5f, dt);

		// 1. Soft white highlight tint directly inside each selected widget's rect (no per-element border)
		float grpMinX = Float.MAX_VALUE;
		float grpMinY = Float.MAX_VALUE;
		float grpMaxX = -Float.MAX_VALUE;
		float grpMaxY = -Float.MAX_VALUE;
		int selectedVisible = 0;

		Set<WidgetState> sel = selectedSet();
		for (WidgetState w : currentOrder()) {
			if (w == null || !w.visibleThisFrame) continue;
			boolean isSel = this.frameChatOpen && sel.contains(w);
			if (isSel) {
				grpMinX = Math.min(grpMinX, w.renderX);
				grpMinY = Math.min(grpMinY, Math.max(0f, w.renderY));
				grpMaxX = Math.max(grpMaxX, w.renderX + w.width);
				grpMaxY = Math.max(grpMaxY, w.renderY + w.height);
				selectedVisible++;
			}
			if (w.selectAnim > 0.01f) {
				float t = w.selectAnim;
				float ease = t * t * (3f - 2f * t);
				float rx = w.renderX;
				float ry = Math.max(0f, w.renderY);
				float rw = w.width;
				float rh = w.height;
				float r = Math.min(7.5f, Math.min(rw, rh) * 0.44f);
				Render2D.rect(rx, ry, rw, rh)
					.radius(r)
					.color(Color4.WHITE.withAlpha(0.115f * ease))
					.draw(graphics);
			}
		}

		// 2. Smoothly animated white group bounding box when 2+ HUD elements are selected
		boolean showGroupBox = this.frameChatOpen && selectedVisible >= 2 && !this.marqueeDragging;
		this.groupBoxAlpha = AnimUtil.damp(this.groupBoxAlpha, showGroupBox ? 1f : 0f, 9.0f, dt);

		if (showGroupBox) {
			float targetGX = grpMinX - GROUP_BOX_PAD;
			float targetGY = Math.max(1f, grpMinY - GROUP_BOX_PAD);
			float targetGW = (grpMaxX - grpMinX) + GROUP_BOX_PAD * 2f;
			float targetGH = (grpMaxY - grpMinY) + GROUP_BOX_PAD * 2f;
			if (!this.animGroupInitialized || this.groupBoxAlpha < 0.02f) {
				this.animGroupX = targetGX;
				this.animGroupY = targetGY;
				this.animGroupW = targetGW;
				this.animGroupH = targetGH;
				this.animGroupInitialized = true;
			} else {
				float boxSpeed = this.draggingGroup ? 16.5f : 12.5f;
				this.animGroupX = AnimUtil.damp(this.animGroupX, targetGX, boxSpeed, dt);
				this.animGroupY = AnimUtil.damp(this.animGroupY, targetGY, boxSpeed, dt);
				this.animGroupW = AnimUtil.damp(this.animGroupW, targetGW, boxSpeed, dt);
				this.animGroupH = AnimUtil.damp(this.animGroupH, targetGH, boxSpeed, dt);
			}
			this.lastGroupCount = selectedVisible;
		} else if (this.groupBoxAlpha < 0.01f) {
			this.animGroupInitialized = false;
		}

		if (this.groupBoxAlpha > 0.01f && this.animGroupW > 2f && this.animGroupH > 2f) {
			float g = this.groupBoxAlpha;
			float gEase = g * g * (3f - 2f * g);
			float gx = this.animGroupX;
			float gy = this.animGroupY;
			float gw = this.animGroupW;
			float gh = this.animGroupH;

			Render2D.rect(gx, gy, gw, gh)
				.radius(7f)
				.color(Color4.WHITE.withAlpha((this.draggingGroup ? 0.065f : 0.038f) * gEase))
				.border(0.85f, Color4.WHITE.withAlpha((this.draggingGroup ? 0.42f : 0.24f) * gEase))
				.draw(graphics);

			if (this.lastGroupCount >= 2) {
				String label = this.lastGroupCount < CACHED_GROUP_COUNTS.length
					? CACHED_GROUP_COUNTS[this.lastGroupCount]
					: Integer.toString(this.lastGroupCount);
				float fontSize = 6.2f;
				float tw = MsdfFonts.SEMIBOLD.width(label, fontSize);
				float bw = Math.max(11f, tw + 6f);
				float bh = 10.5f;
				float bx = gx;
				float by = gy >= bh + 3f ? gy - bh - 2f : gy + gh + 2f;
				Render2D.rect(bx, by, bw, bh)
					.radius(4f)
					.color(Color4.WHITE.withAlpha(0.88f * gEase))
					.draw(graphics);
				int textArgb = ((Math.clamp(Math.round(gEase * 255f), 0, 255)) << 24) | 0x0E1117;
				MsdfFonts.SEMIBOLD.draw(
					graphics, label,
					bx + (bw - tw) * 0.5f,
					by + (bh - MsdfFonts.SEMIBOLD.capHeight(fontSize)) * 0.5f,
					fontSize, textArgb
				);
			}
		}

		// 3. Active white drag-marquee selection rectangle
		if (this.marqueeAlpha > 0.01f && this.lastMarqueeW > 1f && this.lastMarqueeH > 1f) {
			float m = this.marqueeAlpha;
			float mEase = m * m * (3f - 2f * m);
			Render2D.rect(this.lastMarqueeX, this.lastMarqueeY, this.lastMarqueeW, this.lastMarqueeH)
				.radius(5f)
				.color(Color4.WHITE.withAlpha(0.08f * mEase))
				.border(0.9f, Color4.WHITE.withAlpha(0.55f * mEase))
				.draw(graphics);
		}
	}

	/**
	 * Handles LMB drag start, marquee box-selection arming, or RMB reset-to-default when clicking inside {@link ChatScreen}.
	 * Always targets strictly the single topmost widget in reverse render order.
	 *
	 * @return {@code true} if a HUD element consumed the click.
	 */
	public boolean onChatMouseClicked(double mx, double my, int button) {
		WidgetState top = findTopmostAt(hitTestOrder(), mx, my);
		Set<WidgetState> sel = selectedSet();

		Minecraft mc = Minecraft.getInstance();
		boolean shiftDown = false;
		if (mc != null && mc.getWindow() != null) {
			long h = mc.getWindow().handle();
			shiftDown = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
				|| GLFW.glfwGetKey(h, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
		}

		// Only route inner clicks to MusicHUD controls when MusicHUD itself is the topmost widget and not part of a multi-selection drag
		if (HudWidgetSettings.get().handleClick(mx, my, button)) {
			if (button == 0) {
				this.blockDragUntilRelease = true;
				this.prevLeftDown = true;
			}
			if (button == 1) {
				this.prevRightDown = true;
			}
			return true;
		}

		if ((top == null || "MUSIC_HUD".equals(top.key())) && !(sel.size() >= 2 && top != null && sel.contains(top))) {
			if (dev.stormvisuals.client.media.MusicHudRenderer.handleClick(mx, my, button)) {
				this.blockDragUntilRelease = true;
				this.prevLeftDown = true;
				return true;
			}
		}

		if (top != null) {
			if (button == 0) {
				if (shiftDown) {
					if (!sel.remove(top)) {
						sel.add(top);
					}
					this.prevLeftDown = true;
					return true;
				}
				if (sel.size() >= 2 && sel.contains(top)) {
					startGroupDrag(mx, my, top);
					this.prevLeftDown = true;
					return true;
				}
				sel.clear();
				this.dragging = top;
				this.draggingGroup = false;
				this.grabOffsetX = (float) mx - top.renderX;
				this.grabOffsetY = (float) my - top.renderY;
				top.customPosition = true;
				this.prevLeftDown = true;
				return true;
			}
			if (button == 1) {
				var win = Minecraft.getInstance().getWindow();
				float gw = win != null ? win.getGuiScaledWidth() : 640f;
				float gh = win != null ? win.getGuiScaledHeight() : 360f;
				HudWidgetSettings.get().openFor(top, (float) mx, (float) my, gw, gh);
				this.prevRightDown = true;
				return true;
			}
		} else {
			// Clicking inside an already-selected multi-widget group box drags/resets the whole group!
			if (button == 0 && !shiftDown && isInsideSelectedGroupBox(mx, my)) {
				startGroupDrag(mx, my, null);
				this.prevLeftDown = true;
				return true;
			}
			if (button == 1 && isInsideSelectedGroupBox(mx, my)) {
				for (WidgetState w : sel) {
					w.customPosition = false;
				}
				sel.clear();
				this.dragging = null;
				this.draggingGroup = false;
				this.snappedCenterX = false;
				this.prevRightDown = true;
				dev.stormvisuals.client.config.ClientConfig.markDirty();
				return true;
			}
			// Clicking on empty space (above chat input box) arms marquee box-selection while keeping chat clicks working!
			if (button == 0 && !isChatInputArea(my)) {
				armMarquee(mx, my, shiftDown);
				this.prevLeftDown = true;
				return false;
			}
		}
		return false;
	}

	public void releaseDrag() {
		if (this.dragging != null) {
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}
		this.dragging = null;
		this.draggingGroup = false;
		this.marqueeArmed = false;
		this.marqueeDragging = false;
		this.snappedCenterX = false;
		this.blockDragUntilRelease = false;
		selectedSet().clear();
		baseSelectionSet().clear();
	}
}
