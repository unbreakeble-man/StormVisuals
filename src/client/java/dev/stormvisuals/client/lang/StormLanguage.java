package dev.stormvisuals.client.lang;

/**
 * Supported interface languages for StormVisuals.
 * <ul>
 *     <li>{@link #RU} — current/default Russian format</li>
 *     <li>{@link #EN} — full English</li>
 *     <li>{@link #PL} — full Polish</li>
 * </ul>
 */
public enum StormLanguage {
	RU("ru", "Русский", "RU"),
	EN("en", "English", "EN"),
	PL("pl", "Polski", "PL");

	public final String code;
	public final String nativeName;
	public final String shortLabel;

	StormLanguage(String code, String nativeName, String shortLabel) {
		this.code = code;
		this.nativeName = nativeName;
		this.shortLabel = shortLabel;
	}

	public StormLanguage next() {
		StormLanguage[] vals = values();
		return vals[(ordinal() + 1) % vals.length];
	}

	public static StormLanguage fromCode(String code) {
		if (code == null || code.isBlank()) {
			return RU;
		}
		for (StormLanguage lang : values()) {
			if (lang.code.equalsIgnoreCase(code.trim()) || lang.name().equalsIgnoreCase(code.trim())) {
				return lang;
			}
		}
		return RU;
	}
}
