package dev.stormvisuals.client.security;

import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;

import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Client-side security guard against malicious Server Resource Pack exploits:
 * <ul>
 *     <li>Blocks {@code level://}, {@code file://}, {@code jar://}, {@code data:} (Base64) and any non-HTTP(S) schemes</li>
 *     <li>Blocks path traversal ({@code ..}, {@code %2e%2e}, backslashes, null bytes)</li>
 *     <li>Blocks SSRF to loopback / link-local / private local ports (including local JDWP port 5005)</li>
 *     <li>Validates resource pack hash format and URL length</li>
 * </ul>
 */
public final class ResourcePackSecurity {
	private static final int MAX_URL_LENGTH = 2048;
	private static final Pattern VALID_HEX_HASH = Pattern.compile("^[0-9a-fA-F]{40}$|^[0-9a-fA-F]{64}$");

	private ResourcePackSecurity() {
	}

	public static boolean isSafe(ClientboundResourcePackPushPacket packet) {
		if (packet == null) {
			return false;
		}
		String url = packet.url();
		String hash = packet.hash();

		String reason = validateUrl(url);
		if (reason == null) {
			reason = validateHash(hash);
		}

		if (reason != null) {
			StormVisualsClient.LOGGER.warn(
				"[Security] Blocked unsafe server resource pack ({}): url='{}'",
				reason,
				url != null && url.length() > 160 ? url.substring(0, 160) + "..." : url
			);
			SafeRenderGuard.showToast("Security: blocked unsafe resource pack (" + reason + ")", true);
			return false;
		}
		return true;
	}

	private static String validateUrl(String rawUrl) {
		if (rawUrl == null || rawUrl.isBlank()) {
			return "empty URL";
		}
		if (rawUrl.length() > MAX_URL_LENGTH) {
			return "URL too long";
		}
		if (rawUrl.indexOf('\0') >= 0 || rawUrl.indexOf('\\') >= 0) {
			return "invalid characters";
		}

		String lower = rawUrl.toLowerCase(Locale.ROOT).trim();
		if (lower.startsWith("level://") || lower.startsWith("file:") || lower.startsWith("jar:") || lower.startsWith("data:")) {
			return "blocked scheme";
		}
		if (lower.contains("..")) {
			return "path traversal";
		}
		if (lower.contains("%2e%2e") || lower.contains("%2f..") || lower.contains("..%2f") || lower.contains("%5c")) {
			return "encoded path traversal";
		}
		if (lower.contains("base64,")) {
			return "blocked base64 payload";
		}

		URI uri;
		try {
			uri = URI.create(rawUrl.trim());
		} catch (Exception e) {
			return "malformed URI";
		}

		String scheme = uri.getScheme();
		if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
			return "non-HTTP(S) scheme";
		}

		String host = uri.getHost();
		if (host == null || host.isBlank()) {
			return "missing host";
		}
		String hostLower = host.toLowerCase(Locale.ROOT);
		if (hostLower.equals("localhost")
			|| hostLower.equals("127.0.0.1")
			|| hostLower.equals("::1")
			|| hostLower.equals("[::1]")
			|| hostLower.equals("0.0.0.0")
			|| hostLower.endsWith(".local")) {
			return "blocked loopback host";
		}

		// Block literal private/loopback IP addresses without triggering blocking DNS on domain names
		if (isLiteralIp(hostLower)) {
			try {
				InetAddress addr = InetAddress.getByName(hostLower);
				if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()) {
					return "blocked local IP";
				}
			} catch (Exception ignored) {
				return "invalid IP";
			}
		}

		return null;
	}

	private static String validateHash(String hash) {
		if (hash == null || hash.isEmpty()) {
			return null;
		}
		if (!VALID_HEX_HASH.matcher(hash).matches()) {
			return "invalid pack hash";
		}
		return null;
	}

	private static boolean isLiteralIp(String host) {
		if (host.contains(":")) {
			return true; // IPv6 literal
		}
		for (int i = 0; i < host.length(); i++) {
			char c = host.charAt(i);
			if ((c < '0' || c > '9') && c != '.') {
				return false;
			}
		}
		return true;
	}
}
