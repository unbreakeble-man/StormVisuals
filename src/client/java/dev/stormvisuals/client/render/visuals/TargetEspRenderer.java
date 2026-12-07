package dev.stormvisuals.client.render.visuals;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * True Hardware Depth-Tested 3D GLSL TargetESP rendered inside Minecraft 26.2's world pipeline
 * via {@code StormRenderPipelines.WORLD_GLOW} and {@code StormRenderPipelines.WORLD_CRYSTAL}
 * (hardware depth test, depthWrite=false, zero artificial clipping, zero quad-edge truncation).
 * <p>
 * Styles:
 * <ul>
 *     <li><b>Ghosts</b> — 3 sleek 3D spirit ribbons with smooth mathematical GLSL glow &amp; crisp core</li>
 *     <li><b>Crystals</b> — 14 orbiting smooth 3D beveled gem crystals with Gouraud shading &amp; additive radial bloom</li>
 *     <li><b>Chains</b> — True 3D SDF hollow interlocking chain links with hardware depth occlusion</li>
 * </ul>
 */
public final class TargetEspRenderer {
	private static volatile LivingEntity activeTarget = null;
	private static long lastSeenNanos = 0L;
	private static long lastFrameNanos = 0L;
	private static float fadeAnim = 0f;

	private TargetEspRenderer() {
	}

	public static void reset() {
		activeTarget = null;
		fadeAnim = 0f;
	}

	public static void render3D(LevelRenderContext context) {
		SafeRenderGuard.run("TargetESP3D", () -> render3DSafe(context));
	}

	private static void render3DSafe(LevelRenderContext context) {
		Minecraft mc = Minecraft.getInstance();
		ModuleManager mm = ModuleManager.get();
		if (mc.level == null || mc.player == null || mm.targetEsp == null || !mm.targetEsp.isEnabled()) {
			activeTarget = null;
			fadeAnim = 0f;
			return;
		}

		long now = System.nanoTime();
		float dt = lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		lastFrameNanos = now;
		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;

		boolean hasTarget = false;
		if (mc.crosshairPickEntity instanceof LivingEntity living && living.isAlive()) {
			activeTarget = living;
			lastSeenNanos = now;
			hasTarget = true;
		} else if (activeTarget != null && activeTarget.isAlive() && !activeTarget.isRemoved() && (now - lastSeenNanos) <= 2_400_000_000L) {
			hasTarget = true;
		}

		fadeAnim = AnimUtil.damp(fadeAnim, hasTarget ? 1f : 0f, hasTarget ? 10f : 12f, dt);
		if (fadeAnim <= 0.015f || activeTarget == null) {
			if (!hasTarget) activeTarget = null;
			return;
		}

		float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Camera cam = mc.gameRenderer.mainCamera();
		Vec3 camPos = cam.position();
		Quaternionf camRot = new Quaternionf(cam.rotation());

		float ox = (float) (activeTarget.xo + (activeTarget.getX() - activeTarget.xo) * pt - camPos.x);
		float oy = (float) (activeTarget.yo + (activeTarget.getY() - activeTarget.yo) * pt - camPos.y);
		float oz = (float) (activeTarget.zo + (activeTarget.getZ() - activeTarget.zo) * pt - camPos.z);

		float entH = Math.max(0.6f, activeTarget.getBbHeight());
		float entW = Math.max(0.5f, activeTarget.getBbWidth());
		float rawRadius = mm.targetEspRadius.get();
		float radius = rawRadius * Math.max(0.76f, entW * 0.88f);
		float speed = mm.targetEspSpeed.get();
		boolean glowOn = mm.targetEspGlow.get();
		String style = mm.targetEspStyle.get();

		Setting.ColorSetting cs = mm.targetEspColor;
		Color4 primary = cs.getColor().withAlpha(1f);
		Color4 secondary = Color4.hsb((cs.getHue() + 0.13f) % 1f, Math.min(1f, cs.getSaturation() * 0.95f + 0.05f), cs.getBrightness(), 1f);
		float alpha = fadeAnim;
		float phase = time * speed;

		PoseStack poseStack = context.poseStack();
		poseStack.pushPose();
		poseStack.translate(ox, oy, oz);

		Vector3f camRight = new Vector3f(1f, 0f, 0f).rotate(camRot);
		Vector3f camUp = new Vector3f(0f, 1f, 0f).rotate(camRot);
		// Camera position in target-local space (used for camera-facing 3D ribbon normals!)
		Vector3f localCam = new Vector3f(-ox, -oy, -oz);

		if ("Crystals".equals(style)) {
			float easedAnim = easeOutCubic(alpha);
			float radiusScale = rawRadius / 0.85f;
			float spinDeg = time * speed * 50.0f;

			if (glowOn) {
				context.submitNodeCollector().submitCustomGeometry(poseStack, StormRenderPipelines.WORLD_GLOW_RENDER_TYPE, (pose, vc) ->
					renderCrystalsBloom(pose.pose(), vc, camRight, camUp, entW, entH, radiusScale, spinDeg, time, primary, secondary, alpha, easedAnim)
				);
			}
			context.submitNodeCollector().submitCustomGeometry(poseStack, StormRenderPipelines.WORLD_CRYSTAL_RENDER_TYPE, (pose, vc) ->
				renderCrystalsMesh(pose.pose(), vc, entW, entH, radiusScale, spinDeg, time, primary, secondary, alpha, easedAnim)
			);
		} else {
			context.submitNodeCollector().submitCustomGeometry(poseStack, StormRenderPipelines.WORLD_GLOW_RENDER_TYPE, (pose, vc) -> {
				Matrix4f mat = pose.pose();
				switch (style) {
					case "Chains" -> renderChains3D(mat, vc, localCam, entH, radius, phase, primary, secondary, glowOn, alpha);
					default -> renderGhosts3D(mat, vc, localCam, camRight, camUp, entH, radius, phase, primary, secondary, glowOn, alpha);
				}
			});
		}

		poseStack.popPose();
	}

	// =========================================================================
	// #1 GHOSTS — Volumetric Gaussian Splat 3D Spirit Trails (100% Twist-Free!)
	// =========================================================================

	private static void renderGhosts3D(
		Matrix4f mat, VertexConsumer vc, Vector3f localCam, Vector3f camRight, Vector3f camUp,
		float entH, float radius, float phase, Color4 primary, Color4 secondary, boolean glowOn, float alpha
	) {
		int ghosts = 3;
		// 64 densely overlapping camera-facing Gaussian splats per spirit:
		// Mathematically impossible to twist, fold at hairpin turns, clip corners, or show beads!
		int samples = 64;
		float dtStep = 0.028f;
		float centerY = entH * 0.52f;
		float sizeScale = glowOn ? 1.0f : 0.68f;

		for (int g = 0; g < ghosts; g++) {
			float off = g * (float) (Math.PI * 2.0 / ghosts);
			float yFreq = 1.1f + g * 0.27f;
			float dir = (g % 2 == 0) ? 1f : -1f;

			// Render tail from tip -> head with smooth Gaussian splats (UV mode 4: u in [8, 9])
			for (int i = samples - 1; i >= 0; i--) {
				float f = 1f - (float) i / (samples - 1); // 0 = tail tip, 1 = head
				float t = phase - i * dtStep;
				float a = t * 1.45f * dir + off;

				float sx = (float) Math.cos(a) * radius;
				float sz = (float) Math.sin(a) * radius;
				float sy = centerY + (float) Math.sin(t * yFreq + off) * (entH * 0.36f);

				// Smooth comet taper: fat luminous body near head -> razor-fine whisper at tip
				float splatRadius = (0.056f + 0.205f * (float) Math.pow(f, 1.05)) * sizeScale;
				// Gentle density compensation so head stays vivid without over-blowing white
				float splatAlpha = (float) Math.pow(f, 1.15) * (glowOn ? 0.92f : 0.78f) * alpha;
				Color4 col = Color4.lerp(secondary, primary, f).withAlpha(splatAlpha);

				emitSplatBillboard(mat, vc, sx, sy, sz, camRight, camUp, splatRadius, col);
			}

			// Crisp, smooth radial luminous head orb at i = 0 (UV mode 1: u in [2, 3])
			float headA = phase * 1.45f * dir + off;
			float hx = (float) Math.cos(headA) * radius;
			float hz = (float) Math.sin(headA) * radius;
			float hy = centerY + (float) Math.sin(phase * yFreq + off) * (entH * 0.36f);

			float headSize = (glowOn ? 0.255f : 0.180f);
			Color4 headCol = Color4.lerp(primary, Color4.WHITE, 0.22f).withAlpha(0.95f * alpha);
			emitOrbBillboard(mat, vc, hx, hy, hz, camRight, camUp, headSize, headCol);
		}
	}

	// =========================================================================
	// #2 CRYSTALS — 14 Orbiting Smooth 3D Beveled Gem Shards + Additive Bloom
	// =========================================================================

	private static void renderCrystalsBloom(
		Matrix4f mat, VertexConsumer vc, Vector3f camRight, Vector3f camUp,
		float entW, float entH, float radiusScale, float spinDeg, float time,
		Color4 primary, Color4 secondary, float alpha, float easedAnim
	) {
		float halfWidth = entW * 0.5f;
		int crystalCount = 14;

		for (int i = 0; i < crystalCount; i++) {
			float seed1 = (float) Math.sin(i * 1.7f + 0.3f) * 0.5f + 0.5f;
			float seed2 = (float) Math.cos(i * 2.3f + 0.7f) * 0.5f + 0.5f;
			float seed3 = (float) Math.sin(i * 3.1f + 1.1f) * 0.5f + 0.5f;

			float angleOffset = i * (360f / crystalCount) + seed1 * 12f;
			float angle = spinDeg + angleOffset;
			float radius = (halfWidth + 0.25f + seed3 * 0.15f) * radiusScale;

			float x = radius * (float) Math.cos(Math.toRadians(angle));
			float z = radius * (float) Math.sin(Math.toRadians(angle));
			float y = seed2 * entH;

			float crystalScale = 0.18f * easedAnim;
			float bloomHalfSize = (crystalScale * 3.6f) * 0.5f;

			Color4 col = getCrystalThemeColor(primary, secondary, i * 26, time).withAlpha(alpha * 0.3f);
			emitBloomBillboard(mat, vc, x, y, z, camRight, camUp, bloomHalfSize, col);
		}
	}

	private static void renderCrystalsMesh(
		Matrix4f baseMat, VertexConsumer vc,
		float entW, float entH, float radiusScale, float spinDeg, float time,
		Color4 primary, Color4 secondary, float alpha, float easedAnim
	) {
		float halfWidth = entW * 0.5f;
		int crystalCount = 14;
		Matrix4f crystalMat = new Matrix4f();

		for (int i = 0; i < crystalCount; i++) {
			float seed1 = (float) Math.sin(i * 1.7f + 0.3f) * 0.5f + 0.5f;
			float seed2 = (float) Math.cos(i * 2.3f + 0.7f) * 0.5f + 0.5f;
			float seed3 = (float) Math.sin(i * 3.1f + 1.1f) * 0.5f + 0.5f;

			float angleOffset = i * (360f / crystalCount) + seed1 * 12f;
			float angle = spinDeg + angleOffset;
			float radius = (halfWidth + 0.25f + seed3 * 0.15f) * radiusScale;

			float x = radius * (float) Math.cos(Math.toRadians(angle));
			float z = radius * (float) Math.sin(Math.toRadians(angle));
			float y = seed2 * entH;

			float crystalScale = 0.18f * easedAnim;
			float rollRad = time * 0.9f + i * 0.85f;
			Color4 col = getCrystalThemeColor(primary, secondary, i * 26, time);

			drawCrystalH(vc, baseMat, crystalMat, x, y, z, crystalScale, angle, rollRad, col, alpha * 0.72f);
		}
	}

	private static void drawCrystalH(
		VertexConsumer vc, Matrix4f baseMat, Matrix4f crystalMat,
		float x, float y, float z, float scale, float yaw, float rollRad,
		Color4 col, float alpha
	) {
		crystalMat.set(baseMat);
		crystalMat.translate(x, y, z);
		crystalMat.rotateY((float) Math.toRadians(-yaw + 90f));
		crystalMat.scale(scale, scale, scale);

		final int sides = 8;
		final float w = 0.5f;
		final float waistZ = 0.20f;
		final float h = 1.0f;

		final float baseR = col.r();
		final float baseG = col.g();
		final float baseB = col.b();
		final int a = Math.clamp(Math.round(188f * alpha), 0, 255);
		final int aTip = Math.clamp(Math.round(168f * alpha), 0, 255);

		// Normalized key light from upper-front-right for silky smooth Gouraud vertex shading
		final float lx = 0.22f;
		final float ly = 0.76f;
		final float lz = 0.61f;

		float[] rx = new float[sides];
		float[] ry = new float[sides];
		int[] fr = new int[sides], fg = new int[sides], fb = new int[sides];
		int[] br = new int[sides], bg = new int[sides], bb = new int[sides];

		float step = (float) (Math.PI * 2.0 / sides);
		for (int k = 0; k < sides; k++) {
			float theta = k * step + rollRad;
			float ca = (float) Math.cos(theta);
			float sa = (float) Math.sin(theta);
			rx[k] = ca * w;
			ry[k] = sa * w;

			float fNdotL = ca * 0.85f * lx + sa * 0.85f * ly + 0.52f * lz;
			float fShade = 0.68f + 0.64f * (0.5f + 0.5f * fNdotL);
			float fSpec = fNdotL > 0f ? (fNdotL * fNdotL * fNdotL) * 0.24f : 0f;
			fr[k] = shadeChannel(baseR, fShade, fSpec);
			fg[k] = shadeChannel(baseG, fShade, fSpec);
			fb[k] = shadeChannel(baseB, fShade, fSpec);

			float bNdotL = ca * 0.85f * lx + sa * 0.85f * ly - 0.52f * lz;
			float bShade = 0.64f + 0.56f * (0.5f + 0.5f * bNdotL);
			float bSpec = bNdotL > 0f ? (bNdotL * bNdotL * bNdotL) * 0.14f : 0f;
			br[k] = shadeChannel(baseR, bShade, bSpec);
			bg[k] = shadeChannel(baseG, bShade, bSpec);
			bb[k] = shadeChannel(baseB, bShade, bSpec);
		}

		int fTipR = shadeChannel(baseR, 1.32f, 0.26f);
		int fTipG = shadeChannel(baseG, 1.32f, 0.26f);
		int fTipB = shadeChannel(baseB, 1.32f, 0.26f);

		int bTipR = shadeChannel(baseR, 0.60f, 0.0f);
		int bTipG = shadeChannel(baseG, 0.60f, 0.0f);
		int bTipB = shadeChannel(baseB, 0.60f, 0.0f);

		for (int k = 0; k < sides; k++) {
			int kn = (k + 1) % sides;

			// Outward tip -> front bevel ring
			drawShadedTriangle(
				vc, crystalMat,
				0f, 0f, h, fTipR, fTipG, fTipB, aTip,
				rx[k], ry[k], waistZ, fr[k], fg[k], fb[k], a,
				rx[kn], ry[kn], waistZ, fr[kn], fg[kn], fb[kn], a
			);

			// Smooth beveled crystal waist band
			drawShadedTriangle(
				vc, crystalMat,
				rx[k], ry[k], waistZ, fr[k], fg[k], fb[k], a,
				rx[k], ry[k], -waistZ, br[k], bg[k], bb[k], a,
				rx[kn], ry[kn], -waistZ, br[kn], bg[kn], bb[kn], a
			);
			drawShadedTriangle(
				vc, crystalMat,
				rx[k], ry[k], waistZ, fr[k], fg[k], fb[k], a,
				rx[kn], ry[kn], -waistZ, br[kn], bg[kn], bb[kn], a,
				rx[kn], ry[kn], waistZ, fr[kn], fg[kn], fb[kn], a
			);

			// Back bevel ring -> inward tip
			drawShadedTriangle(
				vc, crystalMat,
				0f, 0f, -h, bTipR, bTipG, bTipB, aTip,
				rx[kn], ry[kn], -waistZ, br[kn], bg[kn], bb[kn], a,
				rx[k], ry[k], -waistZ, br[k], bg[k], bb[k], a
			);
		}
	}

	private static int shadeChannel(float channel01, float shade, float specWhite) {
		float v = Math.clamp(channel01 * shade, 0f, 1f);
		v = v + (1f - v) * specWhite;
		return Math.clamp(Math.round(v * 255f), 0, 255);
	}

	private static void drawShadedTriangle(
		VertexConsumer vc, Matrix4f mat,
		float x1, float y1, float z1, int r1, int g1, int b1, int a1,
		float x2, float y2, float z2, int r2, int g2, int b2, int a2,
		float x3, float y3, float z3, int r3, int g3, int b3, int a3
	) {
		vc.addVertex(mat, x1, y1, z1).setColor(r1, g1, b1, a1);
		vc.addVertex(mat, x2, y2, z2).setColor(r2, g2, b2, a2);
		vc.addVertex(mat, x3, y3, z3).setColor(r3, g3, b3, a3);
	}

	private static Color4 getCrystalThemeColor(Color4 primary, Color4 secondary, int angleDeg, float time) {
		float wave = 0.5f + 0.5f * (float) Math.sin(Math.toRadians(angleDeg) + time * 1.4f);
		return Color4.lerp(primary, secondary, wave);
	}

	private static float easeOutCubic(float t) {
		float inv = 1.0f - Math.clamp(t, 0.0f, 1.0f);
		return 1.0f - inv * inv * inv;
	}

	// =========================================================================
	// #3 CHAINS — True 3D SDF Hollow Interlocking Chain Links (Hardware Depth Test!)
	// =========================================================================

	private static void renderChains3D(
		Matrix4f mat, VertexConsumer vc, Vector3f localCam,
		float entH, float radius, float phase,
		Color4 primary, Color4 secondary, boolean glowOn, float alpha
	) {
		float cy = entH * 0.52f;
		float r = radius * 1.06f;
		drawChainLoop3D(mat, vc, localCam, cy, r, 0.48f, 0.20f, phase * 0.80f, primary, secondary, glowOn, alpha);
		drawChainLoop3D(mat, vc, localCam, cy, r * 0.96f, -0.48f, 0.20f, -phase * 0.74f + 0.6f, secondary, primary, glowOn, alpha);
	}

	private static void drawChainLoop3D(
		Matrix4f mat, VertexConsumer vc, Vector3f localCam,
		float cy, float r, float tiltX, float tiltZ, float phase,
		Color4 cA, Color4 cB, boolean glowOn, float alpha
	) {
		// 14 bold, elongated interlocking links (7 hollow oval rings + 7 solid capsule bridges)
		int links = 14;
		float step = (float) (Math.PI * 2.0 / links);
		Vector3f tang = new Vector3f();
		Vector3f view = new Vector3f();
		Vector3f side = new Vector3f();

		for (int i = 0; i < links; i++) {
			float ac = phase + i * step;
			// Generous span (>0.5*step) so hollow ovals & solid capsule bars visibly interlock!
			float span = (i % 2 == 0) ? (step * 0.72f) : (step * 0.64f);
			float a0 = ac - span;
			float a1 = ac + span;

			float x0 = (float) Math.cos(a0) * r, z0 = (float) Math.sin(a0) * r;
			float x1 = (float) Math.cos(a1) * r, z1 = (float) Math.sin(a1) * r;
			float y0 = cy + x0 * tiltX + z0 * tiltZ;
			float y1 = cy + x1 * tiltX + z1 * tiltZ;

			float mx = (x0 + x1) * 0.5f, my = (y0 + y1) * 0.5f, mz = (z0 + z1) * 0.5f;
			tang.set(x1 - x0, y1 - y0, z1 - z0);
			view.set(localCam.x - mx, localCam.y - my, localCam.z - mz);
			tang.cross(view, side);
			float len = side.length();
			if (len > 1e-4f) side.div(len); else side.set(0f, 1f, 0f);

			float tc = (float) (0.5 + 0.5 * Math.sin(i * 0.95 + phase));
			Color4 col = Color4.lerp(cA, cB, tc).withAlpha(0.96f * alpha);

			if (i % 2 == 0) {
				// Bold face-on hollow SDF rounded oval link (UV mode 2: u in [4, 5], v in [0, 1])
				float halfH = glowOn ? 0.165f : 0.138f;
				emitUvQuad(mat, vc,
					x0 - side.x * halfH, y0 - side.y * halfH, z0 - side.z * halfH, 4f, 0f, col,
					x0 + side.x * halfH, y0 + side.y * halfH, z0 + side.z * halfH, 4f, 1f, col,
					x1 + side.x * halfH, y1 + side.y * halfH, z1 + side.z * halfH, 5f, 1f, col,
					x1 - side.x * halfH, y1 - side.y * halfH, z1 - side.z * halfH, 5f, 0f, col
				);
			} else {
				// Bold edge-on solid glowing rounded-capsule bridge link (UV mode 3: u in [6, 7], v in [0, 1])
				float halfH = glowOn ? 0.125f : 0.102f;
				Color4 barCol = Color4.lerp(col, Color4.WHITE, 0.16f).withAlpha(0.96f * alpha);
				emitUvQuad(mat, vc,
					x0 - side.x * halfH, y0 - side.y * halfH, z0 - side.z * halfH, 6f, 0f, barCol,
					x0 + side.x * halfH, y0 + side.y * halfH, z0 + side.z * halfH, 6f, 1f, barCol,
					x1 + side.x * halfH, y1 + side.y * halfH, z1 + side.z * halfH, 7f, 1f, barCol,
					x1 - side.x * halfH, y1 - side.y * halfH, z1 - side.z * halfH, 7f, 0f, barCol
				);
			}
		}
	}

	// =========================================================================
	// VERTEX EMISSION (POSITION_TEX_COLOR for world_glow.vsh/.fsh)
	// =========================================================================

	private static void emitOrbBillboard(
		Matrix4f mat, VertexConsumer vc,
		float cx, float cy, float cz,
		Vector3f right, Vector3f up,
		float size, Color4 col
	) {
		float rx = right.x * size, ry = right.y * size, rz = right.z * size;
		float ux = up.x * size, uy = up.y * size, uz = up.z * size;
		emitUvQuad(mat, vc,
			cx - rx - ux, cy - ry - uy, cz - rz - uz, 2f, 0f, col,
			cx + rx - ux, cy + ry - uy, cz + rz - uz, 3f, 0f, col,
			cx + rx + ux, cy + ry + uy, cz + rz + uz, 3f, 1f, col,
			cx - rx + ux, cy - ry + uy, cz - rz + uz, 2f, 1f, col
		);
	}

	private static void emitSplatBillboard(
		Matrix4f mat, VertexConsumer vc,
		float cx, float cy, float cz,
		Vector3f right, Vector3f up,
		float size, Color4 col
	) {
		float rx = right.x * size, ry = right.y * size, rz = right.z * size;
		float ux = up.x * size, uy = up.y * size, uz = up.z * size;
		emitUvQuad(mat, vc,
			cx - rx - ux, cy - ry - uy, cz - rz - uz, 8f, 0f, col,
			cx + rx - ux, cy + ry - uy, cz + rz - uz, 9f, 0f, col,
			cx + rx + ux, cy + ry + uy, cz + rz + uz, 9f, 1f, col,
			cx - rx + ux, cy - ry + uy, cz - rz + uz, 8f, 1f, col
		);
	}

	private static void emitBloomBillboard(
		Matrix4f mat, VertexConsumer vc,
		float cx, float cy, float cz,
		Vector3f right, Vector3f up,
		float size, Color4 col
	) {
		float rx = right.x * size, ry = right.y * size, rz = right.z * size;
		float ux = up.x * size, uy = up.y * size, uz = up.z * size;
		emitUvQuad(mat, vc,
			cx - rx - ux, cy - ry - uy, cz - rz - uz, 10f, 0f, col,
			cx + rx - ux, cy + ry - uy, cz + rz - uz, 11f, 0f, col,
			cx + rx + ux, cy + ry + uy, cz + rz + uz, 11f, 1f, col,
			cx - rx + ux, cy - ry + uy, cz - rz + uz, 10f, 1f, col
		);
	}

	private static void emitUvQuad(
		Matrix4f mat, VertexConsumer vc,
		float x0, float y0, float z0, float u0, float v0, Color4 c0,
		float x1, float y1, float z1, float u1, float v1, Color4 c1,
		float x2, float y2, float z2, float u2, float v2, Color4 c2,
		float x3, float y3, float z3, float u3, float v3, Color4 c3
	) {
		vc.addVertex(mat, x0, y0, z0).setUv(u0, v0).setColor(c0.r(), c0.g(), c0.b(), c0.a());
		vc.addVertex(mat, x1, y1, z1).setUv(u1, v1).setColor(c1.r(), c1.g(), c1.b(), c1.a());
		vc.addVertex(mat, x2, y2, z2).setUv(u2, v2).setColor(c2.r(), c2.g(), c2.b(), c2.a());
		vc.addVertex(mat, x3, y3, z3).setUv(u3, v3).setColor(c3.r(), c3.g(), c3.b(), c3.a());
	}
}
