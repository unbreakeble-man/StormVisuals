package dev.stormvisuals.client.alt;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.menu.MenuBackdrop;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.lang.StormLang;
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
 * Standalone page for switching and managing offline accounts.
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
		boolean inWorld = this.minecraft != null && this.minecraft.level != null;
		MenuBackdrop.renderAtmosphere(graphics, this.width, this.height, 0f, inWorld);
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

		if (this.closing) {
			this.openProgress = Math.max(0f, this.openProgress - dt * 5.4f);
			if (this.openProgress == 0f && this.minecraft != null) {
				this.minecraft.schedule(() -> {
					if (this.minecraft.gui.screen() == this) {
						this.minecraft.gui.setScreen(this.parent);
					}
				});
			}
		} else {
			this.openProgress = Math.min(1f, this.openProgress + dt * 3.8f);
		}

		float eased = this.openProgress * this.openProgress * (3f - 2f * this.openProgress);
		this.scrollCurrent = AnimUtil.damp(this.scrollCurrent, this.scrollTarget, 14f, dt);
		this.inputFocusAnim = AnimUtil.damp(this.inputFocusAnim, this.inputFocused ? 1f : 0f, 13f, dt);

		AltManager am = AltManager.get();

		CompactAltManagerUi.LayoutResult layout = CompactAltManagerUi.render(
			this,
			graphics,
			this.width, this.height,
			mouseX, mouseY,
			time,
			eased,
			this.closing,
			this.nickInput,
			this.inputFocused,
			this.inputFocusAnim,
			this.scrollCurrent,
			this.scrollTarget,
			this.statusText,
			this.statusError,
			this.statusSetNanos,
			(x, y, w, h, inList, onClick) -> this.clickZones.add(new ClickZone(x, y, w, h, inList, onClick)),
			() -> this.inputFocused = true,
			() -> {
				this.inputFocused = true;
				submitLogin(true);
			},
			name -> {
				String err = am.loginOffline(name, false);
				if (err == null) {
					AltTransitions.forPage(this).revealAccount(name);
					setStatus(StormLang.t("alt.status.logged_in") + name, false);
				} else {
					setStatus(err, true);
				}
			},
			am::toggleFavorite,
			name -> {
				am.removeAccount(name);
				setStatus(StormLang.t("alt.status.removed") + name, false);
			}
		);

		this.listX = layout.listX();
		this.listY = layout.listY();
		this.listW = layout.listW();
		this.listH = layout.listH();
		this.maxScroll = layout.maxScroll();
		this.scrollCurrent = layout.scrollCurrent();
		this.scrollTarget = layout.scrollTarget();
	}

	private void submitLogin(boolean saveAlt) {
		String trimmed = this.nickInput.trim();
		if (trimmed.isEmpty()) {
			setStatus(StormLang.t("alt.err.empty"), true);
			return;
		}
		String resolved = CompactAltManagerUi.resolveExistingName(AltManager.get(), trimmed);
		String target = resolved != null ? resolved : trimmed;
		String err = AltManager.get().loginOffline(target, saveAlt);
		if (err != null) {
			setStatus(err, true);
		} else {
			setStatus(StormLang.t("alt.status.logged_in") + target, false);
			this.nickInput = "";
			AltTransitions.forPage(this).revealAccount(target);
		}
	}

	private void setStatus(String text, boolean error) {
		this.statusText = text;
		this.statusError = error;
		this.statusSetNanos = System.nanoTime();
	}

	// =========================================================================
	// INPUT
	// =========================================================================

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("AltManager.click", () -> {
			if (this.closing) return true;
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
		if (this.closing) return true;
		if (isInside(mouseX, mouseY, this.listX, this.listY, this.listW, this.listH) && this.maxScroll > 0f) {
			this.scrollTarget = Math.clamp(this.scrollTarget - (float) scrollY * AltTransitions.STEP, 0f, this.maxScroll);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return SafeRenderGuard.runInput("AltManager.key", () -> {
			if (this.closing) return true;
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
					this.scrollTarget = 0f;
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
							this.scrollTarget = 0f;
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
			if (this.closing) return true;
			if (this.inputFocused && this.nickInput.length() < 16) {
				String s = event.codepointAsString();
				if (s.length() == 1 && isAllowedNickChar(s.charAt(0))) {
					this.nickInput += s;
					this.scrollTarget = 0f;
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
