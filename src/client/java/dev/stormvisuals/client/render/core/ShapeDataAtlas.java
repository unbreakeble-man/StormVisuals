package dev.stormvisuals.client.render.core;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.gui.render.TextureSetup;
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

	private ShapeDataAtlas() {
	}

	public static ShapeDataAtlas getInstance() {
		return INSTANCE;
	}

	private void ensureInitialized() {
		if (this.cpuBytes == null) {
			this.cpuBytes = MemoryUtil.memAlloc(MAX_SHAPES * BYTES_PER_SHAPE);
			this.cpuFloats = this.cpuBytes.asFloatBuffer();
		}
		if (this.dataTexture == null || this.dataTexture.isClosed()) {
			GpuDevice device = RenderSystem.getDevice();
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
		}
	}

	public TextureSetup getTextureSetup() {
		ensureInitialized();
		return this.textureSetup;
	}

	/**
	 * Reserves a row in the per-frame shape atlas and writes all 18 vec4 slots.
	 *
	 * @return shapeIndex in [0, MAX_SHAPES), or -1 if the frame buffer is full.
	 */
	public int appendShape(float[] data72) {
		ensureInitialized();
		if (this.shapeCount >= MAX_SHAPES) {
			return -1;
		}
		int idx = this.shapeCount++;
		this.cpuFloats.position(idx * FLOATS_PER_SHAPE);
		this.cpuFloats.put(data72, 0, FLOATS_PER_SHAPE);
		return idx;
	}

	public void uploadFrame() {
		if (this.shapeCount <= 0 || this.dataTexture == null || this.dataTexture.isClosed()) {
			return;
		}
		int uploadBytes = this.shapeCount * BYTES_PER_SHAPE;
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(
			this.dataTexture, this.cpuBytes.slice(0, uploadBytes), 0, 0, 0, 0, SLOTS_PER_SHAPE, this.shapeCount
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
	}
}
