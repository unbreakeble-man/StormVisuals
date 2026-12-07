package dev.stormvisuals.client.showcase;

import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.GradientMode;

import java.util.Random;

/**
 * Persistent mutable state for the interactive StormVisuals Rect Studio & HUD Showcase.
 */
public final class ShowcaseState {
	private static final ShowcaseState INSTANCE = new ShowcaseState();
	private static final Random RANDOM = new Random();

	// Tabs: 0 = Rect Studio, 1 = Shapes Gallery
	public int activeTab = 0;
	public int selectedGalleryCard = 0;

	// HUD preview toggle
	public boolean hudOverlayEnabled = true;

	// Animation toggle
	public boolean animateGradient = false;

	// Hero rect geometry
	public float rectWidth = 210f;
	public float rectHeight = 128f;

	// Independent corner radii: TL, TR, BR, BL
	public float radiusTL = 28f;
	public float radiusTR = 10f;
	public float radiusBR = 28f;
	public float radiusBL = 10f;
	public boolean linkRadii = false;

	// 4 independent corner colors stored in HSB + Alpha for intuitive live sliders
	// Indices: 0 = TL, 1 = TR, 2 = BR, 3 = BL
	public final float[] cornerHue = { 0.68f, 0.90f, 0.08f, 0.52f };
	public final float[] cornerSat = { 0.78f, 0.76f, 0.85f, 0.82f };
	public final float[] cornerBri = { 0.96f, 0.96f, 0.98f, 0.92f };
	public final float[] cornerAlpha = { 1.0f, 1.0f, 1.0f, 1.0f };
	public int selectedCorner = 0;

	// Gradient settings
	public GradientMode gradientMode = GradientMode.CORNERS_4;
	public float gradientAngleDeg = 0f;

	// Border & FX
	public float borderWidth = 2.0f;
	public BorderAlign borderAlign = BorderAlign.INNER;
	public float shadowSoftness = 20f;
	public float shadowOffsetY = 6f;
	public float sheenAmount = 0.35f;

	private ShowcaseState() {
		applyPresetAurora();
	}

	public static ShowcaseState get() {
		return INSTANCE;
	}

	public Color4 getCornerColor(int index) {
		int i = Math.clamp(index, 0, 3);
		return Color4.hsb(cornerHue[i], cornerSat[i], cornerBri[i], cornerAlpha[i]);
	}

	public void setCornerHsb(int index, float h, float s, float b, float a) {
		int i = Math.clamp(index, 0, 3);
		cornerHue[i] = ((h % 1f) + 1f) % 1f;
		cornerSat[i] = Math.clamp(s, 0f, 1f);
		cornerBri[i] = Math.clamp(b, 0f, 1f);
		cornerAlpha[i] = Math.clamp(a, 0f, 1f);
	}

	public void copySelectedCornerToAll() {
		float h = cornerHue[selectedCorner];
		float s = cornerSat[selectedCorner];
		float b = cornerBri[selectedCorner];
		float a = cornerAlpha[selectedCorner];
		for (int i = 0; i < 4; i++) {
			setCornerHsb(i, h, s, b, a);
		}
	}

	public void randomizeCorners() {
		float baseHue = RANDOM.nextFloat();
		for (int i = 0; i < 4; i++) {
			float h = (baseHue + i * (0.14f + RANDOM.nextFloat() * 0.14f)) % 1f;
			float s = 0.65f + RANDOM.nextFloat() * 0.30f;
			float b = 0.82f + RANDOM.nextFloat() * 0.18f;
			setCornerHsb(i, h, s, b, 1.0f);
		}
	}

	public void applyPresetAurora() {
		rectWidth = 210f;
		rectHeight = 128f;
		radiusTL = 28f;
		radiusTR = 10f;
		radiusBR = 28f;
		radiusBL = 10f;
		linkRadii = false;
		gradientMode = GradientMode.CORNERS_4;
		gradientAngleDeg = 0f;
		setCornerHsb(0, 0.68f, 0.78f, 0.96f, 1.0f); // Indigo
		setCornerHsb(1, 0.90f, 0.76f, 0.96f, 1.0f); // Pink
		setCornerHsb(2, 0.08f, 0.85f, 0.98f, 1.0f); // Amber
		setCornerHsb(3, 0.52f, 0.82f, 0.92f, 1.0f); // Cyan
		borderWidth = 2.0f;
		borderAlign = BorderAlign.INNER;
		shadowSoftness = 20f;
		shadowOffsetY = 6f;
		sheenAmount = 0.35f;
	}

	public void applyPresetCyberNeon() {
		rectWidth = 220f;
		rectHeight = 120f;
		radiusTL = 18f;
		radiusTR = 18f;
		radiusBR = 18f;
		radiusBL = 18f;
		linkRadii = false;
		gradientMode = GradientMode.CORNERS_4;
		gradientAngleDeg = 0f;
		setCornerHsb(0, 0.53f, 0.95f, 0.98f, 0.95f); // Electric Cyan
		setCornerHsb(1, 0.76f, 0.90f, 0.95f, 0.95f); // Violet
		setCornerHsb(2, 0.88f, 0.92f, 0.98f, 0.95f); // Magenta
		setCornerHsb(3, 0.62f, 0.92f, 0.90f, 0.95f); // Cobalt
		borderWidth = 2.5f;
		borderAlign = BorderAlign.OUTER;
		shadowSoftness = 28f;
		shadowOffsetY = 0f;
		sheenAmount = 0.55f;
	}

	public void applyPresetSunsetGlass() {
		rectWidth = 216f;
		rectHeight = 132f;
		radiusTL = 22f;
		radiusTR = 22f;
		radiusBR = 22f;
		radiusBL = 22f;
		linkRadii = true;
		gradientMode = GradientMode.LINEAR;
		gradientAngleDeg = 35f;
		setCornerHsb(0, 0.97f, 0.80f, 0.98f, 0.82f); // Coral Red
		setCornerHsb(1, 0.05f, 0.82f, 0.99f, 0.82f); // Sunset Orange
		setCornerHsb(2, 0.83f, 0.72f, 0.88f, 0.82f); // Orchid
		setCornerHsb(3, 0.72f, 0.76f, 0.75f, 0.82f); // Deep Purple
		borderWidth = 1.5f;
		borderAlign = BorderAlign.INNER;
		shadowSoftness = 24f;
		shadowOffsetY = 10f;
		sheenAmount = 0.65f;
	}

	public void applyPresetLeafAsymmetric() {
		rectWidth = 200f;
		rectHeight = 130f;
		radiusTL = 58f;
		radiusTR = 6f;
		radiusBR = 58f;
		radiusBL = 6f;
		linkRadii = false;
		gradientMode = GradientMode.CORNERS_4;
		gradientAngleDeg = 0f;
		setCornerHsb(0, 0.42f, 0.82f, 0.92f, 1.0f); // Emerald
		setCornerHsb(1, 0.48f, 0.78f, 0.90f, 1.0f); // Teal
		setCornerHsb(2, 0.28f, 0.85f, 0.95f, 1.0f); // Lime
		setCornerHsb(3, 0.52f, 0.88f, 0.72f, 1.0f); // Deep Aqua
		borderWidth = 2.0f;
		borderAlign = BorderAlign.INNER;
		shadowSoftness = 18f;
		shadowOffsetY = 6f;
		sheenAmount = 0.25f;
	}

	public void applyPresetOceanPill() {
		rectWidth = 236f;
		rectHeight = 76f;
		radiusTL = 38f;
		radiusTR = 38f;
		radiusBR = 38f;
		radiusBL = 38f;
		linkRadii = true;
		gradientMode = GradientMode.RADIAL;
		gradientAngleDeg = 0f;
		setCornerHsb(0, 0.51f, 0.65f, 1.00f, 1.0f); // Center Bright Aqua
		setCornerHsb(1, 0.58f, 0.88f, 0.88f, 1.0f); // Ocean Blue
		setCornerHsb(2, 0.66f, 0.90f, 0.75f, 1.0f); // Royal Indigo
		setCornerHsb(3, 0.54f, 0.85f, 0.82f, 1.0f); // Lagoon
		borderWidth = 2.0f;
		borderAlign = BorderAlign.INNER;
		shadowSoftness = 22f;
		shadowOffsetY = 5f;
		sheenAmount = 0.50f;
	}

	public void applyPresetConicPrism() {
		rectWidth = 176f;
		rectHeight = 148f;
		radiusTL = 32f;
		radiusTR = 14f;
		radiusBR = 44f;
		radiusBL = 14f;
		linkRadii = false;
		gradientMode = GradientMode.CONIC;
		gradientAngleDeg = 20f;
		setCornerHsb(0, 0.54f, 0.88f, 0.98f, 1.0f);
		setCornerHsb(1, 0.85f, 0.85f, 0.98f, 1.0f);
		setCornerHsb(2, 0.11f, 0.90f, 0.99f, 1.0f);
		setCornerHsb(3, 0.38f, 0.86f, 0.95f, 1.0f);
		borderWidth = 2.0f;
		borderAlign = BorderAlign.CENTER;
		shadowSoftness = 24f;
		shadowOffsetY = 4f;
		sheenAmount = 0.30f;
	}
}
