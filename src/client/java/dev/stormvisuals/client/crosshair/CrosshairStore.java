package dev.stormvisuals.client.crosshair;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.stormvisuals.client.render.Color4;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Extended custom crosshair state: per-pixel RGB colors, editor tools, undo/redo history,
 * presets, and rich appearance + Minecraft attack-cooldown dynamics settings.
 * <p>
 * Syncs the 15x15 pixel mask with {@link CrosshairConfig} while persisting colors and extra
 * settings in {@code config/stormvisuals_crosshair_pro.json}.
 */
public final class CrosshairStore {
	public static final int GRID_SIZE = CrosshairConfig.GRID_SIZE;
	public static final int CENTER = CrosshairConfig.CENTER;
	private static final int MAX_HISTORY = 32;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final CrosshairStore INSTANCE = new CrosshairStore();

	public enum Tool {
		BRUSH("Кисть"),
		RECOLOR("Краска"),
		FILL("Заливка"),
		EYEDROPPER("Пипетка");

		public final String label;

		Tool(String label) {
			this.label = label;
		}
	}

	public enum CooldownStyle {
		OFF("Выкл"),
		BAR("Полоса"),
		ARC("Кольцо");

		public final String label;

		CooldownStyle(String label) {
			this.label = label;
		}
	}

	/** 0 = inherit global module crosshair color; otherwise 0xFFRRGGBB custom pixel color. */
	private final int[][] pixelColors = new int[GRID_SIZE][GRID_SIZE];
	private boolean loaded = false;

	// ---- Editor brush state ----
	public Tool activeTool = Tool.BRUSH;
	public boolean useGlobalBrush = false;
	public float brushHue = 0.0f;
	public float brushSat = 0.0f;
	public float brushVal = 1.0f;

	// ---- Dynamics settings (Minecraft attack cooldown / crit charge) ----
	public float dynamicSpeed = 16.0f;      // 4..30
	public boolean lockCenter = true;       // keep center pixel fixed during hit spread
	public boolean critPulse = true;        // subtle flash/pulse when crit is ready
	public CooldownStyle cooldownStyle = CooldownStyle.OFF;

	// ---- Appearance & behavior settings ----
	public float pixelGap = 0.0f;           // 0.0..1.5 px extra gap between pixels
	public float pixelRound = 0.0f;         // 0.0..1.0 corner rounding ratio
	public float opacity = 1.0f;            // 0.2..1.0 master opacity multiplier
	public float outlineThickness = 0.75f;  // 0.4..1.8 px
	public boolean glowEnabled = false;     // soft neon glow around pixels
	public boolean targetHighlight = true;  // tint when aiming at a LivingEntity
	public boolean hideInF5 = true;         // hide crosshair in third-person view

	// ---- Undo / Redo ----
	private final Deque<Snapshot> undoStack = new ArrayDeque<>();
	private final Deque<Snapshot> redoStack = new ArrayDeque<>();

	private CrosshairStore() {
	}

	public static CrosshairStore get() {
		if (!INSTANCE.loaded) {
			INSTANCE.load();
		}
		return INSTANCE;
	}

	public int getBrushArgb() {
		if (this.useGlobalBrush) {
			return 0;
		}
		return Color4.hsb(this.brushHue, this.brushSat, this.brushVal, 1.0f).toArgb() | 0xFF000000;
	}

	public void setBrushFromArgb(int argb) {
		if (argb == 0) {
			this.useGlobalBrush = true;
			return;
		}
		this.useGlobalBrush = false;
		float r = ((argb >>> 16) & 0xFF) / 255.0f;
		float g = ((argb >>> 8) & 0xFF) / 255.0f;
		float b = (argb & 0xFF) / 255.0f;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		float h = 0f;
		if (delta > 0.0001f) {
			if (max == r) {
				h = ((g - b) / delta) % 6f;
			} else if (max == g) {
				h = (b - r) / delta + 2f;
			} else {
				h = (r - g) / delta + 4f;
			}
			h /= 6f;
			if (h < 0f) h += 1f;
		}
		float s = max <= 0.0001f ? 0f : delta / max;
		this.brushHue = Math.clamp(h, 0f, 1f);
		this.brushSat = Math.clamp(s, 0f, 1f);
		this.brushVal = Math.clamp(max, 0f, 1f);
	}

	public int getPixelColor(int x, int y) {
		if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) {
			return 0;
		}
		return this.pixelColors[y][x];
	}

	public boolean canUndo() {
		return !this.undoStack.isEmpty();
	}

	public boolean canRedo() {
		return !this.redoStack.isEmpty();
	}

	public void pushUndoSnapshot() {
		CrosshairConfig cfg = CrosshairConfig.get();
		Snapshot snap = capture(cfg);
		if (!this.undoStack.isEmpty() && this.undoStack.peek().equalsSnapshot(snap)) {
			return;
		}
		this.undoStack.push(snap);
		while (this.undoStack.size() > MAX_HISTORY) {
			this.undoStack.removeLast();
		}
		this.redoStack.clear();
	}

	public void undo() {
		if (this.undoStack.isEmpty()) return;
		CrosshairConfig cfg = CrosshairConfig.get();
		this.redoStack.push(capture(cfg));
		applySnapshot(cfg, this.undoStack.pop());
	}

	public void redo() {
		if (this.redoStack.isEmpty()) return;
		CrosshairConfig cfg = CrosshairConfig.get();
		this.undoStack.push(capture(cfg));
		applySnapshot(cfg, this.redoStack.pop());
	}

	private Snapshot capture(CrosshairConfig cfg) {
		boolean[][] mask = new boolean[GRID_SIZE][GRID_SIZE];
		int[][] cols = new int[GRID_SIZE][GRID_SIZE];
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				mask[y][x] = cfg.getPixel(x, y);
				cols[y][x] = this.pixelColors[y][x];
			}
		}
		return new Snapshot(mask, cols);
	}

	private void applySnapshot(CrosshairConfig cfg, Snapshot snap) {
		CrosshairConfig.Symmetry prevSym = cfg.getSymmetry();
		cfg.setSymmetry(CrosshairConfig.Symmetry.OFF);
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				cfg.paint(x, y, snap.mask[y][x]);
				this.pixelColors[y][x] = snap.colors[y][x];
			}
		}
		cfg.setSymmetry(prevSym);
		save();
	}

	/**
	 * Paints or erases at (x, y) using the active symmetry and brush color.
	 */
	public void paintWithColor(int x, int y, boolean on) {
		if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) return;
		CrosshairConfig cfg = CrosshairConfig.get();
		int brush = on ? getBrushArgb() : 0;
		cfg.paint(x, y, on);
		applyColorSymmetry(x, y, brush, cfg.getSymmetry());
		save();
	}

	/**
	 * Changes color only on already lit pixels (respecting symmetry).
	 */
	public void recolorAt(int x, int y) {
		if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) return;
		CrosshairConfig cfg = CrosshairConfig.get();
		int brush = getBrushArgb();
		boolean changed = false;
		changed |= recolorSingle(cfg, x, y, brush);
		int mx = GRID_SIZE - 1 - x;
		int my = GRID_SIZE - 1 - y;
		switch (cfg.getSymmetry()) {
			case X -> changed |= recolorSingle(cfg, mx, y, brush);
			case Y -> changed |= recolorSingle(cfg, x, my, brush);
			case QUAD -> {
				changed |= recolorSingle(cfg, mx, y, brush);
				changed |= recolorSingle(cfg, x, my, brush);
				changed |= recolorSingle(cfg, mx, my, brush);
			}
			case OFF -> {}
		}
		if (changed) {
			save();
		}
	}

	private boolean recolorSingle(CrosshairConfig cfg, int x, int y, int argb) {
		if (cfg.getPixel(x, y) && this.pixelColors[y][x] != argb) {
			this.pixelColors[y][x] = argb;
			return true;
		}
		return false;
	}

	/**
	 * Flood-fills contiguous region of matching lit state & color with the current brush color.
	 */
	public void floodFill(int startX, int startY, boolean erase) {
		if (startX < 0 || startX >= GRID_SIZE || startY < 0 || startY >= GRID_SIZE) return;
		CrosshairConfig cfg = CrosshairConfig.get();
		boolean targetLit = cfg.getPixel(startX, startY);
		int targetColor = this.pixelColors[startY][startX];
		boolean newLit = !erase;
		int newColor = newLit ? getBrushArgb() : 0;
		if (targetLit == newLit && (!newLit || targetColor == newColor)) {
			return;
		}

		boolean[][] visited = new boolean[GRID_SIZE][GRID_SIZE];
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		queue.add(new int[]{startX, startY});
		visited[startY][startX] = true;

		CrosshairConfig.Symmetry sym = cfg.getSymmetry();
		while (!queue.isEmpty()) {
			int[] cur = queue.poll();
			int cx = cur[0];
			int cy = cur[1];
			cfg.paint(cx, cy, newLit);
			applyColorSymmetry(cx, cy, newColor, sym);

			int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
			for (int[] d : dirs) {
				int nx = cx + d[0];
				int ny = cy + d[1];
				if (nx >= 0 && nx < GRID_SIZE && ny >= 0 && ny < GRID_SIZE && !visited[ny][nx]) {
					if (cfg.getPixel(nx, ny) == targetLit && (!targetLit || this.pixelColors[ny][nx] == targetColor)) {
						visited[ny][nx] = true;
						queue.add(new int[]{nx, ny});
					}
				}
			}
		}
		save();
	}

	/**
	 * Rotates the entire 15x15 pixel art (and its colors) 90 degrees clockwise.
	 */
	public void rotate90() {
		pushUndoSnapshot();
		CrosshairConfig cfg = CrosshairConfig.get();
		boolean[][] newMask = new boolean[GRID_SIZE][GRID_SIZE];
		int[][] newColors = new int[GRID_SIZE][GRID_SIZE];
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				int nx = GRID_SIZE - 1 - y;
				int ny = x;
				newMask[ny][nx] = cfg.getPixel(x, y);
				newColors[ny][nx] = this.pixelColors[y][x];
			}
		}
		applySnapshot(cfg, new Snapshot(newMask, newColors));
	}

	public void clearAll() {
		pushUndoSnapshot();
		CrosshairConfig.get().clear();
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				this.pixelColors[y][x] = 0;
			}
		}
		save();
	}

	public void resetColorsToGlobal() {
		pushUndoSnapshot();
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				this.pixelColors[y][x] = 0;
			}
		}
		save();
	}

	public void applyPreset(String preset) {
		pushUndoSnapshot();
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				this.pixelColors[y][x] = 0;
			}
		}
		CrosshairConfig cfg = CrosshairConfig.get();
		switch (preset) {
			case "Brackets" -> {
				CrosshairConfig.Symmetry prev = cfg.getSymmetry();
				cfg.clear();
				cfg.setSymmetry(CrosshairConfig.Symmetry.OFF);
				cfg.paint(CENTER, CENTER, true);
				for (int dy = -3; dy <= 3; dy++) {
					cfg.paint(CENTER - 4, CENTER + dy, true);
					cfg.paint(CENTER + 4, CENTER + dy, true);
				}
				cfg.paint(CENTER - 3, CENTER - 3, true);
				cfg.paint(CENTER - 3, CENTER + 3, true);
				cfg.paint(CENTER + 3, CENTER - 3, true);
				cfg.paint(CENTER + 3, CENTER + 3, true);
				cfg.setSymmetry(prev);
			}
			case "RGB" -> {
				CrosshairConfig.Symmetry prev = cfg.getSymmetry();
				cfg.clear();
				cfg.setSymmetry(CrosshairConfig.Symmetry.OFF);
				cfg.paint(CENTER, CENTER, true);
				this.pixelColors[CENTER][CENTER] = 0xFFFF3B5C; // Crimson center dot
				for (int d = 2; d <= 5; d++) {
					cfg.paint(CENTER, CENTER - d, true);
					cfg.paint(CENTER, CENTER + d, true);
					cfg.paint(CENTER - d, CENTER, true);
					cfg.paint(CENTER + d, CENTER, true);
					int armCol = d == 2 ? 0xFFFFFFFF : (d <= 4 ? 0xFF38BDF8 : 0xFF818CF8);
					this.pixelColors[CENTER - d][CENTER] = armCol;
					this.pixelColors[CENTER + d][CENTER] = armCol;
					this.pixelColors[CENTER][CENTER - d] = armCol;
					this.pixelColors[CENTER][CENTER + d] = armCol;
				}
				cfg.setSymmetry(prev);
			}
			case "X" -> {
				CrosshairConfig.Symmetry prev = cfg.getSymmetry();
				cfg.clear();
				cfg.setSymmetry(CrosshairConfig.Symmetry.OFF);
				for (int d = 2; d <= 5; d++) {
					cfg.paint(CENTER - d, CENTER - d, true);
					cfg.paint(CENTER + d, CENTER - d, true);
					cfg.paint(CENTER - d, CENTER + d, true);
					cfg.paint(CENTER + d, CENTER + d, true);
				}
				cfg.setSymmetry(prev);
			}
			default -> cfg.applyPreset(preset);
		}
		save();
	}

	private void applyColorSymmetry(int x, int y, int argb, CrosshairConfig.Symmetry sym) {
		this.pixelColors[y][x] = argb;
		int mx = GRID_SIZE - 1 - x;
		int my = GRID_SIZE - 1 - y;
		switch (sym) {
			case X -> this.pixelColors[y][mx] = argb;
			case Y -> this.pixelColors[my][x] = argb;
			case QUAD -> {
				this.pixelColors[y][mx] = argb;
				this.pixelColors[my][x] = argb;
				this.pixelColors[my][mx] = argb;
			}
			case OFF -> {}
		}
	}

	private Path configPath() {
		Minecraft mc = Minecraft.getInstance();
		Path base = (mc != null && mc.gameDirectory != null) ? mc.gameDirectory.toPath() : Path.of(".");
		return base.resolve("config").resolve("stormvisuals_crosshair_pro.json");
	}

	public void load() {
		this.loaded = true;
		try {
			Path p = configPath();
			if (!Files.exists(p)) {
				save();
				return;
			}
			String json = Files.readString(p, StandardCharsets.UTF_8);
			SavedProData data = GSON.fromJson(json, SavedProData.class);
			if (data != null) {
				if (data.pixelColors != null && data.pixelColors.length == GRID_SIZE) {
					for (int y = 0; y < GRID_SIZE; y++) {
						if (data.pixelColors[y] != null && data.pixelColors[y].length == GRID_SIZE) {
							System.arraycopy(data.pixelColors[y], 0, this.pixelColors[y], 0, GRID_SIZE);
						}
					}
				}
				this.dynamicSpeed = Math.clamp(data.dynamicSpeed > 0f ? data.dynamicSpeed : 16.0f, 4.0f, 30.0f);
				this.lockCenter = data.lockCenter;
				this.critPulse = data.critPulse;
				if (data.cooldownStyle != null) {
					try {
						this.cooldownStyle = CooldownStyle.valueOf(data.cooldownStyle);
					} catch (IllegalArgumentException ignored) {
					}
				}
				this.pixelGap = Math.clamp(data.pixelGap, 0.0f, 1.5f);
				this.pixelRound = Math.clamp(data.pixelRound, 0.0f, 1.0f);
				this.opacity = Math.clamp(data.opacity > 0.05f ? data.opacity : 1.0f, 0.2f, 1.0f);
				this.outlineThickness = Math.clamp(data.outlineThickness > 0.1f ? data.outlineThickness : 0.75f, 0.4f, 1.8f);
				this.glowEnabled = data.glowEnabled;
				this.targetHighlight = data.targetHighlight;
				this.hideInF5 = data.hideInF5;
			}
		} catch (Exception ignored) {
		}
	}

	public void save() {
		try {
			Path p = configPath();
			Files.createDirectories(p.getParent());
			SavedProData data = new SavedProData();
			data.pixelColors = new int[GRID_SIZE][GRID_SIZE];
			for (int y = 0; y < GRID_SIZE; y++) {
				System.arraycopy(this.pixelColors[y], 0, data.pixelColors[y], 0, GRID_SIZE);
			}
			data.dynamicSpeed = this.dynamicSpeed;
			data.lockCenter = this.lockCenter;
			data.critPulse = this.critPulse;
			data.cooldownStyle = this.cooldownStyle.name();
			data.pixelGap = this.pixelGap;
			data.pixelRound = this.pixelRound;
			data.opacity = this.opacity;
			data.outlineThickness = this.outlineThickness;
			data.glowEnabled = this.glowEnabled;
			data.targetHighlight = this.targetHighlight;
			data.hideInF5 = this.hideInF5;
			Files.writeString(p, GSON.toJson(data), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
		}
	}

	private record Snapshot(boolean[][] mask, int[][] colors) {
		boolean equalsSnapshot(Snapshot other) {
			for (int y = 0; y < GRID_SIZE; y++) {
				for (int x = 0; x < GRID_SIZE; x++) {
					if (this.mask[y][x] != other.mask[y][x] || this.colors[y][x] != other.colors[y][x]) {
						return false;
					}
				}
			}
			return true;
		}
	}

	private static final class SavedProData {
		int[][] pixelColors;
		float dynamicSpeed = 16.0f;
		boolean lockCenter = true;
		boolean critPulse = true;
		String cooldownStyle = CooldownStyle.OFF.name();
		float pixelGap = 0.0f;
		float pixelRound = 0.0f;
		float opacity = 1.0f;
		float outlineThickness = 0.75f;
		boolean glowEnabled = false;
		boolean targetHighlight = true;
		boolean hideInF5 = true;
	}
}
