package dev.stormvisuals.client.gui;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/**
 * HotSwap-safe helper holding selection state and Ctrl+A / C / V / D / X
 * editing hotkeys for the ClickGUI search popup.
 */
final class SearchInputHotkeys {
	private static boolean allSelected = false;

	private SearchInputHotkeys() {
	}

	static boolean isAllSelected() {
		return allSelected;
	}

	static void clearSelection() {
		allSelected = false;
	}

	/**
	 * Handles Ctrl+A / Ctrl+C / Ctrl+V / Ctrl+D / Ctrl+X and Backspace/Delete when allSelected is active.
	 * Returns the updated query string, or null if the key was not handled here.
	 */
	static String handleKey(int key, int modifiers, String currentQuery) {
		boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;

		if (ctrl) {
			if (key == GLFW.GLFW_KEY_A) {
				allSelected = !currentQuery.isEmpty();
				return currentQuery;
			}
			if (key == GLFW.GLFW_KEY_C) {
				if (!currentQuery.isEmpty()) {
					Minecraft mc = Minecraft.getInstance();
					if (mc != null && mc.keyboardHandler != null) {
						mc.keyboardHandler.setClipboard(currentQuery);
					}
				}
				return currentQuery;
			}
			if (key == GLFW.GLFW_KEY_X) {
				if (!currentQuery.isEmpty()) {
					Minecraft mc = Minecraft.getInstance();
					if (mc != null && mc.keyboardHandler != null) {
						mc.keyboardHandler.setClipboard(currentQuery);
					}
				}
				allSelected = false;
				return "";
			}
			if (key == GLFW.GLFW_KEY_D) {
				allSelected = false;
				return "";
			}
			if (key == GLFW.GLFW_KEY_V) {
				Minecraft mc = Minecraft.getInstance();
				String clip = (mc != null && mc.keyboardHandler != null) ? mc.keyboardHandler.getClipboard() : "";
				if (clip == null) clip = "";
				StringBuilder clean = new StringBuilder();
				for (int i = 0; i < clip.length(); i++) {
					char ch = clip.charAt(i);
					if (ch >= 32 && ch != 127) {
						clean.append(ch);
					}
				}
				String base = allSelected ? "" : currentQuery;
				allSelected = false;
				String merged = base + clean;
				if (merged.length() > 28) {
					merged = merged.substring(0, 28);
				}
				return merged;
			}
		}

		if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
			if (allSelected) {
				allSelected = false;
				return "";
			}
			if (key == GLFW.GLFW_KEY_BACKSPACE && !currentQuery.isEmpty()) {
				return ctrl ? "" : currentQuery.substring(0, currentQuery.length() - 1);
			}
			return currentQuery;
		}

		if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT
			|| key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END) {
			allSelected = false;
			return currentQuery;
		}

		return null;
	}

	/** Applies typed character, replacing the entire query if Ctrl+A selection is active. */
	static String applyTypedChar(String currentQuery, String typed) {
		String base = allSelected ? "" : currentQuery;
		allSelected = false;
		if (base.length() >= 28) {
			return base;
		}
		String merged = base + typed;
		return merged.length() > 28 ? merged.substring(0, 28) : merged;
	}
}
