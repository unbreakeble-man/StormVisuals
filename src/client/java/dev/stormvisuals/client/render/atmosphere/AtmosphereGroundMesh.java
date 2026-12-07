package dev.stormvisuals.client.render.atmosphere;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Ultra-fast, top-surface-only {@link VoxelShape} mesh builder for Atmosphere v2:
 * <ul>
 *     <li>No vertical wall faces (cuts geometry &amp; scan cost by ~75%+)</li>
 *     <li>Smooth 4-corner bilinear lighting &amp; wetness interpolation (zero hard seams between blocks)</li>
 *     <li>Conforms seamlessly to full blocks, slabs, stairs (with exact step clipping), dirt paths, farmland, snow, carpets</li>
 *     <li>Subdivides top surfaces in Snow style so the GPU vertex shader sculpts &amp; tramples real 3D snowdrifts</li>
 * </ul>
 */
public final class AtmosphereGroundMesh {
	public static final int FLOATS_PER_VERTEX = 9; // Pos(3) + UV0(2) + Color(4)
	public static final int BYTES_PER_VERTEX = FLOATS_PER_VERTEX * 4; // 36 bytes
	private static final int MAX_QUADS = 36_000;
	private static final float RAIN_SURFACE_OFFSET = 0.0040f;
	private static final float SNOW_SURFACE_OFFSET = 0.0030f;

	private int originX = Integer.MIN_VALUE;
	private int originY = Integer.MIN_VALUE;
	private int originZ = Integer.MIN_VALUE;
	private int builtRadius = -1;
	private boolean builtSnowMode = false;
	private int ticksSinceRebuild = 999;

	private float[] scratch = new float[65536];
	private int floatCount = 0;
	private int vertexCount = 0;

	private ByteBuffer uploadBuffer = null;
	private GpuBuffer gpuVertexBuffer = null;
	private long gpuCapacityBytes = 0L;
	private boolean gpuDirty = false;

	// Fast 2D column caches (for smooth corner interpolation + instant particle floor collision)
	private int gridMinX = 0;
	private int gridMinZ = 0;
	private int gridSize = 0;
	private int[] colRainY = new int[0];
	private float[] colTopY = new float[0];
	private float[] colSkyLight = new float[0];
	private float[] colBlockLight = new float[0];
	private float[] colWet = new float[0];
	private float[] colAffinity = new float[0];

	public int getOriginX() {
		return this.originX;
	}

	public int getOriginY() {
		return this.originY;
	}

	public int getOriginZ() {
		return this.originZ;
	}

	public int getVertexCount() {
		return this.vertexCount;
	}

	public float getFloorY(int wx, int wz) {
		int gx = wx - this.gridMinX;
		int gz = wz - this.gridMinZ;
		if (gx < 0 || gz < 0 || gx >= this.gridSize || gz >= this.gridSize) {
			return Float.NaN;
		}
		return this.colTopY[gz * this.gridSize + gx];
	}

	public float getFloorSkyLight(int wx, int wz) {
		int gx = wx - this.gridMinX;
		int gz = wz - this.gridMinZ;
		if (gx < 0 || gz < 0 || gx >= this.gridSize || gz >= this.gridSize) {
			return 1.0f;
		}
		return this.colSkyLight[gz * this.gridSize + gx];
	}

	public float getFloorBlockLight(int wx, int wz) {
		int gx = wx - this.gridMinX;
		int gz = wz - this.gridMinZ;
		if (gx < 0 || gz < 0 || gx >= this.gridSize || gz >= this.gridSize) {
			return 0.0f;
		}
		return this.colBlockLight[gz * this.gridSize + gx];
	}

	public void onClientTick() {
		this.ticksSinceRebuild++;
	}

	public void invalidate() {
		this.ticksSinceRebuild = 999;
		this.originX = Integer.MIN_VALUE;
	}

	public void ensureUpToDate(ClientLevel level, double camX, double camY, double camZ, int radius, boolean snowMode) {
		int px = (int) Math.floor(camX);
		int py = (int) Math.floor(camY);
		int pz = (int) Math.floor(camZ);

		boolean moved = this.originX == Integer.MIN_VALUE
			|| Math.abs(px - this.originX) >= 2
			|| Math.abs(py - this.originY) >= 4
			|| Math.abs(pz - this.originZ) >= 2;
		boolean modeChanged = radius != this.builtRadius || snowMode != this.builtSnowMode;
		boolean periodic = this.ticksSinceRebuild >= 16;

		if (!moved && !modeChanged && !periodic) {
			return;
		}
		rebuild(level, px, py, pz, radius, snowMode);
	}

	private void rebuild(ClientLevel level, int ox, int oy, int oz, int radius, boolean snowMode) {
		this.originX = ox;
		this.originY = oy;
		this.originZ = oz;
		this.builtRadius = radius;
		this.builtSnowMode = snowMode;
		this.ticksSinceRebuild = 0;

		this.floatCount = 0;
		this.vertexCount = 0;

		int pad = radius + 2;
		int size = pad * 2 + 1;
		this.gridMinX = ox - pad;
		this.gridMinZ = oz - pad;
		this.gridSize = size;
		int totalCells = size * size;
		if (this.colTopY.length != totalCells) {
			this.colRainY = new int[totalCells];
			this.colTopY = new float[totalCells];
			this.colSkyLight = new float[totalCells];
			this.colBlockLight = new float[totalCells];
			this.colWet = new float[totalCells];
			this.colAffinity = new float[totalCells];
		}

		BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos abovePos = new BlockPos.MutableBlockPos();
		var skyEngine = level.getLightEngine().getLayerListener(LightLayer.SKY);
		var blkEngine = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
		int minBuildY = level.getMinY();
		int maxBuildY = level.getMaxY();

		// Pass 1: O(1) heightmap lookup per column -> populate top Y, light & affinity grids
		for (int dz = -pad; dz <= pad; dz++) {
			int wz = oz + dz;
			int gz = dz + pad;
			int row = gz * size;
			for (int dx = -pad; dx <= pad; dx++) {
				int wx = ox + dx;
				int gx = dx + pad;
				int idx = row + gx;

				int rainY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz);
				this.colRainY[idx] = rainY;

				float topY = rainY;
				float wet = 0f;
				float aff = 0f;

				int by = rainY - 1;
				if (by >= minBuildY && by < maxBuildY) {
					mPos.set(wx, by, wz);
					BlockState st = level.getBlockState(mPos);
					if (isSurfaceBlock(level, mPos, st)) {
						VoxelShape shape = st.getShape(level, mPos);
						if (!shape.isEmpty()) {
							topY = by + (float) shape.max(Direction.Axis.Y);
							wet = 1.0f;
							aff = computeAffinity(st, snowMode);
						}
					}
				}
				this.colTopY[idx] = topY;
				this.colWet[idx] = wet;
				this.colAffinity[idx] = aff;

				abovePos.set(wx, Math.clamp(rainY, minBuildY, maxBuildY - 1), wz);
				this.colSkyLight[idx] = skyEngine.getLightValue(abovePos) / 15.0f;
				this.colBlockLight[idx] = blkEngine.getLightValue(abovePos) / 15.0f;
			}
		}

		// Pass 2: Emit smooth corner-interpolated top surfaces inside radius
		int radiusSq = radius * radius;
		int quadCount = 0;
		float yOff = snowMode ? SNOW_SURFACE_OFFSET : RAIN_SURFACE_OFFSET;

		for (int dz = -radius; dz <= radius; dz++) {
			int wz = oz + dz;
			int gz = dz + pad;
			int row = gz * size;
			for (int dx = -radius; dx <= radius; dx++) {
				int distSq = dx * dx + dz * dz;
				if (distSq > radiusSq) continue;
				if (quadCount >= MAX_QUADS) break;

				int wx = ox + dx;
				int gx = dx + pad;
				int idx = row + gx;

				float baseWet = this.colWet[idx];
				float baseAff = this.colAffinity[idx];
				if (baseWet <= 0.02f || baseAff <= 0.02f) {
					continue;
				}

				int by = this.colRainY[idx] - 1;
				if (by < oy - 16 || by > oy + 18) {
					continue;
				}

				mPos.set(wx, by, wz);
				BlockState st = level.getBlockState(mPos);
				VoxelShape shape = st.getShape(level, mPos);
				if (shape.isEmpty()) continue;
				List<AABB> boxes = shape.toAabbs();
				if (boxes.isEmpty()) continue;

				// Subdivide into 2x2 (or 3x3 near player) in Snow mode so snowdrifts sculpt & trample smoothly in 3D!
				int subDiv = 1;
				if (snowMode) {
					subDiv = (distSq <= 10 * 10) ? 3 : 2;
				}

				for (int bi = 0; bi < boxes.size(); bi++) {
					AABB box = boxes.get(bi);
					if (box.maxX - box.minX < 0.06 || box.maxZ - box.minZ < 0.06) {
						continue;
					}
					quadCount += emitClippedSmoothTop(
						boxes, bi, box,
						wx - ox, by - oy, wz - oz,
						gx, gz, yOff, baseAff, subDiv, snowMode
					);
				}

				// In Snow mode, add subtle snow-skirt bevels where a tall snowdrift meets a lower neighbor block
				if (snowMode && quadCount < MAX_QUADS - 8 && boxes.size() == 1) {
					AABB b0 = boxes.get(0);
					if (b0.minX <= 0.01 && b0.maxX >= 0.99 && b0.minZ <= 0.01 && b0.maxZ >= 0.99 && b0.maxY >= 0.49) {
						quadCount += emitSnowSkirtEdges(wx - ox, by - oy, wz - oz, gx, gz, (float) b0.maxY, baseAff, yOff);
					}
				}
			}
		}

		this.vertexCount = this.floatCount / FLOATS_PER_VERTEX;
		this.gpuDirty = true;
	}

	private int emitClippedSmoothTop(
		List<AABB> allBoxes, int selfIdx, AABB box,
		float rx, float ry, float rz,
		int gx, int gz, float yOff, float affinity, int subDiv, boolean snowMode
	) {
		float[] rects = new float[16 * 4];
		int count = 1;
		rects[0] = (float) box.minX;
		rects[1] = (float) box.minZ;
		rects[2] = (float) box.maxX;
		rects[3] = (float) box.maxZ;

		// Subtract any upper sub-box inside the same block (e.g. stairs upper step)
		if (allBoxes.size() > 1) {
			float[] next = new float[16 * 4];
			for (int oi = 0; oi < allBoxes.size(); oi++) {
				if (oi == selfIdx) continue;
				AABB other = allBoxes.get(oi);
				if (other.minY > box.maxY + 0.004 || other.maxY < box.maxY - 0.004) continue;
				float ox0 = (float) other.minX, oz0 = (float) other.minZ;
				float ox1 = (float) other.maxX, oz1 = (float) other.maxZ;
				int nextCount = 0;
				for (int r = 0; r < count; r++) {
					float ax0 = rects[r * 4], az0 = rects[r * 4 + 1], ax1 = rects[r * 4 + 2], az1 = rects[r * 4 + 3];
					if (ox1 <= ax0 + 0.001f || ox0 >= ax1 - 0.001f || oz1 <= az0 + 0.001f || oz0 >= az1 - 0.001f) {
						if (nextCount < 16) {
							next[nextCount * 4] = ax0; next[nextCount * 4 + 1] = az0;
							next[nextCount * 4 + 2] = ax1; next[nextCount * 4 + 3] = az1;
							nextCount++;
						}
						continue;
					}
					if (ox0 > ax0 + 0.02f && nextCount < 16) {
						next[nextCount * 4] = ax0; next[nextCount * 4 + 1] = az0;
						next[nextCount * 4 + 2] = ox0; next[nextCount * 4 + 3] = az1;
						nextCount++;
					}
					if (ox1 < ax1 - 0.02f && nextCount < 16) {
						next[nextCount * 4] = ox1; next[nextCount * 4 + 1] = az0;
						next[nextCount * 4 + 2] = ax1; next[nextCount * 4 + 3] = az1;
						nextCount++;
					}
					float cx0 = Math.max(ax0, ox0);
					float cx1 = Math.min(ax1, ox1);
					if (cx1 > cx0 + 0.02f) {
						if (oz0 > az0 + 0.02f && nextCount < 16) {
							next[nextCount * 4] = cx0; next[nextCount * 4 + 1] = az0;
							next[nextCount * 4 + 2] = cx1; next[nextCount * 4 + 3] = oz0;
							nextCount++;
						}
						if (oz1 < az1 - 0.02f && nextCount < 16) {
							next[nextCount * 4] = cx0; next[nextCount * 4 + 1] = oz1;
							next[nextCount * 4 + 2] = cx1; next[nextCount * 4 + 3] = az1;
							nextCount++;
						}
					}
				}
				System.arraycopy(next, 0, rects, 0, nextCount * 4);
				count = nextCount;
				if (count == 0) break;
			}
		}

		// Precompute smooth bilinear corner values across the 4 corners of block (gx, gz)
		// (eliminates any straight seams between blocks!)
		float myTop = this.colTopY[gz * this.gridSize + gx];
		float w00 = sampleSmoothCorner(this.colWet, gx, gz, -1, -1, myTop);
		float w10 = sampleSmoothCorner(this.colWet, gx, gz,  1, -1, myTop);
		float w01 = sampleSmoothCorner(this.colWet, gx, gz, -1,  1, myTop);
		float w11 = sampleSmoothCorner(this.colWet, gx, gz,  1,  1, myTop);

		float s00 = sampleSmoothCorner(this.colSkyLight, gx, gz, -1, -1, myTop);
		float s10 = sampleSmoothCorner(this.colSkyLight, gx, gz,  1, -1, myTop);
		float s01 = sampleSmoothCorner(this.colSkyLight, gx, gz, -1,  1, myTop);
		float s11 = sampleSmoothCorner(this.colSkyLight, gx, gz,  1,  1, myTop);

		float b00 = sampleSmoothCorner(this.colBlockLight, gx, gz, -1, -1, myTop);
		float b10 = sampleSmoothCorner(this.colBlockLight, gx, gz,  1, -1, myTop);
		float b01 = sampleSmoothCorner(this.colBlockLight, gx, gz, -1,  1, myTop);
		float b11 = sampleSmoothCorner(this.colBlockLight, gx, gz,  1,  1, myTop);

		float y = ry + (float) box.maxY + yOff;
		int emitted = 0;

		for (int r = 0; r < count; r++) {
			float rx0 = rects[r * 4];
			float rz0 = rects[r * 4 + 1];
			float rx1 = rects[r * 4 + 2];
			float rz1 = rects[r * 4 + 3];
			if (rx1 - rx0 < 0.04f || rz1 - rz0 < 0.04f) continue;

			int steps = (snowMode && (rx1 - rx0) >= 0.45f && (rz1 - rz0) >= 0.45f) ? subDiv : 1;
			float du = (rx1 - rx0) / steps;
			float dv = (rz1 - rz0) / steps;

			for (int sz = 0; sz < steps; sz++) {
				float v0 = rz0 + sz * dv;
				float v1 = v0 + dv;
				for (int sx = 0; sx < steps; sx++) {
					float u0 = rx0 + sx * du;
					float u1 = u0 + du;

					emitInterpolatedQuad(
						rx + u0, y, rz + v0, u0, v0, bilerp(w00, w10, w01, w11, u0, v0), affinity, bilerp(s00, s10, s01, s11, u0, v0), bilerp(b00, b10, b01, b11, u0, v0),
						rx + u0, y, rz + v1, u0, v1, bilerp(w00, w10, w01, w11, u0, v1), affinity, bilerp(s00, s10, s01, s11, u0, v1), bilerp(b00, b10, b01, b11, u0, v1),
						rx + u1, y, rz + v1, u1, v1, bilerp(w00, w10, w01, w11, u1, v1), affinity, bilerp(s00, s10, s01, s11, u1, v1), bilerp(b00, b10, b01, b11, u1, v1),
						rx + u1, y, rz + v0, u1, v0, bilerp(w00, w10, w01, w11, u1, v0), affinity, bilerp(s00, s10, s01, s11, u1, v0), bilerp(b00, b10, b01, b11, u1, v0)
					);
					emitted++;
				}
			}
		}
		return emitted;
	}

	/**
	 * Connects lifted 3D snowdrift edges smoothly down to the block rim where a neighbor block is lower,
	 * so snowdrifts look thick and pillowy instead of floating thin sheets.
	 */
	private int emitSnowSkirtEdges(float rx, float ry, float rz, int gx, int gz, float maxY, float affinity, float yOff) {
		int idx = gz * this.gridSize + gx;
		float myTop = this.colTopY[idx];
		float skyL = this.colSkyLight[idx];
		float blkL = this.colBlockLight[idx];
		float wet = this.colWet[idx];
		float topY = ry + maxY + yOff;
		float botY = ry + maxY - 0.015f;
		int emitted = 0;

		// Check 4 neighbors: if neighbor top is >0.15 lower, emit a small solid snow lip connecting lifted top -> block edge
		if (this.colTopY[(gz - 1) * this.gridSize + gx] < myTop - 0.15f) {
			emitInterpolatedQuad(
				rx, topY, rz, 0f, 0f, wet, affinity, skyL, blkL,
				rx + 1f, topY, rz, 1f, 0f, wet, affinity, skyL, blkL,
				rx + 1f, botY, rz - 0.002f, 1f, 0f, wet, 0f, skyL, blkL,
				rx, botY, rz - 0.002f, 0f, 0f, wet, 0f, skyL, blkL
			);
			emitted++;
		}
		if (this.colTopY[(gz + 1) * this.gridSize + gx] < myTop - 0.15f) {
			emitInterpolatedQuad(
				rx + 1f, topY, rz + 1f, 1f, 1f, wet, affinity, skyL, blkL,
				rx, topY, rz + 1f, 0f, 1f, wet, affinity, skyL, blkL,
				rx, botY, rz + 1.002f, 0f, 1f, wet, 0f, skyL, blkL,
				rx + 1f, botY, rz + 1.002f, 1f, 1f, wet, 0f, skyL, blkL
			);
			emitted++;
		}
		if (this.colTopY[gz * this.gridSize + (gx - 1)] < myTop - 0.15f) {
			emitInterpolatedQuad(
				rx, topY, rz + 1f, 0f, 1f, wet, affinity, skyL, blkL,
				rx, topY, rz, 0f, 0f, wet, affinity, skyL, blkL,
				rx - 0.002f, botY, rz, 0f, 0f, wet, 0f, skyL, blkL,
				rx - 0.002f, botY, rz + 1f, 0f, 1f, wet, 0f, skyL, blkL
			);
			emitted++;
		}
		if (this.colTopY[gz * this.gridSize + (gx + 1)] < myTop - 0.15f) {
			emitInterpolatedQuad(
				rx + 1f, topY, rz, 1f, 0f, wet, affinity, skyL, blkL,
				rx + 1f, topY, rz + 1f, 1f, 1f, wet, affinity, skyL, blkL,
				rx + 1.002f, botY, rz + 1f, 1f, 1f, wet, 0f, skyL, blkL,
				rx + 1.002f, botY, rz, 1f, 0f, wet, 0f, skyL, blkL
			);
			emitted++;
		}
		return emitted;
	}

	/** Averages up to 4 neighboring cells at roughly the same elevation so block seams disappear completely. */
	private float sampleSmoothCorner(float[] grid, int gx, int gz, int ox, int oz, float refTopY) {
		int s = this.gridSize;
		float sum = grid[gz * s + gx];
		int cnt = 1;

		int i1 = gz * s + (gx + ox);
		if (Math.abs(this.colTopY[i1] - refTopY) <= 1.05f) { sum += grid[i1]; cnt++; }
		int i2 = (gz + oz) * s + gx;
		if (Math.abs(this.colTopY[i2] - refTopY) <= 1.05f) { sum += grid[i2]; cnt++; }
		int i3 = (gz + oz) * s + (gx + ox);
		if (Math.abs(this.colTopY[i3] - refTopY) <= 1.05f) { sum += grid[i3]; cnt++; }

		return sum / cnt;
	}

	private static float bilerp(float v00, float v10, float v01, float v11, float u, float v) {
		float a = v00 + (v10 - v00) * u;
		float b = v01 + (v11 - v01) * u;
		return a + (b - a) * v;
	}

	private static boolean isSurfaceBlock(ClientLevel level, BlockPos pos, BlockState state) {
		if (state.isAir() || !state.getFluidState().isEmpty()) {
			return false;
		}
		if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.MAGMA_BLOCK)
			|| state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) {
			return false;
		}
		if (!state.getCollisionShape(level, pos).isEmpty()) {
			return true;
		}
		return state.is(BlockTags.WOOL_CARPETS) || state.is(Blocks.SNOW) || state.is(Blocks.MOSS_CARPET);
	}

	private static float computeAffinity(BlockState state, boolean snowMode) {
		if (state.getBlock() instanceof LeavesBlock) {
			return snowMode ? 0.85f : 0.22f;
		}
		if (snowMode) {
			if (state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE)) {
				return 0.45f;
			}
			return 1.0f;
		}
		if (state.is(BlockTags.SAND) || state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK) || state.is(BlockTags.WOOL)) {
			return 0.62f;
		}
		if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)) {
			return 0.84f;
		}
		return 1.0f;
	}

	private void emitInterpolatedQuad(
		float x0, float y0, float z0, float u0, float v0, float r0, float g0, float b0, float a0,
		float x1, float y1, float z1, float u1, float v1, float r1, float g1, float b1, float a1,
		float x2, float y2, float z2, float u2, float v2, float r2, float g2, float b2, float a2,
		float x3, float y3, float z3, float u3, float v3, float r3, float g3, float b3, float a3
	) {
		ensureScratch(6 * FLOATS_PER_VERTEX);
		putVertex(x0, y0, z0, u0, v0, r0, g0, b0, a0);
		putVertex(x1, y1, z1, u1, v1, r1, g1, b1, a1);
		putVertex(x2, y2, z2, u2, v2, r2, g2, b2, a2);
		putVertex(x0, y0, z0, u0, v0, r0, g0, b0, a0);
		putVertex(x2, y2, z2, u2, v2, r2, g2, b2, a2);
		putVertex(x3, y3, z3, u3, v3, r3, g3, b3, a3);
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

	public GpuBuffer syncGpuBuffer(CommandEncoder encoder) {
		if (this.vertexCount <= 0) {
			return null;
		}
		long bytesNeeded = (long) this.vertexCount * BYTES_PER_VERTEX;
		if (!this.gpuDirty && this.gpuVertexBuffer != null && !this.gpuVertexBuffer.isClosed()) {
			return this.gpuVertexBuffer;
		}

		var device = RenderSystem.getDevice();
		if (this.gpuVertexBuffer == null || this.gpuVertexBuffer.isClosed() || bytesNeeded > this.gpuCapacityBytes) {
			releaseGpu();
			long alloc = Math.max(bytesNeeded, 65536L * 4L);
			alloc = Math.max(alloc, (long) (bytesNeeded * 1.35));
			this.gpuVertexBuffer = device.createBuffer(
				() -> "StormVisuals Atmosphere Ground v2",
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
		this.gpuDirty = false;
		return this.gpuVertexBuffer;
	}

	public void releaseGpu() {
		if (this.gpuVertexBuffer != null) {
			if (!this.gpuVertexBuffer.isClosed()) {
				this.gpuVertexBuffer.close();
			}
			this.gpuVertexBuffer = null;
		}
		this.gpuCapacityBytes = 0L;
		this.gpuDirty = true;
	}

	public void reset() {
		releaseGpu();
		this.originX = Integer.MIN_VALUE;
		this.vertexCount = 0;
		this.floatCount = 0;
		this.ticksSinceRebuild = 999;
	}
}
