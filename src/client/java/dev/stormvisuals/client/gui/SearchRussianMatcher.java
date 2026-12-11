package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HotSwap-safe helper for Russian + English search matching across modules and settings:
 * supports direct substring, Russian semantic synonyms, phonetic transliteration,
 * and RU->EN keyboard layout conversion.
 */
final class SearchRussianMatcher {
	private static final String RU_KEYS = "йцукенгшщзхъфывапролджэячсмитьбю";
	private static final String EN_KEYS = "qwertyuiop[]asdfghjkl;'zxcvbnm,.";

	private static final Map<String, String[]> SYNONYMS = buildSynonyms();

	private SearchRussianMatcher() {
	}

	private static Map<String, String[]> buildSynonyms() {
		Map<String, String[]> m = new LinkedHashMap<>();
		m.put("цвет", new String[] { "color", "colour", "hue", "tint", "rgb", "rainbow", "accent", "theme" });
		m.put("окрас", new String[] { "color", "tint", "hue" });
		m.put("радуг", new String[] { "rainbow", "chroma", "rgb" });
		m.put("градиент", new String[] { "gradient", "fade" });
		m.put("размер", new String[] { "size", "scale", "radius", "length" });
		m.put("масштаб", new String[] { "scale", "size" });
		m.put("радиус", new String[] { "radius", "range", "size" });
		m.put("ширин", new String[] { "width", "thick" });
		m.put("высот", new String[] { "height", "offset" });
		m.put("длин", new String[] { "length", "size" });
		m.put("толщин", new String[] { "thick", "width", "stroke", "line" });
		m.put("скорост", new String[] { "speed", "rate", "fast", "smooth" });
		m.put("прозрач", new String[] { "alpha", "opacity", "transparen" });
		m.put("альфа", new String[] { "alpha", "opacity" });
		m.put("ярк", new String[] { "bright", "gamma", "fullbright", "light", "glow" });
		m.put("гамма", new String[] { "gamma", "fullbright" });
		m.put("свет", new String[] { "light", "glow", "bloom", "bright", "fullbright" });
		m.put("свечен", new String[] { "glow", "bloom", "neon" });
		m.put("блюр", new String[] { "blur", "motionblur" });
		m.put("размыт", new String[] { "blur", "motionblur" });
		m.put("контур", new String[] { "outline", "border", "stroke", "edge" });
		m.put("обводк", new String[] { "outline", "border", "stroke", "frame" });
		m.put("рамк", new String[] { "border", "frame", "box", "outline" });
		m.put("тен", new String[] { "shadow", "glow" });
		m.put("режим", new String[] { "mode", "type", "style" });
		m.put("тип", new String[] { "type", "mode", "style" });
		m.put("стил", new String[] { "style", "mode", "theme" });
		m.put("тема", new String[] { "theme", "accent", "color" });
		m.put("прицел", new String[] { "crosshair", "aim", "dot" });
		m.put("хитбокс", new String[] { "hitbox", "customhitbox", "box" });
		m.put("удар", new String[] { "hit", "attack", "swing", "crit" });
		m.put("крит", new String[] { "crit", "particle" });
		m.put("таргет", new String[] { "target", "targetesp", "targethud" });
		m.put("цел", new String[] { "target", "targetesp", "targethud" });
		m.put("частиц", new String[] { "particle", "spark", "effect" });
		m.put("эффект", new String[] { "effect", "potion", "particle", "glow", "bloom" });
		m.put("зель", new String[] { "potion", "effect" });
		m.put("брон", new String[] { "armor", "armour", "hud" });
		m.put("инвентар", new String[] { "inventory", "inv", "item" });
		m.put("предмет", new String[] { "item", "drop", "physic" });
		m.put("рук", new String[] { "hand", "swing", "view", "viewmodel" });
		m.put("анимац", new String[] { "anim", "swing", "smooth", "speed" });
		m.put("камер", new String[] { "camera", "fov", "zoom", "clip", "freelook" });
		m.put("зум", new String[] { "zoom", "fov" });
		m.put("приближ", new String[] { "zoom", "fov" });
		m.put("туман", new String[] { "fog", "weather", "sky" });
		m.put("неб", new String[] { "sky", "time", "world", "cloud" });
		m.put("врем", new String[] { "time", "clock", "day", "night", "cooldown" });
		m.put("ноч", new String[] { "night", "time", "fullbright" });
		m.put("день", new String[] { "day", "time" });
		m.put("погод", new String[] { "weather", "rain", "snow", "sky" });
		m.put("музык", new String[] { "music", "musichud", "audio", "track" });
		m.put("клавиш", new String[] { "key", "keystrokes", "bind", "space" });
		m.put("кнопк", new String[] { "key", "keystrokes", "button", "space" });
		m.put("пробел", new String[] { "space", "spacebar", "jump" });
		m.put("кулдаун", new String[] { "cooldown", "timer" });
		m.put("кд", new String[] { "cooldown" });
		m.put("уведомл", new String[] { "notif", "toast", "alert" });
		m.put("ватермарк", new String[] { "watermark" });
		m.put("водян", new String[] { "watermark" });
		m.put("список", new String[] { "array", "list", "arraylist" });
		m.put("дистанц", new String[] { "dist", "range", "far" });
		m.put("дальност", new String[] { "dist", "range", "far" });
		m.put("колич", new String[] { "count", "amount", "max", "density" });
		m.put("фон", new String[] { "bg", "background", "fill", "backdrop" });
		m.put("текст", new String[] { "text", "font", "name", "label" });
		m.put("имя", new String[] { "name", "nametag", "player" });
		m.put("ник", new String[] { "name", "nametag", "player" });
		m.put("игрок", new String[] { "player", "esp", "target" });
		m.put("незерит", new String[] { "ancient", "debris", "netherite" });
		m.put("обломк", new String[] { "ancient", "debris" });
		m.put("древн", new String[] { "ancient", "debris" });
		m.put("прыж", new String[] { "jump", "circle", "space" });
		m.put("круг", new String[] { "circle", "ring", "jump" });
		m.put("след", new String[] { "trail", "china", "tail" });
		m.put("шляп", new String[] { "hat", "china" });
		m.put("плащ", new String[] { "cape" });
		m.put("звук", new String[] { "sound", "audio", "volume" });
		m.put("коорд", new String[] { "coord", "pos", "xyz" });
		m.put("фпс", new String[] { "fps" });
		m.put("тпс", new String[] { "tps" });
		m.put("пинг", new String[] { "ping", "ms" });
		m.put("настройк", new String[] { "setting" });
		return m;
	}

	/** Expands a user query into normalized search variants (raw, transliterated, layout-fixed, synonyms). */
	static List<String> expandQuery(String rawQuery) {
		String q = rawQuery.trim().toLowerCase(Locale.ROOT);
		List<String> variants = new ArrayList<>(6);
		if (q.isEmpty()) return variants;
		variants.add(q);

		boolean hasCyrillic = false;
		for (int i = 0; i < q.length(); i++) {
			char c = q.charAt(i);
			if ((c >= 'а' && c <= 'я') || c == 'ё') {
				hasCyrillic = true;
				break;
			}
		}

		if (hasCyrillic) {
			String phonetic = transliterateRuToEn(q);
			if (!phonetic.isEmpty() && !variants.contains(phonetic)) {
				variants.add(phonetic);
			}
			String layout = ruLayoutToEn(q);
			if (!layout.isEmpty() && !variants.contains(layout)) {
				variants.add(layout);
			}
			for (Map.Entry<String, String[]> entry : SYNONYMS.entrySet()) {
				String key = entry.getKey();
				if (q.contains(key) || (q.length() >= 3 && key.startsWith(q))) {
					for (String syn : entry.getValue()) {
						if (!variants.contains(syn)) {
							variants.add(syn);
						}
					}
				}
			}
		}
		return variants;
	}

	/**
	 * Match score for a module: 2 = strong/prefix match, 1 = substring/synonym match, 0 = no match.
	 */
	static int matchModule(VisualModule mod, String rawQ, List<String> variants) {
		String qFold = StormLang.foldDiacritics(rawQ);
		String mName = mod.getName().toLowerCase(Locale.ROOT);
		String mDisp = StormLang.foldDiacritics(StormLang.moduleName(mod.getName()));
		String mDesc = StormLang.foldDiacritics(StormLang.moduleDesc(mod.getName(), mod.getDescription()));
		String mDescOrig = mod.getDescription().toLowerCase(Locale.ROOT);
		String mCat = mod.getCategory().name().toLowerCase(Locale.ROOT);
		String mCatLoc = StormLang.foldDiacritics(StormLang.category(mod.getCategory()));

		if (mName.startsWith(qFold) || mDisp.startsWith(qFold)) return 2;
		for (String v : variants) {
			String vf = StormLang.foldDiacritics(v);
			if (mName.startsWith(vf) || mDisp.startsWith(vf)) return 2;
		}
		for (String v : variants) {
			String vf = StormLang.foldDiacritics(v);
			if (mName.contains(vf) || mDisp.contains(vf) || mDesc.contains(vf) || mDescOrig.contains(v) || mCat.contains(vf) || mCatLoc.contains(vf)) {
				return 1;
			}
		}
		return 0;
	}

	/**
	 * Match score for a setting: 2 = strong/prefix match, 1 = substring/synonym/type match, 0 = no match.
	 */
	static int matchSetting(VisualModule mod, Setting setting, String rawQ, List<String> variants) {
		String qFold = StormLang.foldDiacritics(rawQ);
		String sName = setting.getName().toLowerCase(Locale.ROOT);
		String sDisp = StormLang.foldDiacritics(StormLang.settingName(setting.getName()));
		String mName = mod.getName().toLowerCase(Locale.ROOT);
		String mDisp = StormLang.foldDiacritics(StormLang.moduleName(mod.getName()));
		String mDesc = StormLang.foldDiacritics(StormLang.moduleDesc(mod.getName(), mod.getDescription()));
		String typeTokens = StormLang.foldDiacritics(StormLang.settingTypeTokens(setting));
		String combined = "настройка setting ustawienie " + mName + " " + mDisp + " " + sName + " " + sDisp + " " + typeTokens;

		if (sName.startsWith(qFold) || sDisp.startsWith(qFold)) return 2;
		for (String v : variants) {
			String vf = StormLang.foldDiacritics(v);
			if (sName.startsWith(vf) || sDisp.startsWith(vf)) return 2;
		}
		for (String v : variants) {
			String vf = StormLang.foldDiacritics(v);
			if (sName.contains(vf) || sDisp.contains(vf) || combined.contains(vf) || (vf.length() >= 3 && mDesc.contains(vf))) {
				return 1;
			}
		}
		if (typeTokens.contains(qFold)) {
			return 1;
		}
		return 0;
	}

	private static String settingTypeRu(Setting s) {
		if (s instanceof Setting.BooleanSetting) return "переключатель вкл выкл";
		if (s instanceof Setting.ModeSetting) return "режим выбор тип";
		if (s instanceof Setting.SliderSetting) return "слайдер ползунок число значение";
		if (s instanceof Setting.MultiModeSetting) return "выбор список элементы";
		if (s instanceof Setting.ColorSetting) return "цвет окрас палитра";
		if (s instanceof Setting.ActionSetting) return "действие кнопка";
		return "настройка";
	}

	private static String ruLayoutToEn(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			int idx = RU_KEYS.indexOf(c);
			if (idx >= 0) {
				sb.append(EN_KEYS.charAt(idx));
			} else if (c == 'ё') {
				sb.append('`');
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	private static String transliterateRuToEn(String s) {
		StringBuilder sb = new StringBuilder(s.length() + 4);
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
				case 'а' -> sb.append('a');
				case 'б' -> sb.append('b');
				case 'в' -> sb.append('v');
				case 'г' -> sb.append('g');
				case 'д' -> sb.append('d');
				case 'е', 'ё' -> sb.append('e');
				case 'ж' -> sb.append("zh");
				case 'з' -> sb.append('z');
				case 'и', 'й' -> sb.append('i');
				case 'к' -> sb.append('k');
				case 'л' -> sb.append('l');
				case 'м' -> sb.append('m');
				case 'н' -> sb.append('n');
				case 'о' -> sb.append('o');
				case 'п' -> sb.append('p');
				case 'р' -> sb.append('r');
				case 'с' -> sb.append('s');
				case 'т' -> sb.append('t');
				case 'у' -> sb.append('u');
				case 'ф' -> sb.append('f');
				case 'х' -> sb.append('h');
				case 'ц' -> sb.append('c');
				case 'ч' -> sb.append("ch");
				case 'ш' -> sb.append("sh");
				case 'щ' -> sb.append("sh");
				case 'ы' -> sb.append('y');
				case 'э' -> sb.append('e');
				case 'ю' -> sb.append("yu");
				case 'я' -> sb.append("ya");
				case 'ъ', 'ь' -> { }
				default -> sb.append(c);
			}
		}
		return sb.toString();
	}
}
