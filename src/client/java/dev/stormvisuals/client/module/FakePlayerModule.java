package dev.stormvisuals.client.module;

import dev.stormvisuals.client.StormVisualsClient;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Self-contained FakePlayer module (HotSwap-safe, zero mixins).
 * Spawns a stationary client-side player named "FakePlayer" on which all visual modules
 * (TargetESP, TargetHUD, HitColor, CustomHitbox, Crosshair) and local hits/crits work
 * identically in both singleplayer survival and multiplayer servers.
 */
public final class FakePlayerModule {
	private static VisualModule module;
	private static Setting.BooleanSetting copyGear;
	private static Setting.BooleanSetting copySkin;
	private static Setting.BooleanSetting autoHeal;
	private static Setting.ActionSetting respawnBtn;

	private static boolean callbacksRegistered = false;

	@Nullable
	private static FakePlayerEntity fakePlayer = null;
	@Nullable
	private static ClientLevel activeLevel = null;
	private static boolean lastCopyGear = true;
	private static boolean lastCopySkin = true;
	private static boolean lastAutoHeal = true;

	private FakePlayerModule() {
	}

	public static synchronized void ensureRegistered(List<VisualModule> modules) {
		if (module == null) {
			module = new VisualModule(
				"FakePlayer",
				"Создаёт фейкового игрока FakePlayer для теста всех визуалов, ударов и критов",
				Category.RENDER,
				false
			);
			copyGear = module.addSetting(new Setting.BooleanSetting("Copy Gear", true));
			copySkin = module.addSetting(new Setting.BooleanSetting("Copy Skin", true));
			autoHeal = module.addSetting(new Setting.BooleanSetting("Auto Heal", true));
			respawnBtn = module.addSetting(new Setting.ActionSetting(
				"Position",
				"Переставить ко мне",
				FakePlayerModule::respawnAtPlayer
			));
			modules.add(module);
		}
		if (!callbacksRegistered) {
			callbacksRegistered = true;
			AttackEntityCallback.EVENT.register(FakePlayerModule::onAttackEntity);
			UseEntityCallback.EVENT.register(FakePlayerModule::onUseEntity);
			ClientPreAttackCallback.EVENT.register(FakePlayerModule::onPreAttack);
		}
	}

	public static boolean isEnabled() {
		return module != null && module.isEnabled();
	}

	@Nullable
	public static FakePlayerEntity getEntity() {
		return fakePlayer;
	}

	public static void tick(Minecraft mc) {
		if (module == null || mc == null) {
			return;
		}

		ClientLevel level = mc.level;
		LocalPlayer player = mc.player;

		// World unloaded / disconnected -> clean up and turn module off so it doesn't linger across servers
		if (level == null || player == null) {
			if (fakePlayer != null || activeLevel != null) {
				despawnInternal();
				if (module.isEnabled()) {
					module.setEnabledSilent(false);
				}
			}
			return;
		}

		// Dimension or server switch -> despawn old instance cleanly
		if (activeLevel != null && activeLevel != level) {
			despawnInternal();
			if (module.isEnabled()) {
				module.setEnabledSilent(false);
			}
			return;
		}

		if (module.isEnabled()) {
			if (fakePlayer == null
				|| fakePlayer.isRemoved()
				|| level.getEntity(FakePlayerEntity.FAKE_ENTITY_ID) != fakePlayer) {
				spawnInternal(level, player);
			} else {
				syncLiveSettings(player);
			}
		} else if (fakePlayer != null) {
			despawnInternal();
		}
	}

	private static void respawnAtPlayer() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level == null || mc.player == null) {
			return;
		}
		if (module != null && !module.isEnabled()) {
			module.setEnabled(true);
		}
		if (fakePlayer != null && !fakePlayer.isRemoved() && activeLevel == mc.level) {
			fakePlayer.anchorAt(mc.player);
			fakePlayer.applySkinFrom(mc.player, copySkin == null || copySkin.get());
			fakePlayer.applyGearFrom(mc.player, copyGear == null || copyGear.get());
			fakePlayer.setHealth(fakePlayer.getMaxHealth());
		} else {
			spawnInternal(mc.level, mc.player);
		}
	}

	private static void spawnInternal(ClientLevel level, LocalPlayer player) {
		despawnInternal();
		boolean gear = copyGear == null || copyGear.get();
		boolean skin = copySkin == null || copySkin.get();
		boolean heal = autoHeal == null || autoHeal.get();
		try {
			FakePlayerEntity entity = new FakePlayerEntity(level, player, skin, gear, heal);
			level.addEntity(entity);
			fakePlayer = entity;
			activeLevel = level;
			lastCopyGear = gear;
			lastCopySkin = skin;
			lastAutoHeal = heal;
		} catch (Throwable t) {
			StormVisualsClient.LOGGER.error("[FakePlayer] Failed to spawn FakePlayer", t);
			fakePlayer = null;
			activeLevel = null;
		}
	}

	private static void despawnInternal() {
		ClientLevel level = activeLevel;
		FakePlayerEntity entity = fakePlayer;
		fakePlayer = null;
		activeLevel = null;
		if (level != null && entity != null) {
			try {
				level.removeEntity(entity.getId(), Entity.RemovalReason.DISCARDED);
			} catch (Throwable t) {
				StormVisualsClient.LOGGER.debug("[FakePlayer] Ignored cleanup error", t);
			}
		}
	}

	private static void syncLiveSettings(LocalPlayer player) {
		if (fakePlayer == null) {
			return;
		}
		boolean gear = copyGear == null || copyGear.get();
		boolean skin = copySkin == null || copySkin.get();
		boolean heal = autoHeal == null || autoHeal.get();
		if (gear != lastCopyGear) {
			lastCopyGear = gear;
			fakePlayer.applyGearFrom(player, gear);
		}
		if (skin != lastCopySkin) {
			lastCopySkin = skin;
			fakePlayer.applySkinFrom(player, skin);
		}
		if (heal != lastAutoHeal) {
			lastAutoHeal = heal;
			fakePlayer.setAutoHeal(heal);
		}
	}

	/**
	 * Intercepts left-click attacks on FakePlayer BEFORE MultiPlayerGameMode sends ServerboundAttackPacket.
	 * Returning InteractionResult.FAIL blocks the network packet while our local handler runs full hit/crit simulation.
	 */
	private static InteractionResult onAttackEntity(
		Player player, Level level, InteractionHand hand, Entity entity, @Nullable EntityHitResult hitResult
	) {
		if (!(entity instanceof FakePlayerEntity fake) || !level.isClientSide() || !(level instanceof ClientLevel clientLevel)) {
			return InteractionResult.PASS;
		}
		fake.onClientAttacked(player, clientLevel);
		return InteractionResult.FAIL;
	}

	/**
	 * Intercepts right-click interactions on FakePlayer BEFORE Minecraft sends ServerboundInteractPacket.
	 */
	private static InteractionResult onUseEntity(
		Player player, Level level, InteractionHand hand, Entity entity, @Nullable EntityHitResult hitResult
	) {
		if (entity instanceof FakePlayerEntity && level.isClientSide()) {
			return InteractionResult.FAIL;
		}
		return InteractionResult.PASS;
	}

	/**
	 * Guards spectator click & piercing weapons (e.g. Spear) aimed at FakePlayer so they never send
	 * invalid entity packets to a multiplayer server and still trigger local hits/crits.
	 */
	private static boolean onPreAttack(Minecraft mc, LocalPlayer player, int clickCount) {
		if (mc == null || player == null || mc.level == null) {
			return false;
		}
		if (!(mc.crosshairPickEntity instanceof FakePlayerEntity fake)) {
			return false;
		}
		if (mc.gameMode != null && mc.gameMode.isSpectator()) {
			return true;
		}
		if (clickCount > 0 && player.getMainHandItem().get(DataComponents.PIERCING_WEAPON) != null) {
			fake.onClientAttacked(player, mc.level);
			player.swing(InteractionHand.MAIN_HAND);
			return true;
		}
		return false;
	}
}
