package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.alt.AltManager;
import dev.stormvisuals.client.alt.AltManagerScreen;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.StormClickGuiScreen;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.lang.LangSwitcherUi;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import dev.stormvisuals.client.render.icon.PngIcon;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

public final class StormMainMenuScreen extends Screen {
	private long lastFrameNanos = 0L;

	// Singleplayer, Multiplayer, Account Switcher, Options
	private final float[] btnHover = new float[4];
	private final float[] bx = new float[4];
	private final float[] by = new float[4];
	private final float[] bw = new float[4];
	private final float[] bh = new float[4];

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
		SafeRenderGuard.run("MainMenu.bg", () -> MainMenuBackground.draw(graphics, this.width, this.height));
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
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0f, 0.10f);
		this.lastFrameNanos = now;

		GuiTheme theme = ThemeManager.get().active();
		Color4 accent = theme.primary();

		float layoutScale = 2f / 3f;
		float baseWidth = Math.min(Math.clamp(this.width * 0.31f, 160f, 258f), Math.max(1f, this.width - 18f));
		float totalW = baseWidth * layoutScale;
		float rowH = Math.min(Math.clamp(baseWidth * 0.14f, 22f, 34f) * layoutScale,
			Math.max(1f, (this.height - 48f) * 0.20f));
		float gap = rowH * 0.28f;
		float halfW = (totalW - gap) * 0.5f;
		float exitH = rowH * 0.83f;
		float exitGap = rowH * 0.72f;
		float stackH = rowH * 3f + gap * 2f + exitGap + exitH;
		float centerX = this.width * 0.5f;
		float startX = Math.round(centerX - totalW * 0.5f);
		float topY = Math.round((this.height - stackH) * 0.5f + rowH * 0.60f);

		setBox(0, startX, topY, totalW, rowH);
		setBox(1, startX, topY + rowH + gap, totalW, rowH);
		float shortRowY = topY + (rowH + gap) * 2f;
		setBox(2, startX, shortRowY, halfW, rowH);
		setBox(3, startX + halfW + gap, shortRowY, halfW, rowH);

		drawGridButton(graphics, 0, StormLang.tr("Одиночная игра", "Singleplayer", "Jednoosobowa"), Icons.WORLD, false, true, dt, mouseX, mouseY);
		drawGridButton(graphics, 1, StormLang.tr("Мультиплеер", "Multiplayer", "Wieloosobowa"), Icons.SERVER, true, true, dt, mouseX, mouseY);
		drawGridButton(graphics, 2, StormLang.t("menu.accounts"), Icons.USER, false, false, dt, mouseX, mouseY);
		drawGridButton(graphics, 3, StormLang.t("menu.settings"), Icons.SETTINGS, false, false, dt, mouseX, mouseY);

		MainMenuExitSlider slider = MainMenuExitSlider.forScreen(this);
		float exitW = totalW * 0.89f;
		slider.layout(Math.round(centerX - exitW * 0.5f), shortRowY + rowH + exitGap, exitW, exitH);
		if (this.minecraft != null) {
			if (!this.minecraft.isWindowActive()) slider.cancel();
			var window = this.minecraft.getWindow();
			slider.draw(graphics, this.minecraft.mouseHandler.getScaledXPos(window),
				this.minecraft.mouseHandler.getScaledYPos(window), dt);
		}

		String username = AltManager.get().getCurrentUsername();
		float maxUserW = Math.clamp(this.width - 118f, 12f, 86f);
		String shownUser = MsdfFonts.SEMIBOLD.truncate(username, 6.3f, maxUserW);
		float userW = MsdfFonts.SEMIBOLD.width(shownUser, 6.3f);
		float avSize = 12.0f;

		this.pillW = 4.5f + avSize + 5.5f + userW + 7.5f;
		this.pillH = 18.5f;
		this.pillX = 10f;
		this.pillY = 10f;

		boolean pHov = isInside(mouseX, mouseY, this.pillX, this.pillY, this.pillW, this.pillH);
		this.pillHover = AnimUtil.damp(this.pillHover, pHov ? 1f : 0f, 14f, dt);

		MainMenuGlass.pill(graphics, this.pillX, this.pillY, this.pillW, this.pillH,
			Color4.lerp(Color4.ofArgb(0x6E0B1B3E), Color4.ofArgb(0x8E143068), this.pillHover),
			Color4.lerp(Color4.ofArgb(0x6E0B1B3E), Color4.ofArgb(0x8E143068), this.pillHover),
			Color4.ofArgb(0xFF6BA8FF), 0.90f + 0.45f * this.pillHover);

		float avX = this.pillX + 4.5f;
		float avY = this.pillY + (this.pillH - avSize) * 0.5f;
		net.minecraft.resources.Identifier headTex = SkinHeadCache.getHeadTexture(username);
		if (headTex != null) {
			Render2D.roundedTexture(graphics, headTex, avX, avY, avSize, avSize, 3.0f, 0f, 0f, 1f, 1f, 1f);
			Render2D.rect(avX, avY, avSize, avSize)
				.radius(3.0f)
				.color(Color4.TRANSPARENT)
				.border(0.55f, Color4.lerp(Color4.ofArgb(0x24FFFFFF), accent.withAlpha(0.55f), this.pillHover))
				.borderAlign(BorderAlign.INNER)
				.draw(graphics);
		} else {
			Render2D.rect(avX, avY, avSize, avSize)
				.radius(3.0f)
				.color(Color4.lerp(theme.controlSurface(), accent.withAlpha(1f), 0.18f))
				.border(0.55f, accent.withAlpha(0.35f))
				.borderAlign(BorderAlign.INNER)
				.draw(graphics);
		}

		float textY = this.pillY + (this.pillH - MsdfFonts.SEMIBOLD.capHeight(6.3f)) * 0.5f;
		MsdfFonts.SEMIBOLD.draw(graphics, shownUser, avX + avSize + 5.5f, textY, 6.3f, 0xFFE6EAE9);

		// ---- TOP-RIGHT LANGUAGE SWITCHER PILL (RU | EN | PL) ----
		LangSwitcherUi.renderMainMenuPill(graphics, this, this.width, this.height, theme, 1f, dt, mouseX, mouseY);
	}

	private void drawGridButton(
		GuiGraphicsExtractor graphics, int idx, String label, PngIcon icon,
		boolean featured, boolean wide, float dt, int mouseX, int mouseY
	) {
		float x = this.bx[idx], y = this.by[idx], w = this.bw[idx], h = this.bh[idx];
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		this.btnHover[idx] = AnimUtil.damp(this.btnHover[idx], hov ? 1f : 0f, 15f, dt);
		float ha = this.btnHover[idx];

		Color4 fill = Color4.lerp(Color4.ofArgb(featured ? 0x84133273 : 0x6E0B1B3E),
			Color4.ofArgb(featured ? 0xA41B479C : 0x8E143068), ha);
		Color4 reflection = Color4.ofArgb(featured ? 0xFF82BAFF : 0xFF629BF5);
		float rim = (featured ? 1.18f : 0.88f) + ha * 0.48f;
		MainMenuGlass.pill(graphics, x, y, w, h, fill, fill, reflection, rim);

		float cy = y + h * 0.5f;
		float iconSize = h * 0.48f;
		float labelGap = h * 0.28f;
		float fontSize = Math.min(wide ? 10f : 8f, h * (wide ? 0.40f : 0.37f));
		float labelRoom = Math.max(0f, w - iconSize - labelGap - h * 0.75f);
		String shown = MsdfFonts.SEMIBOLD.truncate(label, fontSize, labelRoom);
		float textW = MsdfFonts.SEMIBOLD.width(shown, fontSize);
		float left = x + (w - iconSize - labelGap - textW) * 0.5f;
		Color4 ink = Color4.lerp(Color4.ofArgb(featured ? 0xFFF1F7FF : 0xFFD9E5F8), Color4.WHITE, ha);
		icon.drawCentered(graphics, left + iconSize * 0.5f, cy, iconSize, ink);
		MsdfFonts.SEMIBOLD.draw(graphics, shown, left + iconSize + labelGap,
			cy - MsdfFonts.SEMIBOLD.capHeight(fontSize) * 0.5f, fontSize, ink.toArgb());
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

			if (LangSwitcherUi.handleMainMenuClick(this, mx, my)) {
				return true;
			}

			if (MainMenuExitSlider.forScreen(this).press(mx, my)) {
				return true;
			}

			for (int i = 0; i < 4; i++) {
				if (isInside(mx, my, this.bx[i], this.by[i], this.bw[i], this.bh[i])) {
					if (this.minecraft != null) {
						switch (i) {
							case 0 -> this.minecraft.gui.setScreen(new SelectWorldScreen(this));
							case 1 -> this.minecraft.gui.setScreen(new JoinMultiplayerScreen(this));
							case 2 -> this.minecraft.gui.setScreen(new AltManagerScreen(this));
							case 3 -> this.minecraft.gui.setScreen(new OptionsScreen(this, this.minecraft.options, false));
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
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && MainMenuExitSlider.forScreen(this).drag(event.x())) {
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.minecraft != null
			&& MainMenuExitSlider.forScreen(this).release(event.x(), event.y(), this.minecraft::stop)) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public void removed() {
		MainMenuExitSlider.remove(this);
		super.removed();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_ESCAPE && MainMenuExitSlider.forScreen(this).cancel()) {
			return true;
		}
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
