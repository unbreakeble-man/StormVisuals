package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.alt.AltManager;
import dev.stormvisuals.client.alt.AltManagerScreen;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.StormClickGuiScreen;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import dev.stormvisuals.client.render.icon.PngIcon;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Clean, balanced StormVisuals Main Menu layout:
 * - Row 1: Singleplayer | Multiplayer (50/50)
 * - Row 2: Account Switcher (100%)
 * - Row 3: Options | Shut down (50/50, subtle muted crimson on Shut down)
 * - Bottom centered compact profile pill (avatar + username + MC version)
 */
public final class StormMainMenuScreen extends Screen {
	private static final String MC_VER = SharedConstants.getCurrentVersion().name();

	private long lastFrameNanos = 0L;
	private float openProgress = 0f;

	// 0 = Singleplayer, 1 = Multiplayer, 2 = Account Switcher, 3 = Options, 4 = Shut down
	private final float[] btnHover = new float[5];
	private final float[] bx = new float[5];
	private final float[] by = new float[5];
	private final float[] bw = new float[5];
	private final float[] bh = new float[5];

	private float pillHover = 0f;
	private float pillX, pillY, pillW, pillH;

	public StormMainMenuScreen() {
		super(Component.literal("StormVisuals"));
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("MainMenu.bg", () -> {
			float time = (System.nanoTime() % 1_000_000_000_000L) / 1_000_000_000.0f;
			MenuBackdrop.renderCustomBg(graphics, this.width, this.height, mouseX, mouseY, time, false);
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("MainMenu", () -> renderSafe(graphics, mouseX, mouseY));
		SafeRenderGuard.renderStatusOverlay(graphics);
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long now = System.nanoTime();
		float dt = this.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		this.lastFrameNanos = now;

		GuiTheme theme = ThemeManager.get().active();
		Color4 accent = theme.primary();

		this.openProgress = Math.min(1f, this.openProgress + dt * 4.4f);
		float eased = AnimUtil.easeOutQuint(this.openProgress);
		float slideY = (1f - eased) * 8f;

		// Gentle edge vignette so cards sit cleanly over the themed aurora mesh
		Render2D.rect(0f, 0f, this.width, this.height * 0.24f)
			.gradientVertical(Color4.ofArgb(0x2A050608), Color4.TRANSPARENT)
			.draw(graphics);
		Render2D.rect(0f, this.height * 0.76f, this.width, this.height * 0.24f)
			.gradientVertical(Color4.TRANSPARENT, Color4.ofArgb(0x3A050608))
			.draw(graphics);

		// ---- COMPACT CENTERED GRID GEOMETRY ----
		float totalW = Math.clamp(this.width * 0.27f, 166f, 212f);
		float gap = 4.8f;
		float rowH = 21.5f;
		float halfW = (totalW - gap) * 0.5f;
		float pillGap = 9.5f;
		this.pillH = 18.5f;

		float brandH = 33f;
		float stackH = brandH + 12f + rowH * 3f + gap * 2f + pillGap + this.pillH;
		float centerX = this.width * 0.5f;
		float startX = Math.round(centerX - totalW * 0.5f);
		float topY = Math.round((this.height - stackH) * 0.5f) + slideY;

		// ---- BRAND MARK + TITLE ----
		Icons.LOGO.drawCentered(graphics, centerX, topY + 8f, 13.5f, accent.mulAlpha(eased));
		MsdfFonts.BOLD.drawCentered(
			graphics, "STORMVISUALS", centerX, topY + 21f, 9.8f,
			Color4.ofArgb(0xFFF6F8FC).mulAlpha(eased).toArgb()
		);

		// ---- ROW 1: Одиночная | Сетевая (50 / 50) ----
		float r1Y = topY + brandH + 12f;
		setBox(0, startX, r1Y, halfW, rowH);
		setBox(1, startX + halfW + gap, r1Y, totalW - halfW - gap, rowH);
		drawGridButton(graphics, 0, "Одиночная", Icons.WORLD, false, false, theme, eased, dt, mouseX, mouseY);
		drawGridButton(graphics, 1, "Сетевая", Icons.SERVER, true, false, theme, eased, dt, mouseX, mouseY);

		// ---- ROW 2: Account Switcher (100%) ----
		float r2Y = r1Y + rowH + gap;
		setBox(2, startX, r2Y, totalW, rowH);
		drawGridButton(graphics, 2, "Аккаунты", Icons.USER, false, false, theme, eased, dt, mouseX, mouseY);

		// ---- ROW 3: Настройки | Выйти (50 / 50) ----
		float r3Y = r2Y + rowH + gap;
		setBox(3, startX, r3Y, halfW, rowH);
		setBox(4, startX + halfW + gap, r3Y, totalW - halfW - gap, rowH);
		drawGridButton(graphics, 3, "Настройки", Icons.SETTINGS, false, false, theme, eased, dt, mouseX, mouseY);
		drawGridButton(graphics, 4, "Выйти", Icons.CLOSE, false, true, theme, eased, dt, mouseX, mouseY);

		// ---- BOTTOM CENTERED COMPACT PROFILE PILL ----
		String username = AltManager.get().getCurrentUsername();
		String shownUser = MsdfFonts.SEMIBOLD.truncate(username, 6.3f, 82f);
		float userW = MsdfFonts.SEMIBOLD.width(shownUser, 6.3f);
		float verW = MsdfFonts.MEDIUM.width(MC_VER, 5.9f);
		float avSize = 11.5f;

		this.pillW = Math.clamp(7f + avSize + 5f + userW + 7f + verW + 7f, 76f, totalW * 0.88f);
		this.pillX = Math.round(centerX - this.pillW * 0.5f);
		this.pillY = r3Y + rowH + pillGap;

		boolean pHov = isInside(mouseX, mouseY, this.pillX, this.pillY, this.pillW, this.pillH);
		this.pillHover = AnimUtil.damp(this.pillHover, pHov ? 1f : 0f, 14f, dt);

		Render2D.blurRect(
			graphics, this.pillX, this.pillY, this.pillW, this.pillH, 5.2f,
			Color4.lerp(theme.cardSurface(0.84f), theme.controlSurface().withAlpha(0.92f), this.pillHover),
			eased
		);
		Render2D.rect(this.pillX, this.pillY, this.pillW, this.pillH)
			.radius(5.2f)
			.color(Color4.TRANSPARENT)
			.border(0.65f, Color4.lerp(Color4.ofArgb(0x16FFFFFF), accent.withAlpha(0.55f), this.pillHover).mulAlpha(eased))
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);

		// Compact rounded square avatar harmonized with the active ClickGUI theme
		float avX = this.pillX + 4.5f;
		float avY = this.pillY + (this.pillH - avSize) * 0.5f;
		Render2D.rect(avX, avY, avSize, avSize)
			.radius(3.0f)
			.color(Color4.lerp(theme.controlSurface(), accent.withAlpha(1f), 0.26f))
			.border(0.65f, accent.withAlpha(0.55f))
			.borderAlign(BorderAlign.INNER)
			.alpha(eased)
			.draw(graphics);
		String initial = username.isEmpty() ? "S" : username.substring(0, 1).toUpperCase();
		MsdfFonts.BOLD.drawCenteredXY(graphics, initial, avX + avSize * 0.5f, avY + avSize * 0.5f, 5.4f, accent.mulAlpha(eased).toArgb());

		float textY = this.pillY + (this.pillH - MsdfFonts.SEMIBOLD.capHeight(6.3f)) * 0.5f;
		MsdfFonts.SEMIBOLD.draw(graphics, shownUser, avX + avSize + 5f, textY, 6.3f, Color4.ofArgb(0xFFE6EAE9).mulAlpha(eased).toArgb());
		MsdfFonts.MEDIUM.drawRight(graphics, MC_VER, this.pillX + this.pillW - 6f, textY + 0.2f, 5.9f, Color4.ofArgb(0xFF7B858E).mulAlpha(eased).toArgb());

		// Quiet bottom-left shortcut hint
		MsdfFonts.MEDIUM.draw(
			graphics, "Right Shift — ClickGUI", 12f, this.height - 14f, 6.0f,
			Color4.ofArgb(0xFF6B7471).mulAlpha(0.65f * eased).toArgb()
		);
	}

	private void drawGridButton(
		GuiGraphicsExtractor graphics, int idx, String label, PngIcon icon,
		boolean accentTint, boolean danger, GuiTheme theme, float alpha, float dt, int mouseX, int mouseY
	) {
		float x = this.bx[idx], y = this.by[idx], w = this.bw[idx], h = this.bh[idx];
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		this.btnHover[idx] = AnimUtil.damp(this.btnHover[idx], hov ? 1f : 0f, 15f, dt);
		float ha = this.btnHover[idx];

		Color4 baseBg;
		Color4 hoverBg;
		Color4 baseBorder;
		Color4 hoverBorder;
		Color4 baseIconCol;
		Color4 hoverIconCol;
		int baseTextCol;
		int hoverTextCol;

		if (danger) {
			// Exact ClickGUI cardSurface with subtle clean crimson tint
			Color4 crimson = Color4.ofArgb(0xFFF64C49);
			baseBg = Color4.lerp(theme.cardSurface(0.94f), crimson.withAlpha(0.94f), 0.08f);
			hoverBg = Color4.lerp(theme.controlSurface().withAlpha(0.96f), crimson.withAlpha(0.96f), 0.16f);
			baseBorder = Color4.ofArgb(0x22F64C49);
			hoverBorder = Color4.ofArgb(0x4AF64C49);
			baseIconCol = crimson.mulAlpha(0.85f);
			hoverIconCol = crimson;
			baseTextCol = 0xFFE6C8CC;
			hoverTextCol = 0xFFFFFFFF;
		} else if (accentTint) {
			// Exact ClickGUI card surface (same dark graphite as ClickGUI cards, themed icon)
			baseBg = theme.cardSurface(0.94f);
			hoverBg = theme.controlSurface().withAlpha(0.96f);
			baseBorder = Color4.ofArgb(0x0EFFFFFF);
			hoverBorder = theme.primary().withAlpha(0.36f);
			baseIconCol = theme.primary().mulAlpha(0.92f);
			hoverIconCol = theme.primary();
			baseTextCol = 0xFFE6EAE9;
			hoverTextCol = 0xFFFFFFFF;
		} else {
			// Exact ClickGUI cardSurface -> controlSurface hover
			baseBg = theme.cardSurface(0.94f);
			hoverBg = theme.controlSurface().withAlpha(0.96f);
			baseBorder = Color4.ofArgb(0x0EFFFFFF);
			hoverBorder = Color4.ofArgb(0x20FFFFFF);
			baseIconCol = Color4.ofArgb(0xFF7B828C);
			hoverIconCol = Color4.WHITE;
			baseTextCol = 0xFFE6EAE9;
			hoverTextCol = 0xFFFFFFFF;
		}

		float rad = 5.8f;
		Render2D.blurRect(graphics, x, y, w, h, rad, Color4.lerp(baseBg, hoverBg, ha), alpha);
		Render2D.rect(x, y, w, h)
			.radius(rad)
			.color(Color4.TRANSPARENT)
			.border(0.7f, Color4.lerp(baseBorder, hoverBorder, ha).mulAlpha(alpha))
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);

		// Centered [Icon + Label] compactly scaled
		float fontSize = 6.9f;
		float iconSize = 7.8f;
		float gap = 4.8f;
		float textW = MsdfFonts.SEMIBOLD.width(label, fontSize);
		float contentW = iconSize + gap + textW;
		float startX = x + (w - contentW) * 0.5f;
		float cy = y + h * 0.5f;

		Color4 icCol = Color4.lerp(baseIconCol, hoverIconCol, ha).mulAlpha(alpha);
		int txCol = Color4.lerp(Color4.ofArgb(baseTextCol), Color4.ofArgb(hoverTextCol), ha).mulAlpha(alpha).toArgb();

		icon.drawCentered(graphics, startX + iconSize * 0.5f, cy, iconSize, icCol);
		MsdfFonts.SEMIBOLD.draw(
			graphics, label, startX + iconSize + gap,
			cy - MsdfFonts.SEMIBOLD.capHeight(fontSize) * 0.5f,
			fontSize, txCol
		);
	}

	private void setBox(int idx, float x, float y, float w, float h) {
		this.bx[idx] = x;
		this.by[idx] = y;
		this.bw[idx] = w;
		this.bh[idx] = h;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("MainMenu.click", () -> {
			if (event.button() != 0) {
				return super.mouseClicked(event, doubleClick);
			}
			double mx = event.x();
			double my = event.y();

			for (int i = 0; i < 5; i++) {
				if (isInside(mx, my, this.bx[i], this.by[i], this.bw[i], this.bh[i])) {
					if (this.minecraft != null) {
						switch (i) {
							case 0 -> this.minecraft.gui.setScreen(new SelectWorldScreen(this));
							case 1 -> this.minecraft.gui.setScreen(new StormServerListScreen(this));
							case 2 -> this.minecraft.gui.setScreen(new AltManagerScreen(this));
							case 3 -> this.minecraft.gui.setScreen(new StormSettingsScreen(this));
							case 4 -> this.minecraft.stop();
						}
					}
					return true;
				}
			}

			if (isInside(mx, my, this.pillX, this.pillY, this.pillW, this.pillH)) {
				if (this.minecraft != null) {
					this.minecraft.gui.setScreen(new AltManagerScreen(this));
				}
				return true;
			}

			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_RIGHT_SHIFT && this.minecraft != null) {
			this.minecraft.gui.setScreen(new StormClickGuiScreen(this));
			return true;
		}
		return super.keyPressed(event);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}
}
