package dev.stormvisuals.client.alt;

import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.gui.menu.MenuBackdrop;
import dev.stormvisuals.client.gui.menu.SkinHeadCache;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Layout and rendering for the account manager page.
 */
final class CompactAltManagerUi {
	private CompactAltManagerUi() {
	}

	static boolean hasExactMatch(AltManager am, String query) {
		return resolveExistingName(am, query) != null;
	}

	static String resolveExistingName(AltManager am, String query) {
		if (query == null || query.isBlank()) {
			return null;
		}
		String trimmed = query.trim();
		for (AltManager.AltEntry entry : am.getAccounts()) {
			if (entry.name != null && entry.name.equalsIgnoreCase(trimmed)) {
				return entry.name;
			}
		}
		return null;
	}

	static List<AltManager.AltEntry> filterAccounts(AltManager am, String query) {
		List<AltManager.AltEntry> all = am.getAccounts();
		if (query == null || query.isBlank()) {
			return all;
		}
		String needle = query.trim().toLowerCase(Locale.ROOT);
		List<AltManager.AltEntry> out = new ArrayList<>();
		for (AltManager.AltEntry entry : all) {
			if (entry.name != null && entry.name.toLowerCase(Locale.ROOT).contains(needle)) {
				out.add(entry);
			}
		}
		return out;
	}

	static LayoutResult render(
		AltManagerScreen screen,
		GuiGraphicsExtractor graphics,
		int screenW, int screenH,
		int mouseX, int mouseY,
		float time,
		float eased,
		boolean closing,
		String nickInput,
		boolean inputFocused,
		float inputFocusAnim,
		float scrollCurrent,
		float scrollTarget,
		String statusText,
		boolean statusError,
		long statusSetNanos,
		ZoneAdder zoneAdder,
		Runnable onFocusInput,
		Runnable onAddNick,
		Consumer<String> onSelectAccount,
		Consumer<String> onToggleFavorite,
		Consumer<String> onDeleteAccount
	) {
		AltManager am = AltManager.get();
		Color4 accent = Color4.lerp(Color4.ofArgb(0xFF78AFFF), ThemeManager.get().active().primary(), 0.32f);
		AltPageAnimations animations = AltPageAnimations.begin(screen);
		AltTransitions motion = AltTransitions.forPage(screen);
		String query = nickInput.trim();
		List<AltManager.AltEntry> accounts = filterAccounts(am, query);
		int total = query.isEmpty() ? accounts.size() : am.getAccounts().size();
		String current = am.getCurrentUsername();
		boolean exact = hasExactMatch(am, query);
		boolean valid = AltManager.isValidUsername(query);
		boolean typing = !query.isEmpty();

		float cardW = Math.min(Math.clamp(screenW * 0.34f, 184f, 214f), Math.max(1f, screenW - 16f));
		float available = Math.max(1f, screenH - 54f);
		// Size to saved accounts, keeping the search box stationary while filtering.
		int capacity = Math.clamp((int) ((available - 64f) / AltTransitions.STEP), 1, 6);
		float targetH = 64f + Math.clamp(total, Math.min(3, capacity), capacity) * AltTransitions.STEP;
		motion.begin(Math.min(available, targetH), nickInput, MsdfFonts.MEDIUM.width(nickInput, 7.6f),
			exact, accounts.isEmpty());
		float cardH = Math.min(available, motion.height);
		float cardX = Math.round((screenW - cardW) * 0.5f);
		float offsetY = (1f - eased) * 9f;
		float cardY = (screenH - cardH) * 0.5f;
		float innerX = cardX + 10f;
		float innerW = cardW - 20f;
		float inputY = cardY + 29f;
		float inputH = 22f;
		float listX = innerX, listY = inputY + inputH + 7f, listW = innerW;
		float listH = Math.max(1f, cardH - 68f);
		float maxScroll = Math.max(0f, accounts.size() * AltTransitions.STEP - 4f - listH);
		float clampedScrollTarget = motion.scrollTarget(accounts, scrollTarget, listH, maxScroll);
		float clampedScrollCurrent = Math.clamp(scrollCurrent, 0f, maxScroll);
		motion.layout(animations, accounts, current, clampedScrollCurrent, clampedScrollTarget, listH);

		float age = (System.nanoTime() - statusSetNanos) * 1e-9f;
		float error = statusError ? Math.clamp(1f - age / 0.45f, 0f, 1f) : 0f;
		float pulse = (float) Math.sin(motion.login * Math.PI);
		float inputX = innerX + error * 2f * (float) Math.sin(age * 48f);
		float mx = closing ? -1f : mouseX;
		float my = closing ? -1f : mouseY - offsetY;
		ZoneAdder addZone = (x, y, w, h, inList, onClick) -> zoneAdder.add(x, y + offsetY, w, h, inList, onClick);

		// Blur samples are in screen coordinates, so submit them outside the translated pose.
		AltPanel.glass(graphics, cardX, cardY + offsetY, cardW, cardH, eased);
		AltPanel.status(graphics, statusText, statusError, age, cardX + cardW * 0.5f,
			cardY + cardH + offsetY + 5f, cardW, eased);
		graphics.pose().pushMatrix();
		try {
			graphics.pose().translate(0f, offsetY);
			float headerY = cardY + 15f;
			animations.backHover = animations.approach(animations.backHover,
				isInside(mx, my, innerX - 2f, headerY - 10f, 20f, 20f));
			String count = typing ? accounts.size() + "/" + total : Integer.toString(total);
			AltPanel.header(graphics, innerX, headerY, innerW, animations.backHover, count, current, pulse, eased);
			addZone.add(innerX - 2f, headerY - 10f, 20f, 20f, false, btn -> {
				if (btn == 0) screen.onClose();
			});

			animations.inputHover = animations.approach(animations.inputHover,
				isInside(mx, my, inputX, inputY, innerW, inputH));
			animations.plusReveal = animations.approach(animations.plusReveal, typing);
			float focus = Math.max(inputFocusAnim, animations.inputHover * 0.45f);
			Color4 border = Color4.lerp(Color4.ofArgb(0x24D3E4FF), accent.withAlpha(0.70f), focus);
			Render2D.rect(inputX, inputY, innerW, inputH).radius(7f)
				.color(Color4.lerp(Color4.ofArgb(0x66030D22), Color4.ofArgb(0x99132C52), focus))
				.border(0.7f, Color4.lerp(border, Color4.ofArgb(0xFFFF8898), error))
				.borderAlign(BorderAlign.INNER)
				.glow(5f, accent.withAlpha(0.10f * focus + 0.13f * motion.edit)).alpha(eased).draw(graphics);

			float mid = inputY + inputH * 0.5f;
			Icons.SEARCH.drawCentered(graphics, inputX + 11f, mid, 9f + motion.edit,
				Color4.lerp(Color4.ofArgb(0xFFA6B9D9), accent, focus).mulAlpha(eased));
			float textX = inputX + 21f;
			float textY = mid - MsdfFonts.MEDIUM.capHeight(7.6f) * 0.5f;
			float limit = inputX + innerW - 24f;
			if (!typing) {
				String hint = StormLang.tr("Поиск или новый ник", "Search or add a name", "Szukaj lub dodaj nick");
				MsdfFonts.MEDIUM.draw(graphics, hint, textX + 2.5f * focus, textY, 7.6f,
					Color4.ofArgb(0xFFA4BAD9).mulAlpha(eased * (1f - animations.plusReveal)).toArgb());
			} else {
				MsdfFonts.MEDIUM.drawClippedFade(graphics, nickInput, textX, textY, 7.6f,
					Color4.WHITE.mulAlpha(eased).toArgb(), textX, limit, 5f);
			}
			float caretAlpha = Math.max(motion.edit, 0.55f + 0.45f * (float) Math.cos(time * Math.TAU));
			if (inputFocused || inputFocusAnim > 0.01f) {
				Render2D.rect(Math.min(limit, textX + motion.caret + (typing ? 1f : 0f)), mid - 4.5f, 0.85f, 9f)
					.radius(0.4f).color(accent).alpha(caretAlpha * inputFocusAnim * eased).draw(graphics);
			}
			addZone.add(inputX, inputY, innerW, inputH, false, btn -> {
				if (btn == 0) onFocusInput.run();
			});

			float plusX = inputX + innerW - 19f + (1f - animations.plusReveal) * 4f;
			animations.plusHover = animations.approach(animations.plusHover,
				typing && isInside(mx, my, plusX - 1f, mid - 9f, 18f, 18f));
			if (animations.plusReveal > 0.01f) {
				float a = eased * animations.plusReveal;
				float cx = plusX + 8f;
				Render2D.rect(plusX, mid - 8f, 16f, 16f).radius(5f)
					.color(valid ? accent.withAlpha(0.32f + 0.24f * animations.plusHover) : Color4.ofArgb(0x12FFFFFF))
					.alpha(a).draw(graphics);
				Color4 ink = valid ? Color4.WHITE : Color4.ofArgb(0xFF93A8C7);
				drawPlusIcon(graphics, cx, mid, 3.3f + animations.plusHover * 0.5f, 1.2f,
					ink.mulAlpha(a * (1f - motion.exact)));
				Color4 arrow = ink.mulAlpha(a * motion.exact);
				if (motion.exact > 0.01f) {
					float end = cx + 2f + animations.plusHover;
					Render2D.capsule(end - 5f, mid, end + 1f, mid, 0.6f).color(arrow).draw(graphics);
					Render2D.capsule(end - 1.8f, mid - 2.8f, end + 1f, mid, 0.6f).color(arrow).draw(graphics);
					Render2D.capsule(end - 1.8f, mid + 2.8f, end + 1f, mid, 0.6f).color(arrow).draw(graphics);
				}
				if (typing) {
					addZone.add(plusX - 1f, mid - 9f, 18f, 18f, false, btn -> {
						if (btn == 0) onAddNick.run();
					});
				}
			}

			graphics.enableScissor((int) Math.floor(listX - 1f), (int) Math.floor(listY),
				(int) Math.ceil(listX + listW + 1f), (int) Math.ceil(listY + listH));
			try {
				boolean inList = isInside(mx, my, listX, listY, listW, listH);
				for (AltTransitions.Item item : motion.items) {
					AltPageAnimations.Row anim = item.anim();
					String nm = item.entry().name;
					float delay = Math.clamp(item.top() / listH, 0f, 1f) * 0.35f;
					float reveal = anim.appear * Math.clamp((eased - delay) / (1f - delay), 0f, 1f);
					if (reveal < 0.005f) continue;
					float rowH = AltTransitions.ROW;
					float cy = listY + item.top() + (item.leaving() ? 0f : (1f - reveal) * 5f);
					float rowX = listX - (item.leaving() ? (1f - anim.appear) * 18f : 0f);
					boolean over = inList && !item.leaving() && isInside(mx, my, rowX, cy, listW, rowH);
					anim.hover = animations.approach(anim.hover, over);
					float active = anim.selected;
					float hit = current.equalsIgnoreCase(nm) ? pulse : 0f;
					Color4 rowBg = Color4.lerp(Color4.ofArgb(0x0CDBE9FF), Color4.ofArgb(0x23DBE9FF), anim.hover);
					Render2D.rect(rowX, cy, listW, rowH).radius(7.5f)
						.gradientHorizontal(Color4.lerp(rowBg, accent.withAlpha(0.28f + 0.12f * hit), active),
							Color4.lerp(rowBg, accent.withAlpha(0.10f + 0.08f * anim.hover), active))
						.border(0.6f, Color4.lerp(Color4.WHITE.withAlpha(0.04f + 0.09f * anim.hover),
							accent.withAlpha(0.52f + 0.33f * hit), active))
						.borderAlign(BorderAlign.INNER).alpha(reveal).draw(graphics);

					// Rounded player head skin avatar (left)
					float avSize = 17.5f + anim.hover + 1.7f * hit;
					float avX = rowX + 14f - avSize * 0.5f;
					float avY = cy + (rowH - avSize) * 0.5f;
					Identifier headTex = SkinHeadCache.getHeadTexture(nm);
					if (headTex != null) {
						Render2D.roundedTexture(graphics, headTex, avX, avY, avSize, avSize, 4.2f, 0f, 0f, 1f, 1f, reveal);
						Render2D.rect(avX, avY, avSize, avSize)
							.radius(4.2f)
							.color(Color4.TRANSPARENT)
							.border(0.55f, Color4.lerp(Color4.ofArgb(0x22FFFFFF), accent.withAlpha(0.65f), anim.selected))
							.borderAlign(BorderAlign.INNER)
							.alpha(reveal)
							.draw(graphics);
					} else {
						Render2D.rect(avX, avY, avSize, avSize)
							.radius(4.2f)
							.color(MenuBackdrop.avatarColor(nm))
							.alpha(reveal)
							.draw(graphics);
						String initial = nm.isEmpty() ? "?" : nm.substring(0, 1).toUpperCase(Locale.ROOT);
						MsdfFonts.BOLD.drawCenteredXY(
							graphics, initial, avX + avSize * 0.5f, avY + avSize * 0.5f, 7.8f,
							Color4.ofArgb(0xFF0C0E14).mulAlpha(reveal).toArgb()
						);
					}

					AltPanel.check(graphics, avX + avSize - 1f, avY + avSize - 1f, active, reveal);

					float centerY = cy + rowH * 0.5f;
					float delX = rowX + listW - 13f;
					float favX = delX - 19f;
					anim.deleteHover = animations.approach(anim.deleteHover,
						over && isInside(mx, my, delX - 9f, centerY - 9f, 18f, 18f));
					anim.favoriteHover = animations.approach(anim.favoriteHover,
						over && isInside(mx, my, favX - 9f, centerY - 9f, 18f, 18f));
					float nameX = rowX + 29.5f + anim.hover * 1.2f;
					String shown = MsdfFonts.SEMIBOLD.truncate(nm, 7.9f, favX - 12f - nameX);
					MsdfFonts.SEMIBOLD.draw(graphics, shown, nameX, centerY - MsdfFonts.SEMIBOLD.capHeight(7.9f) * 0.5f,
						7.9f, Color4.lerp(Color4.ofArgb(0xFFD7E4F8), Color4.WHITE, active + anim.hover).mulAlpha(reveal).toArgb());

					float pop = 4f * anim.favorite * (1f - anim.favorite);
					Color4 muted = Color4.lerp(Color4.ofArgb(0xFF829ABA), Color4.ofArgb(0xFFB4C9E6), anim.hover);
					Color4 gold = Color4.ofArgb(0xFFFFD276);
					Color4 star = Color4.lerp(Color4.lerp(muted, Color4.WHITE, anim.favoriteHover), gold, anim.favorite);
					Render2D.rect(favX - 8f, centerY - 8f, 16f, 16f).radius(5f)
						.color(star.withAlpha(0.13f)).alpha(anim.favoriteHover * reveal).draw(graphics);
					Render2D.star(favX, centerY, 4.8f + 0.55f * anim.favoriteHover + 1.4f * pop, 5, 0.52f)
						.rotationDeg(-90f + pop * 26f).color(star.withAlpha(anim.favorite))
						.border(0.85f, star).borderAlign(BorderAlign.CENTER).alpha(reveal).draw(graphics);

					Render2D.rect(delX - 8f, centerY - 8f, 16f, 16f).radius(5f)
						.color(0x32F45870).alpha(anim.deleteHover * reveal).draw(graphics);
					drawTrashIcon(graphics, delX, centerY - anim.deleteHover,
						Color4.lerp(muted, Color4.ofArgb(0xFFFF8598), anim.deleteHover).mulAlpha(reveal));

					if (item.leaving() || reveal < 0.2f) continue;
					addZone.add(rowX, cy, listW, rowH, true, btn -> {
						if (btn == 0) onSelectAccount.accept(nm);
					});
					addZone.add(favX - 9f, centerY - 9f, 18f, 18f, true, btn -> {
						if (btn == 0) onToggleFavorite.accept(nm);
					});
					addZone.add(delX - 9f, centerY - 9f, 18f, 18f, true, btn -> {
						if (btn == 0) onDeleteAccount.accept(nm);
					});
				}

				if (accounts.isEmpty()) {
					float fade = Math.clamp((motion.empty - 0.45f) / 0.55f, 0f, 1f);
					AltPanel.empty(graphics, listX + listW * 0.5f, listY + listH * 0.5f + (1f - fade) * 5f,
						typing, typing && !valid, fade * eased, listH);
				}
			} finally {
				graphics.disableScissor();
			}

			if (maxScroll > 0.5f) {
				float thumbH = Math.min(listH, Math.max(15f, listH * listH / (listH + maxScroll)));
				float thumbY = listY + clampedScrollCurrent / maxScroll * (listH - thumbH);
				Render2D.rect(cardX + cardW - 5.5f, thumbY, 1.5f, thumbH).radius(0.75f)
					.color(Color4.lerp(Color4.ofArgb(0x55CBDCFF), accent, motion.scroll))
					.alpha(eased).draw(graphics);
			}
		} finally {
			graphics.pose().popMatrix();
		}

		return new LayoutResult(listX, listY + offsetY, listW, listH,
			maxScroll, clampedScrollCurrent, clampedScrollTarget);
	}

	private static void drawPlusIcon(
		GuiGraphicsExtractor graphics, float cx, float cy, float halfLen, float thick, Color4 color
	) {
		float r = thick * 0.5f;
		Render2D.capsule(cx - halfLen, cy, cx + halfLen, cy, r).color(color).draw(graphics);
		Render2D.capsule(cx, cy - halfLen, cx, cy + halfLen, r).color(color).draw(graphics);
	}

	private static void drawTrashIcon(GuiGraphicsExtractor graphics, float cx, float cy, Color4 color) {
		// Top handle
		Render2D.rect(cx - 1.35f, cy - 4.1f, 2.7f, 0.95f)
			.radius(0.45f)
			.color(color)
			.draw(graphics);
		// Lid bar
		Render2D.rect(cx - 3.65f, cy - 2.95f, 7.3f, 1.05f)
			.radius(0.5f)
			.color(color)
			.draw(graphics);
		// Bin outline (crisp hollow rounded bucket)
		Render2D.rect(cx - 2.85f, cy - 1.55f, 5.7f, 5.45f)
			.radii(0.45f, 0.45f, 1.45f, 1.45f)
			.color(Color4.TRANSPARENT)
			.border(0.95f, color)
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);
		// Inner vertical ribs
		Render2D.rect(cx - 1.1f, cy - 0.15f, 0.72f, 2.65f)
			.radius(0.35f)
			.color(color.mulAlpha(0.85f))
			.draw(graphics);
		Render2D.rect(cx + 0.38f, cy - 0.15f, 0.72f, 2.65f)
			.radius(0.35f)
			.color(color.mulAlpha(0.85f))
			.draw(graphics);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	@FunctionalInterface
	interface ZoneAdder {
		void add(float x, float y, float w, float h, boolean inList, Consumer<Integer> onClick);
	}

	record LayoutResult(
		float listX, float listY, float listW, float listH,
		float maxScroll, float scrollCurrent, float scrollTarget
	) {
	}
}
