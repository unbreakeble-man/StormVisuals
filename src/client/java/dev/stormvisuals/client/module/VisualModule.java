package dev.stormvisuals.client.module;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Base class for StormVisuals modules shown in the ClickGUI and ArrayList.
 */
public class VisualModule {
	private final String name;
	private final String description;
	private final Category category;
	private final List<Setting> settings = new ArrayList<>();

	private boolean enabled;
	private int keyCode = GLFW.GLFW_KEY_UNKNOWN;
	private boolean expanded = false;
	private boolean favorite = false;

	// UI animation state (updated smoothly per frame in ClickGUI / HUD)
	public float toggleAnim = 0f;
	public float expandAnim = 0f;
	public float hoverAnim = 0f;
	public float arrayAnim = 0f;
	public float descScroll = 0f;
	public float descHoverTime = 0f;

	public VisualModule(String name, String description, Category category, boolean defaultEnabled) {
		this.name = name;
		this.description = description;
		this.category = category;
		this.enabled = defaultEnabled;
		this.toggleAnim = defaultEnabled ? 1f : 0f;
		this.arrayAnim = defaultEnabled ? 1f : 0f;
	}

	public <T extends Setting> T addSetting(T setting) {
		this.settings.add(setting);
		return setting;
	}

	public String getName() {
		return this.name;
	}

	public String getDescription() {
		return this.description;
	}

	public Category getCategory() {
		return this.category;
	}

	public List<Setting> getSettings() {
		return Collections.unmodifiableList(this.settings);
	}

	public boolean hasSettings() {
		return !this.settings.isEmpty();
	}

	public boolean isEnabled() {
		return this.enabled;
	}

	public void setEnabled(boolean enabled) {
		if (this.enabled != enabled) {
			this.enabled = enabled;
			dev.stormvisuals.client.hud.NotificationManager.get().pushModuleToggle(this.name, this.enabled);
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}
	}

	public void setEnabledSilent(boolean enabled) {
		this.enabled = enabled;
		this.toggleAnim = enabled ? 1f : 0f;
		this.arrayAnim = enabled ? 1f : 0f;
	}

	public void toggle() {
		setEnabled(!this.enabled);
	}

	public boolean isExpanded() {
		return this.expanded;
	}

	public boolean isFavorite() {
		return this.favorite;
	}

	public void setFavorite(boolean favorite) {
		if (this.favorite != favorite) {
			this.favorite = favorite;
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}
	}

	public void setFavoriteSilent(boolean favorite) {
		this.favorite = favorite;
	}

	public void toggleFavorite() {
		setFavorite(!this.favorite);
	}

	public void setExpanded(boolean expanded) {
		this.expanded = expanded;
	}

	public void toggleExpanded() {
		if (hasSettings()) {
			this.expanded = !this.expanded;
		}
	}

	public int getKeyCode() {
		return this.keyCode;
	}

	public void setKeyCode(int keyCode) {
		if (this.keyCode != keyCode) {
			this.keyCode = keyCode;
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}
	}

	public void setKeyCodeSilent(int keyCode) {
		this.keyCode = keyCode;
	}

	public String getKeyName() {
		if (this.keyCode == GLFW.GLFW_KEY_UNKNOWN || this.keyCode <= 0) {
			return "NONE";
		}
		return switch (this.keyCode) {
			case GLFW.GLFW_KEY_LEFT_SHIFT -> "LSHIFT";
			case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RSHIFT";
			case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCTRL";
			case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCTRL";
			case GLFW.GLFW_KEY_LEFT_ALT -> "LALT";
			case GLFW.GLFW_KEY_RIGHT_ALT -> "RALT";
			case GLFW.GLFW_KEY_SPACE -> "SPACE";
			case GLFW.GLFW_KEY_TAB -> "TAB";
			case GLFW.GLFW_KEY_CAPS_LOCK -> "CAPS";
			default -> {
				String key = GLFW.glfwGetKeyName(this.keyCode, 0);
				if (key != null && !key.isBlank()) {
					yield key.toUpperCase(java.util.Locale.ROOT);
				}
				if (this.keyCode >= GLFW.GLFW_KEY_F1 && this.keyCode <= GLFW.GLFW_KEY_F12) {
					yield "F" + (this.keyCode - GLFW.GLFW_KEY_F1 + 1);
				}
				yield "K" + this.keyCode;
			}
		};
	}
}
