package dev.stormvisuals.client.hud;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Instant, drift-free linear bossbar smoother.
 *
 * <p>Detects discrete server packet plateaus (filtering out vanilla {@code LerpingBossEvent}'s
 * 100ms micro-lerp), remembers the last known rate across cycles for zero-delay startup,
 * and continuously steers the linear speed so the bar never stalls and reaches 0%/100%
 * at the exact moment the server finishes.</p>
 */
public final class BossBarProgressSmoother {
	private static final class Track {
		float lastRaw;
		long lastRawMoveNanos;

		// Settled server packet tracking (after 100ms LerpingBossEvent finishes)
		float lastPacketVal;
		long lastPacketNanos;
		boolean hasPacket;
		boolean pendingSettle;

		float rate;          // progress units per second
		float lastKnownRate; // remembered across resets for instant start
		float display;
		boolean running;

		Track(float initial, long now) {
			this.lastRaw = initial;
			this.lastRawMoveNanos = now;
			this.lastPacketVal = initial;
			this.lastPacketNanos = now;
			this.hasPacket = true;
			this.pendingSettle = false;
			this.rate = 0f;
			this.lastKnownRate = 0f;
			this.display = initial;
			this.running = false;
		}
	}

	private static final Map<UUID, Track> TRACKS = new HashMap<>();
	private static float textPillWidthAnim = 90f;

	private BossBarProgressSmoother() {
	}

	public static float smoothTextWidth(float target, float dt) {
		textPillWidthAnim = dev.stormvisuals.client.gui.AnimUtil.damp(textPillWidthAnim, target, 14f, dt);
		return textPillWidthAnim;
	}

	public static float update(UUID id, float rawProgress, float dt) {
		float raw = Math.clamp(rawProgress, 0f, 1f);
		long now = System.nanoTime();

		Track t = TRACKS.get(id);
		if (t == null) {
			t = new Track(raw, now);
			TRACKS.put(id, t);
			return raw;
		}

		float stepDelta = raw - t.lastRaw;

		// Detect bossbar reset / new cycle (e.g., 0% -> 100% or 100% -> 0%)
		if (Math.abs(stepDelta) >= 0.35f) {
			t.lastRaw = raw;
			t.lastRawMoveNanos = now;
			t.lastPacketVal = raw;
			t.lastPacketNanos = now;
			t.hasPacket = true;
			t.pendingSettle = false;
			t.display = raw;

			// Immediately resume with remembered rate if direction matches the reset
			if (Math.abs(t.lastKnownRate) > 0.003f) {
				boolean startsFull = raw > 0.65f && t.lastKnownRate < 0f;
				boolean startsEmpty = raw < 0.35f && t.lastKnownRate > 0f;
				if (startsFull || startsEmpty) {
					t.rate = t.lastKnownRate;
					t.running = true;
				} else {
					t.rate = 0f;
					t.running = false;
				}
			} else {
				t.rate = 0f;
				t.running = false;
			}
			return t.display;
		}

		// Track raw movement
		if (Math.abs(stepDelta) > 0.0004f) {
			// If direction reversed mid-way, reset rate
			if (t.running && Math.signum(stepDelta) != Math.signum(t.rate)) {
				t.rate = 0f;
				t.running = false;
				t.lastPacketVal = raw;
				t.lastPacketNanos = now;
			}
			t.lastRaw = raw;
			t.lastRawMoveNanos = now;
			t.pendingSettle = true;

			// Instant initial estimate on first movement if we don't have a rate yet
			if (!t.running && t.hasPacket) {
				float dtFirst = (now - t.lastPacketNanos) / 1_000_000_000.0f;
				float dFirst = raw - t.lastPacketVal;
				if (dtFirst >= 0.15f && Math.abs(dFirst) >= 0.008f) {
					float est = Math.clamp(dFirst / dtFirst, -0.8f, 0.8f);
					t.rate = est;
					t.lastKnownRate = est;
					t.running = true;
				}
			}
		}

		float sinceMove = (now - t.lastRawMoveNanos) / 1_000_000_000.0f;

		// Once LerpingBossEvent's 100ms lerp settles (~125ms without raw change), lock in the exact server packet!
		if (t.pendingSettle && sinceMove >= 0.125f) {
			t.pendingSettle = false;
			if (t.hasPacket) {
				float packetDt = (t.lastRawMoveNanos - t.lastPacketNanos) / 1_000_000_000.0f;
				float packetDelta = raw - t.lastPacketVal;
				if (packetDt >= 0.20f && packetDt <= 5.0f && Math.abs(packetDelta) >= 0.004f) {
					float exactRate = Math.clamp(packetDelta / packetDt, -1.0f, 1.0f);
					t.rate = t.running ? (t.rate + (exactRate - t.rate) * 0.55f) : exactRate;
					t.lastKnownRate = t.rate;
					t.running = true;
				}
			}
			t.lastPacketVal = raw;
			t.lastPacketNanos = t.lastRawMoveNanos;
			t.hasPacket = true;
		}

		// If server truly stopped sending updates for > 2.6s, settle cleanly on raw
		if (sinceMove > 2.6f) {
			t.running = false;
			t.rate = 0f;
			t.display = raw;
			t.lastPacketVal = raw;
			t.lastPacketNanos = now;
			return raw;
		}

		if (t.running) {
			float sincePacket = Math.max(0f, (now - t.lastPacketNanos) / 1_000_000_000.0f);
			// True server-synced linear target right now
			float expected = Math.clamp(t.lastPacketVal + t.rate * sincePacket, 0f, 1f);
			float error = expected - t.display;

			// Gently adjust linear speed so display stays phase-locked and finishes right on time (never early/late)
			float adjustedRate = t.rate + error * 1.6f;
			// Keep monotonic direction so it never jitters backward or pauses
			if (t.rate < 0f) {
				adjustedRate = Math.min(adjustedRate, t.rate * 0.35f);
			} else if (t.rate > 0f) {
				adjustedRate = Math.max(adjustedRate, t.rate * 0.35f);
			}

			t.display = Math.clamp(t.display + adjustedRate * dt, 0f, 1f);

			// Never sit at completely empty (0.0) or full (1.0) while the server still has progress remaining
			if (t.rate < 0f && raw > 0.005f && t.display < 0.008f) {
				t.display = 0.008f;
			} else if (t.rate > 0f && raw < 0.995f && t.display > 0.992f) {
				t.display = 0.992f;
			}
		} else {
			float diff = raw - t.display;
			t.display += diff * Math.min(1f, 8f * dt);
		}

		return t.display;
	}

	public static void clear() {
		TRACKS.clear();
	}
}
