package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.config.ClientConfig;
import dev.stormvisuals.client.gui.menu.MenuFrameRate;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.lang.StormLanguage;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import dev.stormvisuals.client.render.icon.PngIcon;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static dev.stormvisuals.client.lang.StormLang.tr;

/** Preferences for the ClickGUI. Hit targets are registered with the screen's usual input handling. */
final class AppearancePanel {
	private static final Map<StormClickGuiScreen, AppearancePanel> PAGES = new WeakHashMap<>();
	private static final Color4 TEXT = Color4.ofArgb(0xFFEAF0F8);
	private static final Color4 LABEL = Color4.ofArgb(0xFFBCC5D2);
	private static final List<String> STYLES = List.of("Glass", "Matte");
	private static final List<String> BACKGROUNDS = List.of("Blur", "Dim", "None");
	private static final List<String> OPENINGS = List.of("Fade", "Scale");
	private static final String[] RATES = MenuFrameRate.PRESETS.stream().map(String::valueOf).toArray(String[]::new);

	record Button(float x, float y, float w, float h, Consumer<Integer> click) {}
	record Slider(String id, float x, float y, float w, float min, float max, Consumer<Float> change) {}

	final List<Button> buttons = new ArrayList<>();
	final List<Slider> sliders = new ArrayList<>();
	private final float[] hover = new float[GuiTheme.presets().size()];
	private final float[] indicator = {-1f, -1f, -1f, -1f, -1f};
	private final float[] display = {-1f, -1f, -1f};
	private float dt, alpha;
	private int mx, my;
	private Color4 accent;

	static AppearancePanel get(StormClickGuiScreen screen) {
		return PAGES.computeIfAbsent(screen, ignored -> new AppearancePanel());
	}

	void header(GuiGraphicsExtractor g, GuiTheme theme, float x, float y, float width, float dt, float a, int mx, int my) {
		this.dt = dt;
		this.alpha = a;
		this.mx = mx;
		this.my = my;
		accent = theme.primary();
		buttons.clear();
		MsdfFonts.SEMIBOLD.draw(g, tr("Настройки", "Settings", "Ustawienia"), x,
			y - MsdfFonts.SEMIBOLD.capHeight(11f) * 0.5f, 11f, TEXT.mulAlpha(a).toArgb());
		float w = Math.min(132f, width * 0.56f);
		segments(g, 0, x + width - w, y - 8.5f, w, 17f, new String[]{"Русский", "English", "Polski"},
			StormLang.get().ordinal(), index -> StormLang.set(StormLanguage.values()[index]));
	}

	float render(GuiGraphicsExtractor g, GuiTheme theme, ThemeManager tm, float x, float y, float w, float h,
				 float fill, boolean inContent, String dragging) {
		buttons.clear();
		sliders.clear();
		if (!inContent) mx = my = -1;
		float compact = Math.clamp((220f - h) / 40f, 0f, 1f);
		float paletteH = Math.clamp(h * 0.26f, 44f, 63f);
		themePicker(g, tm, x, y, w, paletteH);
		float gap = 8f - 2f * compact;
		float col = (w - gap) * 0.5f;
		float top = y + paletteH + gap;
		float bottom = 7f - 2f * compact;
		float cardH = Math.clamp(h - paletteH - gap - bottom, 111f, 165f);
		float pad = col < 127f ? 8f : 11f;
		float inner = col - 2f * pad;
		float left = x + pad, right = left + col + gap;
		float heading = 28f - compact * 5f;
		float row = (cardH - heading) / 4f;
		card(g, theme, x, top, col, cardH, fill, pad, Icons.SETTINGS, tr("Интерфейс", "Interface", "Interfejs"));
		card(g, theme, x + col + gap, top, col, cardH, fill, pad, Icons.FPS, tr("Плавность", "Motion", "Płynność"));

		float first = top + heading;
		choice(g, 1, left, first, inner, tr("Стиль", "Style", "Styl"),
			new String[]{tr("Стекло", "Glass", "Szkło"), tr("Матовый", "Matte", "Mat")},
			STYLES.indexOf(tm.styleMode), i -> {
				tm.styleMode = STYLES.get(i);
				updateBlur(tm);
			});
		choice(g, 2, left, first + row, inner, tr("Фон", "Backdrop", "Tło"),
			new String[]{tr("Блюр", "Blur", "Rozmycie"), tr("Тень", "Dim", "Cień"), tr("Нет", "Off", "Brak")},
			BACKGROUNDS.indexOf(tm.backgroundMode), i -> {
				tm.backgroundMode = BACKGROUNDS.get(i);
				updateBlur(tm);
			});
		slider(g, 0, "th_rad", left, first + row * 2f, inner, tr("Скругление", "Corner radius", "Zaokrąglenie"),
			tm.uiCornerRadius, 6f, 18f, String.format(Locale.ROOT, "%.1f", tm.uiCornerRadius), dragging, v -> {
				tm.uiCornerRadius = Math.round(v * 2f) * 0.5f;
				ClientConfig.markDirty();
			});
		slider(g, 1, "th_scale", left, first + row * 3f, inner, tr("Масштаб", "Scale", "Skala"),
			tm.uiScale, 0.75f, 1.15f, Math.round(tm.uiScale * 100f) + "%", dragging, v -> {
				tm.uiScale = Math.round(v * 20f) / 20f;
				ClientConfig.markDirty();
			});

		choice(g, 3, right, first, inner, tr("Открытие", "Opening", "Otwarcie"),
			new String[]{tr("Плавно", "Fade", "Zanik"), tr("Зум", "Zoom", "Zoom")},
			OPENINGS.indexOf(tm.openAnimMode), i -> {
				tm.openAnimMode = OPENINGS.get(i);
				ClientConfig.markDirty();
			});
		slider(g, 2, "th_speed", right, first + row, inner, tr("Скорость анимаций", "Animation speed", "Tempo animacji"),
			tm.animSpeed, 0.5f, 2f, String.format(Locale.ROOT, "%.2fx", tm.animSpeed), dragging, v -> {
				tm.animSpeed = Math.round(v * 20f) / 20f;
				ClientConfig.markDirty();
			});
		float fpsY = first + row * 2f + 2f;
		Render2D.rect(right, fpsY - 4f, inner, 0.55f).color(0x15FFFFFF).alpha(alpha).draw(g);
		label(g, tr("FPS в главном меню", "Main menu FPS", "FPS w menu"), right, fpsY + 6f);
		segments(g, 4, right, first + row * 3f - 2f, inner, 18f, RATES, MenuFrameRate.PRESETS.indexOf(MenuFrameRate.get()),
			i -> MenuFrameRate.select(MenuFrameRate.PRESETS.get(i)));
		return paletteH + gap + cardH + bottom;
	}

	private static void updateBlur(ThemeManager tm) {
		tm.backgroundBlur = "Blur".equals(tm.backgroundMode) ||
			("Glass".equals(tm.styleMode) && !"None".equals(tm.backgroundMode));
		ClientConfig.markDirty();
	}

	private void themePicker(GuiGraphicsExtractor g, ThemeManager tm, float x, float y, float w, float h) {
		List<GuiTheme> colors = GuiTheme.presets();
		float pad = w < 260f ? 8f : 11f;
		float step = (w - pad * 2f) / colors.size();
		float cy = y + h * 0.67f;
		float size = Math.min(step - 4f, h * 0.34f);
		int preview = tm.getActiveIndex();
		Render2D.rect(x, y, w, h).radius(9f).color(tm.active().cardSurface(0.92f))
			.border(0.65f, 0x14FFFFFF).borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);

		for (int i = 0; i < colors.size(); i++) {
			float left = x + pad + i * step;
			float cx = left + step * 0.5f;
			boolean pointed = inside(left, cy - step * 0.5f, step, step);
			if (pointed) preview = i;
			hover[i] = AnimUtil.damp(hover[i], pointed ? 1f : 0f, 22f, dt);
			float side = size + hover[i];
			float radius = side * 0.31f;
			Color4 color = colors.get(i).primary();
			if (tm.getActiveIndex() == i) {
				float outer = size + 3.6f;
				Render2D.rect(cx - outer / 2f, cy - outer / 2f, outer, outer).radius(radius + 1.8f)
					.color(Color4.TRANSPARENT).border(0.8f, color).borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
			}
			Render2D.rect(cx - side / 2f, cy - side / 2f, side, side).radius(radius)
				.color(Color4.lerp(color, Color4.WHITE, 0.16f * hover[i])).alpha(alpha).draw(g);
			if (tm.getActiveIndex() == i) {
				Color4 tick = Color4.ofArgb(0xFF0A0E19).mulAlpha(alpha);
				Render2D.capsule(cx - 2.6f, cy, cx - 0.7f, cy + 1.9f, 0.73f).color(tick).draw(g);
				Render2D.capsule(cx - 0.7f, cy + 1.9f, cx + 2.8f, cy - 1.9f, 0.73f).color(tick).draw(g);
			}
			int index = i;
			button(left, cy - step * 0.5f, step, step, () -> tm.setActiveIndex(index));
		}
		float titleY = y + h * 0.255f;
		MsdfFonts.SEMIBOLD.draw(g, tr("Тема", "Theme", "Motyw"), x + pad + 2f,
			titleY - MsdfFonts.SEMIBOLD.capHeight(8f) * 0.5f, 8f, TEXT.mulAlpha(alpha).toArgb());
		GuiTheme selected = colors.get(preview);
		MsdfFonts.MEDIUM.drawRight(g, StormLang.themeName(selected.name()), x + w - pad - 2f,
			titleY - MsdfFonts.MEDIUM.capHeight(6.8f) * 0.5f, 6.8f,
			Color4.lerp(selected.primary(), Color4.WHITE, 0.38f).mulAlpha(alpha).toArgb());
	}

	private void card(GuiGraphicsExtractor g, GuiTheme theme, float x, float y, float w, float h, float fill,
					  float pad, PngIcon icon, String title) {
		Render2D.rect(x, y, w, h).radius(9f)
			.color(theme.cardSurface(fill)).border(0.65f, 0x14FFFFFF).borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
		float titleY = y + Math.min(14f, h * 0.104f);
		icon.drawCentered(g, x + pad + 4.5f, titleY, 9.5f, Color4.lerp(accent, Color4.WHITE, 0.22f).mulAlpha(alpha));
		MsdfFonts.SEMIBOLD.draw(g, title, x + pad + 14f, titleY - MsdfFonts.SEMIBOLD.capHeight(8f) * 0.5f,
			8f, TEXT.mulAlpha(alpha).toArgb());
	}

	private void label(GuiGraphicsExtractor g, String title, float x, float centerY) {
		MsdfFonts.MEDIUM.draw(g, title, x, centerY - MsdfFonts.MEDIUM.capHeight(6.6f) * 0.5f,
			6.6f, LABEL.mulAlpha(alpha).toArgb());
	}

	private void choice(GuiGraphicsExtractor g, int id, float x, float y, float w, String label, String[] names,
						int active, IntConsumer change) {
		float space = MsdfFonts.MEDIUM.width(label, 6.6f) + 5f;
		float width = Math.min(w - space, Math.min(w * 0.73f, names.length == 2 ? 84f : 102f));
		label(g, label, x, y + 8.5f);
		segments(g, id, x + w - width, y, width, 17f, names, active, change);
	}

	private void segments(GuiGraphicsExtractor g, int id, float x, float y, float w, float h,
						  String[] names, int selected, IntConsumer change) {
		float part = (w - 3f) / names.length;
		if (indicator[id] < 0f) indicator[id] = Math.max(0, selected);
		indicator[id] = AnimUtil.damp(indicator[id], Math.max(0, selected), 23f, dt);
		Render2D.rect(x, y, w, h).radius(5.5f).color(0x0FFFFFFF).alpha(alpha).draw(g);
		Render2D.rect(x + 1.5f + part * indicator[id], y + 1.5f, part, h - 3f).radius(4f)
			.color(accent.withAlpha(0.22f)).border(0.55f, accent.withAlpha(0.47f))
			.borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
		for (int i = 0; i < names.length; i++) {
			float left = x + 1.5f + part * i;
			boolean over = inside(left, y, part, h);
			Color4 ink = selected == i || over ? TEXT : Color4.ofArgb(0xFFA3AEBF);
			if (over && selected != i) {
				Render2D.rect(left, y + 1.5f, part, h - 3f).radius(4f).color(0x10FFFFFF).alpha(alpha).draw(g);
			}
			float size = Math.clamp(6.1f * (part - 3f) / Math.max(1f, MsdfFonts.MEDIUM.width(names[i], 6.1f)), 5f, 6.1f);
			String shown = MsdfFonts.MEDIUM.truncate(names[i], size, part - 2f);
			MsdfFonts.MEDIUM.drawCenteredXY(g, shown, left + part * 0.5f, y + h * 0.5f, size, ink.mulAlpha(alpha).toArgb());
			int index = i;
			button(left, y, part, h, () -> change.accept(index));
		}
	}

	private void slider(GuiGraphicsExtractor g, int id, String key, float x, float y, float w, String name,
						float value, float min, float max, String readout, String dragging, Consumer<Float> change) {
		boolean active = key.equals(dragging) || inside(x - 3f, y + 8f, w + 6f, 11f);
		label(g, name, x, y + 4f);
		MsdfFonts.SEMIBOLD.drawRight(g, readout, x + w, y + 4f - MsdfFonts.SEMIBOLD.capHeight(6.4f) * 0.5f,
			6.4f, Color4.lerp(TEXT, accent, active ? 0.55f : 0.13f).mulAlpha(alpha).toArgb());
		float target = Math.clamp((value - min) / (max - min), 0f, 1f);
		display[id] = display[id] < 0f ? target : AnimUtil.damp(display[id], target, 24f, dt);
		float track = w - 6f;
		float filled = display[id] * track;
		float cy = y + 14f;
		Render2D.rect(x + 3f, cy - 1.1f, track, 2.2f).radius(1.1f).color(0x22FFFFFF).alpha(alpha).draw(g);
		if (filled > 0.5f) Render2D.rect(x + 3f, cy - 1.1f, filled, 2.2f).radius(1.1f).color(accent).alpha(alpha).draw(g);
		Render2D.circle(x + 3f + filled, cy, active ? 3.6f : 3.1f).color(TEXT)
			.border(1.3f, accent).borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
		sliders.add(new Slider(key, x + 3f, cy - 5.5f, track, min, max, change));
	}

	private boolean inside(float x, float y, float w, float h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private void button(float x, float y, float w, float h, Runnable action) {
		buttons.add(new Button(x, y, w, h, b -> {
			if (b == 0) action.run();
		}));
	}
}
