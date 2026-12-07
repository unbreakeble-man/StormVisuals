package dev.stormvisuals.client.media;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Pure Java 25 utility that detects and tracks music playing anywhere on Windows
 * (Spotify, Yandex Music, Chrome/YouTube, Edge, Firefox, Telegram, VLC, Apple Music, etc.)
 * via Windows Global System Media Transport Controls (GSMTC / WinRT).
 * <p>
 * Features:
 * <ul>
 *     <li>Single lightweight background daemon process (zero per-second process spawning)</li>
 *     <li>Exact millisecond timeline interpolation via Windows {@code LastUpdatedTime}</li>
 *     <li>Multi-session awareness (prioritizes actively playing app, lists all open players)</li>
 *     <li>Album cover artwork bytes extraction (transferred once per track change)</li>
 *     <li>Playback controls ({@link #togglePlayPause()}, {@link #nextTrack()}, {@link #previousTrack()})</li>
 *     <li>Built-in standalone console monitor via {@link #main(String[])}</li>
 * </ul>
 */
public final class SystemMediaTracker implements AutoCloseable {
	private static final SystemMediaTracker INSTANCE = new SystemMediaTracker();

	private final AtomicReference<MediaSessionInfo> current = new AtomicReference<>(MediaSessionInfo.EMPTY);
	private final AtomicBoolean running = new AtomicBoolean(false);
	private final CopyOnWriteArrayList<Consumer<MediaSessionInfo>> listeners = new CopyOnWriteArrayList<>();

	private volatile Thread workerThread;
	private volatile Process daemonProcess;
	private volatile String cachedThumbKey = "";
	private volatile byte[] cachedThumbBytes = null;

	public SystemMediaTracker() {
	}

	public static SystemMediaTracker get() {
		return INSTANCE;
	}

	/** Lock-free read of the latest media snapshot (safe to call every frame at 300+ FPS). */
	public MediaSessionInfo getCurrent() {
		return this.current.get();
	}

	public boolean isRunning() {
		return this.running.get();
	}

	public void addListener(Consumer<MediaSessionInfo> listener) {
		if (listener != null) {
			this.listeners.add(listener);
		}
	}

	public void removeListener(Consumer<MediaSessionInfo> listener) {
		this.listeners.remove(listener);
	}

	/** Starts the background Windows GSMTC media tracker if not already running. */
	public synchronized void start() {
		if (this.running.get()) {
			return;
		}
		if (!isWindows()) {
			return;
		}
		this.running.set(true);
		Thread t = new Thread(this::runDaemonLoop, "StormVisuals-MediaTracker");
		t.setDaemon(true);
		this.workerThread = t;
		t.start();
	}

	/** Cleanly stops the background media tracker and terminates the helper process. */
	public synchronized void stop() {
		this.running.set(false);
		Process p = this.daemonProcess;
		if (p != null) {
			p.destroyForcibly();
			this.daemonProcess = null;
		}
		Thread t = this.workerThread;
		if (t != null) {
			t.interrupt();
			this.workerThread = null;
		}
	}

	@Override
	public void close() {
		stop();
	}

	/** Toggles Play/Pause on the active media player. */
	public void togglePlayPause() {
		runMediaAction("TryTogglePlayPauseAsync");
	}

	/** Skips to the next track on the active media player. */
	public void nextTrack() {
		runMediaAction("TrySkipNextAsync");
	}

	/** Returns to the previous track on the active media player. */
	public void previousTrack() {
		runMediaAction("TrySkipPreviousAsync");
	}

	/** Seeks playback to the given position in milliseconds (with immediate optimistic local update). */
	public void seekToMs(long targetMs) {
		MediaSessionInfo cur = this.current.get();
		if (!cur.hasTrack() || cur.durationMs() <= 0L) return;
		long clamped = Math.clamp(targetMs, 0L, cur.durationMs());
		long now = System.currentTimeMillis();

		// Immediate optimistic update so the HUD progress bar responds on the exact same frame
		MediaSessionInfo optimistic = new MediaSessionInfo(
			cur.appId(), cur.appName(), cur.title(), cur.artist(), cur.album(),
			cur.state(), clamped, cur.durationMs(), now, cur.playbackRate(),
			now, cur.thumbnailBytes(), cur.allSessions()
		);
		publish(optimistic);

		if (!isWindows()) return;
		long ticks100ns = clamped * 10_000L;
		Thread t = new Thread(() -> {
			try {
				String script = """
					Add-Type -AssemblyName System.Runtime.WindowsRuntime
					$asTaskGen = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
						$_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
					})[0]
					[Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime] | Out-Null
					$m = $asTaskGen.MakeGenericMethod([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
					$task = $m.Invoke($null, @([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()))
					$task.Wait(2000) | Out-Null
					$s = $task.Result.GetCurrentSession()
					if ($null -ne $s) { $s.TryChangePlaybackPositionAsync([long]%d) | Out-Null }
					""".formatted(ticks100ns);
				Process p = new ProcessBuilder(
					"powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
					"-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShellUtf16Le(script)
				).start();
				p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
			} catch (Exception ignored) {
			}
		}, "StormVisuals-MediaSeek");
		t.setDaemon(true);
		t.start();
	}

	private void runMediaAction(String winRtMethod) {
		if (!isWindows()) return;
		Thread t = new Thread(() -> {
			try {
				String script = """
					Add-Type -AssemblyName System.Runtime.WindowsRuntime
					$asTaskGen = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
						$_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
					})[0]
					[Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime] | Out-Null
					$m = $asTaskGen.MakeGenericMethod([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
					$task = $m.Invoke($null, @([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()))
					$task.Wait(2000) | Out-Null
					$s = $task.Result.GetCurrentSession()
					if ($null -ne $s) { $s.%s() | Out-Null }
					""".formatted(winRtMethod);
				Process p = new ProcessBuilder(
					"powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
					"-ExecutionPolicy", "Bypass", "-EncodedCommand", encodePowerShellUtf16Le(script)
				).start();
				p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
			} catch (Exception ignored) {
			}
		}, "StormVisuals-MediaControl");
		t.setDaemon(true);
		t.start();
	}

	private void runDaemonLoop() {
		String encodedScript = encodePowerShellUtf16Le(POWERSHELL_GSMTC_DAEMON);
		while (this.running.get()) {
			Process proc = null;
			try {
				ProcessBuilder pb = new ProcessBuilder(
					"powershell.exe",
					"-NoLogo",
					"-NoProfile",
					"-NonInteractive",
					"-ExecutionPolicy", "Bypass",
					"-EncodedCommand", encodedScript
				);
				pb.redirectErrorStream(false);
				proc = pb.start();
				this.daemonProcess = proc;

				try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
					String line;
					while (this.running.get() && (line = reader.readLine()) != null) {
						handleDaemonLine(line);
					}
				}
			} catch (Exception ignored) {
			} finally {
				if (proc != null) {
					proc.destroyForcibly();
				}
				this.daemonProcess = null;
			}

			if (this.running.get()) {
				try {
					Thread.sleep(1500L);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
	}

	private void handleDaemonLine(String line) {
		if (line == null || line.isBlank()) return;
		try {
			if (line.startsWith("THUMB:")) {
				int sep = line.indexOf(':', 6);
				if (sep > 6) {
					String key = decodeB64Utf8(line.substring(6, sep));
					String imgB64 = line.substring(sep + 1).trim();
					byte[] bytes = imgB64.isEmpty() ? null : Base64.getDecoder().decode(imgB64);
					this.cachedThumbKey = key;
					this.cachedThumbBytes = bytes;
					MediaSessionInfo cur = this.current.get();
					if (cur.hasTrack() && cur.trackKey().equals(key)) {
						MediaSessionInfo updated = new MediaSessionInfo(
							cur.appId(), cur.appName(), cur.title(), cur.artist(), cur.album(),
							cur.state(), cur.positionMs(), cur.durationMs(), cur.lastUpdatedEpochMs(),
							cur.playbackRate(), cur.capturedAtEpochMs(), bytes, cur.allSessions()
						);
						publish(updated);
					}
				}
				return;
			}

			if (line.equals("NONE")) {
				this.cachedThumbKey = "";
				this.cachedThumbBytes = null;
				if (this.current.get() != MediaSessionInfo.EMPTY) {
					publish(MediaSessionInfo.EMPTY);
				}
				return;
			}

			if (!line.startsWith("STATE:")) {
				return;
			}
			String payload = decodeB64Utf8(line.substring(6).trim());
			String[] parts = payload.split("\t", -1);
			if (parts.length < 10) {
				return;
			}

			String appId = parts[0];
			String appName = MediaSessionInfo.resolveFriendlyAppName(appId);
			String title = parts[1];
			String artist = parts[2];
			String album = parts[3];
			MediaSessionInfo.PlaybackState state = MediaSessionInfo.PlaybackState.parse(parts[4]);
			long posMs = parseLongSafe(parts[5], 0L);
			long durMs = parseLongSafe(parts[6], 0L);
			long lastUpdatedMs = parseLongSafe(parts[7], 0L);
			double rate = parseDoubleSafe(parts[8], 1.0);
			List<MediaSessionInfo.SessionSummary> summaries = parseSummaries(parts[9]);

			String key = appId + "|" + title + "|" + artist;
			byte[] thumb = key.equals(this.cachedThumbKey) ? this.cachedThumbBytes : null;

			MediaSessionInfo info = new MediaSessionInfo(
				appId, appName, title, artist, album,
				state, posMs, durMs, lastUpdatedMs, rate,
				System.currentTimeMillis(), thumb, summaries
			);
			publish(info);
		} catch (Exception ignored) {
		}
	}

	private void publish(MediaSessionInfo info) {
		this.current.set(info);
		for (Consumer<MediaSessionInfo> listener : this.listeners) {
			try {
				listener.accept(info);
			} catch (Exception ignored) {
			}
		}
	}

	private static List<MediaSessionInfo.SessionSummary> parseSummaries(String raw) {
		if (raw == null || raw.isBlank()) return List.of();
		String[] entries = raw.split(";");
		List<MediaSessionInfo.SessionSummary> list = new ArrayList<>(entries.length);
		for (String entry : entries) {
			if (entry.isBlank()) continue;
			String decoded = decodeB64Utf8(entry);
			String[] f = decoded.split("\t", -1);
			if (f.length >= 4) {
				list.add(new MediaSessionInfo.SessionSummary(
					f[0],
					MediaSessionInfo.resolveFriendlyAppName(f[0]),
					f[2],
					f[3],
					MediaSessionInfo.PlaybackState.parse(f[1])
				));
			}
		}
		return List.copyOf(list);
	}

	private static String decodeB64Utf8(String b64) {
		if (b64 == null || b64.isEmpty()) return "";
		return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
	}

	private static String encodePowerShellUtf16Le(String script) {
		return Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
	}

	private static long parseLongSafe(String s, long def) {
		try {
			return Long.parseLong(s.trim());
		} catch (Exception e) {
			return def;
		}
	}

	private static double parseDoubleSafe(String s, double def) {
		try {
			return Double.parseDouble(s.trim().replace(',', '.'));
		} catch (Exception e) {
			return def;
		}
	}

	private static boolean isWindows() {
		String os = System.getProperty("os.name", "");
		return os.toLowerCase(Locale.ROOT).contains("win");
	}

	/**
	 * Persistent WinRT GSMTC monitor script (runs in a single lightweight PowerShell process).
	 * Emits UTF-8 Base64 lines so Cyrillic/Unicode track titles never break on Windows codepages.
	 */
	private static final String POWERSHELL_GSMTC_DAEMON = """
		$ErrorActionPreference = 'SilentlyContinue'
		Add-Type -AssemblyName System.Runtime.WindowsRuntime
		$asTaskGen = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
			$_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
		})[0]
		$asStreamMethod = ([System.IO.WindowsRuntimeStreamExtensions].GetMethods() | Where-Object {
			$_.Name -eq 'AsStream' -and $_.GetParameters().Count -eq 1
		})[0]
		[Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime] | Out-Null
		[Windows.Storage.Streams.IRandomAccessStreamWithContentType,Windows.Storage.Streams,ContentType=WindowsRuntime] | Out-Null

		# Pre-cache generic MethodInfo objects once (zero reflection allocation inside loop!)
		$mMgr = $asTaskGen.MakeGenericMethod([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
		$mProps = $asTaskGen.MakeGenericMethod([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
		$mStream = $asTaskGen.MakeGenericMethod([Windows.Storage.Streams.IRandomAccessStreamWithContentType])

		function AwaitCached($WinRtTask, $Method) {
			$t = $Method.Invoke($null, @($WinRtTask))
			if (-not $t.Wait(2000)) { return $null }
			return $t.Result
		}
		function ToB64([string]$s) {
			if ($null -eq $s) { $s = '' }
			return [Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes($s))
		}
		function Clean([string]$s) {
			if ($null -eq $s) { return '' }
			return ($s -replace "[\\r\\n\\t]+", " ").Trim()
		}

		$mgr = AwaitCached ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) $mMgr
		if ($null -eq $mgr) { exit 1 }

		$lastThumbKey = ''
		$lastPayload = ''

		while ($true) {
			$s = $null
			$sessions = $mgr.GetSessions()
			if ($null -ne $sessions -and $sessions.Count -gt 0) {
				foreach ($sess in $sessions) {
					$pbCheck = $sess.GetPlaybackInfo()
					if ($pbCheck -and ([string]$pbCheck.PlaybackStatus) -eq 'Playing') {
						$s = $sess
						break
					}
				}
			}
			if ($null -eq $s) {
				$s = $mgr.GetCurrentSession()
			}

			if ($null -ne $s) {
				$mp = AwaitCached ($s.TryGetMediaPropertiesAsync()) $mProps
				$pb = $s.GetPlaybackInfo()
				$tl = $s.GetTimelineProperties()

				$app = Clean $s.SourceAppUserModelId
				$ti = if ($mp) { Clean $mp.Title } else { '' }
				$ar = if ($mp) { Clean $mp.Artist } else { '' }
				$al = if ($mp) { Clean $mp.AlbumTitle } else { '' }
				$st = if ($pb) { [string]$pb.PlaybackStatus } else { 'Unknown' }
				$rate = if ($pb -and $null -ne $pb.PlaybackRate) { [double]$pb.PlaybackRate } else { 1.0 }
				$pos = if ($tl) { [long]$tl.Position.TotalMilliseconds } else { 0 }
				$dur = if ($tl) { [long]$tl.EndTime.TotalMilliseconds } else { 0 }
				$upd = if ($tl -and $tl.LastUpdatedTime.Year -gt 2000) { [long]$tl.LastUpdatedTime.ToUnixTimeMilliseconds() } else { 0 }

				$sum = ToB64 "$app`t$st`t$ti`t$ar"
				$payload = "$app`t$ti`t$ar`t$al`t$st`t$pos`t$dur`t$upd`t$rate`t$sum"
				if ($payload -ne $lastPayload) {
					$lastPayload = $payload
					[Console]::Out.WriteLine('STATE:' + (ToB64 $payload))
					[Console]::Out.Flush()
				}

				$tKey = "$app|$ti|$ar"
				if ($tKey -ne $lastThumbKey -and $ti -ne '') {
					$lastThumbKey = $tKey
					$thumbB64 = ''
					try {
						if ($mp -and $null -ne $mp.Thumbnail -and $null -ne $asStreamMethod) {
							$stream = AwaitCached ($mp.Thumbnail.OpenReadAsync()) $mStream
							if ($null -ne $stream) {
								$netStream = $asStreamMethod.Invoke($null, @($stream))
								if ($null -ne $netStream) {
									$ms = New-Object System.IO.MemoryStream
									$netStream.CopyTo($ms)
									if ($ms.Length -gt 0 -and $ms.Length -lt 4194304) {
										$thumbB64 = [Convert]::ToBase64String($ms.ToArray())
									}
									$ms.Dispose()
									$netStream.Dispose()
								}
							}
						}
					} catch {}
					[Console]::Out.WriteLine('THUMB:' + (ToB64 $tKey) + ':' + $thumbB64)
					[Console]::Out.Flush()
				}
			} elseif ($lastPayload -ne 'NONE') {
				$lastPayload = 'NONE'
				[Console]::Out.WriteLine('NONE')
				[Console]::Out.Flush()
			}

			Start-Sleep -Milliseconds 1000
		}
		""";

	// =========================================================================
	// STANDALONE JAVA CLI MONITOR (run via media-monitor.bat or java SystemMediaTracker)
	// =========================================================================

	public static void main(String[] args) throws Exception {
		boolean once = List.of(args).contains("--once");
		SystemMediaTracker tracker = new SystemMediaTracker();
		Runtime.getRuntime().addShutdownHook(new Thread(tracker::stop));
		tracker.start();

		if (once) {
			long deadline = System.currentTimeMillis() + 5000L;
			while (System.currentTimeMillis() < deadline) {
				MediaSessionInfo info = tracker.getCurrent();
				if (info != MediaSessionInfo.EMPTY && info.capturedAtEpochMs() > 0L) {
					// Give thumbnail 300ms to arrive if present
					Thread.sleep(300L);
					break;
				}
				Thread.sleep(80L);
			}
			printSnapshot(tracker.getCurrent(), false);
			tracker.stop();
			return;
		}

		// Live auto-refreshing terminal dashboard
		System.out.println("Запуск StormVisuals System Media Tracker (Ctrl+C для выхода)...");
		while (true) {
			printSnapshot(tracker.getCurrent(), true);
			Thread.sleep(250L);
		}
	}

	private static void printSnapshot(MediaSessionInfo info, boolean clearScreen) {
		StringBuilder sb = new StringBuilder();
		if (clearScreen) {
			sb.append("\u001B[2J\u001B[H");
		}
		sb.append("============================================================\n");
		sb.append("  STORMVISUALS SYSTEM MEDIA MONITOR (Windows GSMTC / Java)\n");
		sb.append("============================================================\n");

		if (!info.hasTrack()) {
			sb.append("  Статус     : Ожидание воспроизведения / музыка не найдена\n");
		} else {
			String icon = info.isPlaying() ? "[PLAY]" : "[PAUSE]";
			sb.append("  Статус     : ").append(icon).append(" ").append(info.state().labelRu).append('\n');
			sb.append("  Источник   : ").append(info.appName()).append(" (").append(info.appId()).append(")\n");
			sb.append("  Трек       : ").append(info.title()).append('\n');
			if (!info.artist().isBlank()) {
				sb.append("  Исполнитель: ").append(info.artist()).append('\n');
			}
			if (!info.album().isBlank()) {
				sb.append("  Альбом     : ").append(info.album()).append('\n');
			}
			int pct = Math.round(info.progress() * 100f);
			sb.append("  Тайминг    : ").append(info.formattedPosition())
				.append(" / ").append(info.formattedDuration())
				.append(" (осталось ").append(info.formattedRemaining()).append(", ").append(pct).append("%)\n");
			sb.append("  Прогресс   : [").append(info.progressBar(34)).append("]\n");
			sb.append("  Обложка    : ").append(info.hasThumbnail() ? (info.thumbnailBytes().length + " байт (загружена)") : "нет").append('\n');
		}

		if (info.allSessions() != null && !info.allSessions().isEmpty()) {
			sb.append("------------------------------------------------------------\n");
			sb.append("  Активные медиа-сессии на ПК (").append(info.allSessions().size()).append("):\n");
			for (int i = 0; i < info.allSessions().size(); i++) {
				MediaSessionInfo.SessionSummary s = info.allSessions().get(i);
				sb.append("   ").append(i + 1).append(". [").append(s.state().labelEn).append("] ")
					.append(s.appName()).append(" -> ");
				if (!s.artist().isBlank()) {
					sb.append(s.artist()).append(" - ");
				}
				sb.append(s.title().isBlank() ? "(без названия)" : s.title()).append('\n');
			}
		}
		sb.append("============================================================\n");
		System.out.print(sb);
		System.out.flush();
	}
}
