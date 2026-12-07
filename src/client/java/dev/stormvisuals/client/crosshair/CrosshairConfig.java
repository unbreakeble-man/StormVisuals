package dev.stormvisuals.client.crosshair;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Persistent 15x15 pixel-art custom crosshair configuration.
 * Automatically saves to {@code config/stormvisuals_crosshair.json} whenever edited.
 */
public final class CrosshairConfig {
	public static final int GRID_SIZE = 15;
	public static final int CENTER = GRID_SIZE / 2; // 7

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final CrosshairConfig INSTANCE = new CrosshairConfig();

	public enum Symmetry {
		OFF("Off"),
		X("Mirror X"),
		Y("Mirror Y"),
		QUAD("4-Way");

		public final String label;

		Symmetry(String label) {
			this.label = label;
		}
	}

	private final boolean[][] pixels = new boolean[GRID_SIZE][GRID_SIZE];
	private Symmetry symmetry = Symmetry.QUAD;
	private boolean loaded = false;

	private CrosshairConfig() {
		applyPresetInternal("Cross");
	}

	public static CrosshairConfig get() {
		if (!INSTANCE.loaded) {
			INSTANCE.load();
		}
		return INSTANCE;
	}

	public boolean getPixel(int x, int y) {
		if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) {
			return false;
		}
		return this.pixels[y][x];
	}

	public Symmetry getSymmetry() {
		return this.symmetry;
	}

	public void setSymmetry(Symmetry symmetry) {
		this.symmetry = symmetry == null ? Symmetry.OFF : symmetry;
		save();
	}

	public void paint(int x, int y, boolean on) {
		if (x < 0 || x >= GRID_SIZE || y < 0 || y >= GRID_SIZE) {
			return;
		}
		boolean changed = setRaw(x, y, on);
		int mx = GRID_SIZE - 1 - x;
		int my = GRID_SIZE - 1 - y;
		switch (this.symmetry) {
			case X -> changed |= setRaw(mx, y, on);
			case Y -> changed |= setRaw(x, my, on);
			case QUAD -> {
				changed |= setRaw(mx, y, on);
				changed |= setRaw(x, my, on);
				changed |= setRaw(mx, my, on);
			}
			case OFF -> {}
		}
		if (changed) {
			save();
		}
	}

	private boolean setRaw(int x, int y, boolean on) {
		if (this.pixels[y][x] != on) {
			this.pixels[y][x] = on;
			return true;
		}
		return false;
	}

	public void clear() {
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				this.pixels[y][x] = false;
			}
		}
		save();
	}

	public void applyPreset(String preset) {
		applyPresetInternal(preset);
		save();
	}

	private void applyPresetInternal(String preset) {
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				this.pixels[y][x] = false;
			}
		}
		switch (preset) {
			case "Dot" -> this.pixels[CENTER][CENTER] = true;
			case "Cross + Dot" -> {
				this.pixels[CENTER][CENTER] = true;
				for (int d = 2; d <= 5; d++) {
					this.pixels[CENTER][CENTER - d] = true;
					this.pixels[CENTER][CENTER + d] = true;
					this.pixels[CENTER - d][CENTER] = true;
					this.pixels[CENTER + d][CENTER] = true;
				}
			}
			case "Circle" -> {
				for (int y = 0; y < GRID_SIZE; y++) {
					for (int x = 0; x < GRID_SIZE; x++) {
						double dist = Math.hypot(x - CENTER, y - CENTER);
						if (dist >= 3.6 && dist <= 4.6) {
							this.pixels[y][x] = true;
						}
					}
				}
				this.pixels[CENTER][CENTER] = true;
			}
			case "Arrows" -> {
				this.pixels[CENTER][CENTER] = true;
				for (int d = 2; d <= 4; d++) {
					this.pixels[CENTER - d][CENTER - d] = true;
					this.pixels[CENTER - d][CENTER + d] = true;
					this.pixels[CENTER + d][CENTER - d] = true;
					this.pixels[CENTER + d][CENTER + d] = true;
				}
			}
			default -> { // Classic crisp Cross
				for (int d = 2; d <= 5; d++) {
					this.pixels[CENTER][CENTER - d] = true;
					this.pixels[CENTER][CENTER + d] = true;
					this.pixels[CENTER - d][CENTER] = true;
					this.pixels[CENTER + d][CENTER] = true;
				}
			}
		}
	}

	public boolean isEmpty() {
		for (int y = 0; y < GRID_SIZE; y++) {
			for (int x = 0; x < GRID_SIZE; x++) {
				if (this.pixels[y][x]) return false;
			}
		}
		return true;
	}

	private Path configPath() {
		Minecraft mc = Minecraft.getInstance();
		Path base = (mc != null && mc.gameDirectory != null) ? mc.gameDirectory.toPath() : Path.of(".");
		return base.resolve("config").resolve("stormvisuals_crosshair.json");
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
			SavedData data = GSON.fromJson(json, SavedData.class);
			if (data != null && data.rows != null && data.rows.length == GRID_SIZE) {
				for (int y = 0; y < GRID_SIZE; y++) {
					String row = data.rows[y] != null ? data.rows[y] : "";
					for (int x = 0; x < GRID_SIZE; x++) {
						this.pixels[y][x] = x < row.length() && row.charAt(x) == '#';
					}
				}
				if (data.symmetry != null) {
					try {
						this.symmetry = Symmetry.valueOf(data.symmetry);
					} catch (IllegalArgumentException ignored) {
					}
				}
			}
		} catch (Exception ignored) {
		}
	}

	public void save() {
		try {
			Path p = configPath();
			Files.createDirectories(p.getParent());
			SavedData data = new SavedData();
			data.symmetry = this.symmetry.name();
			data.rows = new String[GRID_SIZE];
			for (int y = 0; y < GRID_SIZE; y++) {
				StringBuilder sb = new StringBuilder(GRID_SIZE);
				for (int x = 0; x < GRID_SIZE; x++) {
					sb.append(this.pixels[y][x] ? '#' : '.');
				}
				data.rows[y] = sb.toString();
			}
			Files.writeString(p, GSON.toJson(data), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
		}
	}

	private static final class SavedData {
		String symmetry;
		String[] rows;
	}
}
