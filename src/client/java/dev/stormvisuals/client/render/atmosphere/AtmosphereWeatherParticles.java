package dev.stormvisuals.client.render.atmosphere;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.stormvisuals.client.render.Color4;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Zero-GC 3D weather particle engine supporting both:
 * <ul>
 *     <li><b>Rain</b> — Bold, layered, high-visibility slanted 3D rain streaks, ground splash rings, bounce drops &amp; foot splash kicks</li>
 *     <li><b>Snow</b> — Swirling multi-size crystalline 3D snowflakes drifting with wind turbulence &amp; powdery boot snow puffs</li>
 * </ul>
 */
public final class AtmosphereWeatherParticles {
	public static final int FLOATS_PER_VERTEX = 9; // Pos(3) + UV0(2) + Color(4)
	public static final int BYTES_PER_VERTEX = FLOATS_PER_VERTEX * 4; // 36 bytes

	private static final int MAX_PRECIP = 2200;
	private static final int MAX_SPLASHES = 260;
	private static final int MAX_BURSTS = 260;

	// Precipitation pool (shared cleanly between Rain streaks & Snowflakes)
	private final double[] px = new double[MAX_PRECIP];
	private final double[] py = new double[MAX_PRECIP];
	private final double[] pz = new double[MAX_PRECIP];
	private final float[] pSpeed = new float[MAX_PRECIP];
	private final float[] pSize = new float[MAX_PRECIP];
	private final float[] pAlpha = new float[MAX_PRECIP];
	private final float[] pPhase = new float[MAX_PRECIP];
	private boolean initialized = false;
	private boolean initializedSnow = false;

	// Ground splash rings (Rain)
	private final double[] spX = new double[MAX_SPLASHES];
	private final double[] spY = new double[MAX_SPLASHES];
	private final double[] spZ = new double[MAX_SPLASHES];
	private final float[] spAge = new float[MAX_SPLASHES];
	private final float[] spLife = new float[MAX_SPLASHES];
	private final float[] spMaxR = new float[MAX_SPLASHES];
	private final float[] spLight = new float[MAX_SPLASHES];
	private final float[] spWarm = new float[MAX_SPLASHES];
	private int splashCursor = 0;

	// Bounce droplets (Rain) / Powdery snow puffs (Snow)
	private final double[] btX = new double[MAX_BURSTS];
	private final double[] btY = new double[MAX_BURSTS];
	private final double[] btZ = new double[MAX_BURSTS];
	private final float[] btVx = new float[MAX_BURSTS];
	private final float[] btVy = new float[MAX_BURSTS];
	private final float[] btVz = new float[MAX_BURSTS];
	private final float[] btAge = new float[MAX_BURSTS];
	private final float[] btLife = new float[MAX_BURSTS];
	private final float[] btSize = new float[MAX_BURSTS];
	private final float[] btLight = new float[MAX_BURSTS];
	private final boolean[] btIsSnow = new boolean[MAX_BURSTS];
	private int burstCursor = 0;

	private long rng = 0xD1B54A32D192ED03L;

	private float[] scratch = new float[65536];
	private int floatCount = 0;
	private int vertexCount = 0;
	private ByteBuffer uploadBuffer = null;
	private GpuBuffer gpuVertexBuffer = null;
	private long gpuCapacityBytes = 0L;

	public int getVertexCount() {
		return this.vertexCount;
	}

	public void reset() {
		this.initialized = false;
		for (int i = 0; i < MAX_SPLASHES; i++) this.spLife[i] = 0f;
		for (int i = 0; i < MAX_BURSTS; i++) this.btLife[i] = 0f;
		this.vertexCount = 0;
		this.floatCount = 0;
	}

	public void releaseGpu() {
		if (this.gpuVertexBuffer != null) {
			if (!this.gpuVertexBuffer.isClosed()) {
				this.gpuVertexBuffer.close();
			}
			this.gpuVertexBuffer = null;
		}
		this.gpuCapacityBytes = 0L;
	}

	/** Spawns water splash droplets/ring (Rain) or powdery snow puffs (Snow) right around player boots! */
	public void spawnFootKick(double x, double y, double z, boolean snowMode, boolean heavyLanding, AtmosphereGroundMesh mesh) {
		int bx = (int) Math.floor(x);
		int bz = (int) Math.floor(z);
		float skyL = mesh.getFloorSkyLight(bx, bz);
		float blkL = mesh.getFloorBlockLight(bx, bz);

		if (snowMode) {
			int count = heavyLanding ? 12 : 4;
			for (int i = 0; i < count; i++) {
				float ang = nextFloat() * (float) (Math.PI * 2.0);
				float spd = (heavyLanding ? 0.9f : 0.45f) + nextFloat() * 0.65f;
				spawnBurst(
					x + (nextFloat() - 0.5f) * 0.22,
					y + 0.06 + nextFloat() * 0.06,
					z + (nextFloat() - 0.5f) * 0.22,
					(float) Math.cos(ang) * spd,
					(heavyLanding ? 1.4f : 0.75f) + nextFloat() * 0.7f,
					(float) Math.sin(ang) * spd,
					0.36f + nextFloat() * 0.24f,
					(heavyLanding ? 0.095f : 0.065f) + nextFloat() * 0.035f,
					Math.max(skyL, blkL),
					true
				);
			}
		} else {
			spawnSplash(x, y + 0.014, z, skyL, blkL, heavyLanding ? 0.48f : 0.26f);
			int count = heavyLanding ? 10 : 3;
			for (int i = 0; i < count; i++) {
				float ang = nextFloat() * (float) (Math.PI * 2.0);
				float spd = (heavyLanding ? 1.0f : 0.55f) + nextFloat() * 0.75f;
				spawnBurst(
					x + (nextFloat() - 0.5f) * 0.16,
					y + 0.04,
					z + (nextFloat() - 0.5f) * 0.16,
					(float) Math.cos(ang) * spd,
					(heavyLanding ? 2.1f : 1.35f) + nextFloat() * 0.9f,
					(float) Math.sin(ang) * spd,
					0.24f + nextFloat() * 0.14f,
					0.022f,
					Math.max(skyL, blkL),
					false
				);
			}
		}
	}

	public void updateAndBuild(
		double camX, double camY, double camZ, Quaternionf camRot,
		float dt, float time, float radius,
		boolean snowMode, float intensity, float windX, float windZ,
		boolean ripplesEnabled, float dayFactor, Color4 tint, float globalFade,
		AtmosphereGroundMesh mesh
	) {
		this.floatCount = 0;
		this.vertexCount = 0;

		float simRadius = Math.clamp(radius * 1.15f, 12f, 26f);
		float span = simRadius * 2.0f;

		if (!this.initialized || this.initializedSnow != snowMode) {
			initParticles(camX, camY, camZ, simRadius, snowMode);
			this.initialized = true;
			this.initializedSnow = snowMode;
		}

		Vector3f camRight = new Vector3f(1f, 0f, 0f).rotate(camRot);
		Vector3f camUp = new Vector3f(0f, 1f, 0f).rotate(camRot);

		float gust = 1.0f + 0.22f * (float) Math.sin(time * 0.72f) + 0.12f * (float) Math.cos(time * 1.55f);
		float tr = snowMode ? (0.88f + tint.r() * 0.12f) : tint.r();
		float tg = snowMode ? (0.92f + tint.g() * 0.08f) : tint.g();
		float tb = snowMode ? (0.97f + tint.b() * 0.03f) : tint.b();
		float ta = tint.a() * globalFade;

		if (ta > 0.004f) {
			if (snowMode) {
				updateAndEmitSnow(camX, camY, camZ, camRight, camUp, dt, time, simRadius, span, intensity, windX, windZ, gust, dayFactor, tr, tg, tb, ta, mesh);
			} else {
				updateAndEmitRain(camX, camY, camZ, camRight, dt, simRadius, span, intensity, windX, windZ, gust, ripplesEnabled, dayFactor, tr, tg, tb, ta, mesh);
			}
		}

		// ---- Ground Splash Rings (Rain) ----
		for (int i = 0; i < MAX_SPLASHES; i++) {
			float life = this.spLife[i];
			if (life <= 0f) continue;
			this.spAge[i] += dt;
			float t = this.spAge[i] / life;
			if (t >= 1.0f) {
				this.spLife[i] = 0f;
				continue;
			}
			float rx = (float) (this.spX[i] - camX);
			float ry = (float) (this.spY[i] - camY);
			float rz = (float) (this.spZ[i] - camZ);
			if (rx * rx + ry * ry + rz * rz > simRadius * simRadius) continue;

			float eased = 1.0f - (1.0f - t) * (1.0f - t);
			float rad = 0.03f + this.spMaxR[i] * eased;
			float fade = (1.0f - t) * (1.0f - t) * Math.min(1f, t * 8f);
			float light = Math.clamp(this.spLight[i] * (0.38f + 0.62f * dayFactor) + this.spWarm[i] * 0.72f, 0.28f, 1.15f);
			float warm = this.spWarm[i] * this.spWarm[i] * 0.50f;

			float r = Math.min(1f, (tr * (1f - warm) + 1.0f * warm) * light);
			float g = Math.min(1f, (tg * (1f - warm) + 0.85f * warm) * light);
			float b = Math.min(1f, (tb * (1f - warm) + 0.60f * warm) * light);
			float alpha = fade * 0.72f * globalFade;

			emitQuad(
				rx - rad, ry, rz - rad, 2f, 0f,
				rx - rad, ry, rz + rad, 2f, 1f,
				rx + rad, ry, rz + rad, 3f, 1f,
				rx + rad, ry, rz - rad, 3f, 0f,
				r, g, b, alpha
			);
		}

		// ---- Bounce Micro-Droplets (Rain) & Boot Snow Puffs (Snow) ----
		for (int i = 0; i < MAX_BURSTS; i++) {
			float life = this.btLife[i];
			if (life <= 0f) continue;
			this.btAge[i] += dt;
			float t = this.btAge[i] / life;
			if (t >= 1.0f) {
				this.btLife[i] = 0f;
				continue;
			}
			boolean isSnow = this.btIsSnow[i];
			float grav = isSnow ? 3.2f : 11.0f;
			float drag = isSnow ? (1.0f - Math.min(0.9f, dt * 3.5f)) : 1.0f;
			this.btVx[i] *= drag;
			this.btVz[i] *= drag;
			this.btVy[i] -= grav * dt;
			this.btX[i] += this.btVx[i] * dt;
			this.btY[i] += this.btVy[i] * dt;
			this.btZ[i] += this.btVz[i] * dt;

			float rx = (float) (this.btX[i] - camX);
			float ry = (float) (this.btY[i] - camY);
			float rz = (float) (this.btZ[i] - camZ);
			if (rx * rx + ry * ry + rz * rz > simRadius * simRadius) continue;

			float sz = this.btSize[i] * (isSnow ? (0.75f + t * 0.85f) : (1.0f - t * 0.45f));
			float light = Math.clamp(this.btLight[i] * (0.40f + 0.60f * dayFactor), 0.30f, 1.15f);
			float alpha = (1.0f - t) * (isSnow ? 0.68f : 0.78f) * globalFade;
			float u0 = isSnow ? 8f : 4f;
			float u1 = u0 + 1f;
			emitBillboard(rx, ry, rz, camRight, camUp, sz, sz, u0, u1, tr * light, tg * light, tb * light, alpha);
		}

		this.vertexCount = this.floatCount / FLOATS_PER_VERTEX;
	}

	private void updateAndEmitRain(
		double camX, double camY, double camZ, Vector3f camRight,
		float dt, float simRadius, float span, float intensity,
		float windX, float windZ, float gust, boolean ripplesEnabled,
		float dayFactor, float tr, float tg, float tb, float ta,
		AtmosphereGroundMesh mesh
	) {
		int active = Math.clamp(Math.round(1050f * intensity), 0, MAX_PRECIP);
		float wxVel = windX * 7.6f * gust;
		float wzVel = windZ * 7.6f * gust;
		float minY = (float) camY - 8.0f;
		float maxY = (float) camY + 21.0f;
		float hSpan = maxY - minY;

		Vector3f velVec = new Vector3f();
		Vector3f viewVec = new Vector3f();
		Vector3f sideVec = new Vector3f();

		for (int i = 0; i < active; i++) {
			float spd = this.pSpeed[i];
			double x = this.px[i] + wxVel * dt;
			double y = this.py[i] - spd * dt;
			double z = this.pz[i] + wzVel * dt;

			double dx = x - camX;
			double dz = z - camZ;
			if (dx < -simRadius) dx += span * Math.ceil((-simRadius - dx) / span);
			else if (dx > simRadius) dx -= span * Math.ceil((dx - simRadius) / span);
			if (dz < -simRadius) dz += span * Math.ceil((-simRadius - dz) / span);
			else if (dz > simRadius) dz -= span * Math.ceil((dz - simRadius) / span);
			x = camX + dx;
			z = camZ + dz;

			int bx = (int) Math.floor(x);
			int bz = (int) Math.floor(z);
			float floorY = mesh.getFloorY(bx, bz);
			boolean hasFloor = !Float.isNaN(floorY);

			if (hasFloor && y <= floorY) {
				if (ripplesEnabled && (dx * dx + dz * dz) <= (simRadius * simRadius * 0.68f)) {
					float skyL = mesh.getFloorSkyLight(bx, bz);
					float blkL = mesh.getFloorBlockLight(bx, bz);
					if (nextFloat() < 0.36f) {
						spawnSplash(x, floorY + 0.012, z, skyL, blkL, 0.16f + nextFloat() * 0.12f);
					}
					if (nextFloat() < 0.16f) {
						float ang = nextFloat() * (float) (Math.PI * 2.0);
						float hSpd = 0.45f + nextFloat() * 0.70f;
						spawnBurst(x, floorY + 0.03, z,
							(float) Math.cos(ang) * hSpd, 1.4f + nextFloat() * 1.1f, (float) Math.sin(ang) * hSpd,
							0.18f + nextFloat() * 0.12f, 0.018f, Math.max(skyL, blkL), false);
					}
				}
				y = maxY - nextFloat() * 4.0f;
				x = camX + (nextFloat() * 2f - 1f) * simRadius;
				z = camZ + (nextFloat() * 2f - 1f) * simRadius;
			} else if (y < minY || y > maxY + 4.0f) {
				y = maxY - nextFloat() * hSpan * 0.35f;
				x = camX + (nextFloat() * 2f - 1f) * simRadius;
				z = camZ + (nextFloat() * 2f - 1f) * simRadius;
			}

			this.px[i] = x;
			this.py[i] = y;
			this.pz[i] = z;

			int rbx = (int) Math.floor(x);
			int rbz = (int) Math.floor(z);
			float rFloor = mesh.getFloorY(rbx, rbz);
			if (!Float.isNaN(rFloor) && y <= rFloor + 0.02f) {
				continue;
			}

			float rx = (float) (x - camX);
			float ry = (float) (y - camY);
			float rz = (float) (z - camZ);
			float distSq = rx * rx + ry * ry + rz * rz;
			if (distSq < 0.45f || distSq > simRadius * simRadius) {
				continue;
			}

			float len = this.pSize[i];
			float invSpd = 1.0f / Math.max(spd, 1.0f);
			float tx = rx - wxVel * invSpd * len;
			float ty = ry + len;
			float tz = rz - wzVel * invSpd * len;

			float hx = rx, hy = ry, hz = rz;
			if (!Float.isNaN(rFloor)) {
				float relFloor = (float) (rFloor - camY);
				if (hy < relFloor) hy = relFloor;
			}

			velVec.set(hx - tx, hy - ty, hz - tz);
			viewVec.set((hx + tx) * 0.5f, (hy + ty) * 0.5f, (hz + tz) * 0.5f);
			velVec.cross(viewVec, sideVec);
			float sLen = sideVec.length();
			if (sLen < 1e-4f) sideVec.set(camRight); else sideVec.div(sLen);

			float dist = (float) Math.sqrt(distSq);
			// Crisp, noticeably bolder streaks that stay readable at every distance
			float halfW = 0.0165f + dist * 0.00115f;
			float sx = sideVec.x * halfW;
			float sy = sideVec.y * halfW;
			float sz = sideVec.z * halfW;

			float skyL = mesh.getFloorSkyLight(rbx, rbz);
			float blkL = mesh.getFloorBlockLight(rbx, rbz);
			float light = Math.clamp(skyL * (0.42f + 0.58f * dayFactor) + blkL * 0.72f, 0.30f, 1.22f);
			float warm = blkL * blkL * 0.55f;

			float r = Math.min(1f, (tr * (1f - warm) + 1.0f * warm) * light);
			float g = Math.min(1f, (tg * (1f - warm) + 0.86f * warm) * light);
			float b = Math.min(1f, (tb * (1f - warm) + 0.62f * warm) * light);
			float nearFade = Math.clamp((dist - 0.65f) / 1.15f, 0f, 1f);
			float alpha = Math.min(0.95f, this.pAlpha[i] * ta * nearFade);

			emitQuad(
				tx - sx, ty - sy, tz - sz, 0f, 0f,
				tx + sx, ty + sy, tz + sz, 1f, 0f,
				hx + sx, hy + sy, hz + sz, 1f, 1f,
				hx - sx, hy - sy, hz - sz, 0f, 1f,
				r, g, b, alpha
			);
		}
	}

	private void updateAndEmitSnow(
		double camX, double camY, double camZ, Vector3f camRight, Vector3f camUp,
		float dt, float time, float simRadius, float span, float intensity,
		float windX, float windZ, float gust, float dayFactor,
		float tr, float tg, float tb, float ta,
		AtmosphereGroundMesh mesh
	) {
		int active = Math.clamp(Math.round(920f * intensity), 0, MAX_PRECIP);
		float baseWx = windX * 2.8f * gust;
		float baseWz = windZ * 2.8f * gust;
		float minY = (float) camY - 7.0f;
		float maxY = (float) camY + 17.0f;

		for (int i = 0; i < active; i++) {
			float phase = this.pPhase[i];
			// Gentle 3D swirling flutter for each individual snowflake
			float swirlX = (float) Math.sin(time * 1.35f + phase) * 0.65f + (float) Math.cos(time * 2.3f - phase * 1.4f) * 0.28f;
			float swirlZ = (float) Math.cos(time * 1.20f + phase * 1.3f) * 0.65f + (float) Math.sin(time * 2.1f + phase) * 0.28f;

			double x = this.px[i] + (baseWx + swirlX) * dt;
			double y = this.py[i] - this.pSpeed[i] * dt;
			double z = this.pz[i] + (baseWz + swirlZ) * dt;

			double dx = x - camX;
			double dz = z - camZ;
			if (dx < -simRadius) dx += span * Math.ceil((-simRadius - dx) / span);
			else if (dx > simRadius) dx -= span * Math.ceil((dx - simRadius) / span);
			if (dz < -simRadius) dz += span * Math.ceil((-simRadius - dz) / span);
			else if (dz > simRadius) dz -= span * Math.ceil((dz - simRadius) / span);
			x = camX + dx;
			z = camZ + dz;

			int bx = (int) Math.floor(x);
			int bz = (int) Math.floor(z);
			float floorY = mesh.getFloorY(bx, bz);
			boolean hitFloor = !Float.isNaN(floorY) && y <= floorY + 0.04f;

			if (hitFloor || y < minY || y > maxY + 3.0f) {
				y = maxY - nextFloat() * 3.5f;
				x = camX + (nextFloat() * 2f - 1f) * simRadius;
				z = camZ + (nextFloat() * 2f - 1f) * simRadius;
			}

			this.px[i] = x;
			this.py[i] = y;
			this.pz[i] = z;

			int rbx = (int) Math.floor(x);
			int rbz = (int) Math.floor(z);
			float rFloor = mesh.getFloorY(rbx, rbz);
			if (!Float.isNaN(rFloor) && y <= rFloor + 0.03f) {
				continue;
			}

			float rx = (float) (x - camX);
			float ry = (float) (y - camY);
			float rz = (float) (z - camZ);
			float distSq = rx * rx + ry * ry + rz * rz;
			if (distSq < 0.35f || distSq > simRadius * simRadius) {
				continue;
			}

			float dist = (float) Math.sqrt(distSq);
			float skyL = mesh.getFloorSkyLight(rbx, rbz);
			float blkL = mesh.getFloorBlockLight(rbx, rbz);
			float light = Math.clamp(skyL * (0.45f + 0.55f * dayFactor) + blkL * 0.85f, 0.36f, 1.25f);
			float warm = blkL * blkL * 0.52f;

			// Soft gentle twinkle as crystal rotates in light
			float twinkle = 0.84f + 0.16f * (float) Math.sin(time * 3.8f + phase * 2.1f);
			float r = Math.min(1f, (tr * (1f - warm) + 1.0f * warm) * light);
			float g = Math.min(1f, (tg * (1f - warm) + 0.88f * warm) * light);
			float b = Math.min(1f, (tb * (1f - warm) + 0.68f * warm) * light);

			float nearFade = Math.clamp((dist - 0.55f) / 1.0f, 0f, 1f);
			float alpha = Math.min(0.96f, this.pAlpha[i] * ta * nearFade * twinkle);
			float sz = this.pSize[i] * (0.90f + 0.12f * twinkle);

			emitBillboard(rx, ry, rz, camRight, camUp, sz, sz, 6f, 7f, r, g, b, alpha);
		}
	}

	public GpuBuffer uploadToGpu(CommandEncoder encoder) {
		if (this.vertexCount <= 0) {
			return null;
		}
		long bytesNeeded = (long) this.vertexCount * BYTES_PER_VERTEX;
		var device = RenderSystem.getDevice();
		if (this.gpuVertexBuffer == null || this.gpuVertexBuffer.isClosed() || bytesNeeded > this.gpuCapacityBytes) {
			releaseGpu();
			long alloc = Math.max(bytesNeeded, 65536L * 4L);
			alloc = Math.max(alloc, (long) (bytesNeeded * 1.35));
			this.gpuVertexBuffer = device.createBuffer(
				() -> "StormVisuals Atmosphere Particles v2",
				GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
				alloc
			);
			this.gpuCapacityBytes = alloc;
		}
		if (this.uploadBuffer == null || this.uploadBuffer.capacity() < bytesNeeded) {
			this.uploadBuffer = ByteBuffer.allocateDirect((int) Math.max(bytesNeeded, 65536L * 4L)).order(ByteOrder.nativeOrder());
		}
		this.uploadBuffer.clear();
		this.uploadBuffer.asFloatBuffer().put(this.scratch, 0, this.floatCount);
		this.uploadBuffer.limit((int) bytesNeeded);
		encoder.writeToBuffer(this.gpuVertexBuffer.slice(0L, bytesNeeded), this.uploadBuffer);
		return this.gpuVertexBuffer;
	}

	private void initParticles(double camX, double camY, double camZ, float simRadius, boolean snowMode) {
		for (int i = 0; i < MAX_PRECIP; i++) {
			this.px[i] = camX + (nextFloat() * 2f - 1f) * simRadius;
			this.py[i] = camY - 5f + nextFloat() * 24f;
			this.pz[i] = camZ + (nextFloat() * 2f - 1f) * simRadius;
			this.pPhase[i] = nextFloat() * 62.8318f;
			if (snowMode) {
				this.pSpeed[i] = 1.45f + nextFloat() * 1.85f;
				this.pSize[i] = 0.048f + nextFloat() * 0.068f;
				this.pAlpha[i] = 0.58f + nextFloat() * 0.38f;
			} else {
				this.pSpeed[i] = 19.0f + nextFloat() * 8.5f;
				this.pSize[i] = 0.72f + nextFloat() * 0.68f;
				this.pAlpha[i] = 0.52f + nextFloat() * 0.44f;
			}
		}
	}

	private void spawnSplash(double x, double y, double z, float skyL, float blkL, float maxR) {
		int idx = this.splashCursor;
		this.splashCursor = (idx + 1) % MAX_SPLASHES;
		this.spX[idx] = x;
		this.spY[idx] = y;
		this.spZ[idx] = z;
		this.spAge[idx] = 0f;
		this.spLife[idx] = 0.24f + nextFloat() * 0.14f;
		this.spMaxR[idx] = maxR;
		this.spLight[idx] = skyL;
		this.spWarm[idx] = blkL;
	}

	private void spawnBurst(
		double x, double y, double z,
		float vx, float vy, float vz,
		float life, float size, float light, boolean isSnow
	) {
		int idx = this.burstCursor;
		this.burstCursor = (idx + 1) % MAX_BURSTS;
		this.btX[idx] = x;
		this.btY[idx] = y;
		this.btZ[idx] = z;
		this.btVx[idx] = vx;
		this.btVy[idx] = vy;
		this.btVz[idx] = vz;
		this.btAge[idx] = 0f;
		this.btLife[idx] = life;
		this.btSize[idx] = size;
		this.btLight[idx] = light;
		this.btIsSnow[idx] = isSnow;
	}

	private void emitBillboard(
		float cx, float cy, float cz,
		Vector3f right, Vector3f up,
		float hw, float hh, float u0, float u1,
		float r, float g, float b, float a
	) {
		float rx = right.x * hw, ry = right.y * hw, rz = right.z * hw;
		float ux = up.x * hh, uy = up.y * hh, uz = up.z * hh;
		emitQuad(
			cx - rx - ux, cy - ry - uy, cz - rz - uz, u0, 0f,
			cx + rx - ux, cy + ry - uy, cz + rz - uz, u1, 0f,
			cx + rx + ux, cy + ry + uy, cz + rz + uz, u1, 1f,
			cx - rx + ux, cy - ry + uy, cz - rz + uz, u0, 1f,
			r, g, b, a
		);
	}

	private void emitQuad(
		float x0, float y0, float z0, float u0, float v0,
		float x1, float y1, float z1, float u1, float v1,
		float x2, float y2, float z2, float u2, float v2,
		float x3, float y3, float z3, float u3, float v3,
		float r, float g, float b, float a
	) {
		ensureScratch(6 * FLOATS_PER_VERTEX);
		putVertex(x0, y0, z0, u0, v0, r, g, b, a);
		putVertex(x1, y1, z1, u1, v1, r, g, b, a);
		putVertex(x2, y2, z2, u2, v2, r, g, b, a);
		putVertex(x0, y0, z0, u0, v0, r, g, b, a);
		putVertex(x2, y2, z2, u2, v2, r, g, b, a);
		putVertex(x3, y3, z3, u3, v3, r, g, b, a);
	}

	private void putVertex(float x, float y, float z, float u, float v, float r, float g, float b, float a) {
		int i = this.floatCount;
		float[] arr = this.scratch;
		arr[i] = x;
		arr[i + 1] = y;
		arr[i + 2] = z;
		arr[i + 3] = u;
		arr[i + 4] = v;
		arr[i + 5] = r;
		arr[i + 6] = g;
		arr[i + 7] = b;
		arr[i + 8] = a;
		this.floatCount = i + 9;
	}

	private void ensureScratch(int extra) {
		int needed = this.floatCount + extra;
		if (needed <= this.scratch.length) return;
		int nextCap = Math.max(needed, this.scratch.length * 2);
		float[] grown = new float[nextCap];
		System.arraycopy(this.scratch, 0, grown, 0, this.floatCount);
		this.scratch = grown;
	}

	private float nextFloat() {
		long x = this.rng;
		x ^= x << 13;
		x ^= x >>> 7;
		x ^= x << 17;
		this.rng = x;
		return ((x >>> 40) & 0xFFFFFF) * (1.0f / 16777216.0f);
	}
}
