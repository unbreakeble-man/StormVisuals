package dev.stormvisuals.client.alt;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Monochrome Pro Gaussian-blurred AltManager screen for switching offline/cracked accounts.
 */
public final class AltManagerScreen extends Screen {
	@Nullable
	private final Screen parent;

	private long lastFrameNanos = 0L;
	private float openProgress = 0f;
	private boolean closing = false;

	private String nickInput = "";
	private boolean inputFocused = true;
	private float inputFocusAnim = 1f;

	private float scrollTarget = 0f;
	private float scrollCurrent = 0f;
	private float maxScroll = 0f;
	private float listX, listY, listW, listH;

	private String statusText = "";
	private boolean statusError = false;
	private long statusSetNanos = 0L;

	private final List<ClickZone> clickZones = new ArrayList<>();

	public AltManagerScreen(@Nullable Screen parent) {
		super(Component.literal("StormVisuals AltManager"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Custom procedural GLSL background renders in renderSafe!
	}

	@Override
	public void onClose() {
		if (!this.closing) {
			this.closing = true;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("AltManager", () -> renderSafe(graphics, mouseX, mouseY));
		SafeRenderGuard.renderStatusOverlay(graphics);
	}

	private void renderSafe(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long now = System.nanoTime();
		float dt = this.lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - this.lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		this.lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		this.clickZones.clear();

		DesignConfig d = DesignConfig.get();
		if (this.closing) {
			this.openProgress = Math.max(0f, this.openProgress - dt * 7.5f);
			if (this.openProgress <= 0.01f) {
				if (this.minecraft != null) {
					this.minecraft.gui.setScreen(this.parent);
				}
				return;
			}
		} else {
			this.openProgress = Math.min(1f, this.openProgress + dt * 5.2f);
		}
		float eased = AnimUtil.easeOutQuint(this.openProgress);
		this.scrollCurrent = AnimUtil.damp(this.scrollCurrent, this.scrollTarget, 14f, dt);
		this.inputFocusAnim = AnimUtil.damp(this.inputFocusAnim, this.inputFocused ? 1f : 0f, 13f, dt);

		GuiTheme theme = ThemeManager.get().active();
		ThemeManager tm = ThemeManager.get();
		AltManager am = AltManager.get();

		dev.stormvisuals.client.gui.menu.MenuBackdrop.renderCustomBg(
			graphics, this.width, this.height, mouseX, mouseY, time, this.minecraft != null && this.minecraft.level != null
		);

		float winW = Math.clamp(this.width * 0.72f, 380f, 510f);
		float winH = Math.clamp(this.height * 0.74f, 238f, 320f);
		float winX = (this.width - winW) * 0.5f;
		float winY = (this.height - winH) * 0.5f;
		float rad = tm.uiCornerRadius;

		boolean scaling = eased < 0.998f;
		if (scaling) {
			float scale = 0.94f + 0.06f * eased;
			float cx = winX + winW * 0.5f;
			float cy = winY + winH * 0.5f;
			graphics.pose().pushMatrix();
			graphics.pose().translate(cx, cy);
			graphics.pose().scale(scale, scale);
			graphics.pose().translate(-cx, -cy);
		}

		try {
			float sideW = Math.round(Math.clamp(winW * 0.37f, 152f, 182f));
			float rightX = winX + sideW;
			float rightW = winW - sideW;

			// Right body (1.5px overlap under sidebar for zero seam)
			Color4 bodyBg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.bodyAlphaBlur : 0.98f);
			if (tm.backgroundBlur) {
				Render2D.blurRect(graphics, rightX - 1.5f, winY, rightW + 1.5f, winH, 0f, rad, rad, 0f, bodyBg, eased);
			} else {
				Render2D.rect(rightX - 1.5f, winY, rightW + 1.5f, winH).radii(0f, rad, rad, 0f).color(bodyBg).alpha(eased).draw(graphics);
			}

			// Left sidebar
			Color4 sideBg = DesignConfig.resolveColor(d.sidebarColorOverride, theme.sidebarBg(), tm.backgroundBlur ? d.sidebarAlphaBlur : 0.96f);
			if (tm.backgroundBlur) {
				Render2D.blurRect(graphics, winX, winY, sideW, winH, rad, 0f, 0f, rad, sideBg, eased);
			} else {
				Render2D.rect(winX, winY, sideW, winH).radii(rad, 0f, 0f, rad).color(sideBg).alpha(eased).draw(graphics);
			}

			// Outer hairline border
			Render2D.rect(winX, winY, winW, winH)
				.radius(rad)
				.color(Color4.TRANSPARENT)
				.border(0.8f, 0x18FFFFFF)
				.borderAlign(BorderAlign.INNER)
				.alpha(eased)
				.draw(graphics);

			// ---- LEFT SIDEBAR: ACTIVE ACCOUNT + ADD/LOGIN FORM ----
			renderLeftPanel(graphics, am, theme, time, winX, winY, sideW, winH, eased, mouseX, mouseY);

			// ---- RIGHT BODY: HEADER + SAVED ACCOUNTS LIST ----
			renderRightPanel(graphics, am, theme, d, rightX, winY, rightW, winH, eased, scaling, mouseX, mouseY);

		} finally {
			if (scaling) {
				graphics.pose().popMatrix();
			}
		}
	}

	private void renderLeftPanel(
		GuiGraphicsExtractor graphics, AltManager am, GuiTheme theme, float time,
		float x, float y, float w, float h, float alpha, int mouseX, int mouseY
	) {
		float pad = 12f;
		float innerW = w - pad * 2f;
		float curY = y + 12f;

		// Header logo + title
		Render2D.squircle(x + pad, curY, 18f, 18f, 4.0f)
			.gradientDiagonal(theme.accent1(), theme.accent2())
			.alpha(alpha)
			.draw(graphics);
		Icons.USER.drawCentered(graphics, x + pad + 9f, curY + 9f, 10.5f, Color4.ofArgb(0xFF0D0D0F).mulAlpha(alpha));

		MsdfFonts.BOLD.draw(graphics, "AltManager", x + pad + 23f, curY + 1.5f, 9.4f, Color4.ofArgb(0xFFF8FAFC).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.draw(graphics, "Offline / Cracked", x + pad + 23f, curY + 11.5f, 6.4f, Color4.ofArgb(0xFF7B879D).mulAlpha(alpha).toArgb());
		curY += 27f;

		// Current Active Session Card
		String currentNick = am.getCurrentUsername();
		Render2D.rect(x + pad, curY, innerW, 34f)
			.radius(7.0f)
			.color(Color4.ofArgb(0xFF131419))
			.border(0.6f, Color4.ofArgb(0x16FFFFFF))
			.alpha(alpha)
			.draw(graphics);

		Render2D.circle(x + pad + 13f, curY + 17f, 7.5f)
			.color(avatarColor(currentNick))
			.alpha(alpha)
			.draw(graphics);
		String initial = currentNick.isEmpty() ? "?" : currentNick.substring(0, 1).toUpperCase();
		MsdfFonts.BOLD.drawCenteredXY(graphics, initial, x + pad + 13f, curY + 17f, 7.6f, Color4.ofArgb(0xFF0B0C10).mulAlpha(alpha).toArgb());

		String shownCurr = MsdfFonts.SEMIBOLD.truncate(currentNick, 8.0f, innerW - 32f);
		MsdfFonts.SEMIBOLD.draw(graphics, shownCurr, x + pad + 25f, curY + 7.5f, 8.0f, Color4.ofArgb(0xFFF8FAFC).mulAlpha(alpha).toArgb());

		// Active green dot + label
		Render2D.circle(x + pad + 27.5f, curY + 22.5f, 2.1f)
			.color(Color4.ofArgb(0xFF4ADE80))
			.alpha(alpha)
			.draw(graphics);
		MsdfFonts.MEDIUM.draw(graphics, "Активен • " + am.getCurrentUuidShort(), x + pad + 32.5f, curY + 19.2f, 6.2f, Color4.ofArgb(0xFF94A3B8).mulAlpha(alpha).toArgb());
		curY += 43f;

		// Nickname Input Field
		MsdfFonts.MEDIUM.draw(graphics, "Никнейм (3-16 символов)", x + pad, curY, 6.8f, Color4.ofArgb(0xFF94A3B8).mulAlpha(alpha).toArgb());
		curY += 10.5f;

		float boxH = 21f;
		boolean boxHov = isInside(mouseX, mouseY, x + pad, curY, innerW, boxH);
		Color4 boxBg = Color4.lerp(Color4.ofArgb(boxHov ? 0xFF191B22 : 0xFF121318), Color4.ofArgb(0xFF1B1D26), this.inputFocusAnim);
		Color4 boxBorder = Color4.lerp(Color4.ofArgb(0x16FFFFFF), theme.primary().withAlpha(0.55f), this.inputFocusAnim);

		Render2D.rect(x + pad, curY, innerW, boxH)
			.radius(5.5f)
			.color(boxBg)
			.border(0.75f, boxBorder)
			.alpha(alpha)
			.draw(graphics);

		float textY = curY + (boxH - MsdfFonts.MEDIUM.capHeight(7.8f)) * 0.5f;
		if (this.nickInput.isEmpty() && !this.inputFocused) {
			MsdfFonts.MEDIUM.draw(graphics, "Введите ник...", x + pad + 7f, textY, 7.8f, Color4.ofArgb(0xFF5A6478).mulAlpha(alpha).toArgb());
		} else {
			boolean blink = this.inputFocused && ((int) (time * 2.2f) % 2 == 0);
			String shown = this.nickInput + (blink ? "|" : "");
			MsdfFonts.MEDIUM.drawClippedFade(
				graphics, shown, x + pad + 7f, textY, 7.8f,
				Color4.ofArgb(0xFFF8FAFC).mulAlpha(alpha).toArgb(),
				x + pad + 7f, x + pad + innerW - 7f, 8f
			);
		}

		this.clickZones.add(new ClickZone(x + pad, curY, innerW, boxH, false, btn -> {
			if (btn == 0) this.inputFocused = true;
		}));
		curY += boxH + 8f;

		// Primary Button: Войти и сохранить
		drawActionButton(graphics, x + pad, curY, innerW, 20f, "Войти и сохранить", true, theme, alpha, mouseX, mouseY, () -> submitLogin(true));
		curY += 24.5f;

		// Secondary Button: Быстрый вход (without saving)
		drawActionButton(graphics, x + pad, curY, innerW, 18.5f, "Быстрый вход", false, theme, alpha, mouseX, mouseY, () -> submitLogin(false));
		curY += 23f;

		// Random Nickname Button
		drawActionButton(graphics, x + pad, curY, innerW, 18.5f, "Случайный ник", false, theme, alpha, mouseX, mouseY, () -> {
			this.nickInput = AltManager.generateRandomName();
			submitLogin(false);
		});

		// Status Toast at bottom of left panel
		if (!this.statusText.isEmpty()) {
			float age = (System.nanoTime() - this.statusSetNanos) / 1_000_000_000.0f;
			float stAlpha = age < 3.5f ? 1f : Math.max(0f, 1f - (age - 3.5f) * 1.5f);
			if (stAlpha > 0.02f) {
				float stY = y + h - 28f;
				Color4 stBg = this.statusError ? Color4.ofArgb(0x2AEF4444) : Color4.ofArgb(0x264ADE80);
				int stCol = this.statusError ? 0xFFFCA5A5 : 0xFF86EFAC;
				Render2D.rect(x + pad, stY, innerW, 17f)
					.radius(5.0f)
					.color(stBg)
					.alpha(stAlpha * alpha)
					.draw(graphics);
				String trunc = MsdfFonts.MEDIUM.truncate(this.statusText, 6.6f, innerW - 10f);
				MsdfFonts.MEDIUM.drawCenteredXY(
					graphics, trunc, x + pad + innerW * 0.5f, stY + 8.5f, 6.6f,
					Color4.ofArgb(stCol).mulAlpha(stAlpha * alpha).toArgb()
				);
			}
		}
	}

	private void renderRightPanel(
		GuiGraphicsExtractor graphics, AltManager am, GuiTheme theme, DesignConfig d,
		float x, float y, float w, float h, float alpha, boolean scaling, int mouseX, int mouseY
	) {
		List<AltManager.AltEntry> accounts = am.getAccounts();
		String currentNick = am.getCurrentUsername();

		// Header
		MsdfFonts.BOLD.draw(graphics, "Сохранённые аккаунты", x + 13f, y + 11f, 9.8f, Color4.ofArgb(0xFFF8FAFC).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.draw(
			graphics, "Всего: " + accounts.size() + "  •  Нажми на аккаунт для входа",
			x + 13f, y + 23.5f, 6.9f, Color4.ofArgb(0xFF7B879D).mulAlpha(alpha).toArgb()
		);

		// Back button in top-right
		float backW = 48f;
		float backH = 16.5f;
		float backX = x + w - 12f - backW;
		float backY = y + 12f;
		boolean backHov = isInside(mouseX, mouseY, backX, backY, backW, backH);
		Render2D.rect(backX, backY, backW, backH)
			.radius(5.0f)
			.color(Color4.ofArgb(backHov ? 0x26FFFFFF : 0x14FFFFFF))
			.alpha(alpha)
			.draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(
			graphics, "Назад", backX + backW * 0.5f, backY + backH * 0.5f, 7.1f,
			Color4.ofArgb(0xFFF1F5F9).mulAlpha(alpha).toArgb()
		);
		this.clickZones.add(new ClickZone(backX, backY, backW, backH, false, btn -> {
			if (btn == 0) onClose();
		}));

		// Scrollable accounts area
		this.listX = x + 12f;
		this.listY = y + 38f;
		this.listW = w - 24f;
		this.listH = h - 48f;

		if (accounts.isEmpty()) {
			MsdfFonts.MEDIUM.drawCenteredXY(
				graphics, "Пока нет сохранённых аккаунтов",
				this.listX + this.listW * 0.5f, this.listY + this.listH * 0.44f, 8.0f,
				Color4.ofArgb(0xFF64748B).mulAlpha(alpha).toArgb()
			);
			MsdfFonts.MEDIUM.drawCenteredXY(
				graphics, "Введи ник слева и нажми «Войти и сохранить»",
				this.listX + this.listW * 0.5f, this.listY + this.listH * 0.44f + 13f, 6.8f,
				Color4.ofArgb(0xFF4B5565).mulAlpha(alpha).toArgb()
			);
			this.maxScroll = 0f;
			this.scrollTarget = 0f;
			return;
		}

		float rowH = 30f;
		float gap = 5f;
		float totalH = accounts.size() * (rowH + gap) - gap + 4f;
		this.maxScroll = Math.max(0f, totalH - this.listH);
		this.scrollTarget = Math.clamp(this.scrollTarget, 0f, this.maxScroll);
		this.scrollCurrent = Math.clamp(this.scrollCurrent, 0f, this.maxScroll);

		if (!scaling) {
			graphics.enableScissor(
				(int) Math.floor(this.listX - 2f),
				(int) Math.floor(this.listY - 1f),
				(int) Math.ceil(this.listX + this.listW + 2f),
				(int) Math.ceil(this.listY + this.listH + 1f)
			);
		}
		try {
			boolean inList = isInside(mouseX, mouseY, this.listX, this.listY, this.listW, this.listH);
			for (int i = 0; i < accounts.size(); i++) {
				AltManager.AltEntry acc = accounts.get(i);
				float cy = this.listY - this.scrollCurrent + i * (rowH + gap);
				if (cy + rowH < this.listY - 4f || cy > this.listY + this.listH + 4f) {
					continue;
				}
				boolean active = acc.name != null && acc.name.equalsIgnoreCase(currentNick);
				boolean hov = inList && isInside(mouseX, mouseY, this.listX, cy, this.listW, rowH);

				Color4 cardBg = active
					? Color4.ofArgb(0xFF1D1E25)
					: Color4.ofArgb(hov ? 0xFF191A21 : 0xFF131317);
				Color4 borderCol = active
					? Color4.ofArgb(0x30FFFFFF)
					: Color4.ofArgb(hov ? 0x1AFFFFFF : 0x0CFFFFFF);

				Render2D.rect(this.listX, cy, this.listW, rowH)
					.radius(6.5f)
					.color(cardBg)
					.border(0.65f, borderCol)
					.borderAlign(BorderAlign.INNER)
					.alpha(alpha)
					.draw(graphics);

				// Avatar circle
				String nm = acc.name != null ? acc.name : "Player";
				Render2D.circle(this.listX + 15f, cy + rowH * 0.5f, 8.0f)
					.color(avatarColor(nm))
					.alpha(alpha)
					.draw(graphics);
				String ch = nm.isEmpty() ? "?" : nm.substring(0, 1).toUpperCase();
				MsdfFonts.BOLD.drawCenteredXY(graphics, ch, this.listX + 15f, cy + rowH * 0.5f, 7.8f, Color4.ofArgb(0xFF0B0C10).mulAlpha(alpha).toArgb());

				// Username & subtitle
				MsdfFonts.SEMIBOLD.draw(
					graphics, nm, this.listX + 29f, cy + 6.5f, 8.1f,
					Color4.ofArgb(active ? 0xFFFFFFFF : 0xFFE2E8F0).mulAlpha(alpha).toArgb()
				);
				MsdfFonts.MEDIUM.draw(
					graphics, active ? "Текущий аккаунт" : "Нажми, чтобы войти",
					this.listX + 29f, cy + 17.5f, 6.5f,
					Color4.ofArgb(active ? 0xFF4ADE80 : 0xFF7B879D).mulAlpha(alpha).toArgb()
				);

				// Delete button
				float delX = this.listX + this.listW - 20f;
				float delY = cy + (rowH - 14f) * 0.5f;
				boolean delHov = inList && isInside(mouseX, mouseY, delX, delY, 14f, 14f);
				Render2D.rect(delX, delY, 14f, 14f)
					.radius(4.0f)
					.color(Color4.ofArgb(delHov ? 0x36EF4444 : 0x10FFFFFF))
					.alpha(alpha)
					.draw(graphics);
				Icons.CLOSE.drawCentered(
					graphics, delX + 7f, delY + 7f, 6.8f,
					Color4.ofArgb(delHov ? 0xFFFCA5A5 : 0xFF8B95A8).mulAlpha(alpha)
				);

				// Favorite star button
				float favX = delX - 18f;
				float favY = delY;
				boolean favHov = inList && isInside(mouseX, mouseY, favX, favY, 14f, 14f);
				Render2D.rect(favX, favY, 14f, 14f)
					.radius(4.0f)
					.color(Color4.ofArgb(acc.favorite ? 0x24FACC15 : (favHov ? 0x18FFFFFF : 0x10FFFFFF)))
					.alpha(alpha)
					.draw(graphics);
				Render2D.star(favX + 7f, favY + 7f, 4.1f, 5, 0.48f)
					.color(Color4.ofArgb(acc.favorite ? 0xFFFACC15 : (favHov ? 0xFFD6DCE8 : 0xFF6B768B)))
					.alpha(alpha)
					.draw(graphics);

				// Click zones: card login FIRST, then fav & delete AFTER (reverse order = higher priority!)
				final String targetName = nm;
				this.clickZones.add(new ClickZone(this.listX, cy, this.listW, rowH, true, btn -> {
					if (btn == 0) {
						String err = am.loginOffline(targetName, false);
						if (err == null) {
							setStatus("Вход выполнен: " + targetName, false);
						} else {
							setStatus(err, true);
						}
					}
				}));
				this.clickZones.add(new ClickZone(favX, favY, 14f, 14f, true, btn -> {
					if (btn == 0) am.toggleFavorite(targetName);
				}));
				this.clickZones.add(new ClickZone(delX, delY, 14f, 14f, true, btn -> {
					if (btn == 0) {
						am.removeAccount(targetName);
						setStatus("Удалён: " + targetName, false);
					}
				}));
			}
		} finally {
			if (!scaling) {
				graphics.disableScissor();
			}
		}

		// Scrollbar
		if (this.maxScroll > 1f) {
			float trackH = this.listH - 6f;
			float thumbH = Math.max(20f, trackH * (this.listH / (this.listH + this.maxScroll)));
			float thumbY = this.listY + 3f + (this.scrollCurrent / this.maxScroll) * (trackH - thumbH);
			Render2D.rect(x + w - 5.5f, thumbY, 2.0f, thumbH)
				.radius(1.0f)
				.color(Color4.ofArgb(0x34CBD5E1))
				.alpha(alpha)
				.draw(graphics);
		}
	}

	private void drawActionButton(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		String label, boolean primary, GuiTheme theme, float alpha,
		int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		Color4 bg;
		int textCol;
		if (primary) {
			bg = hov ? Color4.WHITE : Color4.ofArgb(0xFFEAECEF);
			textCol = 0xFF0A0B0E;
		} else {
			bg = Color4.ofArgb(hov ? 0x22FFFFFF : 0xFF15161D);
			textCol = hov ? 0xFFFFFFFF : 0xFFD5DCE6;
		}
		Render2D.rect(x, y, w, h)
			.radius(5.5f)
			.color(bg)
			.border(primary ? 0f : 0.6f, Color4.ofArgb(hov ? 0x22FFFFFF : 0x10FFFFFF))
			.alpha(alpha)
			.draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(
			graphics, label, x + w * 0.5f, y + h * 0.5f, 7.4f,
			Color4.ofArgb(textCol).mulAlpha(alpha).toArgb()
		);
		this.clickZones.add(new ClickZone(x, y, w, h, false, btn -> {
			if (btn == 0) onClick.run();
		}));
	}

	private void submitLogin(boolean saveAlt) {
		String err = AltManager.get().loginOffline(this.nickInput, saveAlt);
		if (err != null) {
			setStatus(err, true);
		} else {
			setStatus("Вход выполнен: " + this.nickInput.trim(), false);
			if (saveAlt) {
				this.nickInput = "";
			}
		}
	}

	private void setStatus(String text, boolean error) {
		this.statusText = text;
		this.statusError = error;
		this.statusSetNanos = System.nanoTime();
	}

	private static Color4 avatarColor(String name) {
		int h = Math.abs(name == null ? 0 : name.toLowerCase().hashCode());
		float hue = (h % 360) / 360.0f;
		return Color4.hsb(hue, 0.30f, 0.88f, 1.0f);
	}

	// =========================================================================
	// INPUT
	// =========================================================================

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("AltManager.click", () -> {
			double mx = event.x();
			double my = event.y();
			int btn = event.button();
			this.inputFocused = false;

			for (int i = this.clickZones.size() - 1; i >= 0; i--) {
				ClickZone z = this.clickZones.get(i);
				if (z.inList && !isInside(mx, my, this.listX, this.listY, this.listW, this.listH)) {
					continue;
				}
				if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
					z.onClick.accept(btn);
					return true;
				}
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (isInside(mouseX, mouseY, this.listX, this.listY, this.listW, this.listH) && this.maxScroll > 0f) {
			this.scrollTarget = Math.clamp(this.scrollTarget - (float) scrollY * 26f, 0f, this.maxScroll);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return SafeRenderGuard.runInput("AltManager.key", () -> {
			int key = event.key();
			if (key == GLFW.GLFW_KEY_ESCAPE) {
				onClose();
				return true;
			}
			if (this.inputFocused) {
				boolean ctrl = (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
				if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
					submitLogin(true);
					return true;
				}
				if (key == GLFW.GLFW_KEY_BACKSPACE) {
					if (ctrl) {
						this.nickInput = "";
					} else if (!this.nickInput.isEmpty()) {
						this.nickInput = this.nickInput.substring(0, this.nickInput.length() - 1);
					}
					return true;
				}
				if (ctrl && key == GLFW.GLFW_KEY_V) {
					Minecraft mc = Minecraft.getInstance();
					if (mc != null && mc.keyboardHandler != null) {
						String clip = mc.keyboardHandler.getClipboard();
						if (clip != null) {
							for (int i = 0; i < clip.length() && this.nickInput.length() < 16; i++) {
								char c = clip.charAt(i);
								if (isAllowedNickChar(c)) {
									this.nickInput += c;
								}
							}
						}
					}
					return true;
				}
			}
			return super.keyPressed(event);
		}, false);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		return SafeRenderGuard.runInput("AltManager.char", () -> {
			if (this.inputFocused && this.nickInput.length() < 16) {
				String s = event.codepointAsString();
				if (s.length() == 1 && isAllowedNickChar(s.charAt(0))) {
					this.nickInput += s;
					return true;
				}
			}
			return super.charTyped(event);
		}, false);
	}

	private static boolean isAllowedNickChar(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	private record ClickZone(float x, float y, float w, float h, boolean inList, Consumer<Integer> onClick) {
	}
}
