package dev.stormvisuals.client.mixin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Compatibility guard for StormVisuals mixins across OpenGL, native Vulkan, VulkanMod,
 * Sodium, Iris, ImmediatelyFast, ZakoOpt, Lithium, EntityCulling, FerriteCore, and other optimization mods.
 */
public final class StormMixinPlugin implements IMixinConfigPlugin {
	private static final Logger LOGGER = LoggerFactory.getLogger("stormvisuals-compat");

	private static final String[] KNOWN_OPT_MODS = {
		"vulkanmod", "sodium", "iris", "immediatelyfast", "zakoopt",
		"lithium", "entityculling", "ferritecore", "dynamic_fps",
		"scalablelux", "starlight", "c2me", "moreculling", "badoptimizations"
	};

	private boolean vulkanModLoaded;

	@Override
	public void onLoad(String mixinPackage) {
		FabricLoader loader = FabricLoader.getInstance();
		this.vulkanModLoaded = loader.isModLoaded("vulkanmod");

		List<String> detected = new ArrayList<>();
		for (String modId : KNOWN_OPT_MODS) {
			if (loader.isModLoaded(modId)) {
				detected.add(modId);
			}
		}
		if (!detected.isEmpty()) {
			LOGGER.info("[StormVisuals] Detected optimization/rendering mods: {}", String.join(", ", detected));
		}
		if (this.vulkanModLoaded) {
			LOGGER.info("[StormVisuals] VulkanMod detected — enabling safe mixin compatibility mode.");
		}
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		// VulkanMod replaces ModelBlockRenderer internals; AncientDebrisAtlasUpdater still recolors debris via GPU atlas.
		if (this.vulkanModLoaded && mixinClassName.endsWith(".ModelBlockRendererMixin")) {
			LOGGER.info("[StormVisuals] Skipping ModelBlockRendererMixin for VulkanMod compatibility.");
			return false;
		}
		// Never fail startup if an aggressive overhaul mod removes or renames an optional target class.
		try {
			MixinService.getService().getBytecodeProvider().getClassNode(targetClassName, false);
		} catch (Throwable t) {
			LOGGER.warn("[StormVisuals] Skipping mixin {} because target {} is unavailable: {}",
				mixinClassName, targetClassName, t.toString());
			return false;
		}
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
