package dev.stormvisuals.client.gui.menu;

import com.mojang.blaze3d.platform.NativeImage;
import dev.stormvisuals.client.alt.AltManager;
import dev.stormvisuals.client.alt.AltManagerScreen;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Compact, vanilla-proportioned Monochrome Pro Server List with sharp 1:1 Minecraft fonts,
 * GPU-rounded real 64x64 favicons, live ping bars, hover tooltips, and inline Add/Edit/Direct modals.
 */
public final class StormServerListScreen extends Screen {
	private static final ExecutorService PING_POOL = Executors.newFixedThreadPool(4, r -> {
		Thread t = new Thread(r, "StormVisuals-ServerPinger");
		t.setDaemon(true);
		return t;
	});

	private enum ModalMode {
		NONE,
		ADD,
		EDIT,
		DIRECT
	}

	private static final class CachedFavicon {
		final FaviconTexture texture;
		byte[] lastBytes;

		CachedFavicon(FaviconTexture texture) {
			this.texture = texture;
		}
	}

	@Nullable
	private final Screen parent;
	private final ServerStatusPinger pinger = new ServerStatusPinger();
	private final Map<String, CachedFavicon> favicons = new HashMap<>();
	private ServerList serverList;

	private int selectedIndex = -1;
	private long lastFrameNanos = 0L;
	private float openProgress = 0f;
	private boolean closing = false;
	private float scrollTarget = 0f;
	private float scrollCurrent = 0f;
	private float maxScroll = 0f;

	private float listX, listY, listW, listH;

	// Built-in Add / Edit / Direct Connect modal
	private ModalMode modalMode = ModalMode.NONE;
	private float modalAnim = 0f;
	private int editingIndex = -1;
	private String modalName = "";
	private String modalIp = "";
	private int modalFocusField = 1;
	private String modalError = "";

	private final List<ClickZone> clickZones = new ArrayList<>();
	private final List<ClickZone> modalZones = new ArrayList<>();

	public StormServerListScreen(@Nullable Screen parent) {
		super(Component.literal("StormVisuals Servers"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		super.init();
		Minecraft mc = Minecraft.getInstance();
		if (this.serverList == null && mc != null) {
			this.serverList = new ServerList(mc);
			this.serverList.load();
			pingAllServers();
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (this.closing && this.openProgress <= 0.01f) {
			this.minecraft.gui.setScreen(this.parent != null ? this.parent : new StormMainMenuScreen());
			return;
		}
		this.pinger.tick();
	}

	@Override
	public void removed() {
		super.removed();
		this.closing = false;
		this.pinger.removeAll();
		for (CachedFavicon cf : this.favicons.values()) {
			try {
				if (!cf.texture.isClosed()) {
					cf.texture.close();
				}
			} catch (Exception ignored) {
			}
		}
		this.favicons.clear();
	}

	@Override
	public void onClose() {
		if (this.modalMode != ModalMode.NONE) {
			this.modalMode = ModalMode.NONE;
			this.modalError = "";
			return;
		}
		if (!this.closing) {
			this.closing = true;
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Custom cloud-smoke shader background renders in renderSafe!
	}

	private void pingAllServers() {
		if (this.serverList == null) return;
		this.pinger.removeAll();
		Minecraft mc = Minecraft.getInstance();
		boolean nativeTransport = mc != null && mc.options != null && mc.options.useNativeTransport();
		EventLoopGroupHolder holder = EventLoopGroupHolder.remote(nativeTransport);
		int currentProtocol = SharedConstants.getCurrentVersion().protocolVersion();

		int count = this.serverList.size();
		for (int i = 0; i < count; i++) {
			ServerData data = this.serverList.get(i);
			if (data == null || data.ip == null || data.ip.isBlank()) continue;
			data.setState(ServerData.State.PINGING);
			data.ping = -1L;
			data.status = Component.empty();
			data.motd = Component.literal(StormLang.t("servers.pinging_motd"));
			data.playerList = List.of();
			PING_POOL.submit(() -> {
				try {
					this.pinger.pingServer(
						data,
						() -> {
							if (data.state() == ServerData.State.PINGING) {
								data.setState(data.protocol == currentProtocol ? ServerData.State.SUCCESSFUL : ServerData.State.INCOMPATIBLE);
							}
							if (this.serverList != null) {
								this.serverList.save();
							}
						},
						() -> data.setState(data.protocol == currentProtocol ? ServerData.State.SUCCESSFUL : ServerData.State.INCOMPATIBLE),
						holder
					);
				} catch (Exception e) {
					data.setState(ServerData.State.UNREACHABLE);
					data.motd = Component.literal(StormLang.t("servers.unreachable"));
				}
			});
		}
	}

	private void connectTo(ServerData data) {
		if (data == null || data.ip == null || data.ip.isBlank()) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		this.pinger.removeAll();
		ServerAddress addr = ServerAddress.parseString(data.ip.trim());
		ConnectScreen.startConnecting(this, mc, addr, data, false, null);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		SafeRenderGuard.run("ServerList", () -> renderSafe(graphics, mouseX, mouseY));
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
		this.modalZones.clear();

		Minecraft mc = Minecraft.getInstance();
		if (this.serverList == null && mc != null) {
			this.serverList = new ServerList(mc);
			this.serverList.load();
			pingAllServers();
		}

		if (this.closing) {
			this.openProgress = Math.max(0f, this.openProgress - dt * 7.5f);
		} else {
			this.openProgress = Math.min(1f, this.openProgress + dt * 5.0f);
		}
		float eased = AnimUtil.easeOutQuint(this.openProgress);
		this.scrollCurrent = AnimUtil.damp(this.scrollCurrent, this.scrollTarget, 14f, dt);
		this.modalAnim = AnimUtil.damp(this.modalAnim, this.modalMode != ModalMode.NONE ? 1f : 0f, 15f, dt);

		ThemeManager tm = ThemeManager.get();
		GuiTheme theme = tm.active();
		Color4 accent = theme.primary();

		MenuBackdrop.renderCustomBg(graphics, this.width, this.height, mouseX, mouseY, time, mc != null && mc.level != null);

		// Unified obsidian-glass window shell matching StormClickGuiScreen
		float shellW = Math.min(this.width - 20f, 368f);
		float shellH = Math.min(this.height - 20f, Math.max(210f, this.height - 24f));
		float shellX = Math.round((this.width - shellW) * 0.5f);
		float shellY = Math.round((this.height - shellH) * 0.5f) + (1f - eased) * 8f;
		float shellRad = Math.min(tm.uiCornerRadius, 12f);
		float pad = 13f;
		float innerW = shellW - pad * 2f;
		float innerX = shellX + pad;

		// Soft ambient shadow + frosted glass backdrop
		Render2D.rect(shellX, shellY, shellW, shellH)
			.radius(shellRad)
			.color(Color4.TRANSPARENT)
			.glow(16f, Color4.ofArgb(0x5A000000).mulAlpha(eased))
			.draw(graphics);
		Render2D.blurRect(graphics, shellX, shellY, shellW, shellH, shellRad, theme.windowSurface(0.88f), eased);
		Render2D.rect(shellX, shellY, shellW, shellH)
			.radius(shellRad)
			.color(Color4.TRANSPARENT)
			.border(0.75f, Color4.ofArgb(0x16FFFFFF).mulAlpha(eased))
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);

		// ---- HEADER ----
		float headY = shellY + 11f;
		int count = this.serverList != null ? this.serverList.size() : 0;
		MsdfFonts.SEMIBOLD.draw(graphics, StormLang.t("servers.title"), innerX, headY, 10.2f, Color4.ofArgb(0xFFF8FAFC).mulAlpha(eased).toArgb());
		String sub = StormLang.serverCountSub(count);
		MsdfFonts.MEDIUM.draw(graphics, sub, innerX, headY + 13f, 6.2f, Color4.ofArgb(0xFF6B7471).mulAlpha(eased).toArgb());

		// AltManager profile pill on top-right of header (matches Main Menu & ClickGUI)
		String nick = AltManager.get().getCurrentUsername();
		float nickW = MsdfFonts.SEMIBOLD.width(MsdfFonts.SEMIBOLD.truncate(nick, 6.8f, 76f), 6.8f);
		float altW = Math.clamp(nickW + 26f, 58f, 114f);
		float altH = 20f;
		float altX = innerX + innerW - altW;
		float altY = headY + 1.5f;
		boolean altHov = this.modalMode == ModalMode.NONE && isInside(mouseX, mouseY, altX, altY, altW, altH);
		Render2D.rect(altX, altY, altW, altH)
			.radius(altH * 0.5f)
			.color(altHov ? theme.controlSurface().withAlpha(0.95f) : theme.cardSurface(0.86f))
			.border(0.65f, altHov ? accent.withAlpha(0.45f) : Color4.ofArgb(0x16FFFFFF))
			.borderAlign(BorderAlign.INNER)
			.alpha(eased)
			.draw(graphics);
		float avR = 6.0f;
		float avCx = altX + 10f;
		float avCy = altY + altH * 0.5f;
		Render2D.circle(avCx, avCy, avR - 0.7f).color(MenuBackdrop.avatarColor(nick)).alpha(eased).draw(graphics);
		Render2D.ring(avCx, avCy, avR, 1.0f).color(accent.mulAlpha(0.85f * eased)).draw(graphics);
		String init = nick.isEmpty() ? "S" : nick.substring(0, 1).toUpperCase();
		MsdfFonts.BOLD.drawCenteredXY(graphics, init, avCx, avCy, 5.2f, Color4.ofArgb(0xFF0A0C10).mulAlpha(eased).toArgb());
		MsdfFonts.SEMIBOLD.draw(
			graphics, MsdfFonts.SEMIBOLD.truncate(nick, 6.8f, altW - 24f),
			altX + 19.5f, altY + (altH - MsdfFonts.SEMIBOLD.capHeight(6.8f)) * 0.5f,
			6.8f, Color4.ofArgb(altHov ? 0xFFFFFFFF : 0xFFE2E8F0).mulAlpha(eased).toArgb()
		);
		this.clickZones.add(new ClickZone(altX, altY, altW, altH, false, (btn, dbl) -> {
			if (btn == 0 && mc != null) mc.gui.setScreen(new AltManagerScreen(this));
		}));

		float topDivY = headY + 25f;
		Render2D.rect(innerX, topDivY, innerW, 0.75f).color(Color4.ofArgb(0x10FFFFFF).mulAlpha(eased)).draw(graphics);

		// ---- SERVER LIST VIEWPORT ----
		float footerH = 54f;
		this.listX = innerX;
		this.listY = topDivY + 6f;
		this.listW = innerW;
		this.listH = Math.max(54f, (shellY + shellH - footerH - 8f) - this.listY);

		if (count == 0) {
			MsdfFonts.MEDIUM.drawCenteredXY(
				graphics, StormLang.t("servers.empty"),
				this.listX + this.listW * 0.5f, this.listY + this.listH * 0.44f, 7.8f,
				Color4.ofArgb(0xFF6B7471).mulAlpha(eased).toArgb()
			);
			this.maxScroll = 0f;
			this.scrollTarget = 0f;
		} else {
			float rowH = 40f;
			float gap = 5.0f;
			float totalH = count * (rowH + gap) - gap + 2f;
			this.maxScroll = Math.max(0f, totalH - this.listH);
			this.scrollTarget = Math.clamp(this.scrollTarget, 0f, this.maxScroll);
			this.scrollCurrent = Math.clamp(this.scrollCurrent, 0f, this.maxScroll);

			graphics.enableScissor(
				(int) Math.floor(this.listX - 1f),
				(int) Math.floor(this.listY - 1f),
				(int) Math.ceil(this.listX + this.listW + 1f),
				(int) Math.ceil(this.listY + this.listH + 1f)
			);
			try {
				boolean inList = this.modalMode == ModalMode.NONE && isInside(mouseX, mouseY, this.listX, this.listY, this.listW, this.listH);
				for (int i = 0; i < count; i++) {
					ServerData data = this.serverList.get(i);
					float cy = Math.round(this.listY - this.scrollCurrent + i * (rowH + gap));
					if (cy + rowH < this.listY - 4f || cy > this.listY + this.listH + 4f) {
						continue;
					}
					renderServerCard(graphics, mc, theme, data, i, count, this.listX, cy, this.listW, rowH, time, eased, inList, mouseX, mouseY);
				}
			} finally {
				graphics.disableScissor();
			}

			// Scroll fade gradients matching ClickGUI
			Color4 fadeSolid = theme.windowSurface(0.86f).mulAlpha(eased);
			Color4 fadeClear = fadeSolid.withAlpha(0f);
			if (this.scrollCurrent > 1f) {
				Render2D.rect(this.listX, this.listY, this.listW, 7f).gradientVertical(fadeSolid, fadeClear).draw(graphics);
			}
			if (this.maxScroll - this.scrollCurrent > 1f) {
				Render2D.rect(this.listX, this.listY + this.listH - 9f, this.listW, 9f).gradientVertical(fadeClear, fadeSolid).draw(graphics);
			}

			if (this.maxScroll > 1f) {
				float trackH = this.listH - 6f;
				float thumbH = Math.max(20f, trackH * (this.listH / (this.listH + this.maxScroll)));
				float thumbY = this.listY + 3f + (this.scrollCurrent / this.maxScroll) * (trackH - thumbH);
				Render2D.rect(shellX + shellW - 5.5f, thumbY, 2.2f, thumbH)
					.radius(1.1f)
					.color(theme.scrollbarColor())
					.alpha(eased)
					.draw(graphics);
			}
		}

		// ---- FOOTER DIVIDER & 2-ROW ACTION BAR ----
		float footDivY = shellY + shellH - footerH - 3f;
		Render2D.rect(innerX, footDivY, innerW, 0.75f).color(Color4.ofArgb(0x10FFFFFF).mulAlpha(eased)).draw(graphics);

		float row1Y = footDivY + 7f;
		float row2Y = row1Y + 23f;
		float bh = 19f;
		float bgap = 5f;
		boolean hasSelection = this.serverList != null && this.selectedIndex >= 0 && this.selectedIndex < this.serverList.size();

		float w3 = (innerW - bgap * 2f) / 3f;
		drawButton(graphics, theme, innerX, row1Y, w3, bh, StormLang.t("servers.join"), hasSelection, false, hasSelection, eased, mouseX, mouseY, () -> {
			if (hasSelection) connectTo(this.serverList.get(this.selectedIndex));
		});
		drawButton(graphics, theme, innerX + w3 + bgap, row1Y, w3, bh, StormLang.t("servers.direct"), false, false, true, eased, mouseX, mouseY, () -> openModal(ModalMode.DIRECT, -1));
		drawButton(graphics, theme, innerX + (w3 + bgap) * 2f, row1Y, w3, bh, StormLang.t("servers.add"), false, false, true, eased, mouseX, mouseY, () -> openModal(ModalMode.ADD, -1));

		float w4 = (innerW - bgap * 3f) / 4f;
		drawButton(graphics, theme, innerX, row2Y, w4, bh, StormLang.t("servers.edit"), false, false, hasSelection, eased, mouseX, mouseY, () -> {
			if (hasSelection) openModal(ModalMode.EDIT, this.selectedIndex);
		});
		drawButton(graphics, theme, innerX + w4 + bgap, row2Y, w4, bh, StormLang.t("servers.delete"), false, hasSelection, hasSelection, eased, mouseX, mouseY, () -> {
			if (this.serverList != null && this.selectedIndex >= 0 && this.selectedIndex < this.serverList.size()) {
				this.serverList.remove(this.serverList.get(this.selectedIndex));
				this.serverList.save();
				this.selectedIndex = Math.min(this.selectedIndex, this.serverList.size() - 1);
			}
		});
		drawButton(graphics, theme, innerX + (w4 + bgap) * 2f, row2Y, w4, bh, StormLang.t("servers.refresh"), false, false, true, eased, mouseX, mouseY, this::pingAllServers);
		drawButton(graphics, theme, innerX + (w4 + bgap) * 3f, row2Y, w4, bh, StormLang.t("servers.back"), false, false, true, eased, mouseX, mouseY, this::onClose);

		// ---- INLINE MODAL OVERLAY ----
		if (this.modalAnim > 0.02f) {
			renderModal(graphics, theme, time, mouseX, mouseY);
		}
	}

	private void renderServerCard(
		GuiGraphicsExtractor graphics, Minecraft mc, GuiTheme theme, ServerData data, int idx, int totalCount,
		float x, float y, float w, float h, float time, float alpha, boolean inList, int mouseX, int mouseY
	) {
		boolean selected = (idx == this.selectedIndex);
		boolean hov = inList && isInside(mouseX, mouseY, x, y, w, h);

		Color4 bg = theme.cardSurface(0.92f);
		if (selected) {
			bg = Color4.lerp(bg, theme.primary().withAlpha(0.96f), 0.06f);
		} else if (hov) {
			bg = Color4.lerp(bg, Color4.WHITE.withAlpha(0.94f), 0.03f);
		}
		Color4 border = selected
			? theme.primary().withAlpha(0.36f)
			: Color4.ofArgb(hov ? 0x1EFFFFFF : 0x0CFFFFFF);

		Render2D.rect(x, y, w, h)
			.radius(7.5f)
			.color(bg)
			.border(0.7f, border)
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		if (selected) {
			Render2D.rect(x + 1.5f, y + 8f, 2.2f, h - 16f)
				.radius(1.1f)
				.color(theme.primary())
				.alpha(alpha)
				.draw(graphics);
		}

		// ---- 1. REAL 32x32 ROUNDED SERVER FAVICON ----
		float iconSize = 30f;
		float iconX = x + 5f;
		float iconY = y + (h - iconSize) * 0.5f;
		FaviconTexture fav = resolveFavicon(mc, data);
		if (fav != null) {
			Render2D.roundedTexture(
				graphics, fav.textureLocation(),
				iconX, iconY, iconSize, iconSize,
				5.0f, 0f, 0f, 1f, 1f, alpha
			);
			Render2D.rect(iconX, iconY, iconSize, iconSize)
				.radius(5.0f)
				.color(Color4.TRANSPARENT)
				.border(0.6f, Color4.ofArgb(0x22FFFFFF).mulAlpha(alpha))
				.borderAlign(BorderAlign.INNER)
				.draw(graphics);
		} else {
			Render2D.rect(iconX, iconY, iconSize, iconSize)
				.radius(5.0f)
				.color(Color4.ofArgb(0xFF0B0C10))
				.border(0.6f, Color4.ofArgb(0x18FFFFFF))
				.alpha(alpha)
				.draw(graphics);
			Icons.SERVER.drawCentered(graphics, iconX + iconSize * 0.5f, iconY + iconSize * 0.5f, 12.5f, Color4.ofArgb(0xFF6B768B).mulAlpha(alpha));
		}

		// Reorder arrows overlay on icon when hovered
		if (hov && totalCount > 1) {
			float arrW = 10f;
			float arrH = 10f;
			if (idx > 0) {
				float upX = iconX + iconSize - arrW - 1f;
				float upY = iconY + 1f;
				boolean upHov = isInside(mouseX, mouseY, upX, upY, arrW, arrH);
				Render2D.rect(upX, upY, arrW, arrH).radius(2.5f).color(Color4.ofArgb(upHov ? 0xE61F222D : 0xB8090A0D)).draw(graphics);
				Render2D.capsule(upX + 2.8f, upY + 6.5f, upX + 5f, upY + 3.5f, 0.55f).color(Color4.WHITE).draw(graphics);
				Render2D.capsule(upX + 5f, upY + 3.5f, upX + 7.2f, upY + 6.5f, 0.55f).color(Color4.WHITE).draw(graphics);
				final int swapIdx = idx;
				this.clickZones.add(new ClickZone(upX, upY, arrW, arrH, true, (btn, dbl) -> {
					if (btn == 0 && this.serverList != null && swapIdx > 0) {
						this.serverList.swap(swapIdx, swapIdx - 1);
						this.serverList.save();
						if (this.selectedIndex == swapIdx) this.selectedIndex = swapIdx - 1;
					}
				}));
			}
			if (idx < totalCount - 1) {
				float dnX = iconX + iconSize - arrW - 1f;
				float dnY = iconY + iconSize - arrH - 1f;
				boolean dnHov = isInside(mouseX, mouseY, dnX, dnY, arrW, arrH);
				Render2D.rect(dnX, dnY, arrW, arrH).radius(2.5f).color(Color4.ofArgb(dnHov ? 0xE61F222D : 0xB8090A0D)).draw(graphics);
				Render2D.capsule(dnX + 2.8f, dnY + 3.5f, dnX + 5f, dnY + 6.5f, 0.55f).color(Color4.WHITE).draw(graphics);
				Render2D.capsule(dnX + 5f, dnY + 6.5f, dnX + 7.2f, dnY + 3.5f, 0.55f).color(Color4.WHITE).draw(graphics);
				final int swapIdx = idx;
				this.clickZones.add(new ClickZone(dnX, dnY, arrW, arrH, true, (btn, dbl) -> {
					if (btn == 0 && this.serverList != null && swapIdx < this.serverList.size() - 1) {
						this.serverList.swap(swapIdx, swapIdx + 1);
						this.serverList.save();
						if (this.selectedIndex == swapIdx) this.selectedIndex = swapIdx + 1;
					}
				}));
			}
		}

		// ---- 2. TOP-RIGHT: VANILLA-POSITIONED PING BARS + PLAYER COUNT (EXACT 1.0x CRISP FONT!) ----
		ServerData.State st = data.state();
		boolean compatible = st == ServerData.State.SUCCESSFUL;
		boolean incompatible = st == ServerData.State.INCOMPATIBLE;
		boolean reachable = compatible || incompatible;
		boolean pinging = st == ServerData.State.PINGING || st == ServerData.State.INITIAL;
		long ping = data.ping;

		float rightEdge = x + w - 7f;
		Color4 pingCol;
		int activeBars;
		if (incompatible || (!reachable && !pinging)) {
			pingCol = Color4.ofArgb(0xFFF87171);
			activeBars = 0;
		} else if (pinging) {
			pingCol = Color4.ofArgb(0xFF94A3B8);
			activeBars = 1 + ((int) (time * 5.0f) % 5);
		} else if (ping < 0) {
			pingCol = Color4.ofArgb(0xFF4ADE80);
			activeBars = 4;
		} else if (ping < 150) {
			pingCol = Color4.ofArgb(0xFF4ADE80);
			activeBars = 5;
		} else if (ping < 300) {
			pingCol = Color4.ofArgb(0xFFA3E635);
			activeBars = 4;
		} else if (ping < 600) {
			pingCol = Color4.ofArgb(0xFFFBBF24);
			activeBars = 3;
		} else if (ping < 1000) {
			pingCol = Color4.ofArgb(0xFFFB923C);
			activeBars = 2;
		} else {
			pingCol = Color4.ofArgb(0xFFF87171);
			activeBars = 1;
		}

		float barsW = 14f;
		float barsX = rightEdge - barsW;
		float barsBaseY = y + 13.5f;
		if (incompatible || (!reachable && !pinging)) {
			float cx = barsX + barsW * 0.5f;
			float cy = y + 9.5f;
			Render2D.capsule(cx - 3.0f, cy - 3.0f, cx + 3.0f, cy + 3.0f, 0.75f).color(pingCol).alpha(alpha).draw(graphics);
			Render2D.capsule(cx + 3.0f, cy - 3.0f, cx - 3.0f, cy + 3.0f, 0.75f).color(pingCol).alpha(alpha).draw(graphics);
		} else {
			for (int b = 0; b < 5; b++) {
				float bh = 2.4f + b * 1.45f;
				Color4 bc = b < activeBars ? pingCol : Color4.ofArgb(0xFF282B36);
				Render2D.rect(barsX + b * 2.9f, barsBaseY - bh, 1.8f, bh)
					.radius(0.55f)
					.color(bc)
					.alpha(alpha)
					.draw(graphics);
			}
		}

		// Ping tooltip on bars hover
		if (inList && mc != null && isInside(mouseX, mouseY, barsX - 2f, y + 3f, barsW + 4f, 13f)) {
			Component tip;
			if (incompatible) {
				tip = Component.literal(StormLang.t("servers.incompatible") + (data.version != null ? data.version.getString() : "?"));
			} else if (pinging) {
				tip = Component.literal(StormLang.t("servers.pinging"));
			} else if (!reachable) {
				tip = Component.literal(StormLang.t("servers.no_conn"));
			} else if (ping >= 0) {
				tip = Component.literal(ping + StormLang.t("servers.ms_suffix"));
			} else {
				tip = Component.literal(StormLang.t("servers.online"));
			}
			graphics.setTooltipForNextFrame(mc.font, tip, mouseX, mouseY);
		}

		// Crisp 1.0x player count (exact vanilla pixel-perfect rendering, right next to signal bars!)
		float topRightLimit = barsX - 5f;
		if (mc != null) {
			Component statusComp = null;
			if (incompatible && data.version != null) {
				statusComp = data.version;
			} else if (reachable && data.status != null && !data.status.getString().isEmpty()) {
				statusComp = data.status;
			} else if (reachable && data.players != null) {
				statusComp = Component.literal(data.players.online() + "/" + data.players.max());
			}

			if (statusComp != null) {
				int sw = mc.font.width(statusComp);
				int sx = Math.round(barsX - 5f - sw);
				int sy = Math.round(y + 5f);
				graphics.text(mc.font, statusComp, sx, sy, Color4.ofArgb(incompatible ? 0xFFF87171 : 0xFFA1AAB8).mulAlpha(alpha).toArgb(), true);
				topRightLimit = sx - 6f;

				if (inList && isInside(mouseX, mouseY, sx - 2f, sy - 1f, sw + 4f, 11f)) {
					List<Component> sample = data.playerList;
					if (sample != null && !sample.isEmpty()) {
						graphics.setTooltipForNextFrame(mc.font, sample, Optional.empty(), mouseX, mouseY);
					} else if (ping >= 0) {
						graphics.setTooltipForNextFrame(mc.font, Component.literal(StormLang.t("servers.ping_prefix") + ping + StormLang.t("servers.ms_suffix")), mouseX, mouseY);
					}
				}
			}
		}

		// ---- 3. SERVER NAME + CRISP 1.0x 2-LINE COLORED MOTD (EXACT VANILLA SHARPNESS!) ----
		int textX = Math.round(iconX + iconSize + 6f);
		float maxNameW = Math.max(60f, topRightLimit - textX);
		String sName = (data.name == null || data.name.isBlank()) ? data.ip : data.name;
		if (mc != null) {
			String cutName = mc.font.plainSubstrByWidth(sName, (int) maxNameW);
			graphics.text(mc.font, cutName, textX, Math.round(y + 5f), Color4.ofArgb(0xFFFFFFFF).mulAlpha(alpha).toArgb(), true);

			// Exact 1.0x crisp MOTD (2 lines max, identical sharpness & wrapping to vanilla Minecraft!)
			if (data.motd != null) {
				int motdMaxW = Math.max(80, Math.round((x + w - 7f) - textX));
				List<FormattedCharSequence> lines = mc.font.split(data.motd, motdMaxW);
				int maxLines = Math.min(2, lines.size());
				int motdY = Math.round(y + 16f);
				int defaultCol = Color4.ofArgb(0xFF9EA7B8).mulAlpha(alpha).toArgb();
				for (int li = 0; li < maxLines; li++) {
					graphics.text(mc.font, lines.get(li), textX, motdY + li * 10, defaultCol, true);
				}
			}
		}

		final int rowIdx = idx;
		this.clickZones.add(0, new ClickZone(x, y, w, h, true, (btn, dbl) -> {
			if (btn == 0) {
				if (dbl) {
					connectTo(data);
				} else {
					this.selectedIndex = rowIdx;
				}
			}
		}));
	}

	@Nullable
	private FaviconTexture resolveFavicon(Minecraft mc, ServerData data) {
		if (mc == null || data == null || data.ip == null) return null;
		byte[] bytes = data.getIconBytes();
		if (bytes == null || bytes.length == 0) return null;
		CachedFavicon cached = this.favicons.get(data.ip);
		if (cached != null && Arrays.equals(cached.lastBytes, bytes)) {
			return cached.texture;
		}
		try {
			NativeImage img = NativeImage.read(bytes);
			if (img.getWidth() != 64 || img.getHeight() != 64) {
				img.close();
				return null;
			}
			if (cached == null) {
				cached = new CachedFavicon(FaviconTexture.forServer(mc.getTextureManager(), data.ip));
				this.favicons.put(data.ip, cached);
			}
			cached.texture.upload(img);
			cached.lastBytes = bytes.clone();
			return cached.texture;
		} catch (Exception ignored) {
			return null;
		}
	}

	private void renderModal(GuiGraphicsExtractor graphics, GuiTheme theme, float time, int mouseX, int mouseY) {
		float a = AnimUtil.easeOutQuint(Math.clamp(this.modalAnim, 0f, 1f));
		Render2D.rect(0f, 0f, this.width, this.height)
			.color(Color4.ofArgb(0xA6040507).mulAlpha(a))
			.draw(graphics);

		boolean isDirect = this.modalMode == ModalMode.DIRECT;
		float mw = Math.min(this.width - 32f, 252f);
		float mh = isDirect ? 112f : 148f;
		float mx = (this.width - mw) * 0.5f;
		float my = (this.height - mh) * 0.5f + (1f - a) * 9f;

		Render2D.rect(mx, my, mw, mh)
			.radius(11f)
			.color(Color4.TRANSPARENT)
			.glow(18f, Color4.ofArgb(0x70000000).mulAlpha(a))
			.draw(graphics);
		Render2D.blurRect(graphics, mx, my, mw, mh, 11f, theme.windowSurface(0.95f), a);
		Render2D.rect(mx, my, mw, mh)
			.radius(11f)
			.color(Color4.TRANSPARENT)
			.border(0.75f, Color4.ofArgb(0x20FFFFFF).mulAlpha(a))
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);

		String title = switch (this.modalMode) {
			case ADD -> StormLang.t("servers.modal.add");
			case EDIT -> StormLang.t("servers.modal.edit");
			case DIRECT -> StormLang.t("servers.modal.direct");
			case NONE -> "";
		};
		MsdfFonts.SEMIBOLD.draw(graphics, title, mx + 14f, my + 12f, 9.2f, Color4.ofArgb(0xFFF8FAFC).mulAlpha(a).toArgb());

		float pad = 14f;
		float fw = mw - pad * 2f;
		float curY = my + 30f;

		if (!isDirect) {
			drawModalField(graphics, theme, mx + pad, curY, fw, StormLang.t("servers.modal.name"), this.modalName, "Minecraft Server", this.modalFocusField == 0, time, a, () -> this.modalFocusField = 0);
			curY += 36f;
		}
		drawModalField(graphics, theme, mx + pad, curY, fw, StormLang.t("servers.modal.ip"), this.modalIp, "play.example.com", this.modalFocusField == 1 || isDirect, time, a, () -> this.modalFocusField = 1);
		curY += 36f;

		if (!this.modalError.isEmpty()) {
			MsdfFonts.MEDIUM.draw(graphics, this.modalError, mx + pad, curY - 4f, 6.6f, Color4.ofArgb(0xFFFCA5A5).mulAlpha(a).toArgb());
		}

		float bY = my + mh - 28f;
		float gap = 6f;
		float bw = (fw - gap) * 0.5f;
		drawModalButton(graphics, theme, mx + pad, bY, bw, 19.5f, StormLang.t("servers.modal.cancel"), false, a, mouseX, mouseY, () -> {
			this.modalMode = ModalMode.NONE;
			this.modalError = "";
		});
		drawModalButton(graphics, theme, mx + pad + bw + gap, bY, bw, 19.5f, isDirect ? StormLang.t("servers.modal.connect") : StormLang.t("servers.modal.save"), true, a, mouseX, mouseY, this::confirmModal);
	}

	private void drawModalField(
		GuiGraphicsExtractor graphics, GuiTheme theme, float x, float y, float w,
		String label, String value, String placeholder, boolean focused,
		float time, float alpha, Runnable onFocus
	) {
		MsdfFonts.MEDIUM.draw(graphics, label, x, y, 6.6f, Color4.ofArgb(0xFF94A3B8).mulAlpha(alpha).toArgb());
		float fy = y + 10f;
		float fh = 19.5f;
		Render2D.rect(x, fy, w, fh)
			.radius(5.5f)
			.color(focused ? theme.controlSurface() : theme.searchSurface())
			.border(0.75f, focused ? theme.primary().withAlpha(0.55f) : Color4.ofArgb(0x16FFFFFF))
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);
		float ty = fy + (fh - MsdfFonts.MEDIUM.capHeight(7.4f)) * 0.5f;
		if (value.isEmpty() && !focused) {
			MsdfFonts.MEDIUM.draw(graphics, placeholder, x + 7f, ty, 7.4f, Color4.ofArgb(0xFF566074).mulAlpha(alpha).toArgb());
		} else {
			boolean blink = focused && ((int) (time * 2.2f) % 2 == 0);
			MsdfFonts.MEDIUM.drawClippedFade(
				graphics, value + (blink ? "|" : ""), x + 7f, ty, 7.4f,
				Color4.ofArgb(0xFFF8FAFC).mulAlpha(alpha).toArgb(),
				x + 7f, x + w - 7f, 8f
			);
		}
		this.modalZones.add(new ClickZone(x, fy, w, fh, false, (btn, dbl) -> {
			if (btn == 0) onFocus.run();
		}));
	}

	private void drawModalButton(
		GuiGraphicsExtractor graphics, GuiTheme theme, float x, float y, float w, float h,
		String label, boolean primary, float alpha, int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = isInside(mouseX, mouseY, x, y, w, h);
		Color4 bg = primary
			? Color4.lerp(theme.primary(), Color4.WHITE, hov ? 0.16f : 0f)
			: (hov ? theme.controlActiveSurface() : theme.controlSurface());
		int col = primary ? 0xFF090B0E : (hov ? 0xFFFFFFFF : 0xFFCBD5E1);
		Render2D.rect(x, y, w, h).radius(6.0f).color(bg).alpha(alpha).draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 7.2f, Color4.ofArgb(col).mulAlpha(alpha).toArgb());
		this.modalZones.add(new ClickZone(x, y, w, h, false, (btn, dbl) -> {
			if (btn == 0) onClick.run();
		}));
	}

	private void openModal(ModalMode mode, int editIdx) {
		this.modalMode = mode;
		this.modalError = "";
		this.editingIndex = editIdx;
		if (mode == ModalMode.EDIT && this.serverList != null && editIdx >= 0 && editIdx < this.serverList.size()) {
			ServerData d = this.serverList.get(editIdx);
			this.modalName = d.name != null ? d.name : "";
			this.modalIp = d.ip != null ? d.ip : "";
			this.modalFocusField = 0;
		} else if (mode == ModalMode.ADD) {
			this.modalName = "";
			this.modalIp = "";
			this.modalFocusField = 0;
		} else {
			this.modalName = "Direct";
			this.modalIp = "";
			this.modalFocusField = 1;
		}
	}

	private void confirmModal() {
		String ip = this.modalIp.trim();
		if (ip.isEmpty() || !ServerAddress.isValidAddress(ip)) {
			this.modalError = StormLang.t("servers.modal.invalid_ip");
			return;
		}
		if (this.modalMode == ModalMode.DIRECT) {
			ServerData temp = new ServerData(ip, ip, ServerData.Type.OTHER);
			this.modalMode = ModalMode.NONE;
			connectTo(temp);
			return;
		}
		String name = this.modalName.trim().isEmpty() ? ip : this.modalName.trim();
		if (this.serverList != null) {
			if (this.modalMode == ModalMode.ADD) {
				this.serverList.add(new ServerData(name, ip, ServerData.Type.OTHER), false);
				this.serverList.save();
				this.selectedIndex = this.serverList.size() - 1;
			} else if (this.modalMode == ModalMode.EDIT && this.editingIndex >= 0 && this.editingIndex < this.serverList.size()) {
				ServerData existing = this.serverList.get(this.editingIndex);
				existing.name = name;
				existing.ip = ip;
				this.serverList.save();
			}
		}
		this.modalMode = ModalMode.NONE;
		this.modalError = "";
		pingAllServers();
	}

	private void drawButton(
		GuiGraphicsExtractor graphics, GuiTheme theme, float x, float y, float w, float h,
		String label, boolean primary, boolean danger, boolean enabled,
		float alpha, int mouseX, int mouseY, Runnable onClick
	) {
		boolean hov = enabled && this.modalMode == ModalMode.NONE && isInside(mouseX, mouseY, x, y, w, h);
		Color4 bg;
		Color4 border;
		int textCol;
		if (!enabled) {
			bg = theme.cardSurface(0.55f);
			border = Color4.ofArgb(0x0BFFFFFF);
			textCol = 0xFF566074;
		} else if (primary) {
			bg = Color4.lerp(theme.primary(), Color4.WHITE, hov ? 0.16f : 0f);
			border = Color4.TRANSPARENT;
			textCol = 0xFF090B0E;
		} else if (danger) {
			bg = Color4.ofArgb(hov ? 0xE67F1D1D : 0xC8331116);
			border = Color4.ofArgb(hov ? 0x80F87171 : 0x3EEF4444);
			textCol = 0xFFFECACA;
		} else {
			bg = hov ? theme.controlSurface().withAlpha(0.96f) : theme.cardSurface(0.92f);
			border = Color4.ofArgb(hov ? 0x2AFFFFFF : 0x12FFFFFF);
			textCol = hov ? 0xFFFFFFFF : 0xFFD6DCE5;
		}
		Render2D.rect(x, y, w, h)
			.radius(6.0f)
			.color(bg)
			.border(primary ? 0f : 0.65f, border)
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);
		MsdfFonts.SEMIBOLD.drawCenteredXY(graphics, label, x + w * 0.5f, y + h * 0.5f, 7.0f, Color4.ofArgb(textCol).mulAlpha(alpha).toArgb());
		if (enabled) {
			this.clickZones.add(new ClickZone(x, y, w, h, false, (btn, dbl) -> {
				if (btn == 0) onClick.run();
			}));
		}
	}

	// =========================================================================
	// INPUT
	// =========================================================================

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return SafeRenderGuard.runInput("ServerList.click", () -> {
			double mx = event.x();
			double my = event.y();
			int btn = event.button();

			if (this.modalMode != ModalMode.NONE) {
				for (int i = this.modalZones.size() - 1; i >= 0; i--) {
					ClickZone z = this.modalZones.get(i);
					if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
						z.onClick.accept(btn, doubleClick);
						return true;
					}
				}
				return true;
			}

			for (int i = this.clickZones.size() - 1; i >= 0; i--) {
				ClickZone z = this.clickZones.get(i);
				if (z.inList && !isInside(mx, my, this.listX, this.listY, this.listW, this.listH)) {
					continue;
				}
				if (isInside(mx, my, z.x, z.y, z.w, z.h)) {
					z.onClick.accept(btn, doubleClick);
					return true;
				}
			}
			return super.mouseClicked(event, doubleClick);
		}, false);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.modalMode == ModalMode.NONE && isInside(mouseX, mouseY, this.listX, this.listY, this.listW, this.listH) && this.maxScroll > 0f) {
			this.scrollTarget = Math.clamp(this.scrollTarget - (float) scrollY * 26f, 0f, this.maxScroll);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return SafeRenderGuard.runInput("ServerList.key", () -> {
			int key = event.key();
			if (key == GLFW.GLFW_KEY_ESCAPE) {
				onClose();
				return true;
			}

			if (this.modalMode != ModalMode.NONE) {
				boolean ctrl = (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
				boolean isDirect = this.modalMode == ModalMode.DIRECT;
				int field = isDirect ? 1 : this.modalFocusField;

				if (key == GLFW.GLFW_KEY_TAB && !isDirect) {
					this.modalFocusField = (this.modalFocusField == 0) ? 1 : 0;
					return true;
				}
				if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
					confirmModal();
					return true;
				}
				if (key == GLFW.GLFW_KEY_BACKSPACE) {
					if (field == 0) {
						this.modalName = ctrl ? "" : (this.modalName.isEmpty() ? "" : this.modalName.substring(0, this.modalName.length() - 1));
					} else {
						this.modalIp = ctrl ? "" : (this.modalIp.isEmpty() ? "" : this.modalIp.substring(0, this.modalIp.length() - 1));
					}
					return true;
				}
				if (ctrl && key == GLFW.GLFW_KEY_V) {
					Minecraft mc = Minecraft.getInstance();
					if (mc != null && mc.keyboardHandler != null) {
						String clip = mc.keyboardHandler.getClipboard();
						if (clip != null) {
							String clean = clip.replaceAll("[\\r\\n]", "").trim();
							if (field == 0) {
								this.modalName = (this.modalName + clean).substring(0, Math.min(36, this.modalName.length() + clean.length()));
							} else {
								this.modalIp = (this.modalIp + clean).substring(0, Math.min(64, this.modalIp.length() + clean.length()));
							}
						}
					}
					return true;
				}
				return true;
			}

			if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && this.serverList != null && this.selectedIndex >= 0 && this.selectedIndex < this.serverList.size()) {
				connectTo(this.serverList.get(this.selectedIndex));
				return true;
			}
			if (key == GLFW.GLFW_KEY_F5) {
				pingAllServers();
				return true;
			}
			return super.keyPressed(event);
		}, false);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		return SafeRenderGuard.runInput("ServerList.char", () -> {
			if (this.modalMode != ModalMode.NONE && event.isAllowedChatCharacter()) {
				String s = event.codepointAsString();
				boolean isDirect = this.modalMode == ModalMode.DIRECT;
				int field = isDirect ? 1 : this.modalFocusField;
				if (field == 0 && this.modalName.length() < 36) {
					this.modalName += s;
				} else if (field == 1 && this.modalIp.length() < 64) {
					this.modalIp += s;
				}
				return true;
			}
			return super.charTyped(event);
		}, false);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	@FunctionalInterface
	private interface ClickHandler {
		void accept(int button, boolean doubleClick);
	}

	private record ClickZone(float x, float y, float w, float h, boolean inList, ClickHandler onClick) {
	}
}
