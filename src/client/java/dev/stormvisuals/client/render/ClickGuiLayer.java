package dev.stormvisuals.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.gui.StormClickGuiScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Composite the window once during transitions. Fading overlapping widgets separately
 * would make two 50% opaque layers look 75% opaque where they intersect. */
public final class ClickGuiLayer {
	private static ClickGuiLayer layer;
	private static boolean failed;
	private final GuiRenderState state = new GuiRenderState();
	private final Projection projection = new Projection();
	private final ProjectionMatrixBuffer matrices = new ProjectionMatrixBuffer("Storm ClickGUI");
	private final StagedVertexBuffer vertices = new StagedVertexBuffer(() -> "Storm ClickGUI", 256 * 1024);
	private final List<Batch> batches = new ArrayList<>();
	private final int width, height;
	private final GpuTexture texture;
	private final GpuTextureView view;
	private boolean pending;

	private record Batch(GuiElementRenderState element, StagedVertexBuffer.Draw draw) {}

	private ClickGuiLayer(int width, int height) {
		this.width = width;
		this.height = height;
		var device = RenderSystem.getDevice();
		texture = device.createTexture(() -> "Storm ClickGUI", GpuTexture.USAGE_RENDER_ATTACHMENT
			| GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
		view = device.createTextureView(texture);
	}

	public static GuiGraphicsExtractor begin(GuiGraphicsExtractor output, int mx, int my) {
		if (failed) return output;
		Minecraft mc = Minecraft.getInstance();
		var target = mc.gameRenderer.mainRenderTarget();
		if (target == null || target.width <= 0 || target.height <= 0) return output;
		try {
			if (layer == null || layer.width != target.width || layer.height != target.height) {
				close();
				layer = new ClickGuiLayer(target.width, target.height);
			}
			layer.state.reset();
			return new GuiGraphicsExtractor(mc, layer.state, mx, my);
		} catch (RuntimeException ex) {
			failed = true;
			StormVisualsClient.LOGGER.warn("ClickGUI layer unavailable, using direct drawing", ex);
			return output;
		}
	}

	public static void submit(GuiGraphicsExtractor output, float opacity) {
		var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		var setup = TextureSetup.singleTexture(layer.view, sampler);
		// The transparent target contains premultiplied RGB. Modulate all four channels together.
		int tint = Math.round(opacity * 255f) * 0x01010101;
		float scale = Minecraft.getInstance().getWindow().getGuiScale();
		var pose = new Matrix3x2f(output.pose()).scale(1f / scale);
		output.guiRenderState.addGuiElement(new BlitRenderState(RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA,
			setup, pose, 0, 0, layer.width, layer.height, 0f, 1f, 1f, 0f, tint, null));
		layer.pending = true;
	}

	/** Called after both the shape atlas and the optional world blur are ready. */
	public static void renderPending() {
		if (layer == null) return;
		if (!layer.pending) {
			// Reuse the target for closing, then release it once the previous screen is visible.
			if (!(Minecraft.getInstance().gui.screen() instanceof StormClickGuiScreen)) close();
			return;
		}
		layer.pending = false;
		try {
			layer.render();
		} catch (RuntimeException ex) {
			failed = true;
			StormVisualsClient.LOGGER.warn("ClickGUI composition failed, using direct drawing", ex);
		}
	}

	private void append(GuiElementRenderState element) {
		Batch last = batches.isEmpty() ? null : batches.getLast();
		var pipeline = element.pipeline();
		if (last == null || last.element.pipeline() != pipeline
			|| !last.element.textureSetup().equals(element.textureSetup())
			|| !Objects.equals(last.element.scissorArea(), element.scissorArea())) {
			last = new Batch(element, vertices.appendDraw(pipeline.getVertexFormatBinding(0), pipeline.getPrimitiveTopology()));
			batches.add(last);
		}
		element.buildVertices(vertices.getVertexBuilder(last.draw));
	}

	private void render() {
		int scale = Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState.guiScale;
		projection.setupOrtho(1000f, 11000f, (float) width / scale, (float) height / scale, true);
		var matrix = matrices.getBuffer(projection);
		var transform = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f().translation(0, 0, -11000f));
		state.forEachElement(this::append, GuiRenderState.TraverseRange.ALL);
		vertices.upload();
		try (var pass = RenderSystem.getDevice().createCommandEncoder()
				.createRenderPass(() -> "Storm ClickGUI", view, Optional.of(new Vector4f(0f)))) {
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("Projection", matrix);
			pass.setUniform("DynamicTransforms", transform);
			for (Batch batch : batches) draw(pass, batch, scale);
		} finally {
			vertices.endDraw();
			vertices.endFrame();
			batches.clear();
			state.reset();
		}
	}

	private void draw(RenderPass pass, Batch batch, int scale) {
		var info = vertices.getExecuteInfo(batch.draw);
		if (info == null) return;
		var element = batch.element;
		var clip = element.scissorArea();
		if (clip == null) {
			pass.disableScissor();
		} else {
			int left = Math.max(0, clip.left() * scale), right = Math.min(width, clip.right() * scale);
			int top = Math.max(0, clip.top() * scale), bottom = Math.min(height, clip.bottom() * scale);
			if (left >= right || top >= bottom) return;
			pass.enableScissor(left, height - bottom, right - left, bottom - top);
		}
		var textures = element.textureSetup();
		if (textures.texure0() != null && textures.texure0().isClosed()
			|| textures.texure1() != null && textures.texure1().isClosed()) return;
		pass.setPipeline(element.pipeline());
		if (textures.texure0() != null) pass.bindTexture("Sampler0", textures.texure0(), textures.sampler0());
		if (textures.texure1() != null) pass.bindTexture("Sampler1", textures.texure1(), textures.sampler1());
		pass.setVertexBuffer(0, info.vertexBuffer().slice());
		pass.setIndexBuffer(info.indexBuffer(), info.indexType());
		pass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
	}

	public static void close() {
		if (layer == null) return;
		layer.vertices.close();
		layer.matrices.close();
		layer.view.close();
		layer.texture.close();
		layer = null;
	}
}
