package dev.stormvisuals.client.render.visuals;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Optional;

public final class MotionBlurRenderer implements AutoCloseable {
	private static final float MAX_EXPOSURE_SECONDS = 1.0f / 55.0f;
	private static final float START_BLUR_SPEED = 0.30f;
	private static final float FULL_BLUR_SPEED = 2.7f;
	private static final float MAX_ANGULAR_SPEED = 5.6f;

	private final Quaternionf lastOrientation = new Quaternionf();
	private final Quaternionf rotationDelta = new Quaternionf();
	private final Vector3f angularVelocity = new Vector3f();
	private final Vector3f smoothedVelocity = new Vector3f();
	private GpuTexture sourceTexture;
	private GpuTexture frameTexture;
	private GpuTextureView frameView;
	private long lastFrameNanos;
	private Entity lastCameraEntity;
	private CameraType lastCameraType;

	public void render(GameRenderer renderer) {
		dev.stormvisuals.client.render.atmosphere.AtmosphereRenderer.renderWorldSafe(renderer);

		ModuleManager modules = ModuleManager.get();
		float strength = modules.motionBlurStrength.get();
		if (!modules.motionBlur.isEnabled() || strength <= 0f) {
			close();
			return;
		}

		Minecraft client = Minecraft.getInstance();
		CameraRenderState camera = renderer.gameRenderState().levelRenderState.cameraRenderState;
		if (client.gui.screen() != null || client.gui.overlay() != null || !camera.initialized || camera.isPanoramicMode) {
			resetRotation();
			return;
		}

		if (trackRotation(camera.orientation, client.getCameraEntity(), client.options.getCameraType())) {
			// Angular speeds are in radians per second, so slow aiming stays sharp at any FPS.
			float speed = this.smoothedVelocity.length();
			float ramp = Math.clamp((speed - START_BLUR_SPEED) / (FULL_BLUR_SPEED - START_BLUR_SPEED), 0f, 1f);
			float exposure = MAX_EXPOSURE_SECONDS * strength * 0.01f * ramp * ramp * (3f - 2f * ramp);
			if (exposure > 0f) {
				SafeRenderGuard.run("MotionBlur", () -> blurFrame(renderer.mainRenderTarget(), camera, exposure));
			}
		}
	}

	private boolean trackRotation(Quaternionf orientation, Entity entity, CameraType cameraType) {
		long now = System.nanoTime();
		long elapsed = now - this.lastFrameNanos;
		boolean continuous = this.lastFrameNanos != 0L && elapsed > 0L && elapsed < 150_000_000L
			&& entity == this.lastCameraEntity && cameraType == this.lastCameraType;
		this.lastOrientation.conjugate(this.rotationDelta).mul(orientation);
		this.lastOrientation.set(orientation);
		this.lastCameraEntity = entity;
		this.lastCameraType = cameraType;
		this.lastFrameNanos = now;

		float seconds = elapsed * 1.0e-9f;
		this.angularVelocity.set(this.rotationDelta.x, this.rotationDelta.y, this.rotationDelta.z);
		float sinHalfAngle = this.angularVelocity.length();
		float angle = (float) (2.0 * Math.atan2(sinHalfAngle, Math.abs(this.rotationDelta.w)));
		if (!continuous || angle > 0.8f || angle <= START_BLUR_SPEED * seconds) {
			this.smoothedVelocity.zero();
			return false;
		}

		float speed = Math.min(angle / seconds, MAX_ANGULAR_SPEED);
		this.angularVelocity.mul(Math.copySign(speed / sinHalfAngle, this.rotationDelta.w));
		if (this.smoothedVelocity.dot(this.angularVelocity) <= 0f) {
			this.smoothedVelocity.set(this.angularVelocity);
		} else {
			float response = (float) -Math.expm1(-seconds * 55f);
			this.smoothedVelocity.lerp(this.angularVelocity, response);
		}
		return true;
	}

	private void blurFrame(RenderTarget target, CameraRenderState camera, float exposure) {
		if (target == null) {
			return;
		}
		GpuTexture colorTexture = target.getColorTexture();
		GpuTextureView colorView = target.getColorTextureView();
		if (colorTexture == null || colorView == null || colorTexture.isClosed() || colorView.isClosed()) {
			return;
		}
		if ((colorTexture.usage() & GpuTexture.USAGE_COPY_SRC) == 0) {
			return;
		}

		var device = RenderSystem.getDevice();
		if (device == null) {
			return;
		}
		if (this.sourceTexture != colorTexture || this.frameTexture == null || this.frameTexture.isClosed()) {
			releaseTexture();
			this.frameTexture = device.createTexture("StormVisuals Motion Blur Frame",
				GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				colorTexture.getFormat(), target.width, target.height, 1, 1);
			this.frameView = device.createTextureView(this.frameTexture);
			this.sourceTexture = colorTexture;
		}

		CommandEncoder encoder = device.createCommandEncoder();
		encoder.copyTextureToTexture(colorTexture, this.frameTexture, 0, 0, 0, 0, 0, target.width, target.height);
		GpuBufferSlice config;
		try (var mapped = encoder.transientMemory().allocateGpuMapped(32,
			device.getDeviceInfo().limits().minUniformOffsetAlignment(), GpuBuffer.USAGE_UNIFORM)) {
			mapped.data()
				.putFloat(0, this.smoothedVelocity.x * exposure)
				.putFloat(4, this.smoothedVelocity.y * exposure)
				.putFloat(8, this.smoothedVelocity.z * exposure)
				.putFloat(16, camera.projectionMatrix.m00())
				.putFloat(20, camera.projectionMatrix.m11());
			config = mapped.slice();
		}
		try (RenderPass pass = encoder.createRenderPass(() -> "StormVisuals Motion Blur", colorView, Optional.empty())) {
			pass.setPipeline(StormRenderPipelines.MOTION_BLUR);
			pass.bindTexture("Sampler0", this.frameView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			pass.setUniform("MotionBlur", config);
			pass.draw(3, 1, 0, 0);
		}
	}

	private void releaseTexture() {
		if (this.frameView != null) this.frameView.close();
		if (this.frameTexture != null) this.frameTexture.close();
		this.frameView = null;
		this.frameTexture = null;
		this.sourceTexture = null;
	}

	private void resetRotation() {
		this.lastFrameNanos = 0L;
		this.lastCameraEntity = null;
		this.lastCameraType = null;
		this.smoothedVelocity.zero();
	}

	@Override
	public void close() {
		dev.stormvisuals.client.render.atmosphere.AtmosphereRenderer.close();
		releaseTexture();
		resetRotation();
	}
}
