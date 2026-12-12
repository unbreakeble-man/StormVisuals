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
		float w = Math.min(118f, width * 0.56f);
		segments(g, 0, x + width - w, y - 7.5f, w, 15f, new String[]{"Русский", "English", "Polski"},
			StormLang.get().ordinal(), index -> StormLang.set(StormLanguage.values()[index]));
	}

	float render(GuiGraphicsExtractor g, GuiTheme theme, ThemeManager tm, float x, float y, float w, float h,
				 float fill, boolean inContent, String dragging) {
		buttons.clear();
		sliders.clear();
		if (!inContent) mx = my = -1;
		float paletteH = CustomAccent.ROW + (CustomAccent.PAD_HEIGHT + 17f) * SettingsMotion.expansion;
		themePicker(g, tm, x, y, w, paletteH);
		float gap = 6f;
		float col = (w - gap) * 0.5f;
		float top = y + paletteH + gap;
		float bottom = 5f;
		float cardH = Math.clamp(h - paletteH - gap - bottom, 105f, 122f);
		float pad = col < 127f ? 7f : 9f;
		float inner = col - 2f * pad;
		float left = x + pad, right = left + col + gap;
		float heading = 21f;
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
		segments(g, 4, right, first + row * 3f - 2f, inner, 15f, RATES, MenuFrameRate.PRESETS.indexOf(MenuFrameRate.get()),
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
		float step = Math.min(16f, (w - 55f) / colors.size());
		float start = x + w - 8f - colors.size() * step;
		float cy = y + CustomAccent.ROW * 0.5f;
		float r = Math.min(4.6f, step * 0.31f);
		Render2D.rect(x, y, w, h).radius(7f).color(tm.active().cardSurface(0.92f))
			.border(0.65f, 0x14FFFFFF).borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
		MsdfFonts.SEMIBOLD.draw(g, tr("Тема", "Theme", "Motyw"), x + 9f,
			cy - MsdfFonts.SEMIBOLD.capHeight(7.4f) * 0.5f, 7.4f, TEXT.mulAlpha(alpha).toArgb());
		for (int i = 0; i < colors.size(); i++) {
			float left = start + i * step;
			float cx = left + step * 0.5f;
			boolean pointed = inside(left, cy - 8f, step, 16f);
			boolean custom = i == CustomAccent.INDEX;
			float over = pointed ? 1f : 0f;
			if (custom) {
				SettingsMotion.customHover = AnimUtil.damp(SettingsMotion.customHover, over, 22f, dt);
				over = SettingsMotion.customHover;
			} else {
				hover[i] = AnimUtil.damp(hover[i], over, 22f, dt);
				over = hover[i];
			}
			float active = SettingsMotion.selected(i);
			Color4 color = custom && tm.getActiveIndex() == i ? accent : colors.get(i).primary();
			if (active > 0.005f) {
				Render2D.ring(cx, cy, r + 1.1f + 0.8f * active + 0.35f * over, 1f)
					.color(Color4.lerp(color, Color4.WHITE, 0.45f)).alpha(alpha * active).draw(g);
			}
			float pulse = active * (1f - active);
			Render2D.circle(cx, cy, r + over * 0.65f - 1.8f * pulse).color(color).alpha(alpha).draw(g);
			if (custom) {
				float brightness = color.r() * 0.3f + color.g() * 0.6f + color.b() * 0.1f;
				Color4 ink = Color4.lerp(Color4.WHITE, Color4.BLACK, (brightness - 0.49f) / 0.14f).mulAlpha(alpha);
				Render2D.rect(cx - 2.3f, cy - 0.55f, 4.6f, 1.1f).radius(0.5f).color(ink).draw(g);
				float arm = 2.3f * (1f - SettingsMotion.expansion);
				if (arm > 0.55f) {
					Render2D.rect(cx - 0.55f, cy - arm, 1.1f, 2f * arm).radius(0.5f).color(ink).draw(g);
				}
			}
			int index = i;
			button(left, cy - 8f, step, 16f, () -> CustomAccent.select(tm, index));
		}
	}

	private void card(GuiGraphicsExtractor g, GuiTheme theme, float x, float y, float w, float h, float fill,
					  float pad, PngIcon icon, String title) {
		Render2D.rect(x, y, w, h).radius(7f)
			.color(theme.cardSurface(fill)).border(0.65f, 0x14FFFFFF).borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
		float titleY = y + 10.5f;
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
		label(g, label, x, y + 7.5f);
		segments(g, id, x + w - width, y, width, 15f, names, active, change);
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
			float over = SettingsMotion.hover(id, i, inside(left, y, part, h));
			float weight = Math.max(0f, 1f - Math.abs(indicator[id] - i));
			Color4 ink = Color4.lerp(Color4.ofArgb(0xFFA3AEBF), TEXT, Math.max(weight, over));
			if (over > 0.005f) {
				Render2D.rect(left, y + 1.5f, part, h - 3f).radius(4f).color(0x10FFFFFF).alpha(alpha * over * (1f - weight)).draw(g);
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
		float active = SettingsMotion.slider(id, key.equals(dragging) || inside(x - 3f, y + 8f, w + 6f, 11f));
		label(g, name, x, y + 4f);
		MsdfFonts.SEMIBOLD.drawRight(g, readout, x + w, y + 4f - MsdfFonts.SEMIBOLD.capHeight(6.4f) * 0.5f,
			6.4f, Color4.lerp(TEXT, accent, 0.13f + 0.42f * active).mulAlpha(alpha).toArgb());
		float target = Math.clamp((value - min) / (max - min), 0f, 1f);
		display[id] = display[id] < 0f ? target : AnimUtil.damp(display[id], target, 24f, dt);
		float track = w;
		float filled = display[id] * track;
		float cy = y + 13f;
		float thickness = 2.2f + 0.6f * active;
		Render2D.rect(x, cy - thickness / 2f, track, thickness).radius(thickness / 2f).color(0x22FFFFFF).alpha(alpha).draw(g);
		if (filled > 0.5f) Render2D.rect(x, cy - thickness / 2f, filled, thickness).radius(thickness / 2f).color(accent).alpha(alpha).draw(g);
		sliders.add(new Slider(key, x, cy - 5.5f, track, min, max, change));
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
