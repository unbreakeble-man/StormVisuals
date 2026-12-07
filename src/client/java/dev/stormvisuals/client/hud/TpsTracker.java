package dev.stormvisuals.client.hud;

/**
 * Tracks real live server TPS by measuring game-time delta across incoming
 * {@code ClientboundSetTimePacket} updates with a smooth moving average.
 */
public final class TpsTracker {
	private static final int WINDOW = 8;
	private static final float[] SAMPLES = new float[WINDOW];

	private static long lastGameTime = -1L;
	private static long lastPacketNanos = -1L;
	private static int sampleIndex = 0;
	private static int sampleCount = 0;
	private static float currentTps = 20.0f;

	private TpsTracker() {
	}

	public static void onTimePacket(long gameTime) {
		long now = System.nanoTime();
		if (lastGameTime >= 0L && lastPacketNanos >= 0L) {
			long deltaTicks = gameTime - lastGameTime;
			double elapsedSec = (now - lastPacketNanos) / 1_000_000_000.0;
			if (deltaTicks > 0L && deltaTicks <= 400L && elapsedSec > 0.05 && elapsedSec < 15.0) {
				float tps = (float) Math.clamp(deltaTicks / elapsedSec, 0.0, 20.0);
				SAMPLES[sampleIndex] = tps;
				sampleIndex = (sampleIndex + 1) % WINDOW;
				sampleCount = Math.min(sampleCount + 1, WINDOW);

				float sum = 0f;
				for (int i = 0; i < sampleCount; i++) {
					sum += SAMPLES[i];
				}
				currentTps = Math.clamp(sum / sampleCount, 0.0f, 20.0f);
			}
		}
		lastGameTime = gameTime;
		lastPacketNanos = now;
	}

	public static void reset() {
		lastGameTime = -1L;
		lastPacketNanos = -1L;
		sampleIndex = 0;
		sampleCount = 0;
		currentTps = 20.0f;
	}

	public static float getTps() {
		return currentTps;
	}
}
