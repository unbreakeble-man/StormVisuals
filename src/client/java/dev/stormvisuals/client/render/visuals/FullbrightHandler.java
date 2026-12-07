package dev.stormvisuals.client.render.visuals;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * Handles all 3 Fullbright modes:
 * <ul>
 *     <li><b>Gamma</b> — pure uniform lightmap boost in {@code LightmapMixin} (no potion effect)</li>
 *     <li><b>Potion</b> — client-side Night Vision effect automatically applied &amp; removed cleanly</li>
 *     <li><b>Dynamic</b> — invisible torch-like dynamic block light radius following the player</li>
 * </ul>
 */
public final class FullbrightHandler {
	private static volatile boolean dynamicActive = false;
	private static volatile double lightX = 0.0;
	private static volatile double lightY = 0.0;
	private static volatile double lightZ = 0.0;
	private static volatile float lightRadius = 13.0f;

	private static boolean appliedNightVision = false;
	private static boolean hadDynamicLastTick = false;
	private static double lastDirtyX = Double.NaN;
	private static double lastDirtyY = Double.NaN;
	private static double lastDirtyZ = Double.NaN;
	private static float lastDirtyRadius = 0f;
	private static int lastMinSx, lastMinSy, lastMinSz, lastMaxSx, lastMaxSy, lastMaxSz;

	private FullbrightHandler() {
	}

	public static void reset() {
		dynamicActive = false;
		appliedNightVision = false;
		hadDynamicLastTick = false;
		lastDirtyX = Double.NaN;
		dev.stormvisuals.client.render.atmosphere.AtmosphereRenderer.reset();
	}

	public static boolean isDynamicActive() {
		return dynamicActive;
	}

	/**
	 * Thread-safe dynamic torch light level [0..15] for a world block position.
	 * Called from {@code LightEngineMixin} on client chunk compilation &amp; entity lighting.
	 */
	public static int computeDynamicBlockLight(BlockPos pos) {
		if (!dynamicActive) {
			return 0;
		}
		double dx = (pos.getX() + 0.5) - lightX;
		double dy = (pos.getY() + 0.5) - lightY;
		double dz = (pos.getZ() + 0.5) - lightZ;
		double r = lightRadius;
		double distSq = dx * dx + dy * dy + dz * dz;
		if (distSq >= r * r) {
			return 0;
		}
		double dist = Math.sqrt(distSq);
		int lvl = (int) Math.round(15.0 * (1.0 - dist / r));
		return Math.clamp(lvl, 0, 15);
	}

	public static void tick(Minecraft mc) {
		dev.stormvisuals.client.render.atmosphere.AtmosphereRenderer.tickSafe(mc);
		if (mc.level == null || mc.player == null) {
			reset();
			return;
		}

		ModuleManager mm = ModuleManager.get();
		boolean enabled = mm.fullbright != null && mm.fullbright.isEnabled();
		boolean potionMode = enabled && mm.fullbrightMode.is("Potion");
		boolean dynamicMode = enabled && mm.fullbrightMode.is("Dynamic");

		// ---- MODE 2: POTION (Night Vision) ----
		if (potionMode) {
			MobEffectInstance cur = mc.player.getEffect(MobEffects.NIGHT_VISION);
			if (cur == null || cur.getDuration() < 260) {
				mc.player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 420, 0, false, false, false));
			}
			appliedNightVision = true;
		} else if (appliedNightVision) {
			mc.player.removeEffect(MobEffects.NIGHT_VISION);
			appliedNightVision = false;
		}

		// ---- MODE 3: DYNAMIC (Invisible torch around player) ----
		if (dynamicMode) {
			double px = mc.player.getX();
			double py = mc.player.getEyeY();
			double pz = mc.player.getZ();
			float rad = Math.clamp(mm.fullbrightDynamicRadius.get(), 6f, 18f);

			lightX = px;
			lightY = py;
			lightZ = pz;
			lightRadius = rad;
			dynamicActive = true;

			int rInt = (int) Math.ceil(rad) + 1;
			int minSx = SectionPos.blockToSectionCoord((int) Math.floor(px) - rInt);
			int minSy = SectionPos.blockToSectionCoord((int) Math.floor(py) - rInt);
			int minSz = SectionPos.blockToSectionCoord((int) Math.floor(pz) - rInt);
			int maxSx = SectionPos.blockToSectionCoord((int) Math.ceil(px) + rInt);
			int maxSy = SectionPos.blockToSectionCoord((int) Math.ceil(py) + rInt);
			int maxSz = SectionPos.blockToSectionCoord((int) Math.ceil(pz) + rInt);

			boolean movedEnough = Double.isNaN(lastDirtyX)
				|| !hadDynamicLastTick
				|| Math.abs(rad - lastDirtyRadius) > 0.25f
				|| (px - lastDirtyX) * (px - lastDirtyX) + (py - lastDirtyY) * (py - lastDirtyY) + (pz - lastDirtyZ) * (pz - lastDirtyZ) >= 0.30;

			if (movedEnough) {
				int dirtyMinX = hadDynamicLastTick ? Math.min(minSx, lastMinSx) : minSx;
				int dirtyMinY = hadDynamicLastTick ? Math.min(minSy, lastMinSy) : minSy;
				int dirtyMinZ = hadDynamicLastTick ? Math.min(minSz, lastMinSz) : minSz;
				int dirtyMaxX = hadDynamicLastTick ? Math.max(maxSx, lastMaxSx) : maxSx;
				int dirtyMaxY = hadDynamicLastTick ? Math.max(maxSy, lastMaxSy) : maxSy;
				int dirtyMaxZ = hadDynamicLastTick ? Math.max(maxSz, lastMaxSz) : maxSz;

				mc.level.setSectionRangeDirty(dirtyMinX, dirtyMinY, dirtyMinZ, dirtyMaxX, dirtyMaxY, dirtyMaxZ);

				lastDirtyX = px;
				lastDirtyY = py;
				lastDirtyZ = pz;
				lastDirtyRadius = rad;
				lastMinSx = minSx;
				lastMinSy = minSy;
				lastMinSz = minSz;
				lastMaxSx = maxSx;
				lastMaxSy = maxSy;
				lastMaxSz = maxSz;
			}
			hadDynamicLastTick = true;
		} else if (hadDynamicLastTick) {
			dynamicActive = false;
			hadDynamicLastTick = false;
			lastDirtyX = Double.NaN;
			mc.level.setSectionRangeDirty(lastMinSx, lastMinSy, lastMinSz, lastMaxSx, lastMaxSy, lastMaxSz);
		} else {
			dynamicActive = false;
		}
	}
}
