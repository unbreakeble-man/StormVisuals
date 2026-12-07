package dev.stormvisuals.client.render;

public enum BorderAlign {
	INNER(-1.0f, "Inner"),
	CENTER(0.0f, "Center"),
	OUTER(1.0f, "Outer");

	public final float value;
	public final String label;

	BorderAlign(float value, String label) {
		this.value = value;
		this.label = label;
	}

	public BorderAlign next() {
		BorderAlign[] vals = values();
		return vals[(this.ordinal() + 1) % vals.length];
	}
}
