package dev.stormvisuals.client.render.font;

/**
 * Central Quicksand MTSDF font registry (Medium, SemiBold, Bold).
 */
public final class MsdfFonts {
	public static final MsdfFont MEDIUM = new MsdfFont("quicksand_medium");
	public static final MsdfFont SEMIBOLD = new MsdfFont("quicksand_semibold");
	public static final MsdfFont BOLD = new MsdfFont("quicksand_bold");

	private MsdfFonts() {
	}

	public static void preloadAll() {
		MEDIUM.ensureLoaded();
		SEMIBOLD.ensureLoaded();
		BOLD.ensureLoaded();
	}

	public static int hotReloadAll(java.nio.file.Path fontsDir) {
		int ok = 0;
		if (MEDIUM.reloadFromDisk(fontsDir)) ok++;
		if (SEMIBOLD.reloadFromDisk(fontsDir)) ok++;
		if (BOLD.reloadFromDisk(fontsDir)) ok++;
		return ok;
	}

	public static void closeAll() {
		MEDIUM.close();
		SEMIBOLD.close();
		BOLD.close();
	}
}
