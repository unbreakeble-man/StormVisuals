package dev.stormvisuals.client.alt;

import dev.stormvisuals.client.gui.AnimUtil;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

final class AltPageAnimations {
	private static final Map<AltManagerScreen, AltPageAnimations> PAGES = new WeakHashMap<>();

	private final Map<AltManager.AltEntry, Row> rows = new HashMap<>();
	private List<AltManager.AltEntry> visibleAccounts = List.of();
	private long lastFrameNanos;
	private float dt;
	float backHover;
	float inputHover;
	float plusReveal;
	float plusHover;

	static AltPageAnimations begin(AltManagerScreen screen) {
		AltPageAnimations page = PAGES.computeIfAbsent(screen, ignored -> new AltPageAnimations());
		long now = System.nanoTime();
		page.dt = page.lastFrameNanos == 0L
			? 1f / 60f
			: Math.clamp((now - page.lastFrameNanos) / 1_000_000_000f, 0f, 0.05f);
		page.lastFrameNanos = now;
		return page;
	}

	void setVisibleAccounts(List<AltManager.AltEntry> accounts) {
		if (!this.visibleAccounts.equals(accounts)) {
			this.rows.keySet().retainAll(new HashSet<>(accounts));
			this.visibleAccounts = accounts;
		}
	}

	float approach(float value, boolean target) {
		return AnimUtil.damp(value, target ? 1f : 0f, 18f, this.dt);
	}

	Row updateRow(AltManager.AltEntry account, float targetY, boolean selected) {
		Row row = this.rows.computeIfAbsent(account, ignored -> new Row(targetY, account.favorite, selected));
		row.y = AnimUtil.damp(row.y, targetY, 17f, this.dt);
		row.appear = Math.min(1f, row.appear + 5f * this.dt);
		row.selected = approach(row.selected, selected);
		row.favorite = approach(row.favorite, account.favorite);
		return row;
	}

	static final class Row {
		float y;
		float appear;
		float selected;
		float favorite;
		float hover;
		float favoriteHover;
		float deleteHover;

		Row(float y, boolean favorite, boolean selected) {
			this.y = y;
			this.favorite = favorite ? 1f : 0f;
			this.selected = selected ? 1f : 0f;
		}
	}
}
