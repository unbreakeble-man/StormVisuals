package dev.stormvisuals.client.module;

import dev.stormvisuals.client.render.Color4;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Clean, lightweight setting hierarchy modeled after Expensive / Nursultan / SystemDLC ClickGUIs.
 */
public abstract sealed class Setting permits
	Setting.BooleanSetting,
	Setting.SliderSetting,
	Setting.ModeSetting,
	Setting.MultiModeSetting,
	Setting.ColorSetting,
	Setting.ActionSetting {

	private final String name;
	private BooleanSupplier visibility = () -> true;

	protected Setting(String name) {
		this.name = name;
	}

	public String getName() {
		return this.name;
	}

	public boolean isVisible() {
		return this.visibility.getAsBoolean();
	}

	@SuppressWarnings("unchecked")
	public <T extends Setting> T visibleWhen(BooleanSupplier condition) {
		this.visibility = condition;
		return (T) this;
	}

	// ---- Boolean Toggle ----
	public static final class BooleanSetting extends Setting {
		private boolean value;
		public float anim;

		public BooleanSetting(String name, boolean defaultValue) {
			super(name);
			this.value = defaultValue;
			this.anim = defaultValue ? 1f : 0f;
		}

		public boolean get() {
			return this.value;
		}

		public void set(boolean value) {
			if (this.value != value) {
				this.value = value;
				dev.stormvisuals.client.config.ClientConfig.markDirty();
			}
		}

		public void toggle() {
			set(!this.value);
		}
	}

	// ---- Numeric Slider ----
	public static final class SliderSetting extends Setting {
		private float value;
		private final float min;
		private final float max;
		private final float step;
		private final String suffix;
		public float displayValue;
		public float hoverAnim = 0f;
		public float dragAnim = 0f;

		public SliderSetting(String name, float defaultValue, float min, float max, float step, String suffix) {
			super(name);
			this.min = min;
			this.max = max;
			this.step = Math.max(step, 0.001f);
			this.suffix = suffix;
			this.value = snap(defaultValue);
			this.displayValue = this.value;
		}

		public float get() {
			return this.value;
		}

		public void set(float raw) {
			float next = snap(raw);
			if (Float.compare(this.value, next) != 0) {
				this.value = next;
				dev.stormvisuals.client.config.ClientConfig.markDirty();
			}
		}

		public float getMin() {
			return this.min;
		}

		public float getMax() {
			return this.max;
		}

		public float getStep() {
			return this.step;
		}

		public String getSuffix() {
			return this.suffix;
		}

		public float normalized() {
			return Math.clamp((this.value - this.min) / Math.max(this.max - this.min, 0.0001f), 0f, 1f);
		}

		public String formattedValue() {
			if (this.step >= 1f) {
				return Math.round(this.value) + this.suffix;
			}
			if (this.step >= 0.1f) {
				return String.format(java.util.Locale.ROOT, "%.1f%s", this.value, this.suffix);
			}
			return String.format(java.util.Locale.ROOT, "%.2f%s", this.value, this.suffix);
		}

		private float snap(float raw) {
			float clamped = Math.clamp(raw, this.min, this.max);
			float stepped = Math.round((clamped - this.min) / this.step) * this.step + this.min;
			return Math.clamp(stepped, this.min, this.max);
		}
	}

	// ---- Single Mode Selector ----
	public static final class ModeSetting extends Setting {
		private final List<String> modes;
		private int index;
		public boolean expanded = false;
		public float expandAnim = 0f;
		public float hoverAnim = 0f;
		public float changeAnim = 1f;

		public ModeSetting(String name, String defaultMode, String... options) {
			super(name);
			this.modes = List.of(options);
			int idx = this.modes.indexOf(defaultMode);
			this.index = Math.max(0, idx);
		}

		public String get() {
			return this.modes.get(this.index);
		}

		public List<String> getModes() {
			return this.modes;
		}

		public boolean is(String mode) {
			return get().equalsIgnoreCase(mode);
		}

		public void set(String mode) {
			int idx = this.modes.indexOf(mode);
			if (idx >= 0 && this.index != idx) {
				this.index = idx;
				this.changeAnim = 0f;
				dev.stormvisuals.client.config.ClientConfig.markDirty();
			}
		}

		public void cycleNext() {
			this.index = (this.index + 1) % this.modes.size();
			this.changeAnim = 0f;
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}
	}

	// ---- Multi-Select Chips (like Expensive ModeListSetting) ----
	public static final class MultiModeSetting extends Setting {
		private final List<String> options;
		private final Set<String> selected = new LinkedHashSet<>();
		public final float[] chipAnims;

		public MultiModeSetting(String name, List<String> options, String... defaultSelected) {
			super(name);
			this.options = new ArrayList<>(options);
			this.chipAnims = new float[this.options.size()];
			for (String s : defaultSelected) {
				int idx = this.options.indexOf(s);
				if (idx >= 0) {
					this.selected.add(s);
					this.chipAnims[idx] = 1f;
				}
			}
		}

		public List<String> getOptions() {
			return this.options;
		}

		public boolean isEnabled(String option) {
			return this.selected.contains(option);
		}

		public void toggle(String option) {
			if (!this.selected.remove(option) && this.options.contains(option)) {
				this.selected.add(option);
			}
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}

		public void setSelected(List<String> values) {
			this.selected.clear();
			for (int i = 0; i < this.chipAnims.length; i++) {
				this.chipAnims[i] = 0f;
			}
			if (values == null) return;
			for (String s : values) {
				int idx = this.options.indexOf(s);
				if (idx >= 0) {
					this.selected.add(s);
					this.chipAnims[idx] = 1f;
				}
			}
		}

		public int selectedCount() {
			return this.selected.size();
		}
	}

	// ---- Inline Hue + Alpha Color Setting ----
	public static final class ColorSetting extends Setting {
		private float hue;
		private float saturation;
		private float brightness;
		private float alpha;
		public boolean expanded = false;
		public float expandAnim = 0f;
		public float hoverAnim = 0f;
		public float displayHue;
		public float displaySat;
		public float displayBri;
		public float displayAlpha;

		public ColorSetting(String name, float hue, float saturation, float brightness, float alpha) {
			super(name);
			this.hue = ((hue % 1f) + 1f) % 1f;
			this.saturation = Math.clamp(saturation, 0f, 1f);
			this.brightness = Math.clamp(brightness, 0f, 1f);
			this.alpha = Math.clamp(alpha, 0f, 1f);
			this.displayHue = this.hue;
			this.displaySat = this.saturation;
			this.displayBri = this.brightness;
			this.displayAlpha = this.alpha;
		}

		public float getHue() {
			return this.hue;
		}

		public void setHue(float hue) {
			this.hue = ((hue % 1f) + 1f) % 1f;
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}

		public float getSaturation() {
			return this.saturation;
		}

		public void setSaturation(float sat) {
			this.saturation = Math.clamp(sat, 0f, 1f);
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}

		public float getBrightness() {
			return this.brightness;
		}

		public void setBrightness(float bri) {
			this.brightness = Math.clamp(bri, 0f, 1f);
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}

		public float getAlpha() {
			return this.alpha;
		}

		public void setAlpha(float alpha) {
			this.alpha = Math.clamp(alpha, 0f, 1f);
			dev.stormvisuals.client.config.ClientConfig.markDirty();
		}

		public Color4 getColor() {
			return Color4.hsb(this.hue, this.saturation, this.brightness, this.alpha);
		}
	}

	// ---- Action Button (e.g. Open Crosshair Editor) ----
	public static final class ActionSetting extends Setting {
		private final String buttonLabel;
		private final Runnable action;
		public float hoverAnim = 0f;

		public ActionSetting(String name, String buttonLabel, Runnable action) {
			super(name);
			this.buttonLabel = buttonLabel;
			this.action = action;
		}

		public String getButtonLabel() {
			return this.buttonLabel;
		}

		public void trigger() {
			if (this.action != null) {
				this.action.run();
			}
		}
	}
}
