package dev.stormvisuals.client.alt;

import dev.stormvisuals.client.alt.AltManager.AltEntry;
import dev.stormvisuals.client.alt.AltPageAnimations.Row;
import dev.stormvisuals.client.gui.AnimUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Per-screen transitions. Only rows inside the viewport need an exit animation. */
final class AltTransitions {
	static final float ROW = 28f;
	static final float STEP = 32f;
	private static final Map<AltManagerScreen, AltTransitions> PAGES = new WeakHashMap<>();

	static AltTransitions forPage(AltManagerScreen screen) {
		return PAGES.computeIfAbsent(screen, ignored -> new AltTransitions());
	}

	record Item(AltEntry entry, Row anim, float top, boolean leaving) {}

	final List<Item> items = new ArrayList<>();
	private List<AltEntry> previous = List.of();
	private String pendingLogin;
	private String lastInput = "";
	private long lastFrame;
	private float dt;
	float height, caret, edit, empty, exact, login, scroll;

	void revealAccount(String name) {
		pendingLogin = name;
		login = 1f;
	}

	void begin(float targetHeight, String input, float textWidth, boolean match, boolean noRows) {
		long now = System.nanoTime();
		dt = lastFrame == 0L ? 1f / 60f : Math.clamp((now - lastFrame) * 1e-9f, 0f, 0.05f);
		lastFrame = now;
		height = height == 0f ? targetHeight : AnimUtil.damp(height, targetHeight, 18f, dt);
		caret = AnimUtil.damp(caret, textWidth, 36f, dt);
		edit = input.equals(lastInput) ? AnimUtil.damp(edit, 0f, 15f, dt) : 1f;
		lastInput = input;
		empty = AnimUtil.damp(empty, noRows ? 1f : 0f, 14f, dt);
		exact = AnimUtil.damp(exact, match ? 1f : 0f, 22f, dt);
		login = Math.max(0f, login - dt * 2.6f);
	}

	// Favorites sort first, so even a newly added account can be below the fold.
	float scrollTarget(List<AltEntry> accounts, float target, float listH, float max) {
		if (pendingLogin != null) {
			for (int i = 0; i < accounts.size(); i++) {
				if (pendingLogin.equalsIgnoreCase(accounts.get(i).name)) {
					float top = i * STEP;
					target = Math.clamp(target, top + ROW - Math.max(ROW, listH), top);
					break;
				}
			}
			pendingLogin = null;
		}
		return Math.clamp(target, 0f, max);
	}

	void layout(AltPageAnimations animations, List<AltEntry> accounts, String current,
				float offset, float target, float listH) {
		scroll = AnimUtil.damp(scroll, Math.abs(target - offset) > 0.25f ? 1f : 0f, 14f, dt);
		boolean changed = !previous.equals(accounts);
		for (int i = items.size() - 1; i >= 0; i--) {
			Item item = items.get(i);
			if ((!changed && !item.leaving) || (changed && accounts.contains(item.entry))) {
				items.remove(i);
				continue;
			}
			// Freeze screen position while the remaining rows move into place.
			item.anim.appear = Math.max(0f, item.anim.appear - dt * 7.5f);
			if (item.anim.appear == 0f) items.remove(i);
			else if (!item.leaving) items.set(i, new Item(item.entry, item.anim, item.top, true));
		}
		previous = accounts;
		animations.setVisibleAccounts(accounts);
		Item foreground = null;
		for (int i = 0; i < accounts.size(); i++) {
			AltEntry entry = accounts.get(i);
			boolean selected = current.equalsIgnoreCase(entry.name);
			Row anim = animations.updateRow(entry, i * STEP, selected);
			float top = anim.y - offset;
			if (top + ROW < -5f || top > listH) {
				anim.hover = anim.favoriteHover = anim.deleteHover = 0f;
				continue;
			}
			Item item = new Item(entry, anim, top, false);
			// Draw the moving account last so its controls stay on top during sorting.
			if ((selected && login > 0f) || Math.abs(anim.favorite - (entry.favorite ? 1f : 0f)) > 0.01f) {
				if (foreground != null) items.add(foreground);
				foreground = item;
			} else {
				items.add(item);
			}
		}
		if (foreground != null) items.add(foreground);
	}
}
