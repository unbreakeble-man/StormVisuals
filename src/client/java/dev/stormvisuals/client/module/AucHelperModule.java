package dev.stormvisuals.client.module;

import dev.stormvisuals.client.StormVisualsClient;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

/**
 * AucHelper: при открытии аукциона (/ah или /ah search ...) сортирует товары
 * в контейнере от дешёвых к дорогим по строке "Цена:" в описании,
 * не трогая самый нижний ряд слотов (навигация/кнопки).
 */
public final class AucHelperModule {
	private static final long AH_COMMAND_WINDOW_MS = 15_000L;
	private static final long AH_SESSION_GRACE_MS = 2_500L;
	private static final Pattern COLOR_CODE_PATTERN = Pattern.compile("\u00A7.");

	private static VisualModule module;
	private static boolean commandListenerRegistered = false;

	private static volatile long lastAhCommandTimeMs = 0L;
	private static long lastAuctionScreenSeenMs = 0L;
	private static ChestMenu activeAuctionMenu = null;

	private static final WeakHashMap<ChestMenu, int[][]> originalCoords = new WeakHashMap<>();
	private static final WeakHashMap<ChestMenu, Long> lastFingerprints = new WeakHashMap<>();

	private AucHelperModule() {
	}

	public static synchronized void ensureRegistered(List<VisualModule> modules) {
		if (module == null) {
			module = new VisualModule(
				"AucHelper",
				"Сортирует товары на аукционе (/ah) от дешёвых к дорогим",
				Category.HUD,
				false
			);
			modules.add(module);
		}
		if (!commandListenerRegistered) {
			commandListenerRegistered = true;
			ClientSendMessageEvents.COMMAND.register(AucHelperModule::onCommandSent);
		}
	}

	public static boolean isEnabled() {
		return module != null && module.isEnabled();
	}

	private static void onCommandSent(String rawCommand) {
		if (rawCommand == null) {
			return;
		}
		String cmd = rawCommand.trim();
		if (cmd.startsWith("/")) {
			cmd = cmd.substring(1).trim();
		}
		String lower = cmd.toLowerCase(Locale.ROOT);
		if (lower.equals("ah") || lower.startsWith("ah ")) {
			lastAhCommandTimeMs = System.currentTimeMillis();
		}
	}

	public static void tick(Minecraft mc) {
		if (module == null || mc == null) {
			return;
		}
		if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) {
			activeAuctionMenu = null;
			return;
		}
		if (!(screen.getMenu() instanceof ChestMenu menu)) {
			activeAuctionMenu = null;
			return;
		}
		int rows = menu.getRowCount();
		if (rows < 2) {
			return;
		}
		int sortableCount = (rows - 1) * 9;
		if (menu.slots.size() < sortableCount) {
			return;
		}

		if (!module.isEnabled()) {
			restoreOriginalPositions(menu, sortableCount);
			return;
		}

		long[] prices = new long[sortableCount];
		int pricedCount = 0;
		long minPrice = Long.MAX_VALUE;
		long maxPrice = Long.MIN_VALUE;
		long fingerprint = 1125899906842597L;

		for (int i = 0; i < sortableCount; i++) {
			ItemStack stack = menu.slots.get(i).getItem();
			long price = extractPrice(stack, mc);
			prices[i] = price;
			if (price != Long.MAX_VALUE) {
				pricedCount++;
				if (price < minPrice) minPrice = price;
				if (price > maxPrice) maxPrice = price;
			}
			int itemId = stack.isEmpty() ? 0 : Item.getId(stack.getItem());
			fingerprint = fingerprint * 31L + itemId;
			fingerprint = fingerprint * 31L + stack.getCount();
			fingerprint = fingerprint * 31L + price;
		}

		if (pricedCount == 0) {
			if (activeAuctionMenu != menu) {
				// Одноразовая диагностика, если в слоте 0 есть предмет, но цена не распозналась
				ItemStack first = menu.slots.get(0).getItem();
				if (!first.isEmpty()) {
					activeAuctionMenu = menu;
					List<String> sample = new ArrayList<>();
					for (Component line : collectLines(first, mc)) {
						sample.add(line.getString());
					}
					StormVisualsClient.LOGGER.info(
						"[AucHelper] ChestMenu ({} rows) no prices found. Slot 0 = {}, lines = {}",
						rows, first.getItem(), sample
					);
				}
			}
			return;
		}

		activeAuctionMenu = menu;
		lastAuctionScreenSeenMs = System.currentTimeMillis();

		int[][] orig = originalCoords.get(menu);
		if (orig == null || orig.length != sortableCount) {
			orig = new int[sortableCount][2];
			for (int i = 0; i < sortableCount; i++) {
				Slot s = menu.slots.get(i);
				orig[i][0] = s.x;
				orig[i][1] = s.y;
			}
			originalCoords.put(menu, orig);
		}

		List<Integer> order = new ArrayList<>(sortableCount);
		for (int i = 0; i < sortableCount; i++) {
			order.add(i);
		}
		order.sort(Comparator.comparingLong((Integer idx) -> prices[idx]).thenComparingInt(Integer::intValue));

		Long prevFingerprint = lastFingerprints.get(menu);
		Slot firstSortedSlot = menu.slots.get(order.get(0));
		boolean layoutMatches = (firstSortedSlot.x == orig[0][0] && firstSortedSlot.y == orig[0][1]);
		if (prevFingerprint != null && prevFingerprint == fingerprint && layoutMatches) {
			return;
		}

		int movedCount = 0;
		for (int pos = 0; pos < sortableCount; pos++) {
			int slotIdx = order.get(pos);
			int targetX = orig[pos][0];
			int targetY = orig[pos][1];
			Slot current = menu.slots.get(slotIdx);
			if (current.x != targetX || current.y != targetY) {
				Slot moved = new Slot(current.container, current.getContainerSlot(), targetX, targetY);
				moved.index = current.index;
				menu.slots.set(slotIdx, moved);
				movedCount++;
			}
		}

		lastFingerprints.put(menu, fingerprint);
		StormVisualsClient.LOGGER.info(
			"[AucHelper] Sorted {} items (moved {} slots): min={}, max={}, cheapestSlot={} -> pos0",
			pricedCount, movedCount, minPrice, maxPrice, order.get(0)
		);
	}

	private static void restoreOriginalPositions(ChestMenu menu, int sortableCount) {
		int[][] orig = originalCoords.remove(menu);
		lastFingerprints.remove(menu);
		if (orig == null || orig.length != sortableCount) {
			return;
		}
		for (int i = 0; i < sortableCount; i++) {
			Slot current = menu.slots.get(i);
			int targetX = orig[i][0];
			int targetY = orig[i][1];
			if (current.x != targetX || current.y != targetY) {
				Slot restored = new Slot(current.container, current.getContainerSlot(), targetX, targetY);
				restored.index = current.index;
				menu.slots.set(i, restored);
			}
		}
	}

	public static boolean isUtilityModule(VisualModule m) {
		if (m == null) {
			return false;
		}
		String name = m.getName();
		return "AucHelper".equalsIgnoreCase(name)
			|| "AncientDebris".equalsIgnoreCase(name)
			|| "FakePlayer".equalsIgnoreCase(name);
	}

	private static List<Component> collectLines(ItemStack stack, Minecraft mc) {
		List<Component> result = new ArrayList<>();
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore != null) {
			if (lore.lines() != null && !lore.lines().isEmpty()) {
				result.addAll(lore.lines());
			} else if (lore.styledLines() != null && !lore.styledLines().isEmpty()) {
				result.addAll(lore.styledLines());
			}
		}
		try {
			List<Component> tooltip = stack.getTooltipLines(Item.TooltipContext.EMPTY, mc.player, TooltipFlag.NORMAL);
			if (tooltip != null && !tooltip.isEmpty()) {
				result.addAll(tooltip);
			}
		} catch (Throwable ignored) {
		}
		return result;
	}

	/**
	 * Извлекает цену из описания (lore/tooltip) предмета, ТОЛЬКО если это:
	 * 1) Активный товар аукциона ("Нажмите, чтобы купить", "Цена:", "Продавец:", "Истекает:"), ИЛИ
	 * 2) Купленный/убранный товар аукциона ("Причина:", "Товар:", "Цена:", "Продавец:") —
	 *    тогда он сохраняет свою цену и остаётся на том же месте, не падая вниз.
	 */
	private static long extractPrice(ItemStack stack, Minecraft mc) {
		if (stack == null || stack.isEmpty()) {
			return Long.MAX_VALUE;
		}
		List<Component> lines = collectLines(stack, mc);
		boolean hasClickToBuy = false;
		boolean hasPrice = false;
		boolean hasSeller = false;
		boolean hasExpires = false;
		boolean hasReason = false;
		boolean hasItemLabel = false;
		long parsedPrice = Long.MAX_VALUE;

		for (Component line : lines) {
			String raw = line.getString();
			if (raw == null || raw.isEmpty()) {
				continue;
			}
			String clean = COLOR_CODE_PATTERN.matcher(raw).replaceAll("");
			String lower = normalizeHomoglyphs(clean.toLowerCase(Locale.ROOT));

			if (lower.contains("нажмите, чтобы купить") || lower.contains("чтобы купить")) {
				hasClickToBuy = true;
			}
			if (lower.contains("продавец:")) {
				hasSeller = true;
			}
			if (lower.contains("истекает:")) {
				hasExpires = true;
			}
			if (lower.contains("причина:")) {
				hasReason = true;
			}
			if (lower.contains("товар:")) {
				hasItemLabel = true;
			}

			int idx = lower.indexOf("цена:");
			if (idx >= 0) {
				hasPrice = true;
				if (parsedPrice == Long.MAX_VALUE) {
					String after = clean.substring(idx + "цена:".length());
					long parsed = parseDigitsAsPrice(after);
					if (parsed >= 0L) {
						parsedPrice = parsed;
					}
				}
			}
		}

		boolean isActiveLot = hasClickToBuy && hasPrice && hasSeller && hasExpires;
		boolean isSoldOrRemovedLot = hasReason && hasItemLabel && hasPrice && hasSeller;
		return (isActiveLot || isSoldOrRemovedLot) ? parsedPrice : Long.MAX_VALUE;
	}

	private static String normalizeHomoglyphs(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			sb.append(switch (c) {
				case 'e' -> 'е';
				case 'a' -> 'а';
				case 'c' -> 'с';
				case 'o' -> 'о';
				case 'p' -> 'р';
				case 'x' -> 'х';
				default -> c;
			});
		}
		return sb.toString();
	}

	private static long parseDigitsAsPrice(String text) {
		StringBuilder digits = new StringBuilder();
		boolean started = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c >= '0' && c <= '9') {
				digits.append(c);
				started = true;
			} else if (started) {
				if (c == ',' || c == '.' || c == ' ' || c == '\u00A0' || c == '_') {
					continue;
				}
				break;
			}
		}
		if (digits.isEmpty()) {
			return -1L;
		}
		try {
			return Long.parseLong(digits.toString());
		} catch (NumberFormatException e) {
			return Long.MAX_VALUE - 1L;
		}
	}
}
