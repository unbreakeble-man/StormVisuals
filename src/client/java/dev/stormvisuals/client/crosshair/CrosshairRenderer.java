package dev.stormvisuals.client.crosshair;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.LivingEntity;

/**
 * Renders the custom 15x15 per-pixel colored crosshair with Minecraft attack-cooldown
 * (crit-charge) dynamics: tight/closed when crit is ready, expanding immediately on hit
 * and smoothly contracting as the attack cooldown bar refills.
 */
public final class CrosshairRenderer {
	private static float spreadAnim = 0f;
	private static float prevCharge = 1f;
	private static float critFlash = 0f;
	private static float targetAnim = 0f;
	private static float cdAlphaAnim = 0f;

	private CrosshairRenderer() {
	}

	public static void renderHud(GuiGraphicsExtractor graphics, Minecraft mc, ModuleManager mm, float dt) {
		CrosshairStore store = CrosshairStore.get();
		if (store.hideInF5 && mc.options != null && mc.options.getCameraType() != CameraType.FIRST_PERSON) {
			return;
		}

		// Exact Minecraft vanilla 15x15 crosshair center alignment
		float cx = ((graphics.guiWidth() - 15) / 2) + 7.5f;
		float cy = ((graphics.guiHeight() - 15) / 2) + 7.5f;

		float charge = 1.0f;
		boolean aimingLiving = false;
		boolean fallingCritReady = false;

		if (mc.player != null) {
			charge = Math.clamp(mc.player.getAttackStrengthScale(0.5f), 0f, 1f);
			if (prevCharge < 0.90f && charge >= 0.90f) {
				critFlash = 1.0f;
			}
			prevCharge = charge;

			aimingLiving = mc.crosshairPickEntity instanceof LivingEntity living && living.isAlive();
			fallingCritReady = !mc.player.onGround() && mc.player.getDeltaMovement().y < -0.05 && charge >= 0.90f;
		} else {
			prevCharge = 1.0f;
		}

		boolean dynOn = mm.crosshairDynamic != null && mm.crosshairDynamic.get();
		float dynStr = mm.crosshairDynamicStrength != null ? mm.crosshairDynamicStrength.get() : 1.2f;

		float targetSpread = 0f;
		if (dynOn && charge < 0.995f) {
			float deficit = Math.clamp(1.0f - charge, 0f, 1f);
			float easedDeficit = (float) Math.pow(deficit, 0.85);
			targetSpread = easedDeficit * 4.2f * dynStr;
		}

		// Snappy expansion right after a hit, smooth contraction as cooldown refills
		float animSpeed = targetSpread > spreadAnim
			? Math.max(28.0f, store.dynamicSpeed * 1.9f)
			: Math.clamp(store.dynamicSpeed, 4.0f, 30.0f);
		spreadAnim = AnimUtil.damp(spreadAnim, targetSpread, animSpeed, dt);
		if (spreadAnim < 0.01f && targetSpread == 0f) {
			spreadAnim = 0f;
		}

		critFlash = AnimUtil.damp(critFlash, 0f, 9.5f, dt);
		targetAnim = AnimUtil.damp(targetAnim, (store.targetHighlight && aimingLiving) ? 1f : 0f, 15f, dt);
		float cdVisibleTarget = (store.cooldownStyle != CrosshairStore.CooldownStyle.OFF && charge < 0.995f) ? 1f : 0f;
		cdAlphaAnim = AnimUtil.damp(cdAlphaAnim, cdVisibleTarget, 14f, dt);

		float pulseAmount = store.critPulse
			? Math.clamp(critFlash * 0.65f + (fallingCritReady ? 0.22f : 0f), 0f, 0.85f)
			: 0f;

		Color4 globalColor = mm.crosshairColor != null ? mm.crosshairColor.getColor() : Color4.WHITE;
		float pixelSize = mm.crosshairSize != null ? mm.crosshairSize.get() : 1.0f;
		boolean outline = mm.crosshairOutline == null || mm.crosshairOutline.get();

		drawCrosshair(
			graphics,
			cx, cy,
			pixelSize,
			spreadAnim,
			globalColor,
			outline,
			CrosshairConfig.get(),
			store,
			targetAnim,
			pulseAmount,
			charge,
			cdAlphaAnim
		);
	}

	/**
	 * Shared renderer used by both the live HUD and the interactive Crosshair Editor preview.
	 */
	public static void drawCrosshair(
		GuiGraphicsExtractor graphics,
		float centerX, float centerY,
		float pixelSize, float dynamicSpread,
		Color4 globalColor, boolean outline,
		CrosshairConfig cfg, CrosshairStore store,
		float targetTint, float critPulse,
		float cooldownCharge, float cooldownAlpha
	) {
		if (cfg.isEmpty()) {
			return;
		}

		float px = Math.max(0.55f, pixelSize);
		float halfPx = px * 0.5f;
		float step = px + Math.clamp(store.pixelGap, 0f, 1.5f);
		float cornerRad = Math.clamp(store.pixelRound, 0f, 1f) * halfPx;
		float masterAlpha = Math.clamp(globalColor.a() * store.opacity, 0.05f, 1f);
		float outPad = Math.clamp(store.outlineThickness, 0.35f, 2.0f);

		Color4 targetColor = Color4.ofArgb(0xFFFF4D6D);
		Color4 critColor = Color4.ofArgb(0xFFFFF3B0);

		// Pass 0: Optional soft neon glow behind pixels
		if (store.glowEnabled) {
			float glowRad = Math.max(2.0f, px * 1.65f);
			for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
				for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
					if (!cfg.getPixel(gx, gy)) continue;
					Color4 col = resolvePixelColor(gx, gy, globalColor, store, masterAlpha, targetTint, critPulse, targetColor, critColor);
					float[] pos = pixelPos(centerX, centerY, gx, gy, step, dynamicSpread, store.lockCenter);
					Render2D.rect(pos[0] - halfPx, pos[1] - halfPx, px, px)
						.radius(cornerRad)
						.color(Color4.TRANSPARENT)
						.glow(glowRad, col.withAlpha(0.32f * masterAlpha))
						.draw(graphics);
				}
			}
		}

		// Pass 1: Seamless dark outline behind all lit pixels
		if (outline) {
			Color4 outCol = Color4.ofArgb(0xD2000000).mulAlpha(masterAlpha);
			float outRad = cornerRad > 0.05f ? cornerRad + outPad * 0.55f : 0.35f;
			for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
				for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
					if (!cfg.getPixel(gx, gy)) continue;
					float[] pos = pixelPos(centerX, centerY, gx, gy, step, dynamicSpread, store.lockCenter);
					Render2D.rect(pos[0] - halfPx - outPad, pos[1] - halfPx - outPad, px + outPad * 2f, px + outPad * 2f)
						.radius(outRad)
						.color(outCol)
						.draw(graphics);
				}
			}
		}

		// Pass 2: Crisp per-pixel colored foreground
		for (int gy = 0; gy < CrosshairConfig.GRID_SIZE; gy++) {
			for (int gx = 0; gx < CrosshairConfig.GRID_SIZE; gx++) {
				if (!cfg.getPixel(gx, gy)) continue;
				Color4 col = resolvePixelColor(gx, gy, globalColor, store, masterAlpha, targetTint, critPulse, targetColor, critColor);
				float[] pos = pixelPos(centerX, centerY, gx, gy, step, dynamicSpread, store.lockCenter);
				Render2D.rect(pos[0] - halfPx, pos[1] - halfPx, px, px)
					.radius(cornerRad)
					.color(col)
					.draw(graphics);
			}
		}

		// Pass 3: Optional attack-cooldown indicator (Bar or Arc) while recharging
		if (cooldownAlpha > 0.02f && store.cooldownStyle != CrosshairStore.CooldownStyle.OFF) {
			float clamped = Math.clamp(cooldownCharge, 0f, 1f);
			Color4 fillCol = clamped >= 0.90f
				? Color4.ofArgb(0xFF4ADE80).mulAlpha(cooldownAlpha * masterAlpha)
				: globalColor.withAlpha(0.92f * cooldownAlpha * masterAlpha);
			Color4 bgCol = Color4.ofArgb(0x88000000).mulAlpha(cooldownAlpha * masterAlpha);

			if (store.cooldownStyle == CrosshairStore.CooldownStyle.BAR) {
				float barW = Math.max(16f, px * 14f);
				float barH = 2.0f;
				float bx = centerX - barW * 0.5f;
				float by = centerY + Math.max(10f, px * 8.5f + dynamicSpread * 0.6f);
				Render2D.rect(bx - 0.6f, by - 0.6f, barW + 1.2f, barH + 1.2f)
					.radius(1.4f)
					.color(bgCol)
					.draw(graphics);
				if (clamped > 0.01f) {
					Render2D.rect(bx, by, barW * clamped, barH)
						.radius(1.0f)
						.color(fillCol)
						.draw(graphics);
				}
			} else if (store.cooldownStyle == CrosshairStore.CooldownStyle.ARC) {
				float radius = Math.max(8.5f, px * 7.2f + dynamicSpread * 0.45f);
				Render2D.ring(centerX, centerY, radius, 1.35f)
					.color(bgCol)
					.draw(graphics);
				if (clamped > 0.01f) {
					Render2D.arc(centerX, centerY, radius, -90f, clamped * 360f, 1.35f)
						.color(fillCol)
						.draw(graphics);
				}
			}
		}
	}

	private static float[] pixelPos(
		float centerX, float centerY, int gx, int gy,
		float step, float dynamicSpread, boolean lockCenter
	) {
		float dx = gx - CrosshairConfig.CENTER;
		float dy = gy - CrosshairConfig.CENTER;
		float ox = 0f;
		float oy = 0f;
		boolean isCenter = (gx == CrosshairConfig.CENTER && gy == CrosshairConfig.CENTER);
		if (dynamicSpread > 0.01f && !(isCenter && lockCenter) && (dx != 0f || dy != 0f)) {
			float len = (float) Math.hypot(dx, dy);
			ox = (dx / len) * dynamicSpread;
			oy = (dy / len) * dynamicSpread;
		}
		return new float[]{centerX + dx * step + ox, centerY + dy * step + oy};
	}

	private static Color4 resolvePixelColor(
		int gx, int gy, Color4 globalColor, CrosshairStore store,
		float masterAlpha, float targetTint, float critPulse,
		Color4 targetColor, Color4 critColor
	) {
		int customArgb = store.getPixelColor(gx, gy);
		Color4 base = customArgb != 0
			? Color4.ofArgb(customArgb).withAlpha(masterAlpha)
			: globalColor.withAlpha(masterAlpha);
		if (targetTint > 0.01f) {
			base = Color4.lerp(base, targetColor.withAlpha(masterAlpha), targetTint * 0.48f);
		}
		if (critPulse > 0.01f) {
			base = Color4.lerp(base, critColor.withAlpha(masterAlpha), critPulse * 0.55f);
		}
		return base;
	}
}
