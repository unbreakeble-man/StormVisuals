package dev.stormvisuals.client.alt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.mixin.MinecraftUserAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.core.UUIDUtil;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Persistent Offline / Cracked AltManager for switching Minecraft usernames
 * cleanly from TitleScreen or Multiplayer screen.
 */
public final class AltManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Pattern VALID_NICK = Pattern.compile("^[a-zA-Z0-9_]{3,16}$");
	private static final SecureRandom RNG = new SecureRandom();
	private static final AltManager INSTANCE = new AltManager();

	private static final String[] PREFIXES = {
		"Storm", "Frost", "Nova", "Kuro", "Vex", "Shadow", "Hyper", "Cryo",
		"Zen", "Aether", "Rift", "Kairo", "Nyx", "Vortex", "Pulse", "Ghost",
		"Sora", "Blaze", "Zero", "Drift", "Echo", "Lumen", "Void", "Flux"
	};
	private static final String[] SUFFIXES = {
		"PvP", "Rei", "X", "Blade", "Core", "GG", "Wave", "Fox",
		"Soul", "Rush", "Sky", "Pro", "Ace", "V", "K", "YT"
	};

	public static final class AltEntry {
		public String name;
		public boolean favorite;
		public long lastUsed;

		public AltEntry() {
		}

		public AltEntry(String name, boolean favorite, long lastUsed) {
			this.name = name;
			this.favorite = favorite;
			this.lastUsed = lastUsed;
		}
	}

	private final List<AltEntry> accounts = new ArrayList<>();
	private String lastActiveName = null;
	private boolean loaded = false;

	private AltManager() {
	}

	public static AltManager get() {
		if (!INSTANCE.loaded) {
			INSTANCE.load();
		}
		return INSTANCE;
	}

	public static boolean isValidUsername(String name) {
		return name != null && VALID_NICK.matcher(name.trim()).matches();
	}

	public static String generateRandomName() {
		String p = PREFIXES[RNG.nextInt(PREFIXES.length)];
		String s = SUFFIXES[RNG.nextInt(SUFFIXES.length)];
		int num = RNG.nextInt(100);
		String candidate = RNG.nextBoolean() ? (p + s + (num < 10 ? "" : num)) : (p + "_" + num + s);
		if (candidate.length() > 16) {
			candidate = candidate.substring(0, 16);
		}
		if (candidate.length() < 3) {
			candidate = "Storm" + (100 + RNG.nextInt(900));
		}
		return candidate;
	}

	public synchronized List<AltEntry> getAccounts() {
		return Collections.unmodifiableList(new ArrayList<>(this.accounts));
	}

	public String getCurrentUsername() {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.getUser() != null) {
			return mc.getUser().getName();
		}
		return "Unknown";
	}

	public String getCurrentUuidShort() {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.getUser() != null && mc.getUser().getProfileId() != null) {
			String s = mc.getUser().getProfileId().toString();
			return s.length() > 13 ? s.substring(0, 13) + "..." : s;
		}
		return "offline";
	}

	/**
	 * Restores the last selected offline account automatically on client startup.
	 */
	public synchronized void restoreLastSession() {
		if (!this.loaded) {
			load();
		}
		if (this.lastActiveName != null && isValidUsername(this.lastActiveName)) {
			applyUserSession(this.lastActiveName);
		}
	}

	/**
	 * Switches Minecraft's active User to the given offline nickname.
	 *
	 * @param rawName  requested username (3..16 chars, A-Z, 0-9, _)
	 * @param saveAlt  whether to save/update the entry in the accounts list
	 * @return null on success, or a localized Russian error string
	 */
	public synchronized String loginOffline(String rawName, boolean saveAlt) {
		if (rawName == null) {
			return StormLang.t("alt.err.empty");
		}
		String name = rawName.trim();
		if (name.length() < 3 || name.length() > 16) {
			return StormLang.t("alt.err.length");
		}
		if (!VALID_NICK.matcher(name).matches()) {
			return StormLang.t("alt.err.chars");
		}

		String err = applyUserSession(name);
		if (err != null) {
			return err;
		}

		long now = System.currentTimeMillis();
		this.lastActiveName = name;

		if (saveAlt) {
			AltEntry existing = findByName(name);
			if (existing != null) {
				existing.name = name;
				existing.lastUsed = now;
			} else {
				this.accounts.add(new AltEntry(name, false, now));
			}
			sortAccounts();
		} else {
			AltEntry existing = findByName(name);
			if (existing != null) {
				existing.lastUsed = now;
				sortAccounts();
			}
		}

		save();
		return null;
	}

	public synchronized void toggleFavorite(String name) {
		AltEntry e = findByName(name);
		if (e != null) {
			e.favorite = !e.favorite;
			sortAccounts();
			save();
		}
	}

	public synchronized void removeAccount(String name) {
		if (this.accounts.removeIf(e -> e.name != null && e.name.equalsIgnoreCase(name))) {
			save();
		}
	}

	private AltEntry findByName(String name) {
		for (AltEntry e : this.accounts) {
			if (e.name != null && e.name.equalsIgnoreCase(name)) {
				return e;
			}
		}
		return null;
	}

	private void sortAccounts() {
		this.accounts.sort(
			Comparator.<AltEntry, Boolean>comparing(e -> !e.favorite)
				.thenComparing(Comparator.comparingLong((AltEntry e) -> e.lastUsed).reversed())
				.thenComparing(e -> e.name == null ? "" : e.name, String.CASE_INSENSITIVE_ORDER)
		);
	}

	private String applyUserSession(String name) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			return StormLang.t("alt.err.not_init");
		}
		UUID offlineUuid = UUIDUtil.createOfflinePlayerUUID(name);
		User newUser = new User(name, offlineUuid, "0", Optional.empty(), Optional.empty());

		try {
			if ((Object) mc instanceof MinecraftUserAccessor accessor) {
				accessor.stormvisuals$setUser(newUser);
				StormVisualsClient.LOGGER.info("StormVisuals AltManager: switched session to {} ({})", name, offlineUuid);
				return null;
			}
			// Fallback if newly added Mixin hasn't been loaded before first client restart
			Field userField = Minecraft.class.getDeclaredField("user");
			userField.setAccessible(true);
			userField.set(mc, newUser);
			StormVisualsClient.LOGGER.info("StormVisuals AltManager (fallback): switched session to {} ({})", name, offlineUuid);
			return null;
		} catch (Throwable t) {
			StormVisualsClient.LOGGER.error("StormVisuals AltManager failed to switch user", t);
			return StormLang.t("alt.err.session");
		}
	}

	private Path configPath() {
		Minecraft mc = Minecraft.getInstance();
		Path base = (mc != null && mc.gameDirectory != null) ? mc.gameDirectory.toPath() : Path.of(".");
		return base.resolve("config").resolve("stormvisuals_alts.json");
	}

	public synchronized void load() {
		this.loaded = true;
		try {
			Path p = configPath();
			if (!Files.exists(p)) {
				return;
			}
			String json = Files.readString(p, StandardCharsets.UTF_8);
			SavedAlts data = GSON.fromJson(json, SavedAlts.class);
			this.accounts.clear();
			if (data != null) {
				this.lastActiveName = data.lastActive;
				if (data.accounts != null) {
					for (AltEntry e : data.accounts) {
						if (e != null && isValidUsername(e.name)) {
							this.accounts.add(new AltEntry(e.name.trim(), e.favorite, e.lastUsed));
						}
					}
				}
			}
			sortAccounts();
		} catch (Exception ignored) {
		}
	}

	public synchronized void save() {
		try {
			Path p = configPath();
			Files.createDirectories(p.getParent());
			SavedAlts data = new SavedAlts();
			data.lastActive = this.lastActiveName;
			data.accounts = new ArrayList<>(this.accounts);
			Files.writeString(p, GSON.toJson(data), StandardCharsets.UTF_8);
		} catch (Exception ignored) {
		}
	}

	private static final class SavedAlts {
		String lastActive;
		List<AltEntry> accounts;
	}
}
