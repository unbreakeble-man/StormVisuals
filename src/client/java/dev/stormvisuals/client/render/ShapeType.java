package dev.stormvisuals.client.render;

public enum ShapeType {
	ROUNDED_RECT(0, "Rounded Rect"),
	CIRCLE(1, "Circle"),
	OVAL(2, "Oval / Ellipse"),
	TRIANGLE(3, "Triangle"),
	REGULAR_POLYGON(4, "Polygon"),
	STAR(5, "Star"),
	ARC(6, "Arc / Ring"),
	CAPSULE(7, "Capsule"),
	SQUIRCLE(8, "Squircle"),
	CUSTOM_POLYGON(9, "Custom Poly");

	public final int id;
	public final String label;

	ShapeType(int id, String label) {
		this.id = id;
		this.label = label;
	}
}
