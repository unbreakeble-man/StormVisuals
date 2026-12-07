package dev.stormvisuals.client.render;

public enum GradientMode {
	/** 4 independent corner colors (TL, TR, BR, BL) smoothly bilinearly interpolated with optional rotation. */
	CORNERS_4(0, "4-Corner"),
	/** Angled linear 4-stop gradient along gradientAngle. */
	LINEAR(1, "Linear"),
	/** Radial gradient from center (TL) outward to TR/BR/BL perimeter. */
	RADIAL(2, "Radial"),
	/** Full 360-degree conic angular sweep across TL -> TR -> BR -> BL -> TL. */
	CONIC(3, "Conic");

	public final int id;
	public final String label;

	GradientMode(int id, String label) {
		this.id = id;
		this.label = label;
	}

	public GradientMode next() {
		GradientMode[] vals = values();
		return vals[(this.ordinal() + 1) % vals.length];
	}
}
