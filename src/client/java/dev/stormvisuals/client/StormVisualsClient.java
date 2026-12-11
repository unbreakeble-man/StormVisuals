package dev.stormvisuals.client;

import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.stormvisuals.client.alt.AltManager;
import dev.stormvisuals.client.alt.AltManagerScreen;
import dev.stormvisuals.client.config.ClientConfig;
import dev.stormvisuals.client.gui.StormClickGuiScreen;
import dev.stormvisuals.client.gui.menu.MenuRedirectHandler;
import dev.stormvisuals.client.gui.menu.StormMainMenuScreen;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hotswap.LiveAssetReloader;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.hud.TpsTracker;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.core.ShapeDataAtlas;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import dev.stormvisuals.client.render.visuals.FullbrightHandler;
import dev.stormvisuals.client.render.visuals.TargetEspRenderer;
import dev.stormvisuals.client.showcase.ShowcaseState;
import dev.stormvisuals.client.showcase.StormHudOverlay;
import dev.stormvisuals.client.showcase.StormShowcaseScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

public final class StormVisualsClient implements ClientModInitializer {
	public static final String MOD_ID = "stormvisuals";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	// Read over JDI so cached HotSwap hashes only apply to this JVM.
	private static final String HOTSWAP_SESSION = UUID.randomUUID().toString();

	public static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
		Identifier.fromNamespaceAndPath(MOD_ID, "category")
	);

	private static KeyMapping openClickGuiKey;
	private static KeyMapping openShowcaseKey;
	private static KeyMapping hotReloadKey;
	private static boolean pipelinePrecompileLogged = false;

	@Override
	public void onInitializeClient() {
		// Initialize module manager, load saved config & AltManager last session + live HotSwap watcher
		ModuleManager.get();
		ClientConfig.load();
		AltManager.get().restoreLastSession();
		DesignConfig.loadOrCreate(false);
		LiveAssetReloader.start();

		// Flush saved HUD positions, module states & settings cleanly on game shutdown
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ClientConfig.saveNow());

		// Classic Right Shift bind for ClickGUI, Right Control for GLSL Rect Studio, F9 for HotReload
		openClickGuiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.stormvisuals.open_clickgui",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_RIGHT_SHIFT,
			KEY_CATEGORY
		));

		openShowcaseKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.stormvisuals.open_showcase",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_RIGHT_CONTROL,
			KEY_CATEGORY
		));

		hotReloadKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.stormvisuals.hot_reload",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_F9,
			KEY_CATEGORY
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!pipelinePrecompileLogged && client.gui.overlay() == null) {
				pipelinePrecompileLogged = true;
				SafeRenderGuard.run("PipelinePrecompile", StormVisualsClient::precompilePipelinesAndAssets);
			}
			while (openClickGuiKey.consumeClick()) {
				client.gui.setScreen(new StormClickGuiScreen(client.gui.screen()));
			}
			while (openShowcaseKey.consumeClick()) {
				client.gui.setScreen(new StormShowcaseScreen(client.gui.screen()));
			}
			while (hotReloadKey.consumeClick()) {
				LiveAssetReloader.reloadAllNow();
			}
			if (client.level == null) {
				TpsTracker.reset();
				TargetEspRenderer.reset();
				FullbrightHandler.reset();
			}
			SafeRenderGuard.run("Fullbright", () -> FullbrightHandler.tick(client));
			SafeRenderGuard.run("Keybinds", () -> ModuleManager.get().tickKeybinds(client));
			ClientConfig.tickAutoSave();
		});

		// True Hardware Depth-Tested 3D GLSL TargetESP (Ghosts, Crystals, Chains)
		LevelRenderEvents.COLLECT_SUBMITS.register(TargetEspRenderer::render3D);

		// Live GLSL HUD Overlay (Watermark, ArrayList, Keystrokes, TargetHUD, Crosshair, TargetESP)
		HudElementRegistry.addLast(
			Identifier.fromNamespaceAndPath(MOD_ID, "hud_showcase"),
			StormHudOverlay::render
		);

		// Seamless redirect fallback (only TitleScreen -> StormMainMenuScreen; server list, options & mods stay vanilla)
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) ->
			MenuRedirectHandler.onScreenAfterInit(client, screen)
		);

		// Client commands: /stormvisuals (or /sv), /sv studio, /sv hud
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			var root = ClientCommands.literal("stormvisuals")
				.executes(ctx -> {
					Minecraft mc = Minecraft.getInstance();
					mc.execute(() -> mc.gui.setScreen(new StormClickGuiScreen(null)));
					return 1;
				})
				.then(ClientCommands.literal("studio").executes(ctx -> {
					Minecraft mc = Minecraft.getInstance();
					mc.execute(() -> mc.gui.setScreen(new StormShowcaseScreen(null)));
					return 1;
				}))
				.then(ClientCommands.literal("alt").executes(ctx -> {
					Minecraft mc = Minecraft.getInstance();
					mc.execute(() -> mc.gui.setScreen(new AltManagerScreen(null)));
					return 1;
				}))
				.then(ClientCommands.literal("hud").executes(ctx -> {
					ShowcaseState state = ShowcaseState.get();
					state.hudOverlayEnabled = !state.hudOverlayEnabled;
					ctx.getSource().sendFeedback(Component.literal(
						"[StormVisuals] HUD Overlay: " + (state.hudOverlayEnabled ? "ON" : "OFF")
					));
					return 1;
				}))
				.then(ClientCommands.literal("reload").executes(ctx -> {
					LiveAssetReloader.reloadAllNow();
					ctx.getSource().sendFeedback(Component.literal(
						"[StormVisuals] HotSwap: design + shaders + icons + fonts reloaded!"
					));
					return 1;
				}))
				.then(ClientCommands.literal("design").executes(ctx -> {
					ctx.getSource().sendFeedback(Component.literal(
						"[StormVisuals] Design JSON: " + DesignConfig.configPath().toAbsolutePath()
					));
					return 1;
				}));

			var node = dispatcher.register(root);
			dispatcher.register(ClientCommands.literal("sv").redirect(node).executes(ctx -> {
				Minecraft mc = Minecraft.getInstance();
				mc.execute(() -> mc.gui.setScreen(new StormClickGuiScreen(null)));
				return 1;
			}));
		});

		LOGGER.info("StormVisuals 26.2 ready! Right Shift = ClickGUI | Right Ctrl = GLSL Studio.");
	}

	private static void precompilePipelinesAndAssets() {
		var device = RenderSystem.getDevice();
		if (device == null) {
			LOGGER.warn("StormVisuals: RenderSystem.getDevice() returned null during pipeline precompile.");
			return;
		}
		String backendName = "unknown";
		String driverInfo = "unknown";
		boolean zZeroToOne = true;
		int maxAniso = 1;
		try {
			var info = device.getDeviceInfo();
			if (info != null) {
				backendName = info.backendName();
				driverInfo = info.driverInfo();
				zZeroToOne = info.isZZeroToOne();
				if (info.limits() != null) {
					maxAniso = info.limits().maxAnisotropy();
				}
			}
		} catch (Throwable ignored) {
		}

		boolean sdfOk = precompileSafe(device, StormRenderPipelines.SDF_SHAPE);
		boolean textOk = precompileSafe(device, StormRenderPipelines.MTSDF_TEXT);
		boolean iconOk = precompileSafe(device, StormRenderPipelines.PNG_ICON);
		boolean blurH = precompileSafe(device, StormRenderPipelines.GAUSSIAN_BLUR_H);
		boolean blurV = precompileSafe(device, StormRenderPipelines.GAUSSIAN_BLUR_V);
		boolean roundedBlur = precompileSafe(device, StormRenderPipelines.ROUNDED_BLUR);
		boolean blurOk = blurH && blurV && roundedBlur;
		boolean motionBlurOk = precompileSafe(device, StormRenderPipelines.MOTION_BLUR);
		boolean menuBgOk = precompileSafe(device, StormRenderPipelines.getMenuBg());
		boolean worldGlowOk = precompileSafe(device, StormRenderPipelines.WORLD_GLOW);
		boolean worldCrystalOk = precompileSafe(device, StormRenderPipelines.WORLD_CRYSTAL);

		boolean atlasOk = false;
		try {
			atlasOk = ShapeDataAtlas.getInstance().getTextureSetup() != null;
		} catch (Throwable t) {
			LOGGER.error("StormVisuals: ShapeDataAtlas pre-init failed on {}", backendName, t);
		}
		try {
			MsdfFonts.preloadAll();
		} catch (Throwable t) {
			LOGGER.error("StormVisuals: MsdfFonts preload failed on {}", backendName, t);
		}
		int iconCount = 0;
		try {
			iconCount = Icons.preloadAll();
		} catch (Throwable t) {
			LOGGER.error("StormVisuals: Icons preload failed on {}", backendName, t);
		}

		LOGGER.info(
			"StormVisuals GLSL pipelines precompiled [backend={}, driver={}, z01={}, maxAniso={}, atlas={}]: sdf={}, mtsdfText={}, pngIcon={}, blur={}, motionBlur={}, menuBg={}, worldGlow={}, worldCrystal={} ({} icons loaded)",
			backendName, driverInfo, zZeroToOne, maxAniso, atlasOk,
			sdfOk, textOk, iconOk, blurOk, motionBlurOk, menuBgOk, worldGlowOk, worldCrystalOk, iconCount
		);
	}

	private static boolean precompileSafe(com.mojang.blaze3d.systems.GpuDevice device, com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
		if (pipeline == null) {
			return false;
		}
		try {
			CompiledRenderPipeline compiled = device.precompilePipeline(pipeline);
			return compiled != null && compiled.isValid();
		} catch (Throwable t) {
			LOGGER.error("StormVisuals: Failed to precompile pipeline {}", pipeline.getLocation(), t);
			return false;
		}
	}
}
