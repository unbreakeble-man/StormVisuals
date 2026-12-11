package dev.stormvisuals.client.lang;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.crosshair.CrosshairStore;
import dev.stormvisuals.client.module.Category;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Centralized 3-language localization service for StormVisuals:
 * <ul>
 *     <li>{@link StormLanguage#RU} — preserves the exact original/current Russian UI format</li>
 *     <li>{@link StormLanguage#EN} — 100% English across all menus, modules, settings, and HUD</li>
 *     <li>{@link StormLanguage#PL} — 100% Polish across all menus, modules, settings, and HUD</li>
 * </ul>
 * Persists automatically in {@code config/stormvisuals_lang.json} with zero schema changes to existing classes.
 */
public final class StormLang {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static volatile StormLanguage current = StormLanguage.RU;
	private static volatile boolean loaded = false;

	private static final Map<String, String[]> UI = buildUiStrings();
	private static final Map<String, String[]> MODULE_NAMES = buildModuleNames();
	private static final Map<String, String[]> MODULE_DESCS = buildModuleDescs();
	private static final Map<String, String[]> SETTINGS = buildSettingNames();
	private static final Map<String, String[]> OPTIONS = buildOptionLabels();
	private static final Map<String, String[]> ACTION_LABELS = buildActionLabels();
	private static final Map<String, String[]> THEMES = buildThemeNames();
	private static final Map<String, String[]> WIDGETS = buildWidgetNames();
	private static final Map<String, String[]> EFFECTS = buildEffectNames();

	private StormLang() {
	}

	public static StormLanguage get() {
		if (!loaded) {
			load();
		}
		return current;
	}

	public static void set(StormLanguage lang) {
		if (lang == null) return;
		loaded = true;
		if (current != lang) {
			current = lang;
			save();
		}
	}

	public static StormLanguage cycle() {
		StormLanguage next = get().next();
		set(next);
		return next;
	}

	public static synchronized void load() {
		loaded = true;
		try {
			Path p = langFilePath();
			if (!Files.exists(p)) {
				return;
			}
			String raw = Files.readString(p, StandardCharsets.UTF_8);
			JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
			if (obj != null && obj.has("language")) {
				current = StormLanguage.fromCode(obj.get("language").getAsString());
			}
		} catch (Exception e) {
			StormVisualsClient.LOGGER.warn("Failed to load StormVisuals language config", e);
		}
	}

	public static synchronized void save() {
		try {
			Path p = langFilePath();
			Files.createDirectories(p.getParent());
			JsonObject obj = new JsonObject();
			obj.addProperty("language", current.code);
			Files.writeString(p, GSON.toJson(obj), StandardCharsets.UTF_8);
		} catch (Exception e) {
			StormVisualsClient.LOGGER.warn("Failed to save StormVisuals language config", e);
		}
	}

	private static Path langFilePath() {
		Minecraft mc = Minecraft.getInstance();
		Path base = (mc != null && mc.gameDirectory != null) ? mc.gameDirectory.toPath() : Path.of(".");
		return base.resolve("config").resolve("stormvisuals_lang.json");
	}

	public static String tr(String ru, String en, String pl) {
		return switch (get()) {
			case RU -> ru;
			case EN -> en;
			case PL -> pl;
		};
	}

	public static String t(String key) {
		String[] vals = UI.get(key);
		if (vals == null) {
			return key;
		}
		return pick(vals, key);
	}

	public static String navTab(String canonicalTitle) {
		return switch (canonicalTitle) {
			case "Render" -> tr("Render", "Render", "Render");
			case "HUD" -> tr("HUD", "HUD", "HUD");
			case "World" -> tr("World", "World", "Świat");
			case "Utils" -> tr("Utils", "Utils", "Narzędzia");
			case "Keybinds" -> tr("Keybinds", "Keybinds", "Klawisze");
			case "Waypoints" -> tr("Waypoints", "Waypoints", "Punkty");
			case "Configs" -> tr("Конфиги", "Configs", "Konfigi");
			case "Settings" -> tr("Настройки", "Settings", "Ustawienia");
			default -> canonicalTitle;
		};
	}

	public static String category(Category cat) {
		if (cat == null) return "";
		return switch (cat) {
			case RENDER -> tr("RENDER", "RENDER", "RENDER");
			case HUD -> tr("HUD", "HUD", "HUD");
			case WORLD -> tr("WORLD", "WORLD", "ŚWIAT");
			case THEMES -> tr("THEMES", "THEMES", "MOTYWY");
		};
	}

	public static String moduleName(String canonicalName) {
		String[] vals = MODULE_NAMES.get(canonicalName);
		return vals != null ? pick(vals, canonicalName) : canonicalName;
	}

	public static String moduleDesc(String canonicalName, String fallbackRu) {
		String[] vals = MODULE_DESCS.get(canonicalName);
		return vals != null ? pick(vals, fallbackRu) : fallbackRu;
	}

	public static String settingName(String canonicalName) {
		String[] vals = SETTINGS.get(canonicalName);
		return vals != null ? pick(vals, canonicalName) : canonicalName;
	}

	public static String option(String canonicalOption) {
		String[] vals = OPTIONS.get(canonicalOption);
		return vals != null ? pick(vals, canonicalOption) : canonicalOption;
	}

	public static String actionLabel(String canonicalLabel) {
		String[] vals = ACTION_LABELS.get(canonicalLabel);
		return vals != null ? pick(vals, canonicalLabel) : canonicalLabel;
	}

	public static String themeName(String canonicalName) {
		String[] vals = THEMES.get(canonicalName);
		return vals != null ? pick(vals, canonicalName) : canonicalName;
	}

	public static String widgetName(String key, String fallback) {
		String[] vals = WIDGETS.get(key);
		return vals != null ? pick(vals, fallback) : fallback;
	}

	public static String effectName(String path, String fallback) {
		String[] vals = EFFECTS.get(path);
		return vals != null ? pick(vals, fallback) : fallback;
	}

	public static String itemName(Item item, String fallback) {
		if (item == Items.ENDER_PEARL) return tr("Эндер-пёрл", "Ender Pearl", "Perła Endu");
		if (item == Items.GOLDEN_APPLE) return tr("Золотое яблоко", "Golden Apple", "Złote jabłko");
		if (item == Items.ENCHANTED_GOLDEN_APPLE) return tr("Чар. яблоко", "Enchanted Apple", "Zaklęte jabłko");
		if (item == Items.CHORUS_FRUIT) return tr("Плод хоруса", "Chorus Fruit", "Owoc refrenusu");
		if (item == Items.SHIELD) return tr("Щит", "Shield", "Tarcza");
		if (item == Items.WIND_CHARGE) return tr("Заряд ветра", "Wind Charge", "Ładunek wiatru");
		if (item == Items.GOAT_HORN) return tr("Козий рог", "Goat Horn", "Kozi róg");
		if (item == Items.TOTEM_OF_UNDYING) return tr("Тотем", "Totem", "Totem");
		return fallback;
	}

	public static String crosshairTool(CrosshairStore.Tool tool) {
		return switch (tool) {
			case BRUSH -> tr("Кисть", "Brush", "Pędzel");
			case RECOLOR -> tr("Краска", "Paint", "Farba");
			case FILL -> tr("Заливка", "Fill", "Wypełnij");
			case EYEDROPPER -> tr("Пипетка", "Picker", "Pipeta");
		};
	}

	public static String crosshairCooldown(CrosshairStore.CooldownStyle style) {
		return switch (style) {
			case OFF -> tr("Выкл", "Off", "Wył");
			case BAR -> tr("Полоса", "Bar", "Pasek");
			case ARC -> tr("Кольцо", "Arc", "Łuk");
		};
	}

	public static String crosshairPreset(String key, String fallbackRu) {
		return switch (key) {
			case "Cross" -> tr("Cross", "Cross", "Krzyż");
			case "Cross + Dot" -> tr("Cr+Dot", "Cr+Dot", "Kr+Pkt");
			case "Dot" -> tr("Dot", "Dot", "Kropka");
			case "Circle" -> tr("Circle", "Circle", "Koło");
			case "Arrows" -> tr("Arrows", "Arrows", "Strzałki");
			case "Brackets" -> tr("Скобки", "Brackets", "Nawiasy");
			case "RGB" -> "RGB";
			case "X" -> tr("X-Mark", "X-Mark", "Znak X");
			default -> fallbackRu;
		};
	}

	public static String[] crosshairSymmetryLabels() {
		return switch (get()) {
			case RU -> new String[] { "Сим: Нет", "Зерк X", "Зерк Y", "4-Way" };
			case EN -> new String[] { "Sym: Off", "Mirror X", "Mirror Y", "4-Way" };
			case PL -> new String[] { "Sym: Brak", "Lustro X", "Lustro Y", "4-Str." };
		};
	}

	public static String[] crosshairTabNames() {
		return switch (get()) {
			case RU -> new String[] { "Палитра", "Динамика", "Вид" };
			case EN -> new String[] { "Palette", "Dynamics", "Style" };
			case PL -> new String[] { "Paleta", "Dynamika", "Wygląd" };
		};
	}

	public static String modulesEnabledCount(int on, int all) {
		return switch (get()) {
			case RU, EN -> on + " of " + all + " modules enabled";
			case PL -> "Włączono " + on + " z " + all + " modułów";
		};
	}

	public static String modulesFoundCount(int count) {
		return switch (get()) {
			case RU, EN -> count + " modules found";
			case PL -> "Znaleziono modułów: " + count;
		};
	}

	public static String activeKeybindsCount(int count) {
		return switch (get()) {
			case RU, EN -> count + " active keybinds";
			case PL -> "Aktywne skróty: " + count;
		};
	}

	public static String serverCountSub(int count) {
		if (count == 0) {
			return t("servers.sub.empty");
		}
		return switch (get()) {
			case RU -> count + " серверов - Двойной клик для входа";
			case EN -> count + (count == 1 ? " server" : " servers") + " - Double-click to join";
			case PL -> "Serwery: " + count + " - Kliknij 2x, aby wejść";
		};
	}

	public static String fovValueLabel(int fov) {
		if (fov == 70) {
			return tr("Норм. (70)", "Normal (70)", "Normalne (70)");
		}
		if (fov == 110) {
			return "Quake Pro (110)";
		}
		return String.valueOf(fov);
	}

	public static String timeGreeting(int hour) {
		if (hour >= 5 && hour < 12) return tr("Good morning", "Good morning", "Dzień dobry");
		if (hour >= 12 && hour < 18) return tr("Good afternoon", "Good afternoon", "Miłego dnia");
		if (hour >= 18 && hour < 23) return tr("Good evening", "Good evening", "Dobry wieczór");
		return tr("Good night", "Good night", "Dobranoc");
	}

	public static String nothingFoundFor(String query) {
		return switch (get()) {
			case RU -> "Ничего не найдено по запросу \"" + query + "\"";
			case EN -> "Nothing found for \"" + query + "\"";
			case PL -> "Nic nie znaleziono dla \"" + query + "\"";
		};
	}

	public static String noModulesMatching(String query) {
		return switch (get()) {
			case RU, EN -> "No modules matching \"" + query + "\"";
			case PL -> "Brak modułów pasujących do \"" + query + "\"";
		};
	}

	public static String searchModuleSub(Category cat) {
		return tr("Модуль - ", "Module - ", "Moduł - ") + category(cat);
	}

	public static String searchSettingTitle(VisualModule mod) {
		return tr("Настройка ", "Setting ", "Ustawienie ") + moduleName(mod.getName());
	}

	public static String settingTypeTokens(Setting s) {
		if (s instanceof Setting.BooleanSetting) {
			return "переключатель вкл выкл toggle switch checkbox przełącznik włącz wyłącz";
		}
		if (s instanceof Setting.ModeSetting) {
			return "режим выбор тип mode type style tryb styl wybór";
		}
		if (s instanceof Setting.SliderSetting) {
			return "слайдер ползунок число значение slider value suwak wartość";
		}
		if (s instanceof Setting.MultiModeSetting) {
			return "выбор список элементы multi select list lista elementy";
		}
		if (s instanceof Setting.ColorSetting) {
			return "цвет окрас палитра color colour palette kolor barwa paleta";
		}
		if (s instanceof Setting.ActionSetting) {
			return "действие кнопка action button akcja przycisk";
		}
		return "настройка setting ustawienie";
	}

	/** Normalizes Polish diacritics to ASCII for forgiving search queries (e.g., "swiat" -> "Świat"). */
	public static String foldDiacritics(String s) {
		if (s == null || s.isEmpty()) return "";
		String lower = s.toLowerCase(Locale.ROOT);
		StringBuilder sb = new StringBuilder(lower.length());
		for (int i = 0; i < lower.length(); i++) {
			char c = lower.charAt(i);
			sb.append(switch (c) {
				case 'ą' -> 'a';
				case 'ć' -> 'c';
				case 'ę' -> 'e';
				case 'ł' -> 'l';
				case 'ń' -> 'n';
				case 'ó' -> 'o';
				case 'ś' -> 's';
				case 'ź', 'ż' -> 'z';
				default -> c;
			});
		}
		return sb.toString();
	}

	public static boolean matchesModuleQuery(VisualModule m, String queryLower) {
		String q = foldDiacritics(queryLower);
		if (q.isEmpty()) return true;
		return foldDiacritics(m.getName()).contains(q)
			|| foldDiacritics(moduleName(m.getName())).contains(q)
			|| foldDiacritics(m.getDescription()).contains(q)
			|| foldDiacritics(moduleDesc(m.getName(), m.getDescription())).contains(q)
			|| foldDiacritics(m.getCategory().title).contains(q)
			|| foldDiacritics(category(m.getCategory())).contains(q);
	}

	private static String pick(String[] vals, String fallback) {
		int idx = get().ordinal();
		if (idx >= 0 && idx < vals.length && vals[idx] != null) {
			return vals[idx];
		}
		return fallback;
	}

	private static void put(Map<String, String[]> map, String key, String ru, String en, String pl) {
		map.put(key, new String[] { ru, en, pl });
	}

	// =========================================================================
	// TRANSLATION TABLES: { RU (exact current format), EN (full English), PL (full Polish) }
	// =========================================================================

	private static Map<String, String[]> buildUiStrings() {
		Map<String, String[]> m = new HashMap<>();

		// Main Menu
		put(m, "menu.singleplayer", "Одиночная", "Singleplayer", "Jednoosobowa");
		put(m, "menu.multiplayer", "Сетевая", "Multiplayer", "Wieloosobowa");
		put(m, "menu.accounts", "Аккаунты", "Accounts", "Konta");
		put(m, "menu.settings", "Настройки", "Options", "Ustawienia");
		put(m, "menu.quit", "Выйти", "Quit", "Wyjdź");

		// Storm Settings Screen
		put(m, "settings.title", "Настройки", "Options", "Ustawienia");
		put(m, "settings.subtitle", "Настройки игры и клиента", "Game and client settings", "Ustawienia gry i klienta");
		put(m, "settings.fov", "Поле зрения (FOV)", "Field of View (FOV)", "Pole widzenia (FOV)");
		put(m, "settings.video", "Настройки графики", "Video Settings", "Ustawienia grafiki");
		put(m, "settings.sound", "Музыка и звуки", "Music & Sounds", "Muzyka i dźwięki");
		put(m, "settings.controls", "Управление", "Controls", "Sterowanie");
		put(m, "settings.mouse", "Настройки мыши", "Mouse Settings", "Ustawienia myszy");
		put(m, "settings.skin", "Настройка скина", "Skin Customization", "Personalizacja skina");
		put(m, "settings.packs", "Наборы ресурсов", "Resource Packs", "Paczki zasobów");
		put(m, "settings.lang", "Язык", "Language", "Język");
		put(m, "settings.chat", "Настройки чата", "Chat Settings", "Ustawienia czatu");
		put(m, "settings.online", "Сетевая игра", "Online", "Gra sieciowa");
		put(m, "settings.accessibility", "Спец. возможности", "Accessibility", "Dostępność");
		put(m, "settings.done", "Готово", "Done", "Gotowe");

		// Server List Screen
		put(m, "servers.title", "Сетевая игра", "Multiplayer", "Gra wieloosobowa");
		put(m, "servers.sub.empty", "Добавьте сервер для подключения", "Add a server to connect", "Dodaj serwer, aby się połączyć");
		put(m, "servers.empty", "Список серверов пуст", "Server list is empty", "Lista serwerów jest pusta");
		put(m, "servers.pinging_motd", "Пингуем сервер...", "Pinging server...", "Pingowanie serwera...");
		put(m, "servers.unreachable", "Не удалось подключиться", "Cannot connect to server", "Nie udało się połączyć");
		put(m, "servers.incompatible", "Несовместимая версия: ", "Incompatible version: ", "Niezgodna wersja: ");
		put(m, "servers.pinging", "Пингуем...", "Pinging...", "Pingowanie...");
		put(m, "servers.no_conn", "Нет соединения", "No connection", "Brak połączenia");
		put(m, "servers.ms_suffix", " мс", " ms", " ms");
		put(m, "servers.online", "Онлайн", "Online", "Online");
		put(m, "servers.ping_prefix", "Пинг: ", "Ping: ", "Ping: ");
		put(m, "servers.join", "Подключиться", "Join Server", "Połącz");
		put(m, "servers.direct", "Прямой вход", "Direct Connect", "Bezpośrednie");
		put(m, "servers.add", "Добавить", "Add Server", "Dodaj");
		put(m, "servers.edit", "Изменить", "Edit", "Edytuj");
		put(m, "servers.delete", "Удалить", "Delete", "Usuń");
		put(m, "servers.refresh", "Обновить", "Refresh", "Odśwież");
		put(m, "servers.back", "Назад", "Back", "Wróć");
		put(m, "servers.modal.add", "Добавить сервер", "Add Server", "Dodaj serwer");
		put(m, "servers.modal.edit", "Редактировать сервер", "Edit Server", "Edytuj serwer");
		put(m, "servers.modal.direct", "Прямое подключение", "Direct Connection", "Połączenie bezpośrednie");
		put(m, "servers.modal.name", "Название сервера", "Server Name", "Nazwa serwera");
		put(m, "servers.modal.ip", "IP адрес сервера", "Server IP Address", "Adres IP serwera");
		put(m, "servers.modal.invalid_ip", "Некорректный IP адрес сервера", "Invalid server IP address", "Nieprawidłowy adres IP serwera");
		put(m, "servers.modal.cancel", "Отмена", "Cancel", "Anuluj");
		put(m, "servers.modal.connect", "Войти", "Join", "Połącz");
		put(m, "servers.modal.save", "Сохранить", "Save", "Zapisz");

		// Alt Manager
		put(m, "alt.err.empty", "Введите никнейм", "Enter a username", "Wpisz nazwę użytkownika");
		put(m, "alt.err.length", "Ник должен быть от 3 до 16 символов", "Username must be 3 to 16 characters", "Nick musi mieć od 3 do 16 znaków");
		put(m, "alt.err.chars", "Разрешены только латиница, цифры и _", "Only Latin letters, digits and _ allowed", "Dozwolone tylko litery łacińskie, cyfry i _");
		put(m, "alt.err.not_init", "Клиент ещё не инициализирован", "Client is not initialized yet", "Klient nie jest jeszcze gotowy");
		put(m, "alt.err.session", "Ошибка смены сессии — перезапустите клиент один раз", "Session switch failed — restart client once", "Błąd zmiany sesji — uruchom ponownie klienta");
		put(m, "alt.status.logged_in", "Вход выполнен: ", "Logged in: ", "Zalogowano: ");
		put(m, "alt.status.removed", "Удалён: ", "Removed: ", "Usunięto: ");
		put(m, "alt.placeholder", "Введите ник...", "Enter username...", "Wpisz nick...");
		put(m, "alt.empty.title", "Нет аккаунтов", "No accounts", "Brak kont");
		put(m, "alt.empty.not_found", "Ник не найден", "Account not found", "Nie znaleziono konta");
		put(m, "alt.empty.hint", "Введите ник сверху и нажмите +", "Type a username above and click +", "Wpisz nick wyżej i kliknij +");
		put(m, "alt.empty.add_hint", "Нажмите + чтобы добавить", "Click + to add", "Kliknij +, aby dodać");

		// ClickGUI (RU preserves the EXACT current format!)
		put(m, "gui.search_title", "Search", "Search", "Szukaj");
		put(m, "gui.search_hint", "Для поиска нажмите CTRL+F", "Press CTRL+F to search", "Naciśnij CTRL+F, aby szukać");
		put(m, "gui.waypoints_sub", "Saved world coordinates", "Saved world coordinates", "Zapisane współrzędne świata");
		put(m, "gui.configs_sub", "Manage client profiles", "Manage client profiles", "Zarządzanie profilami klienta");
		put(m, "gui.profile_settings", "Settings", "Settings", "Ustawienia");
		put(m, "gui.cfg_default", "default", "default", "domyślny");
		put(m, "gui.save", "Save", "Save", "Zapisz");
		put(m, "gui.autosave", "Autosave", "Autosave", "Autozapis");
		put(m, "gui.open_folder", "Open folder", "Open folder", "Otwórz folder");
		put(m, "gui.cfg_notif_title", "Config", "Config", "Konfig");
		put(m, "gui.cfg_notif_saved", "Конфиг сохранён", "Config saved", "Konfig zapisany");
		put(m, "gui.tools_title", "Client Tools", "Client Tools", "Narzędzia klienta");
		put(m, "gui.tools_sub", "Editors and HUD layout utilities", "Editors and HUD layout utilities", "Edytory i narzędzia układu HUD");
		put(m, "gui.tool_crosshair", "Редактор прицела", "Crosshair Editor", "Edytor celownika");
		put(m, "gui.tool_open", "Открыть", "Open", "Otwórz");
		put(m, "gui.tool_alt", "AltManager", "AltManager", "Menedżer kont");
		put(m, "gui.tool_accounts", "Аккаунты", "Accounts", "Konta");
		put(m, "gui.tool_hud_pos", "Позиции HUD", "HUD Positions", "Pozycje HUD");
		put(m, "gui.tool_reset", "Сбросить", "Reset", "Resetuj");
		put(m, "gui.hud_reset_msg", "Позиции сброшены", "Positions reset", "Pozycje zresetowane");
		put(m, "gui.lang_title", "Язык", "Language", "Język");
		put(m, "gui.lang_notif_title", "Язык", "Language", "Język");
		put(m, "gui.lang_notif_msg", "Русский", "English", "Polski");
		put(m, "gui.modules_enabled", "Modules enabled", "Modules enabled", "Włączone moduły");
		put(m, "gui.theme", "Theme", "Theme", "Motyw");
		put(m, "gui.style", "Style", "Style", "Styl");
		put(m, "gui.background", "Background", "Background", "Tło");
		put(m, "gui.open_anim", "Open animation", "Open animation", "Animacja otwarcia");
		put(m, "gui.corner_radius", "Corner radius", "Corner radius", "Zaokrąglenie");
		put(m, "gui.scale", "Scale", "Scale", "Skala");
		put(m, "gui.anim_speed", "Animation speed", "Animation speed", "Prędkość animacji");
		put(m, "gui.utils_title", "Client Utilities", "Client Utilities", "Narzędzia klienta");
		put(m, "gui.utils_sub", "Quick access to editors and HUD tools", "Quick access to editors and HUD tools", "Szybki dostęp do edytorów i narzędzi HUD");
		put(m, "gui.keybinds_empty", "Middle-click any module to bind a key", "Middle-click any module to bind a key", "Kliknij ŚPM na moduł, aby przypisać klawisz");
		put(m, "gui.waypoints_empty", "No waypoints saved yet", "No waypoints saved yet", "Brak zapisanych punktów");
		put(m, "gui.favorites_empty", "No favorite modules yet — hover a module and click ★", "No favorite modules yet — hover a module and click ★", "Brak ulubionych modułów — najedź i kliknij ★");

		// Search Overlay & Popup
		put(m, "search.placeholder", "Поиск модулей и настроек...", "Search modules and settings...", "Szukaj modułów i ustawień...");
		put(m, "search.placeholder_short", "Поиск модулей...", "Search modules...", "Szukaj modułów...");
		put(m, "search.start_typing", "Начните вводить название модуля...", "Start typing a module name...", "Zacznij wpisywać nazwę modułu...");
		put(m, "search.nothing_short", "Ничего не найдено", "Nothing found", "Nic nie znaleziono");
		put(m, "search.open", "Открыть", "Open", "Otwórz");

		// Crosshair Editor
		put(m, "xhair.title", "Редактор прицела", "Crosshair Editor", "Edytor celownika");
		put(m, "xhair.on", "ВКЛ", "ON", "WŁ");
		put(m, "xhair.off", "ВЫКЛ", "OFF", "WYŁ");
		put(m, "xhair.done", "Готово", "Done", "Gotowe");
		put(m, "xhair.clear", "Очист", "Clear", "Czyść");
		put(m, "xhair.redo", "Повт", "Redo", "Ponów");
		put(m, "xhair.undo", "Отм", "Undo", "Cofnij");
		put(m, "xhair.crit_ready", "Крит готов", "Crit ready", "Kryt gotowy");
		put(m, "xhair.attack_cd_fmt", "КД удара %d%%", "Attack CD %d%%", "CD ciosu %d%%");
		put(m, "xhair.click_hit", "Клик = удар", "Click = hit", "Klik = cios");
		put(m, "xhair.custom_color", "Свой цвет", "Custom", "Własny");
		put(m, "xhair.global_color", "Общий", "Global", "Ogólny");
		put(m, "xhair.reset", "Сброс", "Reset", "Reset");
		put(m, "xhair.presets", "Шаблоны", "Presets", "Szablony");
		put(m, "xhair.hit_dynamics", "Динамика удара (крит)", "Hit dynamics (crit)", "Dynamika ciosu (kryt)");
		put(m, "xhair.lock_center", "Фикс. центр", "Lock center", "Stały środek");
		put(m, "xhair.crit_pulse", "Пульс крита", "Crit pulse", "Puls krytu");
		put(m, "xhair.spread_strength", "Сила разлёта", "Spread strength", "Siła rozrzutu");
		put(m, "xhair.return_speed", "Скорость возврата", "Return speed", "Prędkość powrotu");
		put(m, "xhair.cooldown_bar", "Шкала перезарядки", "Cooldown indicator", "Wskaźnik odnowienia");
		put(m, "xhair.pixel_size", "Размер пикселя", "Pixel size", "Rozmiar piksela");
		put(m, "xhair.gap", "Отступ", "Gap", "Odstęp");
		put(m, "xhair.rounding", "Скругление", "Rounding", "Zaokrąglenie");
		put(m, "xhair.opacity", "Прозрачность", "Opacity", "Przezroczystość");
		put(m, "xhair.outline_width", "Толщ. обводки", "Outline width", "Grub. obram.");
		put(m, "xhair.outline", "Обводка", "Outline", "Obramowanie");
		put(m, "xhair.glow", "Свечение", "Glow", "Poświata");
		put(m, "xhair.target_tint", "Подсветка цели", "Target tint", "Kolor celu");
		put(m, "xhair.hide_f5", "Скрыть в F5", "Hide in F5", "Ukryj w F5");

		// Notifications & HUD
		put(m, "notif.enabled", "Модуль включён", "Module enabled", "Moduł włączony");
		put(m, "notif.disabled", "Модуль выключен", "Module disabled", "Moduł wyłączony");
		put(m, "notif.title", "Уведомления", "Notifications", "Powiadomienia");
		put(m, "notif.preview", "Предпросмотр", "Preview", "Podgląd");
		put(m, "hud.allow_connect", "Разрешить соединение", "Allow connection", "Zezwól na łączenie");
		put(m, "hud.wm_time", "Time ", "Time ", "Czas ");
		put(m, "hud.wm_singleplayer", "Singleplayer", "Singleplayer", "Jednoosobowa");
		put(m, "hud.bps_unit", " b/s", " b/s", " bl/s");
		put(m, "hud.space", "SPACE", "SPACE", "SPACJA");
		put(m, "hud.potions", "Potions", "Potions", "Mikstury");
		put(m, "hud.cooldowns", "Cooldowns", "Cooldowns", "Odnowienia");
		put(m, "hud.hotkeys", "Hotkeys", "Hotkeys", "Skróty");
		put(m, "hud.preview_strength", "Сила II", "Strength II", "Siła II");
		put(m, "hud.preview_speed", "Скорость II", "Speed II", "Szybkość II");
		put(m, "hud.preview_pearl", "Эндер-пёрл", "Ender Pearl", "Perła Endu");
		put(m, "hud.preview_gapple", "Золотое яблоко", "Golden Apple", "Złote jabłko");
		put(m, "music.none", "Нет музыки", "No music", "Brak muzyki");
		put(m, "music.source", "Spotify / браузер", "Spotify / browser", "Spotify / przeglądarka");

		return m;
	}

	private static Map<String, String[]> buildModuleNames() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "TargetESP", "TargetESP", "TargetESP", "Efekt celu");
		put(m, "HitColor", "HitColor", "HitColor", "Kolor ciosu");
		put(m, "CustomHitbox", "CustomHitbox", "CustomHitbox", "Własne hitboxy");
		put(m, "MotionBlur", "MotionBlur", "MotionBlur", "Rozmycie ruchu");
		put(m, "FPS Lock", "FPS Lock", "FPS Lock", "Limit FPS");
		put(m, "NoRender", "NoRender", "NoRender", "Ukryj efekty");
		put(m, "Watermark", "Watermark", "Watermark", "Znak wodny");
		put(m, "ArrayList", "ArrayList", "ArrayList", "Lista modułów");
		put(m, "Keystrokes", "Keystrokes", "Keystrokes", "Klawisze HUD");
		put(m, "TargetHUD", "TargetHUD", "TargetHUD", "Panel celu");
		put(m, "MusicHUD", "MusicHUD", "MusicHUD", "Muzyka HUD");
		put(m, "BossBar", "BossBar", "BossBar", "Pasek bossa");
		put(m, "Coords", "Coords", "Coords", "Koordynaty");
		put(m, "BPS", "BPS", "BPS", "Prędkość BPS");
		put(m, "Crosshair", "Crosshair", "Crosshair", "Celownik");
		put(m, "Notifications", "Notifications", "Notifications", "Powiadomienia");
		put(m, "Potions", "Potions", "Potions", "Mikstury");
		put(m, "Cooldowns", "Cooldowns", "Cooldowns", "Odnowienia");
		put(m, "Hotkeys", "Hotkeys", "Hotkeys", "Skróty");
		put(m, "Fullbright", "Fullbright", "Fullbright", "Pełna jasność");
		put(m, "Atmosphere", "Atmosphere", "Atmosphere", "Atmosfera");
		put(m, "AncientDebris", "AncientDebris", "AncientDebris", "Pradawne zgliszcza");
		put(m, "AucHelper", "AucHelper", "AucHelper", "Pomocnik aukcji");
		put(m, "FakePlayer", "FakePlayer", "FakePlayer", "Fałszywy gracz");
		return m;
	}

	private static Map<String, String[]> buildModuleDescs() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "TargetESP",
			"Объёмные анимированные эффекты вокруг цели",
			"Animated 3D visual effects orbiting your target",
			"Animowane efekty 3D wokół aktualnego celu");
		put(m, "HitColor",
			"Цвет вспышки на модели при получении урона",
			"Custom tint flash on entities when taking damage",
			"Własny kolor błysku na modelu przy otrzymaniu obrażeń");
		put(m, "CustomHitbox",
			"Цветные хитбоксы F3+B с контуром и заливкой",
			"Colored F3+B entity hitboxes with outline and fill",
			"Kolorowe hitboxy F3+B z obramowaniem i wypełnieniem");
		put(m, "MotionBlur",
			"Размытие усиливается с ростом скорости поворота камеры",
			"Directional blur that scales with camera turn speed",
			"Rozmycie ruchu rosnące wraz z prędkością obrotu kamery");
		put(m, "FPS Lock",
			"Свой лимит частоты кадров в игре",
			"Custom in-game framerate cap",
			"Własny limit liczby klatek na sekundę w grze");
		put(m, "NoRender",
			"Скрывает мешающие PvP-эффекты: огонь, тошноту, слепоту, туман воды/лавы и тотем",
			"Hides distracting PvP effects: fire, nausea, blindness, fog, and totem overlays",
			"Ukrywa przeszkadzające efekty PvP: ogień, mdłości, ślepotę, mgłę i totem");
		put(m, "Watermark",
			"Компактный остров сверху с FPS, пингом, TPS, временем и IP",
			"Compact top island showing FPS, ping, TPS, time, and server IP",
			"Kompaktowa wyspa u góry z FPS, pingiem, TPS, czasem i IP");
		put(m, "ArrayList",
			"Список активных модулей с плавной анимацией на экране",
			"Smoothly animated list of enabled modules on screen",
			"Płynnie animowana lista włączonych modułów na ekranie");
		put(m, "Keystrokes",
			"Отображение нажатий WASD и Space в реальном времени",
			"Real-time WASD and Space key press display",
			"Wyświetlanie naciśnięć WASD i spacji w czasie rzeczywistym");
		put(m, "TargetHUD",
			"Стильная карточка цели с реальным ХП, иконкой и экипировкой",
			"Sleek target card with live HP, avatar, and worn gear",
			"Stylowa karta celu z aktualnym HP, awatarem i ekwipunkiem");
		put(m, "MusicHUD",
			"Текущая музыка с ПК: обложка, трек, артист, тайминг и управление",
			"Live PC music player: cover art, track, artist, timeline, and controls",
			"Muzyka z komputera: okładka, utwór, artysta, pasek czasu i sterowanie");
		put(m, "BossBar",
			"Кастомный боссбар под островом с плавным соединением",
			"Custom boss bar smoothly linked beneath the top island",
			"Własny pasek bossa płynnie połączony pod górną wyspą");
		put(m, "Coords",
			"Компактная плашка с текущими координатами XYZ в стиле уведомлений",
			"Compact pill displaying your current XYZ coordinates",
			"Kompaktowy pasek z aktualnymi współrzędnymi XYZ");
		put(m, "BPS",
			"Компактная плашка со скоростью передвижения в блоках/сек (BPS)",
			"Compact pill displaying movement speed in blocks per second",
			"Kompaktowy pasek z prędkością ruchu w blokach na sekundę");
		put(m, "Crosshair",
			"Редактор кастомного прицела с авто-динамикой и ванильным смещением",
			"Custom pixel crosshair editor with auto-dynamics and attack spread",
			"Edytor własnego celownika z automatyczną dynamiką ataku");
		put(m, "Notifications",
			"Компактные уведомления. Перетаскиваются в чате",
			"Compact toast notifications. Draggable while chat is open",
			"Kompaktowe powiadomienia. Przesuwane po otwarciu czatu");
		put(m, "Potions",
			"Список активных эффектов зелий с таймерами в стиле карточки",
			"Active potion effects list with timers in card style",
			"Lista aktywnych efektów mikstur z licznikami czasu");
		put(m, "Cooldowns",
			"Отображение активных кулдаунов предметов (пёрлы, яблоки, щит)",
			"Displays active item cooldowns (pearls, apples, shield)",
			"Pokazuje aktywne czasy odnowienia przedmiotów (perły, jabłka, tarcza)");
		put(m, "Hotkeys",
			"Список включённых модулей с назначенными клавишами",
			"List of enabled modules with assigned keybinds",
			"Lista włączonych modułów z przypisanymi klawiszami");
		put(m, "Fullbright",
			"Освещение мира: обычное (Gamma), эффектом (Potion) или динамическое как факел",
			"World lighting via Gamma, Night Vision potion, or dynamic torch radius",
			"Oświetlenie świata: Gamma, efekt mikstury lub dynamiczna pochodnia");
		put(m, "Atmosphere",
			"Атмосфера: дождь с лужами, бликами и небом, либо снег с притаптываемыми сугробами и следами",
			"Atmosphere: rain with puddles, reflections & sky, or snow with trampleable drifts & footprints",
			"Atmosfera: deszcz z kałużami i odbiciami lub śnieg z zaspami i śladami");
		put(m, "AncientDebris",
			"Перекрашивает древние обломки в выбранный цвет",
			"Recolors Ancient Debris blocks to your chosen color",
			"Zmienia kolor bloków pradawnych zgliszczy na wybrany");
		put(m, "AucHelper",
			"Сортирует товары на аукционе (/ah) от дешёвых к дорогим",
			"Sorts auction house (/ah) listings from cheapest to most expensive",
			"Sortuje przedmioty na aukcji (/ah) od najtańszych do najdroższych");
		put(m, "FakePlayer",
			"Создаёт фейкового игрока FakePlayer для теста всех визуалов, ударов и критов",
			"Spawns a client-side FakePlayer to test visuals, hits, and crits",
			"Tworzy fałszywego gracza do testowania wizualiów, ciosów i krytów");
		return m;
	}

	private static Map<String, String[]> buildSettingNames() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "Style", "Style", "Style", "Styl");
		put(m, "Radius", "Radius", "Radius", "Promień");
		put(m, "Speed", "Speed", "Speed", "Prędkość");
		put(m, "Glow Bloom", "Glow Bloom", "Glow Bloom", "Poświata");
		put(m, "Accent Color", "Accent Color", "Accent Color", "Kolor akcentu");
		put(m, "Hit Color", "Hit Color", "Hit Color", "Kolor ciosu");
		put(m, "Border Color", "Border Color", "Border Color", "Kolor obramowania");
		put(m, "Fill Color", "Fill Color", "Fill Color", "Kolor wypełnienia");
		put(m, "Strength", "Strength", "Strength", "Siła");
		put(m, "Limit", "Limit", "Limit", "Limit");
		put(m, "Hide", "Hide", "Hide", "Ukryj");
		put(m, "FPS", "FPS", "FPS", "FPS");
		put(m, "Ping", "Ping", "Ping", "Ping");
		put(m, "TPS", "TPS", "TPS", "TPS");
		put(m, "Time", "Time", "Time", "Czas");
		put(m, "Server IP", "Server IP", "Server IP", "IP serwera");
		put(m, "Sort", "Sort", "Sort", "Sortowanie");
		put(m, "Glow Bar", "Glow Bar", "Glow Bar", "Pasek poświaty");
		put(m, "Spacing", "Spacing", "Spacing", "Odstęp");
		put(m, "Space Bar", "Space Bar", "Space Bar", "Spacja");
		put(m, "Rounding", "Rounding", "Rounding", "Zaokrąglenie");
		put(m, "Opacity", "Opacity", "Opacity", "Przezroczystość");
		put(m, "Layout", "Layout", "Layout", "Układ");
		put(m, "Ambient Glow", "Ambient Glow", "Ambient Glow", "Poświata tła");
		put(m, "Editor", "Editor", "Editor", "Edytor");
		put(m, "Pixel Size", "Pixel Size", "Pixel Size", "Rozmiar piksela");
		put(m, "Auto-Dynamic", "Auto-Dynamic", "Auto-Dynamic", "Auto-dynamika");
		put(m, "Dynamic Spread", "Dynamic Spread", "Dynamic Spread", "Siła rozrzutu");
		put(m, "Outline", "Outline", "Outline", "Obramowanie");
		put(m, "Color", "Color", "Color", "Kolor");
		put(m, "Duration", "Duration", "Duration", "Czas trwania");
		put(m, "Type", "Type", "Type", "Typ");
		put(m, "Torch Radius", "Torch Radius", "Torch Radius", "Promień światła");
		put(m, "Trigger", "Trigger", "Trigger", "Aktywacja");
		put(m, "Intensity", "Intensity", "Intensity", "Intensywność");
		put(m, "Wind", "Wind", "Wind", "Wiatr");
		put(m, "Ground Layer", "Ground Layer", "Ground Layer", "Warstwa podłoża");
		put(m, "Coverage", "Coverage", "Coverage", "Pokrycie");
		put(m, "Reflections", "Reflections", "Reflections", "Odbicia");
		put(m, "Ripples", "Ripples", "Ripples", "Fale na wodzie");
		put(m, "Footprints", "Footprints", "Footprints", "Ślady stóp");
		put(m, "Sky & Mood", "Sky & Mood", "Sky & Mood", "Niebo i klimat");
		put(m, "Weather Tint", "Weather Tint", "Weather Tint", "Kolor pogody");
		put(m, "Rain", "Rain", "Rain", "Deszcz");
		put(m, "Rain Density", "Rain Density", "Rain Density", "Gęstość deszczu");
		put(m, "Puddles", "Puddles", "Puddles", "Kałuże");
		put(m, "Wetness", "Wetness", "Wetness", "Wilgotność");
		put(m, "Wall Streams", "Wall Streams", "Wall Streams", "Spływ po ścianach");
		put(m, "Rain Color", "Rain Color", "Rain Color", "Kolor deszczu");
		put(m, "Copy Gear", "Copy Gear", "Copy Gear", "Kopiuj ekwipunek");
		put(m, "Copy Skin", "Copy Skin", "Copy Skin", "Kopiuj skina");
		put(m, "Auto Heal", "Auto Heal", "Auto Heal", "Auto leczenie");
		put(m, "Position", "Position", "Position", "Pozycja");
		return m;
	}

	private static Map<String, String[]> buildOptionLabels() {
		Map<String, String[]> m = new HashMap<>();
		// ClickGUI theme controls
		put(m, "Glass", "Glass", "Glass", "Szkło");
		put(m, "Matte", "Matte", "Matte", "Mat");
		put(m, "Blur", "Blur", "Blur", "Rozmycie");
		put(m, "Dim", "Dim", "Dim", "Ciemne");
		put(m, "None", "None", "None", "Brak");
		put(m, "Fade", "Fade", "Fade", "Zanikanie");
		put(m, "Scale", "Scale", "Scale", "Skala");

		// Module mode & multi-mode options
		put(m, "Ghosts", "Ghosts", "Ghosts", "Duchy");
		put(m, "Crystals", "Crystals", "Crystals", "Kryształy");
		put(m, "Chains", "Chains", "Chains", "Łańcuchy");
		put(m, "Fire", "Fire", "Fire", "Ogień");
		put(m, "Nausea", "Nausea", "Nausea", "Mdłości");
		put(m, "Blindness", "Blindness", "Blindness", "Ślepota");
		put(m, "Darkness", "Darkness", "Darkness", "Ciemność");
		put(m, "Wither", "Wither", "Wither", "Obumarcie");
		put(m, "Water/Lava", "Water/Lava", "Water/Lava", "Woda/Lawa");
		put(m, "Totem Pop", "Totem Pop", "Totem Pop", "Anim. totemu");
		put(m, "Totem Particles", "Totem Particles", "Totem Particles", "Cząstki totemu");
		put(m, "Hurt Cam", "Hurt Cam", "Hurt Cam", "Drganie kamery");
		put(m, "Length", "Length", "Length", "Długość");
		put(m, "Alpha", "Alpha", "Alpha", "Alfab.");
		put(m, "Ring Card", "Ring Card", "Ring Card", "Karta z kołem");
		put(m, "Compact Bar", "Compact Bar", "Compact Bar", "Kompaktowy");
		put(m, "Gamma", "Gamma", "Gamma", "Gamma");
		put(m, "Potion", "Potion", "Potion", "Mikstura");
		put(m, "Dynamic", "Dynamic", "Dynamic", "Dynamiczna");
		put(m, "Rain", "Rain", "Rain", "Deszcz");
		put(m, "Snow", "Snow", "Snow", "Śnieg");
		put(m, "Always", "Always", "Always", "Zawsze");
		put(m, "In Weather", "In Weather", "In Weather", "Przy pogodzie");
		put(m, "In Rain", "In Rain", "In Rain", "W deszczu");
		return m;
	}

	private static Map<String, String[]> buildActionLabels() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "Открыть редактор прицела", "Открыть редактор прицела", "Open Crosshair Editor", "Otwórz edytor celownika");
		put(m, "Переставить ко мне", "Переставить ко мне", "Move to me", "Przenieś do mnie");
		return m;
	}

	private static Map<String, String[]> buildThemeNames() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "Snow", "Snow", "Snow", "Śnieg");
		put(m, "Amethyst", "Amethyst", "Amethyst", "Ametyst");
		put(m, "Sapphire", "Sapphire", "Sapphire", "Szafir");
		put(m, "Ice", "Ice", "Ice", "Lód");
		put(m, "Mint", "Mint", "Mint", "Mięta");
		put(m, "Amber", "Amber", "Amber", "Bursztyn");
		put(m, "Sunset", "Sunset", "Sunset", "Zachód");
		put(m, "Orchid", "Orchid", "Orchid", "Orchidea");
		put(m, "Rose", "Rose", "Rose", "Róża");
		put(m, "Ruby", "Ruby", "Ruby", "Rubin");
		put(m, "Emerald", "Emerald", "Emerald", "Szmaragd");
		put(m, "Teal", "Teal", "Teal", "Turkus");
		return m;
	}

	private static Map<String, String[]> buildWidgetNames() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "WATERMARK", "Watermark", "Watermark", "Znak wodny");
		put(m, "ARRAYLIST", "ArrayList", "ArrayList", "Lista modułów");
		put(m, "KEYSTROKES", "Keystrokes", "Keystrokes", "Klawisze HUD");
		put(m, "TARGET_HUD", "TargetHUD", "TargetHUD", "Panel celu");
		put(m, "MUSIC_HUD", "MusicHUD", "MusicHUD", "Muzyka HUD");
		put(m, "COORDS_HUD", "Coords", "Coords", "Koordynaty");
		put(m, "BPS_HUD", "BPS", "BPS", "Prędkość BPS");
		put(m, "POTIONS", "Potions", "Potions", "Mikstury");
		put(m, "COOLDOWNS", "Cooldowns", "Cooldowns", "Odnowienia");
		put(m, "HOTKEYS", "Hotkeys", "Hotkeys", "Skróty");
		put(m, "NOTIFICATIONS", "Notifications", "Notifications", "Powiadomienia");
		put(m, "BOSS_BAR", "BossBar", "BossBar", "Pasek bossa");
		return m;
	}

	private static Map<String, String[]> buildEffectNames() {
		Map<String, String[]> m = new HashMap<>();
		put(m, "speed", "Скорость", "Speed", "Szybkość");
		put(m, "slowness", "Замедление", "Slowness", "Spowolnienie");
		put(m, "haste", "Спешка", "Haste", "Pośpiech");
		put(m, "mining_fatigue", "Утомление", "Mining Fatigue", "Wyczerpanie");
		put(m, "strength", "Сила", "Strength", "Siła");
		put(m, "instant_health", "Исцеление", "Instant Health", "Natychm. leczenie");
		put(m, "instant_damage", "Урон", "Instant Damage", "Natychm. obrażenia");
		put(m, "jump_boost", "Прыгучесть", "Jump Boost", "Wzmocniony skok");
		put(m, "nausea", "Тошнота", "Nausea", "Mdłości");
		put(m, "regeneration", "Регенерация", "Regeneration", "Regeneracja");
		put(m, "resistance", "Сопротивление", "Resistance", "Odporność");
		put(m, "fire_resistance", "Огнестойкость", "Fire Resistance", "Odporność na ogień");
		put(m, "water_breathing", "Подводное дыхание", "Water Breathing", "Oddychanie pod wodą");
		put(m, "invisibility", "Невидимость", "Invisibility", "Niewidzialność");
		put(m, "blindness", "Слепота", "Blindness", "Ślepota");
		put(m, "night_vision", "Ночное зрение", "Night Vision", "Noktowizja");
		put(m, "hunger", "Голод", "Hunger", "Głód");
		put(m, "weakness", "Слабость", "Weakness", "Słabość");
		put(m, "poison", "Отравление", "Poison", "Trucizna");
		put(m, "wither", "Иссушение", "Wither", "Obumarcie");
		put(m, "health_boost", "Прилив здоровья", "Health Boost", "Zwiększ. zdrowie");
		put(m, "absorption", "Поглощение", "Absorption", "Absorpcja");
		put(m, "saturation", "Насыщение", "Saturation", "Nasycenie");
		put(m, "glowing", "Свечение", "Glowing", "Świecenie");
		put(m, "levitation", "Левитация", "Levitation", "Lewitacja");
		put(m, "luck", "Везение", "Luck", "Szczęście");
		put(m, "unluck", "Невезение", "Bad Luck", "Pech");
		put(m, "slow_falling", "Плавное падение", "Slow Falling", "Powolne opadanie");
		put(m, "conduit_power", "Сила источника", "Conduit Power", "Potęga przewodni");
		put(m, "dolphins_grace", "Грация дельфина", "Dolphin's Grace", "Gracja delfina");
		put(m, "bad_omen", "Дурное знамение", "Bad Omen", "Zły omen");
		put(m, "hero_of_the_village", "Герой деревни", "Hero of the Village", "Bohater wioski");
		put(m, "darkness", "Тьма", "Darkness", "Ciemność");
		return m;
	}
}
