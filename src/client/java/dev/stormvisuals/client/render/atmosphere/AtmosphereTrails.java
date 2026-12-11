package dev.stormvisuals.client.render.atmosphere;

import net.minecraft.client.player.LocalPlayer;

import java.nio.ByteBuffer;

/**
 * Tracks up to 64 real-time player footsteps &amp; jump-landing impacts in world space.
 * Feeds the GPU {@code Trails} UBO for:
 * <ul>
 *     <li>Rain mode: wet footprints + live expanding splash ripples on every step</li>
 *     <li>Snow mode: physically pressed 3D snowdrift trampling &amp; oriented boot cavities that slowly refill</li>
 * </ul>
 */
public final class AtmosphereTrails {
	public static final int MAX_TRAILS = 64;
	public static final int UBO_SIZE = MAX_TRAILS * 32; // 64 * (vec4 Pos + vec4 Meta) = 2048 bytes

	private final double[] posX = new double[MAX_TRAILS];
	private final double[] posY = new double[MAX_TRAILS];
	private final double[] posZ = new double[MAX_TRAILS];
	private final float[] age = new float[MAX_TRAILS];
	private final float[] dirX = new float[MAX_TRAILS];
	private final float[] dirZ = new float[MAX_TRAILS];
	private final float[] scale = new float[MAX_TRAILS];
	private final float[] strength = new float[MAX_TRAILS]; // <=1.2 normal boot print, >1.5 landing stomp
	private final boolean[] active = new boolean[MAX_TRAILS];

	private int cursor = 0;
	private double lastStepX = Double.NaN;
	private double lastStepY = Double.NaN;
	private double lastStepZ = Double.NaN;
	private boolean nextRightFoot = true;
	private boolean wasOnGround = true;
	private float peakAirFall = 0f;

	// Pending footstep kick events for AtmosphereWeatherParticles (water splash or snow puff)
	public interface StepKickListener {
		void onFootKick(double x, double y, double z, boolean heavyLanding);
	}

	public void reset() {
		for (int i = 0; i < MAX_TRAILS; i++) {
			this.active[i] = false;
		}
		this.lastStepX = Double.NaN;
		this.wasOnGround = true;
		this.peakAirFall = 0f;
	}

	public void update(LocalPlayer player, float dt, boolean snowMode, boolean footprintsEnabled, StepKickListener kickListener) {
		float maxLife = snowMode ? 28.0f : 9.0f;

		for (int i = 0; i < MAX_TRAILS; i++) {
			if (!this.active[i]) continue;
			this.age[i] += dt;
			if (this.age[i] >= maxLife) {
				this.active[i] = false;
			}
		}

		if (player == null || !footprintsEnabled || player.isSpectator()) {
			return;
		}

		double px = player.getX();
		double py = player.getY();
		double pz = player.getZ();
		boolean onGround = player.onGround() && !player.isInWater() && !player.isInLava();

		if (!onGround) {
			this.peakAirFall = Math.max(this.peakAirFall, (float) -player.getDeltaMovement().y);
			this.wasOnGround = false;
			return;
		}

		double vx = player.getDeltaMovement().x;
		double vz = player.getDeltaMovement().z;
		double horizSpeed = Math.sqrt(vx * vx + vz * vz);
		float yawRad = (float) Math.toRadians(player.getYRot());
		float fx = (horizSpeed > 0.02) ? (float) (vx / horizSpeed) : (float) -Math.sin(yawRad);
		float fz = (horizSpeed > 0.02) ? (float) (vz / horizSpeed) : (float) Math.cos(yawRad);
		// Right vector perpendicular to forward
		float rx = -fz;
		float rz = fx;

		// 1. Landing stomp after a jump/fall!
		if (!this.wasOnGround && this.peakAirFall > 0.14f) {
			float stomp = Math.clamp(1.65f + this.peakAirFall * 0.9f, 1.65f, 2.35f);
			// Stamp both square feet side-by-side on landing
			addStamp(px + rx * 0.165, py, pz + rz * 0.165, fx, fz, 1.12f, stomp);
			addStamp(px - rx * 0.165, py, pz - rz * 0.165, fx, fz, 1.12f, stomp);
			this.lastStepX = px;
			this.lastStepY = py;
			this.lastStepZ = pz;
			if (kickListener != null) {
				kickListener.onFootKick(px, py, pz, true);
			}
		}
		this.wasOnGround = true;
		this.peakAirFall = 0f;

		// 2. Regular walking/sprinting alternating left/right footsteps
		if (Double.isNaN(this.lastStepX)) {
			this.lastStepX = px;
			this.lastStepY = py;
			this.lastStepZ = pz;
			return;
		}

		double dx = px - this.lastStepX;
		double dy = py - this.lastStepY;
		double dz = pz - this.lastStepZ;
		double distSq = dx * dx + dz * dz;
		// Teleport / respawn guard
		if (distSq > 64.0 || Math.abs(dy) > 6.0) {
			this.lastStepX = px;
			this.lastStepY = py;
			this.lastStepZ = pz;
			return;
		}

		// Clean alternating left/right stride so individual square Minecraft footprints read crisply
		double stride = snowMode ? 0.44 : 0.48;
		if (distSq >= stride * stride) {
			float side = this.nextRightFoot ? 0.155f : -0.155f;
			this.nextRightFoot = !this.nextRightFoot;

			double sx = px + rx * side;
			double sz = pz + rz * side;
			float sc = snowMode ? 1.05f : 1.0f;
			addStamp(sx, py, sz, fx, fz, sc, 1.0f);

			this.lastStepX = px;
			this.lastStepY = py;
			this.lastStepZ = pz;

			if (kickListener != null) {
				kickListener.onFootKick(sx, py, sz, false);
			}
		}
	}

	private void addStamp(double x, double y, double z, float fx, float fz, float sc, float str) {
		int idx = this.cursor;
		this.cursor = (idx + 1) % MAX_TRAILS;
		this.posX[idx] = x;
		this.posY[idx] = y;
		this.posZ[idx] = z;
		this.age[idx] = 0f;
		this.dirX[idx] = fx;
		this.dirZ[idx] = fz;
		this.scale[idx] = sc;
		this.strength[idx] = str;
		this.active[idx] = true;
	}

	/**
	 * Packs active trails relative to meshOrigin into a 2048-byte std140 ByteBuffer.
	 * Returns count of active packed trails.
	 */
	public int writeToUbo(ByteBuffer buf, int originX, int originY, int originZ) {
		int count = 0;
		for (int i = 0; i < MAX_TRAILS; i++) {
			if (!this.active[i]) continue;
			float ox = (float) (this.posX[i] - originX);
			float oy = (float) (this.posY[i] - originY);
			float oz = (float) (this.posZ[i] - originZ);
			// Skip far-away stamps
			if (ox * ox + oz * oz > 40f * 40f) continue;

			int posOff = count * 16;
			buf.putFloat(posOff, ox);
			buf.putFloat(posOff + 4, oy);
			buf.putFloat(posOff + 8, oz);
			buf.putFloat(posOff + 12, this.age[i]);

			int metaOff = MAX_TRAILS * 16 + count * 16;
			buf.putFloat(metaOff, this.dirX[i]);
			buf.putFloat(metaOff + 4, this.dirZ[i]);
			buf.putFloat(metaOff + 8, this.scale[i]);
			buf.putFloat(metaOff + 12, this.strength[i]);
			count++;
		}
		return count;
	}
}
