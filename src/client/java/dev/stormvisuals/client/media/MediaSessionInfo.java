package dev.stormvisuals.client.media;

import java.util.List;
import java.util.Locale;

/**
 * Immutable snapshot of the currently active media playback session on Windows (GSMTC).
 * Pure Java 25 (zero Minecraft dependencies) — usable both standalone and inside StormVisuals HUD.
 */
public record MediaSessionInfo(
	String appId,
	String appName,
	String title,
	String artist,
	String album,
	PlaybackState state,
	long positionMs,
	long durationMs,
	long lastUpdatedEpochMs,
	double playbackRate,
	long capturedAtEpochMs,
	byte[] thumbnailBytes,
	List<SessionSummary> allSessions
) {
	public static final MediaSessionInfo EMPTY = new MediaSessionInfo(
		"", "", "", "", "", PlaybackState.CLOSED,
		0L, 0L, 0L, 1.0, 0L, null, List.of()
	);

	public enum PlaybackState {
		PLAYING("Playing", "Играет"),
		PAUSED("Paused", "На паузе"),
		STOPPED("Stopped", "Остановлено"),
		CHANGING("Changing", "Переключение"),
		OPENED("Opened", "Открыто"),
		CLOSED("Closed", "Нет музыки"),
		UNKNOWN("Unknown", "Неизвестно");

		public final String labelEn;
		public final String labelRu;

		PlaybackState(String labelEn, String labelRu) {
			this.labelEn = labelEn;
			this.labelRu = labelRu;
		}

		public static PlaybackState parse(String raw) {
			if (raw == null || raw.isBlank()) return UNKNOWN;
			return switch (raw.trim().toLowerCase(Locale.ROOT)) {
				case "playing" -> PLAYING;
				case "paused" -> PAUSED;
				case "stopped" -> STOPPED;
				case "changing" -> CHANGING;
				case "opened" -> OPENED;
				case "closed" -> CLOSED;
				default -> UNKNOWN;
			};
		}
	}

	/** Compact summary of each open media session on the PC (e.g., Spotify + Chrome YouTube). */
	public record SessionSummary(
		String appId,
		String appName,
		String title,
		String artist,
		PlaybackState state
	) {
	}

	public boolean hasTrack() {
		return this.title != null && !this.title.isBlank();
	}

	public boolean isPlaying() {
		return this.state == PlaybackState.PLAYING;
	}

	public boolean hasThumbnail() {
		return this.thumbnailBytes != null && this.thumbnailBytes.length > 0;
	}

	/**
	 * Computes the exact live playback position in milliseconds by interpolating from Windows'
	 * {@code LastUpdatedTime} when actively playing. Smooth at 60+ FPS with zero polling jitter.
	 */
	public long livePositionMs() {
		long pos = Math.max(0L, this.positionMs);
		if (this.state == PlaybackState.PLAYING) {
			long refTime = this.lastUpdatedEpochMs > 0L ? this.lastUpdatedEpochMs : this.capturedAtEpochMs;
			if (refTime > 0L) {
				long elapsed = Math.max(0L, System.currentTimeMillis() - refTime);
				double rate = this.playbackRate > 0.05 ? this.playbackRate : 1.0;
				pos += Math.round(elapsed * rate);
			}
		}
		if (this.durationMs > 0L) {
			return Math.clamp(pos, 0L, this.durationMs);
		}
		return pos;
	}

	/** Normalized playback progress in {@code [0.0, 1.0]}. */
	public float progress() {
		if (this.durationMs <= 0L) {
			return 0f;
		}
		return Math.clamp((float) livePositionMs() / (float) this.durationMs, 0f, 1f);
	}

	public long remainingMs() {
		if (this.durationMs <= 0L) return 0L;
		return Math.max(0L, this.durationMs - livePositionMs());
	}

	public String formattedPosition() {
		return formatTime(livePositionMs());
	}

	public String formattedDuration() {
		return formatTime(this.durationMs);
	}

	public String formattedRemaining() {
		return "-" + formatTime(remainingMs());
	}

	public String displayTrackLine() {
		if (!hasTrack()) return "Ничего не играет";
		if (this.artist != null && !this.artist.isBlank()) {
			return this.artist + " - " + this.title;
		}
		return this.title;
	}

	public String trackKey() {
		return (this.appId == null ? "" : this.appId) + "|" + (this.title == null ? "" : this.title) + "|" + (this.artist == null ? "" : this.artist);
	}

	/** Renders a sleek Unicode progress bar for terminal output. */
	public String progressBar(int width) {
		int len = Math.max(8, width);
		int filled = Math.clamp(Math.round(progress() * (len - 1)), 0, len - 1);
		StringBuilder sb = new StringBuilder(len);
		for (int i = 0; i < len; i++) {
			if (i < filled) sb.append('=');
			else if (i == filled) sb.append('o');
			else sb.append('-');
		}
		return sb.toString();
	}

	public static String formatTime(long ms) {
		if (ms <= 0L) return "0:00";
		long totalSec = ms / 1000L;
		long hours = totalSec / 3600L;
		long mins = (totalSec % 3600L) / 60L;
		long secs = totalSec % 60L;
		if (hours > 0L) {
			return String.format(Locale.ROOT, "%d:%02d:%02d", hours, mins, secs);
		}
		return String.format(Locale.ROOT, "%d:%02d", mins, secs);
	}

	/** Maps raw Windows AppUserModelIDs (e.g. Spotify.exe, Chrome AUMID, Yandex Music) to clean display names. */
	public static String resolveFriendlyAppName(String rawAppId) {
		if (rawAppId == null || rawAppId.isBlank()) return "Unknown";
		String low = rawAppId.toLowerCase(Locale.ROOT);
		if (low.contains("spotify")) return "Spotify";
		if (low.contains("yandex.music") || low.contains("yandexmusic")) return "Yandex Music";
		if (low.contains("yandex") && (low.contains("browser") || low.contains("yandex.exe"))) return "Yandex Browser";
		if (low.contains("chrome")) return "Google Chrome";
		if (low.contains("msedge") || low.contains("edge")) return "Microsoft Edge";
		if (low.contains("firefox") || low.contains("308046b0af4a39cb")) return "Firefox";
		if (low.contains("opera")) return "Opera";
		if (low.contains("brave")) return "Brave";
		if (low.contains("vivaldi")) return "Vivaldi";
		if (low.contains("telegram")) return "Telegram";
		if (low.contains("discord")) return "Discord";
		if (low.contains("vlc")) return "VLC";
		if (low.contains("aimp")) return "AIMP";
		if (low.contains("foobar")) return "foobar2000";
		if (low.contains("applemusic") || low.contains("apple.music")) return "Apple Music";
		if (low.contains("itunes")) return "iTunes";
		if (low.contains("zunemusic") || low.contains("mediaplayer")) return "Media Player";
		if (low.contains("vk")) return "VK Music";
		if (low.contains("soundcloud")) return "SoundCloud";

		// Fallback: strip path / package suffix / .exe
		String cleaned = rawAppId;
		int bang = cleaned.indexOf('!');
		if (bang > 0) cleaned = cleaned.substring(0, bang);
		int slash = Math.max(cleaned.lastIndexOf('\\'), cleaned.lastIndexOf('/'));
		if (slash >= 0 && slash + 1 < cleaned.length()) cleaned = cleaned.substring(slash + 1);
		if (cleaned.toLowerCase(Locale.ROOT).endsWith(".exe")) {
			cleaned = cleaned.substring(0, cleaned.length() - 4);
		}
		int dot = cleaned.lastIndexOf('.');
		if (dot > 0 && cleaned.length() > 18) {
			cleaned = cleaned.substring(dot + 1);
		}
		return cleaned.isBlank() ? rawAppId : cleaned;
	}
}
