package dev.stormvisuals.client.render.atmosphere;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.stormvisuals.client.render.Color4;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * High-performance zero-GC 3D particle simulation &amp; batch builder for Atmosphere:
 * <ul>
 *     <li>Slanted volumetric 3D raindrop streaks stopping cleanly at exact block heights</li>
 *     <li>Flat expanding ground impact splash rings</li>
 *     <li>Tiny arcing bounce micro-droplets on wet surfaces</li>
 *     <li>Physical water droplets swelling &amp; dripping off exposed wet roof eaves, ledges, and stairs</li>
 * </ul>
 */
public final class AtmosphereRainSystem {
	public static final int FLOATS_PER_VERTEX = 9; // Pos(3) + UV(2) + Color(4)
	public static final int BYTES_PER_VERTEX = FLOATS_PER_VERTEX * 4; // 36 bytes

	private static final int MAX_DROPS = 1800;
	private static final int MAX_SPLASHES = 280;
	private static final int MAX_BOUNCE = 240;
	private static final int MAX_DRIPS = 140;

	// Raindrop pool (world-space coordinates)
	private final double[] dropX = new double[MAX_DROPS];
	private final double[] dropY = new double[MAX_DROPS];
	private final double[] dropZ = new double[MAX_DROPS];
	private final float[] dropSpeed = new float[MAX_DROPS];
	private final float[] dropLen = new float[MAX_DROPS];
	private final float[] dropAlpha = new float[MAX_DROPS];
	private boolean dropsInitialized = false;

	// Impact splash rings pool
	private final double[] spX = new double[MAX_SPLASHES];
	private final double[] spY = new double[MAX_SPLASHES];
	private final double[] spZ = new double[MAX_SPLASHES];
	private final float[] spAge = new float[MAX_SPLASHES];
	private final float[] spLife = new float[MAX_SPLASHES];
	private final float[] spMaxR = new float[MAX_SPLASHES];
	private final float[] spLight = new float[MAX_SPLASHES];
	private final float[] spWarm = new float[MAX_SPLASHES];
	private int splashCursor = 0;

	// Arcing bounce micro-droplets pool
	private final double[] bnX = new double[MAX_BOUNCE];
	private final double[] bnY = new double[MAX_BOUNCE];
	private final double[] bnZ = new double[MAX_BOUNCE];
	private final float[] bnVx = new float[MAX_BOUNCE];
	private final float[] bnVy = new float[MAX_BOUNCE];
	private final float[] bnVz = new float[MAX_BOUNCE];
	private final float[] bnAge = new float[MAX_BOUNCE];
	private final float[] bnLife = new float[MAX_BOUNCE];
	private final float[] bnLight = new float[MAX_BOUNCE];
	private int bounceCursor = 0;

	// Overhang / ledge dripping water droplets pool
	private final double[] drX = new double[MAX_DRIPS];
	private final double[] drY = new double[MAX_DRIPS];
	private final double[] drZ = new double[MAX_DRIPS];
	private final float[] drVy = new float[MAX_DRIPS];
	private final float[] drAge = new float[MAX_DRIPS];
	private final float[] drHold = new float[MAX_DRIPS];
	private final float[] drLight = new float[MAX_DRIPS];
	private final float[] drWarm = new float[MAX_DRIPS];
	private final boolean[] drActive = new boolean[MAX_DRIPS];
	private int dripCursor = 0;
	private float dripSpawnAccum = 0f;

	private long rngState = 0x9E3779B97F4A7C15L;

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
		this.dropsInitialized = false;
		for (int i = 0; i < MAX_SPLASHES; i++) this.spLife[i] = 0f;
		for (int i = 0; i < MAX_BOUNCE; i++) this.bnLife[i] = 0f;
		for (int i = 0; i < MAX_DRIPS; i++) this.drActive[i] = false;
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

	public void updateAndBuild(
		double camX, double camY, double camZ, Quaternionf camRot,
		float dt, float time, float radius,
		boolean rainEnabled, float rainDensity, float rainIntensity,
		float windX, float windZ, boolean ripplesEnabled, boolean wallStreamsEnabled,
		float dayFactor, Color4 tint, float globalFade,
		AtmosphereSurfaceMesh surfaceMesh
	) {
		this.floatCount = 0;
		this.vertexCount = 0;

		float simRadius = Math.clamp(radius * 1.05f, 10f, 26f);
		float span = simRadius * 2.0f;

		if (!this.dropsInitialized) {
			initDrops(camX, camY, camZ, simRadius);
			this.dropsInitialized = true;
		}

		// Slight lively wind gust modulation
		float gust = 1.0f + 0.18f * (float) Math.sin(time * 0.75f) + 0.10f * (float) Math.cos(time * 1.65f);
		float wxVel = windX * 6.2f * gust;
		float wzVel = windZ * 6.2f * gust;

		Vector3f camRight = new Vector3f(1f, 0f, 0f).rotate(camRot);
		Vector3f camUp = new Vector3f(0f, 1f, 0f).rotate(camRot);
		Vector3f velVec = new Vector3f();
		Vector3f viewVec = new Vector3f();
		Vector3f sideVec = new Vector3f();

		float tr = tint.r();
		float tg = tint.g();
		float tb = tint.b();
		float ta = tint.a() * globalFade * rainIntensity;

		// =====================================================================
		// 1. VOLUMETRIC 3D FALLING RAIN STREAKS
		// =====================================================================
		int activeDrops = rainEnabled
			? Math.clamp(Math.round(680f * rainDensity * rainIntensity), 0, MAX_DROPS)
			: 0;

		if (activeDrops > 0 && ta > 0.004f) {
			float minY = (float) camY - 7.0f;
			float maxY = (float) camY + 19.0f;
			float heightSpan = maxY - minY;

			for (int i = 0; i < activeDrops; i++) {
				float spd = this.dropSpeed[i];
				double x = this.dropX[i] + wxVel * dt;
				double y = this.dropY[i] - spd * dt;
				double z = this.dropZ[i] + wzVel * dt;

				// Wrap horizontally into camera-centered box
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
				float floorY = surfaceMesh.getRainFloorY(bx, bz);
				boolean hasFloor = !Float.isNaN(floorY);

				if (hasFloor && y <= floorY) {
					// Spawn crisp splash ring & occasional micro-bounce right where drop hits!
					if (ripplesEnabled && (dx * dx + dz * dz) <= (simRadius * simRadius * 0.72f)) {
						float skyL = surfaceMesh.getRainFloorSkyLight(bx, bz);
						float blkL = surfaceMesh.getRainFloorBlockLight(bx, bz);
						if (nextFloat() < 0.42f) {
							spawnSplash(x, floorY + 0.010, z, skyL, blkL, 0.14f + nextFloat() * 0.11f);
						}
						if (nextFloat() < 0.18f) {
							spawnBounce(x, floorY + 0.025, z, skyL, blkL);
						}
					}
					// Respawn at top of volume
					y = maxY - nextFloat() * 3.5f;
					x = camX + (nextFloat() * 2f - 1f) * simRadius;
					z = camZ + (nextFloat() * 2f - 1f) * simRadius;
				} else if (y < minY || y > maxY + 4.0f) {
					y = maxY - nextFloat() * heightSpan * 0.35f;
					x = camX + (nextFloat() * 2f - 1f) * simRadius;
					z = camZ + (nextFloat() * 2f - 1f) * simRadius;
				}

				this.dropX[i] = x;
				this.dropY[i] = y;
				this.dropZ[i] = z;

				// Re-check floor after wrap/respawn so drops never render under roofs/inside buildings
				int rbx = (int) Math.floor(x);
				int rbz = (int) Math.floor(z);
				float rFloor = surfaceMesh.getRainFloorY(rbx, rbz);
				if (!Float.isNaN(rFloor) && y <= rFloor + 0.02f) {
					continue;
				}

				float rx = (float) (x - camX);
				float ry = (float) (y - camY);
				float rz = (float) (z - camZ);
				float distSq = rx * rx + ry * ry + rz * rz;
				if (distSq < 0.42f || distSq > simRadius * simRadius) {
					continue;
				}

				// Streak tail points backward along drop velocity vector
				float len = this.dropLen[i];
				float invSpd = 1.0f / Math.max(spd, 1.0f);
				float tx = rx - wxVel * invSpd * len;
				float ty = ry + len;
				float tz = rz - wzVel * invSpd * len;

				// Clip bottom cleanly to floor so drop never pierces solid block
				float hx = rx, hy = ry, hz = rz;
				if (!Float.isNaN(rFloor)) {
					float relFloor = (float) (rFloor - camY);
					if (hy < relFloor) {
						hy = relFloor;
					}
				}

				velVec.set(hx - tx, hy - ty, hz - tz);
				viewVec.set((hx + tx) * 0.5f, (hy + ty) * 0.5f, (hz + tz) * 0.5f);
				velVec.cross(viewVec, sideVec);
				float sideLen = sideVec.length();
				if (sideLen < 1e-4f) {
					sideVec.set(camRight);
				} else {
					sideVec.div(sideLen);
				}

				float dist = (float) Math.sqrt(distSq);
				// Subtle perspective thickness compensation so distant streaks remain crisp & silky
				float halfW = (0.0115f + dist * 0.00075f);
				float sx = sideVec.x * halfW;
				float sy = sideVec.y * halfW;
				float sz = sideVec.z * halfW;

				float skyL = surfaceMesh.getRainFloorSkyLight(rbx, rbz);
				float blkL = surfaceMesh.getRainFloorBlockLight(rbx, rbz);
				float light = Math.clamp(skyL * (0.34f + 0.66f * dayFactor) + blkL * 0.65f, 0.22f, 1.15f);
				float warm = blkL * blkL * 0.55f;

				float r = Math.min(1f, (tr * (1f - warm) + 1.0f * warm) * light);
				float g = Math.min(1f, (tg * (1f - warm) + 0.84f * warm) * light);
				float b = Math.min(1f, (tb * (1f - warm) + 0.58f * warm) * light);
				float nearFade = Math.clamp((dist - 0.65f) / 1.15f, 0f, 1f);
				float alpha = this.dropAlpha[i] * ta * nearFade;

				emitQuad(
					tx - sx, ty - sy, tz - sz, 0f, 0f,
					tx + sx, ty + sy, tz + sz, 1f, 0f,
					hx + sx, hy + sy, hz + sz, 1f, 1f,
					hx - sx, hy - sy, hz - sz, 0f, 1f,
					r, g, b, alpha
				);
			}
		}

		// =====================================================================
		// 2. PHYSICAL OVERHANG / LEDGE DRIPPING WATER DROPLETS
		// =====================================================================
		List<AtmosphereSurfaceMesh.LedgePoint> ledges = surfaceMesh.getLedgePoints();
		if (wallStreamsEnabled && !ledges.isEmpty() && ta > 0.01f) {
			float spawnRate = Math.min(ledges.size() * 0.75f, 48f) * rainIntensity;
			this.dripSpawnAccum += dt * spawnRate;
			int toSpawn = Math.min((int) this.dripSpawnAccum, 6);
			this.dripSpawnAccum -= toSpawn;
			for (int s = 0; s < toSpawn; s++) {
				AtmosphereSurfaceMesh.LedgePoint lp = ledges.get((int) (nextFloat() * ledges.size()));
				spawnDrip(lp);
			}
		}

		for (int i = 0; i < MAX_DRIPS; i++) {
			if (!this.drActive[i]) continue;
			this.drAge[i] += dt;
			float age = this.drAge[i];
			float hold = this.drHold[i];

			if (age > hold) {
				this.drVy[i] -= 10.5f * dt;
				this.drY[i] += this.drVy[i] * dt;
			}

			int bx = (int) Math.floor(this.drX[i]);
			int bz = (int) Math.floor(this.drZ[i]);
			float floorY = surfaceMesh.getRainFloorY(bx, bz);
			if (age > hold + 2.8f || (!Float.isNaN(floorY) && this.drY[i] <= floorY + 0.01f && age > hold + 0.05f)) {
				if (ripplesEnabled && !Float.isNaN(floorY) && this.drY[i] <= floorY + 0.15f) {
					spawnSplash(this.drX[i], floorY + 0.010, this.drZ[i], this.drLight[i], this.drWarm[i], 0.18f);
				}
				this.drActive[i] = false;
				continue;
			}

			float rx = (float) (this.drX[i] - camX);
			float ry = (float) (this.drY[i] - camY);
			float rz = (float) (this.drZ[i] - camZ);
			if (rx * rx + ry * ry + rz * rz > simRadius * simRadius) {
				this.drActive[i] = false;
				continue;
			}

			float swell = age < hold ? (0.45f + 0.55f * (age / Math.max(hold, 0.01f))) : 1.0f;
			float sizeW = 0.026f * swell;
			// Elongates slightly while falling!
			float stretch = age < hold ? 1.15f : Math.min(2.6f, 1.15f + Math.abs(this.drVy[i]) * 0.14f);
			float sizeH = sizeW * stretch;

			float light = Math.clamp(this.drLight[i] * (0.36f + 0.64f * dayFactor) + this.drWarm[i] * 0.7f, 0.25f, 1.15f);
			float warm = this.drWarm[i] * this.drWarm[i] * 0.55f;
			float r = Math.min(1f, (tr * (1f - warm) + 1.0f * warm) * light);
			float g = Math.min(1f, (tg * (1f - warm) + 0.84f * warm) * light);
			float b = Math.min(1f, (tb * (1f - warm) + 0.58f * warm) * light);
			float alpha = Math.min(0.92f, 0.80f * swell * globalFade);

			emitBillboard(rx, ry, rz, camRight, camUp, sizeW, sizeH, 4f, 5f, r, g, b, alpha);
		}

		// =====================================================================
		// 3. GROUND IMPACT SPLASH RINGS
		// =====================================================================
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
			float rad = 0.025f + this.spMaxR[i] * eased;
			float fade = (1.0f - t) * (1.0f - t) * Math.min(1f, t * 8f);

			float light = Math.clamp(this.spLight[i] * (0.35f + 0.65f * dayFactor) + this.spWarm[i] * 0.7f, 0.25f, 1.15f);
			float warm = this.spWarm[i] * this.spWarm[i] * 0.50f;
			float r = Math.min(1f, (tr * (1f - warm) + 1.0f * warm) * light);
			float g = Math.min(1f, (tg * (1f - warm) + 0.85f * warm) * light);
			float b = Math.min(1f, (tb * (1f - warm) + 0.62f * warm) * light);
			float alpha = fade * 0.62f * globalFade;

			// Flat horizontal quad lying cleanly on the hit block surface (UV mode 1: u in [2..3])
			emitQuad(
				rx - rad, ry, rz - rad, 2f, 0f,
				rx - rad, ry, rz + rad, 2f, 1f,
				rx + rad, ry, rz + rad, 3f, 1f,
				rx + rad, ry, rz - rad, 3f, 0f,
				r, g, b, alpha
			);
		}

		// =====================================================================
		// 4. ARCING BOUNCE MICRO-DROPLETS
		// =====================================================================
		for (int i = 0; i < MAX_BOUNCE; i++) {
			float life = this.bnLife[i];
			if (life <= 0f) continue;
			this.bnAge[i] += dt;
			float t = this.bnAge[i] / life;
			if (t >= 1.0f) {
				this.bnLife[i] = 0f;
				continue;
			}
			this.bnVy[i] -= 11.5f * dt;
			this.bnX[i] += this.bnVx[i] * dt;
			this.bnY[i] += this.bnVy[i] * dt;
			this.bnZ[i] += this.bnVz[i] * dt;

			float rx = (float) (this.bnX[i] - camX);
			float ry = (float) (this.bnY[i] - camY);
			float rz = (float) (this.bnZ[i] - camZ);
			if (rx * rx + ry * ry + rz * rz > simRadius * simRadius) continue;

			float size = 0.017f * (1.0f - t * 0.45f);
			float light = Math.clamp(this.bnLight[i] * (0.36f + 0.64f * dayFactor), 0.25f, 1.15f);
			float alpha = (1.0f - t) * 0.68f * globalFade;
			emitBillboard(rx, ry, rz, camRight, camUp, size, size, 4f, 5f, tr * light, tg * light, tb * light, alpha);
		}

		this.vertexCount = this.floatCount / FLOATS_PER_VERTEX;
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
				() -> "StormVisuals Atmosphere Rain",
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

	private void initDrops(double camX, double camY, double camZ, float simRadius) {
		for (int i = 0; i < MAX_DROPS; i++) {
			this.dropX[i] = camX + (nextFloat() * 2f - 1f) * simRadius;
			this.dropY[i] = camY - 5f + nextFloat() * 24f;
			this.dropZ[i] = camZ + (nextFloat() * 2f - 1f) * simRadius;
			this.dropSpeed[i] = 17.5f + nextFloat() * 7.5f;
			this.dropLen[i] = 0.52f + nextFloat() * 0.55f;
			this.dropAlpha[i] = 0.36f + nextFloat() * 0.44f;
		}
	}

	private void spawnSplash(double x, double y, double z, float skyL, float blkL, float maxR) {
		int idx = this.splashCursor;
		this.splashCursor = (idx + 1) % MAX_SPLASHES;
		this.spX[idx] = x;
		this.spY[idx] = y;
		this.spZ[idx] = z;
		this.spAge[idx] = 0f;
		this.spLife[idx] = 0.22f + nextFloat() * 0.14f;
		this.spMaxR[idx] = maxR;
		this.spLight[idx] = skyL;
		this.spWarm[idx] = blkL;
	}

	private void spawnBounce(double x, double y, double z, float skyL, float blkL) {
		int idx = this.bounceCursor;
		this.bounceCursor = (idx + 1) % MAX_BOUNCE;
		float ang = nextFloat() * (float) (Math.PI * 2.0);
		float hSpd = 0.45f + nextFloat() * 0.75f;
		this.bnX[idx] = x;
		this.bnY[idx] = y;
		this.bnZ[idx] = z;
		this.bnVx[idx] = (float) Math.cos(ang) * hSpd;
		this.bnVy[idx] = 1.45f + nextFloat() * 1.25f;
		this.bnVz[idx] = (float) Math.sin(ang) * hSpd;
		this.bnAge[idx] = 0f;
		this.bnLife[idx] = 0.18f + nextFloat() * 0.14f;
		this.bnLight[idx] = Math.max(skyL, blkL);
	}

	private void spawnDrip(AtmosphereSurfaceMesh.LedgePoint lp) {
		int idx = this.dripCursor;
		this.dripCursor = (idx + 1) % MAX_DRIPS;
		// Jitter along the ledge edge
		float along = (nextFloat() - 0.5f) * 0.85f;
		float tx = -lp.nz() * along;
		float tz = lp.nx() * along;
		this.drX[idx] = lp.x() + tx;
		this.drY[idx] = lp.y();
		this.drZ[idx] = lp.z() + tz;
		this.drVy[idx] = -0.25f;
		this.drAge[idx] = 0f;
		this.drHold[idx] = 0.28f + nextFloat() * 0.34f;
		this.drLight[idx] = lp.skyLight();
		this.drWarm[idx] = lp.blockLight();
		this.drActive[idx] = true;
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
		long x = this.rngState;
		x ^= x << 13;
		x ^= x >>> 7;
		x ^= x << 17;
		this.rngState = x;
		return ((x >>> 40) & 0xFFFFFF) * (1.0f / 16777216.0f);
	}
}
