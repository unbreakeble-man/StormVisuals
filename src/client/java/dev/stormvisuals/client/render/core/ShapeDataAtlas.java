package dev.stormvisuals.client.render.core;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.StormVisualsClient;
import net.minecraft.client.gui.render.TextureSetup;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.OptionalDouble;

/**
 * Dynamic RGBA32F GPU texture atlas that packs full-precision per-shape SDF parameters
 * for every shape rendered during a GUI frame.
 * <p>
 * All StormVisuals shapes share a single RenderPipeline and TextureSetup, allowing Minecraft's
 * GuiRenderer to batch them into minimal draw calls while preserving full 32-bit float precision.
 */
public final class ShapeDataAtlas {
	public static final int SLOTS_PER_SHAPE = 18;
	public static final int FLOATS_PER_SHAPE = SLOTS_PER_SHAPE * 4;
	public static final int BYTES_PER_SHAPE = FLOATS_PER_SHAPE * Float.BYTES;
	public static final int MAX_SHAPES = 2048;

	private static final ShapeDataAtlas INSTANCE = new ShapeDataAtlas();

	private ByteBuffer cpuBytes;
	private FloatBuffer cpuFloats;
	private int shapeCount = 0;

	private GpuTexture dataTexture;
	private GpuTextureView dataTextureView;
	private GpuSampler nearestSampler;
	private TextureSetup textureSetup;
	private boolean backendUnsupported = false;

	private ShapeDataAtlas() {
	}

	public static ShapeDataAtlas getInstance() {
		return INSTANCE;
	}

	private boolean ensureInitialized() {
		if (this.backendUnsupported) {
			return false;
		}
		if (this.cpuBytes == null) {
			this.cpuBytes = MemoryUtil.memAlloc(MAX_SHAPES * BYTES_PER_SHAPE);
			this.cpuFloats = this.cpuBytes.asFloatBuffer();
		}
		if (this.dataTexture == null || this.dataTexture.isClosed()) {
			try {
				GpuDevice device = RenderSystem.getDevice();
				if (device == null) {
					return false;
				}
				this.dataTexture = device.createTexture(
					() -> "StormVisuals SDF Shape Atlas",
					GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
					GpuFormat.RGBA32_FLOAT,
					SLOTS_PER_SHAPE,
					MAX_SHAPES,
					1,
					1
				);
				this.dataTextureView = device.createTextureView(this.dataTexture);
				this.nearestSampler = device.createSampler(
					AddressMode.CLAMP_TO_EDGE,
					AddressMode.CLAMP_TO_EDGE,
					FilterMode.NEAREST,
					FilterMode.NEAREST,
					1,
					OptionalDouble.empty()
				);
				this.textureSetup = TextureSetup.singleTexture(this.dataTextureView, this.nearestSampler);
			} catch (Throwable t) {
				this.backendUnsupported = true;
				StormVisualsClient.LOGGER.error("Failed to initialize RGBA32F ShapeDataAtlas on current graphics backend", t);
				return false;
			}
		}
		return this.textureSetup != null;
	}

	@Nullable
	public TextureSetup getTextureSetup() {
		return ensureInitialized() ? this.textureSetup : null;
	}

	/**
	 * Reserves a row in the per-frame shape atlas and writes all 18 vec4 slots.
	 *
	 * @return shapeIndex in [0, MAX_SHAPES), or -1 if the frame buffer is full.
	 */
	public int appendShape(float[] data72) {
		if (!ensureInitialized() || this.shapeCount >= MAX_SHAPES) {
			return -1;
		}
		int idx = this.shapeCount++;
		this.cpuFloats.position(idx * FLOATS_PER_SHAPE);
		this.cpuFloats.put(data72, 0, FLOATS_PER_SHAPE);
		return idx;
	}

	public void uploadFrame() {
		if (this.shapeCount <= 0 || this.dataTexture == null || this.dataTexture.isClosed() || this.cpuBytes == null) {
			return;
		}
		int uploadBytes = this.shapeCount * BYTES_PER_SHAPE;
		ByteBuffer slice = this.cpuBytes.slice(0, uploadBytes);
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		// GlCommandEncoder.writeToTexture hardcodes GL_UNSIGNED_BYTE even for RGBA32_FLOAT textures,
		// corrupting float data on OpenGL. copyBufferToTexture uses GlConst.toGlType(RGBA32_FLOAT) = GL_FLOAT
		// on OpenGL and vkCmdCopyBufferToImage on Vulkan.
		GpuBufferSlice staging = encoder.transientMemory().uploadStaging(
			slice,
			GpuFormat.RGBA32_FLOAT.blockSize(),
			GpuBuffer.USAGE_COPY_SRC
		);
		encoder.copyBufferToTexture(
			staging,
			0, 0,
			SLOTS_PER_SHAPE, this.shapeCount,
			this.dataTexture,
			0, 0,
			SLOTS_PER_SHAPE, this.shapeCount,
			0, 0
		);
	}

	public void resetFrame() {
		this.shapeCount = 0;
	}

	public void close() {
		if (this.nearestSampler != null) {
			this.nearestSampler.close();
		}
		this.nearestSampler = null;

		if (this.dataTextureView != null && !this.dataTextureView.isClosed()) {
			this.dataTextureView.close();
		}
		this.dataTextureView = null;

		if (this.dataTexture != null && !this.dataTexture.isClosed()) {
			this.dataTexture.close();
		}
		this.dataTexture = null;
		this.textureSetup = null;

		if (this.cpuBytes != null) {
			MemoryUtil.memFree(this.cpuBytes);
			this.cpuBytes = null;
			this.cpuFloats = null;
		}
		this.shapeCount = 0;
		this.backendUnsupported = false;
	}
}
