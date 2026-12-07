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
import java.util.ArrayList;
import java.util.List;

/**
 * Scans blocks around the player using exact {@link VoxelShape#toAabbs()} geometry to build a cached
 * GPU mesh of:
 * <ul>
 *     <li>Exposed top puddle &amp; wet surfaces (conforming seamlessly to full blocks, slabs, stairs, paths, snow, fences, etc.)</li>
 *     <li>Exposed vertical wall runoff faces (walls below wet ledges/roofs and wind-exposed vertical facades)</li>
 *     <li>Exact 2D ground collision height grid for 3D rain streaks &amp; impact splashes</li>
 *     <li>Overhang ledge edge points for physical dripping water droplets</li>
 * </ul>
 */
public final class AtmosphereSurfaceMesh {
	public static final int FLOATS_PER_VERTEX = 12; // Pos(3) + Normal(3) + UV(2) + Color(4)
	public static final int BYTES_PER_VERTEX = FLOATS_PER_VERTEX * 4; // 48 bytes
	private static final int MAX_QUADS = 42_000;
	private static final float SURFACE_OFFSET = 0.0038f;

	public record LedgePoint(float x, float y, float z, float nx, float nz, float skyLight, float blockLight) {
	}

	private int originX = Integer.MIN_VALUE;
	private int originY = Integer.MIN_VALUE;
	private int originZ = Integer.MIN_VALUE;
	private int builtRadius = -1;
	private boolean builtWalls = true;
	private int ticksSinceRebuild = 999;

	private float[] vertexScratch = new float[65536];
	private int floatCount = 0;
	private int vertexCount = 0;

	private ByteBuffer uploadBuffer = null;
	private GpuBuffer gpuVertexBuffer = null;
	private long gpuBufferCapacityBytes = 0L;
	private boolean gpuDirty = false;

	// Fast 2D heightmap cache for raindrop collision & splashes
	private int gridMinX = 0;
	private int gridMinZ = 0;
	private int gridSize = 0;
	private float[] surfaceTopY = new float[0];
	private float[] surfaceSkyLight = new float[0];
	private float[] surfaceBlockLight = new float[0];

	private final List<LedgePoint> ledgePoints = new ArrayList<>(256);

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

	public List<LedgePoint> getLedgePoints() {
		return this.ledgePoints;
	}

	/** Returns the exact sub-block top Y where rain hits column (wx, wz), or NaN if outside cache. */
	public float getRainFloorY(int wx, int wz) {
		int gx = wx - this.gridMinX;
		int gz = wz - this.gridMinZ;
		if (gx < 0 || gz < 0 || gx >= this.gridSize || gz >= this.gridSize) {
			return Float.NaN;
		}
		return this.surfaceTopY[gz * this.gridSize + gx];
	}

	public float getRainFloorSkyLight(int wx, int wz) {
		int gx = wx - this.gridMinX;
		int gz = wz - this.gridMinZ;
		if (gx < 0 || gz < 0 || gx >= this.gridSize || gz >= this.gridSize) {
			return 1.0f;
		}
		return this.surfaceSkyLight[gz * this.gridSize + gx];
	}

	public float getRainFloorBlockLight(int wx, int wz) {
		int gx = wx - this.gridMinX;
		int gz = wz - this.gridMinZ;
		if (gx < 0 || gz < 0 || gx >= this.gridSize || gz >= this.gridSize) {
			return 0.0f;
		}
		return this.surfaceBlockLight[gz * this.gridSize + gx];
	}

	public void onClientTick() {
		this.ticksSinceRebuild++;
	}

	public void invalidate() {
		this.ticksSinceRebuild = 999;
		this.originX = Integer.MIN_VALUE;
	}

	public void ensureUpToDate(ClientLevel level, double camX, double camY, double camZ, int radius, boolean includeWalls) {
		int px = (int) Math.floor(camX);
		int py = (int) Math.floor(camY);
		int pz = (int) Math.floor(camZ);

		boolean movedFar = this.originX == Integer.MIN_VALUE
			|| Math.abs(px - this.originX) >= 2
			|| Math.abs(py - this.originY) >= 3
			|| Math.abs(pz - this.originZ) >= 2;
		boolean settingsChanged = radius != this.builtRadius || includeWalls != this.builtWalls;
		boolean periodic = this.ticksSinceRebuild >= 14;

		if (!movedFar && !settingsChanged && !periodic) {
			return;
		}

		rebuild(level, px, py, pz, radius, includeWalls);
	}

	private void rebuild(ClientLevel level, int ox, int oy, int oz, int radius, boolean includeWalls) {
		this.originX = ox;
		this.originY = oy;
		this.originZ = oz;
		this.builtRadius = radius;
		this.builtWalls = includeWalls;
		this.ticksSinceRebuild = 0;

		this.floatCount = 0;
		this.vertexCount = 0;
		this.ledgePoints.clear();

		int padRadius = radius + 2;
		int size = padRadius * 2 + 1;
		this.gridMinX = ox - padRadius;
		this.gridMinZ = oz - padRadius;
		this.gridSize = size;
		if (this.surfaceTopY.length != size * size) {
			this.surfaceTopY = new float[size * size];
			this.surfaceSkyLight = new float[size * size];
			this.surfaceBlockLight = new float[size * size];
		}

		int[] colRainY = new int[size * size];
		BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos nPos = new BlockPos.MutableBlockPos();
		var skyEngine = level.getLightEngine().getLayerListener(LightLayer.SKY);
		var blockEngine = level.getLightEngine().getLayerListener(LightLayer.BLOCK);

		int minBuildY = level.getMinY();
		int maxBuildY = level.getMaxY();

		// Pass 1: Compute heightmap + exact sub-block top Y per column
		for (int dz = -padRadius; dz <= padRadius; dz++) {
			int wz = oz + dz;
			int gz = dz + padRadius;
			int row = gz * size;
			for (int dx = -padRadius; dx <= padRadius; dx++) {
				int wx = ox + dx;
				int gx = dx + padRadius;
				int idx = row + gx;

				int rainY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz);
				colRainY[idx] = rainY;

				float exactTop = rainY;
				if (rainY - 1 >= minBuildY && rainY - 1 < maxBuildY) {
					mPos.set(wx, rainY - 1, wz);
					BlockState topState = level.getBlockState(mPos);
					if (!topState.isAir() && topState.getFluidState().isEmpty()) {
						VoxelShape shape = topState.getShape(level, mPos);
						if (!shape.isEmpty()) {
							exactTop = (rainY - 1) + (float) shape.max(Direction.Axis.Y);
						}
					}
				}
				this.surfaceTopY[idx] = exactTop;
				mPos.set(wx, Math.clamp(rainY, minBuildY, maxBuildY - 1), wz);
				this.surfaceSkyLight[idx] = skyEngine.getLightValue(mPos) / 15.0f;
				this.surfaceBlockLight[idx] = blockEngine.getLightValue(mPos) / 15.0f;
			}
		}

		int radiusSq = radius * radius;
		int minScanY = Math.max(minBuildY, oy - 10);
		int maxScanY = Math.min(maxBuildY - 1, oy + 12);
		int quadCount = 0;

		// Pass 2: Emit VoxelShape-accurate top puddles & vertical wall runoff faces
		for (int dz = -radius; dz <= radius; dz++) {
			int wz = oz + dz;
			int gz = dz + padRadius;
			for (int dx = -radius; dx <= radius; dx++) {
				int distSq = dx * dx + dz * dz;
				if (distSq > radiusSq) {
					continue;
				}
				if (quadCount >= MAX_QUADS) {
					break;
				}

				int wx = ox + dx;
				int gx = dx + padRadius;
				int colIdx = gz * size + gx;
				int rainY = colRainY[colIdx];

				int rainN = colRainY[(gz - 1) * size + gx];
				int rainS = colRainY[(gz + 1) * size + gx];
				int rainW = colRainY[gz * size + (gx - 1)];
				int rainE = colRainY[gz * size + (gx + 1)];

				// Determine vertical scan bounds for this column:
				// Include the rain-exposed top surface PLUS walls below it PLUS open-sky ledges/stairs near player
				int colMinY = Math.max(minScanY, Math.min(oy - 8, rainY - 9));
				int colMaxY = Math.min(maxScanY, Math.max(oy + 10, rainY));

				// Always include the exact rain top block even if slightly higher/lower within vertical reach
				if (rainY - 1 >= oy - 12 && rainY - 1 <= oy + 14) {
					colMinY = Math.min(colMinY, rainY - 1);
					colMaxY = Math.max(colMaxY, rainY - 1);
				}

				for (int wy = colMinY; wy <= colMaxY; wy++) {
					if (quadCount >= MAX_QUADS) {
						break;
					}
					mPos.set(wx, wy, wz);
					BlockState state = level.getBlockState(mPos);
					if (!isWettableBlock(level, mPos, state)) {
						continue;
					}

					VoxelShape shape = state.getShape(level, mPos);
					if (shape.isEmpty()) {
						continue;
					}
					List<AABB> boxes = shape.toAabbs();
					if (boxes.isEmpty()) {
						continue;
					}

					boolean isDirectRainTop = (wy == rainY - 1);
					float puddleAffinity = computePuddleAffinity(state);

					// Check top face wetness
					float topWet = 0f;
					if (isDirectRainTop) {
						topWet = 1.0f;
					} else if (wy < rainY - 1) {
						// Under a tree canopy or slight overhang? Check skyLight above this block!
						nPos.set(wx, wy + 1, wz);
						int aboveSky = skyEngine.getLightValue(nPos);
						if (aboveSky >= 11) {
							// Dappled dampness under leaves/overhang edges
							topWet = (aboveSky - 10) / 5.0f * 0.62f;
						}
					}

					// ---- Emit exposed TOP faces for each VoxelShape AABB ----
					if (topWet > 0.05f && puddleAffinity > 0.05f) {
						nPos.set(wx, wy + 1, wz);
						BlockState aboveState = level.getBlockState(nPos);
						boolean aboveFullBottom = !aboveState.isAir()
							&& aboveState.getFluidState().isEmpty()
							&& aboveState.isFaceSturdy(level, nPos, Direction.DOWN)
							&& aboveState.isSolidRender();

						// If above block is liquid, skip top puddles
						if (aboveState.getFluidState().isEmpty()) {
							float skyL = skyEngine.getLightValue(nPos) / 15.0f;
							float blkL = blockEngine.getLightValue(nPos) / 15.0f;

							for (int bi = 0; bi < boxes.size(); bi++) {
								AABB box = boxes.get(bi);
								if (box.maxY >= 0.999 && aboveFullBottom) {
									continue;
								}
								if (box.maxX - box.minX < 0.06 || box.maxZ - box.minZ < 0.06) {
									continue;
								}

								// Subtract any upper sub-box inside the SAME block (e.g. stairs upper step!)
								quadCount += emitClippedTopBox(
									boxes, bi, box,
									wx - ox, wy - oy, wz - oz,
									topWet, puddleAffinity, skyL, blkL
								);
							}

							// Detect overhang ledge edges for physical dripping water droplets!
							if (isDirectRainTop && this.ledgePoints.size() < 240 && distSq <= Math.min(radiusSq, 14 * 14)) {
								collectLedgeDrips(level, mPos, nPos, boxes, wx, wy, wz, skyL, blkL);
							}
						}
					}

					// ---- Emit exposed VERTICAL WALL / SIDE faces for runoff streams ----
					if (includeWalls) {
						quadCount += emitWallSides(
							level, mPos, nPos, boxes,
							wx, wy, wz, ox, oy, oz,
							rainY, rainN, rainS, rainW, rainE,
							skyEngine, blockEngine
						);
					}
				}
			}
		}

		this.vertexCount = this.floatCount / FLOATS_PER_VERTEX;
		this.gpuDirty = true;
	}

	private int emitClippedTopBox(
		List<AABB> allBoxes, int selfIdx, AABB box,
		float rx, float ry, float rz,
		float wet, float affinity, float skyL, float blkL
	) {
		// Start with 1 rectangle [minX, minZ, maxX, maxZ], subtract any box sitting right on top of box.maxY
		float[] rects = new float[16 * 4];
		int count = 1;
		rects[0] = (float) box.minX;
		rects[1] = (float) box.minZ;
		rects[2] = (float) box.maxX;
		rects[3] = (float) box.maxZ;

		if (allBoxes.size() > 1) {
			float[] next = new float[16 * 4];
			for (int oi = 0; oi < allBoxes.size(); oi++) {
				if (oi == selfIdx) continue;
				AABB other = allBoxes.get(oi);
				if (other.minY > box.maxY + 0.004 || other.maxY < box.maxY - 0.004) {
					continue;
				}
				float ox0 = (float) other.minX, oz0 = (float) other.minZ;
				float ox1 = (float) other.maxX, oz1 = (float) other.maxZ;
				int nextCount = 0;
				for (int r = 0; r < count; r++) {
					float ax0 = rects[r * 4], az0 = rects[r * 4 + 1], ax1 = rects[r * 4 + 2], az1 = rects[r * 4 + 3];
					// No overlap?
					if (ox1 <= ax0 + 0.001f || ox0 >= ax1 - 0.001f || oz1 <= az0 + 0.001f || oz0 >= az1 - 0.001f) {
						if (nextCount < 16) {
							next[nextCount * 4] = ax0; next[nextCount * 4 + 1] = az0;
							next[nextCount * 4 + 2] = ax1; next[nextCount * 4 + 3] = az1;
							nextCount++;
						}
						continue;
					}
					// Left strip
					if (ox0 > ax0 + 0.02f && nextCount < 16) {
						next[nextCount * 4] = ax0; next[nextCount * 4 + 1] = az0;
						next[nextCount * 4 + 2] = ox0; next[nextCount * 4 + 3] = az1;
						nextCount++;
					}
					// Right strip
					if (ox1 < ax1 - 0.02f && nextCount < 16) {
						next[nextCount * 4] = ox1; next[nextCount * 4 + 1] = az0;
						next[nextCount * 4 + 2] = ax1; next[nextCount * 4 + 3] = az1;
						nextCount++;
					}
					float cx0 = Math.max(ax0, ox0);
					float cx1 = Math.min(ax1, ox1);
					if (cx1 > cx0 + 0.02f) {
						// Front strip
						if (oz0 > az0 + 0.02f && nextCount < 16) {
							next[nextCount * 4] = cx0; next[nextCount * 4 + 1] = az0;
							next[nextCount * 4 + 2] = cx1; next[nextCount * 4 + 3] = oz0;
							nextCount++;
						}
						// Back strip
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

		float y = ry + (float) box.maxY + SURFACE_OFFSET;
		int emitted = 0;
		for (int r = 0; r < count; r++) {
			float x0 = rx + rects[r * 4];
			float z0 = rz + rects[r * 4 + 1];
			float x1 = rx + rects[r * 4 + 2];
			float z1 = rz + rects[r * 4 + 3];
			if (x1 - x0 < 0.04f || z1 - z0 < 0.04f) continue;

			emitQuad(
				x0, y, z0, 0f, 0f,
				x0, y, z1, 0f, 1f,
				x1, y, z1, 1f, 1f,
				x1, y, z0, 1f, 0f,
				0f, 1f, 0f,
				wet, affinity, skyL, blkL
			);
			emitted++;
		}
		return emitted;
	}

	private int emitWallSides(
		ClientLevel level, BlockPos.MutableBlockPos mPos, BlockPos.MutableBlockPos nPos,
		List<AABB> boxes, int wx, int wy, int wz, int ox, int oy, int oz,
		int rainY, int rainN, int rainS, int rainW, int rainE,
		net.minecraft.world.level.lighting.LayerLightEventListener skyEngine,
		net.minecraft.world.level.lighting.LayerLightEventListener blockEngine
	) {
		int emitted = 0;
		int belowTop = (rainY - 1) - wy; // 0 if this block IS the top roof/ledge block, >0 if wall below roof

		for (int dirIdx = 0; dirIdx < 4; dirIdx++) {
			Direction dir;
			int ndx, ndz, neighborRainY;
			switch (dirIdx) {
				case 0 -> { dir = Direction.NORTH; ndx = 0; ndz = -1; neighborRainY = rainN; }
				case 1 -> { dir = Direction.SOUTH; ndx = 0; ndz = 1;  neighborRainY = rainS; }
				case 2 -> { dir = Direction.WEST;  ndx = -1; ndz = 0; neighborRainY = rainW; }
				default -> { dir = Direction.EAST; ndx = 1; ndz = 0;  neighborRainY = rainE; }
			}

			nPos.set(wx + ndx, wy, wz + ndz);
			BlockState neighbor = level.getBlockState(nPos);
			boolean neighborBlocksFullSide = !neighbor.isAir()
				&& neighbor.getFluidState().isEmpty()
				&& neighbor.isFaceSturdy(level, nPos, dir.getOpposite())
				&& neighbor.isSolidRender();
			if (!neighbor.getFluidState().isEmpty()) {
				continue; // Submerged in water/lava
			}

			// Determine wall wetness & top-edge runoff spill:
			// 1. Direct wind/sky rain: neighbor column is open sky down to wy!
			boolean openToSkyBeside = (neighborRainY <= wy);
			// 2. Runoff spilling down from a rain-exposed top roof/ledge above this wall!
			boolean roofRunoff = (belowTop >= 0 && belowTop <= 7);

			if (!openToSkyBeside && !roofRunoff) {
				continue;
			}

			float skyL = skyEngine.getLightValue(nPos) / 15.0f;
			float blkL = blockEngine.getLightValue(nPos) / 15.0f;
			if (skyL < 0.30f && !openToSkyBeside) {
				continue; // Deep indoor wall
			}

			float wallWet = 0f;
			float edgeSpill = 0f;
			if (openToSkyBeside) {
				wallWet = 0.86f;
			}
			if (roofRunoff) {
				float spillDecay = Math.max(0.0f, 1.0f - belowTop * 0.135f);
				wallWet = Math.max(wallWet, 0.92f * spillDecay);
				edgeSpill = (belowTop == 0) ? 1.0f : spillDecay * 0.55f;
			}

			float rx = wx - ox;
			float ry = wy - oy;
			float rz = wz - oz;

			for (int bi = 0; bi < boxes.size(); bi++) {
				AABB box = boxes.get(bi);
				float y0 = ry + (float) box.minY;
				float y1 = ry + (float) box.maxY;
				if (y1 - y0 < 0.08f) {
					continue;
				}
				float x0 = rx + (float) box.minX;
				float x1 = rx + (float) box.maxX;
				float z0 = rz + (float) box.minZ;
				float z1 = rz + (float) box.maxZ;

				switch (dir) {
					case NORTH -> {
						if (box.minZ <= 0.001 && neighborBlocksFullSide) continue;
						float z = z0 - SURFACE_OFFSET;
						emitQuad(
							x1, y0, z, 0f, 0f,
							x0, y0, z, 1f, 0f,
							x0, y1, z, 1f, 1f,
							x1, y1, z, 0f, 1f,
							0f, 0f, -1f,
							wallWet, edgeSpill, skyL, blkL
						);
						emitted++;
					}
					case SOUTH -> {
						if (box.maxZ >= 0.999 && neighborBlocksFullSide) continue;
						float z = z1 + SURFACE_OFFSET;
						emitQuad(
							x0, y0, z, 0f, 0f,
							x1, y0, z, 1f, 0f,
							x1, y1, z, 1f, 1f,
							x0, y1, z, 0f, 1f,
							0f, 0f, 1f,
							wallWet, edgeSpill, skyL, blkL
						);
						emitted++;
					}
					case WEST -> {
						if (box.minX <= 0.001 && neighborBlocksFullSide) continue;
						float x = x0 - SURFACE_OFFSET;
						emitQuad(
							x, y0, z0, 0f, 0f,
							x, y0, z1, 1f, 0f,
							x, y1, z1, 1f, 1f,
							x, y1, z0, 0f, 1f,
							-1f, 0f, 0f,
							wallWet, edgeSpill, skyL, blkL
						);
						emitted++;
					}
					case EAST -> {
						if (box.maxX >= 0.999 && neighborBlocksFullSide) continue;
						float x = x1 + SURFACE_OFFSET;
						emitQuad(
							x, y0, z1, 0f, 0f,
							x, y0, z0, 1f, 0f,
							x, y1, z0, 1f, 1f,
							x, y1, z1, 0f, 1f,
							1f, 0f, 0f,
							wallWet, edgeSpill, skyL, blkL
						);
						emitted++;
					}
					default -> {}
				}
			}
		}
		return emitted;
	}

	private void collectLedgeDrips(
		ClientLevel level, BlockPos.MutableBlockPos mPos, BlockPos.MutableBlockPos nPos,
		List<AABB> boxes, int wx, int wy, int wz, float skyL, float blkL
	) {
		AABB box = boxes.get(0);
		float topY = wy + (float) box.maxY;
		// Check 4 sides for an exposed overhang edge (air beside AND air below!)
		for (int d = 0; d < 4; d++) {
			int ndx = (d == 2) ? -1 : (d == 3 ? 1 : 0);
			int ndz = (d == 0) ? -1 : (d == 1 ? 1 : 0);
			nPos.set(wx + ndx, wy, wz + ndz);
			if (!level.getBlockState(nPos).isAir()) continue;
			nPos.set(wx + ndx, wy - 1, wz + ndz);
			if (!level.getBlockState(nPos).isAir()) continue;

			float ex = wx + (ndx < 0 ? (float) box.minX - 0.03f : (ndx > 0 ? (float) box.maxX + 0.03f : (float) (box.minX + box.maxX) * 0.5f));
			float ez = wz + (ndz < 0 ? (float) box.minZ - 0.03f : (ndz > 0 ? (float) box.maxZ + 0.03f : (float) (box.minZ + box.maxZ) * 0.5f));
			this.ledgePoints.add(new LedgePoint(ex, topY - 0.02f, ez, ndx, ndz, skyL, blkL));
			break; // 1 drip edge per block is plenty
		}
	}

	private static boolean isWettableBlock(ClientLevel level, BlockPos pos, BlockState state) {
		if (state.isAir() || !state.getFluidState().isEmpty()) {
			return false;
		}
		if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) {
			return false;
		}
		if (!state.getCollisionShape(level, pos).isEmpty()) {
			return true;
		}
		// Include carpets & single-layer snow even though collision shape can be empty
		return state.is(BlockTags.WOOL_CARPETS) || state.is(Blocks.SNOW) || state.is(Blocks.MOSS_CARPET);
	}

	private static float computePuddleAffinity(BlockState state) {
		if (state.getBlock() instanceof LeavesBlock) {
			return 0.25f; // Subtle glistening wet leaves, no thick mirror pool
		}
		if (state.is(BlockTags.SAND) || state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK) || state.is(BlockTags.WOOL)) {
			return 0.62f; // Porous materials hold lighter puddles
		}
		if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)) {
			return 0.84f; // Rich natural puddles on grass & earth
		}
		// Stone, bricks, planks, cobble, paths, concrete, obsidian, copper, slabs, stairs -> deep crisp puddles!
		return 1.0f;
	}

	private void emitQuad(
		float x0, float y0, float z0, float u0, float v0,
		float x1, float y1, float z1, float u1, float v1,
		float x2, float y2, float z2, float u2, float v2,
		float x3, float y3, float z3, float u3, float v3,
		float nx, float ny, float nz,
		float d0, float d1, float d2, float d3
	) {
		ensureScratch(6 * FLOATS_PER_VERTEX);
		// Triangle 1: 0, 1, 2
		putVertex(x0, y0, z0, nx, ny, nz, u0, v0, d0, d1, d2, d3);
		putVertex(x1, y1, z1, nx, ny, nz, u1, v1, d0, d1, d2, d3);
		putVertex(x2, y2, z2, nx, ny, nz, u2, v2, d0, d1, d2, d3);
		// Triangle 2: 0, 2, 3
		putVertex(x0, y0, z0, nx, ny, nz, u0, v0, d0, d1, d2, d3);
		putVertex(x2, y2, z2, nx, ny, nz, u2, v2, d0, d1, d2, d3);
		putVertex(x3, y3, z3, nx, ny, nz, u3, v3, d0, d1, d2, d3);
	}

	private void putVertex(
		float x, float y, float z,
		float nx, float ny, float nz,
		float u, float v,
		float r, float g, float b, float a
	) {
		int i = this.floatCount;
		float[] arr = this.vertexScratch;
		arr[i] = x;
		arr[i + 1] = y;
		arr[i + 2] = z;
		arr[i + 3] = nx;
		arr[i + 4] = ny;
		arr[i + 5] = nz;
		arr[i + 6] = u;
		arr[i + 7] = v;
		arr[i + 8] = r;
		arr[i + 9] = g;
		arr[i + 10] = b;
		arr[i + 11] = a;
		this.floatCount = i + 12;
	}

	private void ensureScratch(int extraFloats) {
		int needed = this.floatCount + extraFloats;
		if (needed <= this.vertexScratch.length) {
			return;
		}
		int nextCap = Math.max(needed, this.vertexScratch.length * 2);
		float[] grown = new float[nextCap];
		System.arraycopy(this.vertexScratch, 0, grown, 0, this.floatCount);
		this.vertexScratch = grown;
	}

	/** Uploads cached surface mesh to persistent GPU vertex buffer only when dirty. */
	public GpuBuffer syncGpuBuffer(CommandEncoder encoder) {
		if (this.vertexCount <= 0) {
			return null;
		}
		long bytesNeeded = (long) this.vertexCount * BYTES_PER_VERTEX;
		if (!this.gpuDirty && this.gpuVertexBuffer != null && !this.gpuVertexBuffer.isClosed()) {
			return this.gpuVertexBuffer;
		}

		var device = RenderSystem.getDevice();
		if (this.gpuVertexBuffer == null || this.gpuVertexBuffer.isClosed() || bytesNeeded > this.gpuBufferCapacityBytes) {
			releaseGpu();
			long alloc = Math.max(bytesNeeded, 65536L * 4L);
			// Round up to next power-of-two-ish headroom to avoid frequent reallocations
			alloc = Math.max(alloc, (long) (bytesNeeded * 1.35));
			this.gpuVertexBuffer = device.createBuffer(
				() -> "StormVisuals Atmosphere Surfaces",
				GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
				alloc
			);
			this.gpuBufferCapacityBytes = alloc;
		}

		if (this.uploadBuffer == null || this.uploadBuffer.capacity() < bytesNeeded) {
			int bufCap = (int) Math.max(bytesNeeded, 65536L * 4L);
			this.uploadBuffer = ByteBuffer.allocateDirect(bufCap).order(ByteOrder.nativeOrder());
		}
		this.uploadBuffer.clear();
		this.uploadBuffer.asFloatBuffer().put(this.vertexScratch, 0, this.floatCount);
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
		this.gpuBufferCapacityBytes = 0L;
		this.gpuDirty = true;
	}

	public void reset() {
		releaseGpu();
		this.originX = Integer.MIN_VALUE;
		this.vertexCount = 0;
		this.floatCount = 0;
		this.ledgePoints.clear();
		this.ticksSinceRebuild = 999;
	}
}
