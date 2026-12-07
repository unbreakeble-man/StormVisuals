package dev.stormvisuals.client.module;

public enum Category {
	RENDER("Render", "Визуальные эффекты и 3D рендер"),
	HUD("HUD", "Элементы интерфейса на экране"),
	WORLD("World", "Атмосфера, туман и окружение"),
	THEMES("Themes", "Палитры, стиль и размытие");

	public final String title;
	public final String subtitle;

	Category(String title, String subtitle) {
		this.title = title;
		this.subtitle = subtitle;
	}
}
