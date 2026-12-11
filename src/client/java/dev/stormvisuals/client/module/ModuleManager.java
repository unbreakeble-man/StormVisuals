package dev.stormvisuals.client.module;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Registry of all StormVisuals visual/HUD test modules and their settings.
 */
public final class ModuleManager {
	private static final ModuleManager INSTANCE = new ModuleManager();

	private final List<VisualModule> modules = new ArrayList<>();
	private final Map<Integer, Boolean> previousKeyState = new HashMap<>();

	// Direct handles to live Render & HUD modules for zero-overhead rendering
	public final VisualModule targetEsp;
	public final Setting.ModeSetting targetEspStyle;
	public final Setting.SliderSetting targetEspRadius;
	public final Setting.SliderSetting targetEspSpeed;
	public final Setting.BooleanSetting targetEspGlow;
	public final Setting.ColorSetting targetEspColor;
	public final VisualModule hitColor;
	public final Setting.ColorSetting hitColorTint;
	public final VisualModule customHitbox;
	public final Setting.ColorSetting hitboxBorderColor;
	public final Setting.ColorSetting hitboxFillColor;
	public final VisualModule motionBlur;
	public final Setting.SliderSetting motionBlurStrength;
	public final VisualModule fpsLock;
	public final Setting.SliderSetting fpsLockLimit;

	public final VisualModule watermark;
	public final Setting.BooleanSetting watermarkFps;
	public final Setting.BooleanSetting watermarkPing;
	public final Setting.BooleanSetting watermarkTps;
	public final Setting.BooleanSetting watermarkTime;
	public final Setting.BooleanSetting watermarkIp;

	public final VisualModule arrayList;
	public final Setting.ModeSetting arrayListSort;
	public final Setting.BooleanSetting arrayListGlow;
	public final Setting.SliderSetting arrayListSpacing;

	public final VisualModule keystrokes;
	public final Setting.BooleanSetting keystrokesSpace;
	public final Setting.SliderSetting keystrokesRadius;
	public final Setting.SliderSetting keystrokesAlpha;

	public final VisualModule targetHud;
	public final Setting.ModeSetting targetHudStyle;
	public final Setting.BooleanSetting targetHudGlow;

	public VisualModule musicHud;
	public VisualModule coordsHud;
	public VisualModule bpsHud;
	public VisualModule bossBarHud;

	public final VisualModule customCrosshair;
	public final Setting.ActionSetting crosshairEditorBtn;
	public final Setting.SliderSetting crosshairSize;
	public final Setting.BooleanSetting crosshairDynamic;
	public final Setting.SliderSetting crosshairDynamicStrength;
	public final Setting.BooleanSetting crosshairOutline;
	public final Setting.ColorSetting crosshairColor;

	public final VisualModule notifications;
	public final Setting.SliderSetting notificationsDuration;

	public final VisualModule fullbright;
	public final Setting.ModeSetting fullbrightMode;
	public final Setting.SliderSetting fullbrightDynamicRadius;

	public final VisualModule noRender;
	public final Setting.MultiModeSetting noRenderHide;

	public final VisualModule potionsHud;
	public final VisualModule cooldownsHud;
	public final VisualModule hotkeysHud;

	private ModuleManager() {
		// ======================== RENDER ========================
		this.targetEsp = register(new VisualModule(
			"TargetESP", "Объёмные анимированные эффекты вокруг цели", Category.RENDER, true
		));
		this.targetEspStyle = this.targetEsp.addSetting(new Setting.ModeSetting("Style", "Ghosts", "Ghosts", "Crystals", "Chains"));
		this.targetEspRadius = this.targetEsp.addSetting(new Setting.SliderSetting("Radius", 0.85f, 0.4f, 1.8f, 0.05f, "m"));
		this.targetEspSpeed = this.targetEsp.addSetting(new Setting.SliderSetting("Speed", 2.4f, 0.5f, 6.0f, 0.1f, "x"));
		this.targetEspGlow = this.targetEsp.addSetting(new Setting.BooleanSetting("Glow Bloom", true));
		this.targetEspColor = this.targetEsp.addSetting(new Setting.ColorSetting("Accent Color", 0.72f, 0.82f, 0.98f, 0.90f));

		this.hitColor = register(new VisualModule(
			"HitColor", "Цвет вспышки на модели при получении урона", Category.RENDER, false
		));
		this.hitColorTint = this.hitColor.addSetting(new Setting.ColorSetting("Hit Color", 0.76f, 0.70f, 1.0f, 0.55f));

		this.customHitbox = register(new VisualModule(
			"CustomHitbox", "Цветные хитбоксы F3+B с контуром и заливкой", Category.RENDER, false
		));
		this.hitboxBorderColor = this.customHitbox.addSetting(new Setting.ColorSetting("Border Color", 0.76f, 0.50f, 1.0f, 1.0f));
		this.hitboxFillColor = this.customHitbox.addSetting(new Setting.ColorSetting("Fill Color", 0.76f, 0.70f, 1.0f, 0.20f));

		this.motionBlur = register(new VisualModule(
			"MotionBlur", "Размытие усиливается с ростом скорости поворота камеры", Category.RENDER, false
		));
		this.motionBlurStrength = this.motionBlur.addSetting(new Setting.SliderSetting("Strength", 55f, 0f, 100f, 1f, "%"));

		this.fpsLock = register(new VisualModule(
			"FPS Lock", "Свой лимит частоты кадров в игре", Category.RENDER, false
		));
		this.fpsLockLimit = this.fpsLock.addSetting(new Setting.SliderSetting("Limit", 360f, 30f, 1000f, 5f, " FPS"));

		this.noRender = register(new VisualModule(
			"NoRender", "Скрывает мешающие PvP-эффекты: огонь, тошноту, слепоту, туман воды/лавы и тотем", Category.RENDER, true
		));
		this.noRenderHide = this.noRender.addSetting(new Setting.MultiModeSetting(
			"Hide",
			List.of("Fire", "Nausea", "Blindness", "Darkness", "Wither", "Water/Lava", "Totem Pop", "Totem Particles", "Hurt Cam"),
			"Fire", "Nausea", "Blindness", "Darkness", "Wither", "Water/Lava", "Totem Pop", "Totem Particles", "Hurt Cam"
		));

		// ======================== HUD ========================
		this.watermark = register(new VisualModule(
			"Watermark", "Компактный остров сверху с FPS, пингом, TPS, временем и IP", Category.HUD, true
		));
		this.watermarkFps = this.watermark.addSetting(new Setting.BooleanSetting("FPS", true));
		this.watermarkPing = this.watermark.addSetting(new Setting.BooleanSetting("Ping", true));
		this.watermarkTps = this.watermark.addSetting(new Setting.BooleanSetting("TPS", true));
		this.watermarkTime = this.watermark.addSetting(new Setting.BooleanSetting("Time", true));
		this.watermarkIp = this.watermark.addSetting(new Setting.BooleanSetting("Server IP", true));

		this.arrayList = register(new VisualModule(
			"ArrayList", "Список активных модулей с плавной анимацией на экране", Category.HUD, true
		));
		this.arrayListSort = this.arrayList.addSetting(new Setting.ModeSetting("Sort", "Length", "Length", "Alpha"));
		this.arrayListGlow = this.arrayList.addSetting(new Setting.BooleanSetting("Glow Bar", true));
		this.arrayListSpacing = this.arrayList.addSetting(new Setting.SliderSetting("Spacing", 2.5f, 0f, 6f, 0.5f, "px"));

		this.keystrokes = register(new VisualModule(
			"Keystrokes", "Отображение нажатий WASD и Space в реальном времени", Category.HUD, true
		));
		this.keystrokesSpace = this.keystrokes.addSetting(new Setting.BooleanSetting("Space Bar", true));
		this.keystrokesRadius = this.keystrokes.addSetting(new Setting.SliderSetting("Rounding", 6f, 0f, 12f, 1f, "px"));
		this.keystrokesAlpha = this.keystrokes.addSetting(new Setting.SliderSetting("Opacity", 82f, 30f, 100f, 1f, "%"));

		this.targetHud = register(new VisualModule(
			"TargetHUD", "Стильная карточка цели с реальным ХП, иконкой и экипировкой", Category.HUD, true
		));
		this.targetHudStyle = this.targetHud.addSetting(new Setting.ModeSetting("Layout", "Ring Card", "Ring Card", "Compact Bar"));
		this.targetHudGlow = this.targetHud.addSetting(new Setting.BooleanSetting("Ambient Glow", true));

		this.musicHud = register(new VisualModule(
			"MusicHUD", "Текущая музыка с ПК: обложка, трек, артист, тайминг и управление", Category.HUD, true
		));
		this.bossBarHud = register(new VisualModule(
			"BossBar", "Кастомный боссбар под островом с плавным соединением", Category.HUD, true
		));

		this.coordsHud = register(new VisualModule(
			"Coords", "Компактная плашка с текущими координатами XYZ в стиле уведомлений", Category.HUD, true
		));

		this.bpsHud = register(new VisualModule(
			"BPS", "Компактная плашка со скоростью передвижения в блоках/сек (BPS)", Category.HUD, true
		));

		this.customCrosshair = register(new VisualModule(
			"Crosshair", "Редактор кастомного прицела с авто-динамикой и ванильным смещением", Category.HUD, false
		));
		this.crosshairEditorBtn = this.customCrosshair.addSetting(new Setting.ActionSetting(
			"Editor", "Открыть редактор прицела", () -> {
				Minecraft mc = Minecraft.getInstance();
				if (mc != null && mc.gui != null) {
					mc.gui.setScreen(new dev.stormvisuals.client.crosshair.CrosshairEditorScreen(mc.gui.screen()));
				}
			}
		));
		this.crosshairSize = this.customCrosshair.addSetting(new Setting.SliderSetting("Pixel Size", 1.0f, 0.5f, 2.5f, 0.1f, "px"));
		this.crosshairDynamic = this.customCrosshair.addSetting(new Setting.BooleanSetting("Auto-Dynamic", true));
		this.crosshairDynamicStrength = this.customCrosshair.addSetting(
			new Setting.SliderSetting("Dynamic Spread", 1.2f, 0.2f, 3.5f, 0.1f, "x").visibleWhen(this.crosshairDynamic::get)
		);
		this.crosshairOutline = this.customCrosshair.addSetting(new Setting.BooleanSetting("Outline", true));
		this.crosshairColor = this.customCrosshair.addSetting(new Setting.ColorSetting("Color", 0.0f, 0.0f, 1.0f, 0.96f));

		this.notifications = register(new VisualModule(
			"Notifications", "Компактные уведомления. Перетаскиваются в чате", Category.HUD, true
		));
		this.notificationsDuration = this.notifications.addSetting(new Setting.SliderSetting("Duration", 2.5f, 1.0f, 6.0f, 0.5f, "s"));

		this.potionsHud = register(new VisualModule(
			"Potions", "Список активных эффектов зелий с таймерами в стиле карточки", Category.HUD, true
		));
		this.cooldownsHud = register(new VisualModule(
			"Cooldowns", "Отображение активных кулдаунов предметов (пёрлы, яблоки, щит)", Category.HUD, true
		));
		this.hotkeysHud = register(new VisualModule(
			"Hotkeys", "Список включённых модулей с назначенными клавишами", Category.HUD, true
		));

		// ======================== WORLD ========================
		this.fullbright = register(new VisualModule(
			"Fullbright", "Освещение мира: обычное (Gamma), эффектом (Potion) или динамическое как факел", Category.WORLD, false
		));
		this.fullbrightMode = this.fullbright.addSetting(new Setting.ModeSetting("Type", "Gamma", "Gamma", "Potion", "Dynamic"));
		this.fullbrightDynamicRadius = this.fullbright.addSetting(
			new Setting.SliderSetting("Torch Radius", 13f, 6f, 18f, 1f, "b").visibleWhen(() -> this.fullbrightMode.is("Dynamic"))
		);

		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
	}

	public static ModuleManager get() {
		return INSTANCE;
	}

	/** HotSwap-safe accessor for MusicHUD so it appears immediately even without JVM restart. */
	public VisualModule musicHud() {
		if (this.musicHud == null) {
			this.musicHud = register(new VisualModule(
				"MusicHUD", "Текущая музыка с ПК: обложка, трек, артист, тайминг и управление", Category.HUD, true
			));
		}
		return this.musicHud;
	}

	public VisualModule coordsHud() {
		if (this.coordsHud == null) {
			this.coordsHud = register(new VisualModule(
				"Coords", "Компактная плашка с текущими координатами XYZ в стиле уведомлений", Category.HUD, true
			));
		}
		return this.coordsHud;
	}

	public VisualModule bpsHud() {
		if (this.bpsHud == null) {
			this.bpsHud = register(new VisualModule(
				"BPS", "Компактная плашка со скоростью передвижения в блоках/сек (BPS)", Category.HUD, true
			));
		}
		return this.bpsHud;
	}

	public VisualModule bossBarHud() {
		if (this.bossBarHud == null) {
			this.bossBarHud = register(new VisualModule(
				"BossBar", "Кастомный боссбар под островом с плавным соединением", Category.HUD, true
			));
		}
		return this.bossBarHud;
	}

	private VisualModule register(VisualModule module) {
		this.modules.add(module);
		return module;
	}

	public List<VisualModule> getAll() {
		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		AucHelperModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
		return Collections.unmodifiableList(this.modules);
	}

	public List<VisualModule> getByCategory(Category category) {
		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		AucHelperModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
		List<VisualModule> result = new ArrayList<>();
		for (VisualModule m : this.modules) {
			if (m.getCategory() == category) {
				result.add(m);
			}
		}
		return result;
	}

	public List<VisualModule> search(String query) {
		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		AucHelperModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
		if (query == null || query.isBlank()) {
			return getAll();
		}
		String q = query.trim().toLowerCase(Locale.ROOT);
		List<VisualModule> result = new ArrayList<>();
		for (VisualModule m : this.modules) {
			if (dev.stormvisuals.client.lang.StormLang.matchesModuleQuery(m, q)) {
				result.add(m);
			}
		}
		return result;
	}

	public int countEnabled(Category category) {
		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		AucHelperModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
		int c = 0;
		for (VisualModule m : this.modules) {
			if (m.getCategory() == category && m.isEnabled()) {
				c++;
			}
		}
		return c;
	}

	public int countTotalEnabled() {
		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		AucHelperModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
		int c = 0;
		for (VisualModule m : this.modules) {
			if (m.isEnabled()) {
				c++;
			}
		}
		return c;
	}

	/**
	 * Checks bound keys once per client tick when no GUI screen is open.
	 */
	public void tickKeybinds(Minecraft mc) {
		dev.stormvisuals.client.render.atmosphere.AtmosphereModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.ensureRegistered(this.modules);
		AucHelperModule.ensureRegistered(this.modules);
		FakePlayerModule.ensureRegistered(this.modules);
		dev.stormvisuals.client.render.debris.AncientDebrisModule.tick(mc);
		AucHelperModule.tick(mc);
		FakePlayerModule.tick(mc);
		if (mc.gui.screen() != null || mc.getWindow() == null) {
			this.previousKeyState.clear();
			return;
		}
		for (VisualModule m : this.modules) {
			int code = m.getKeyCode();
			if (code == GLFW.GLFW_KEY_UNKNOWN || code <= 0) {
				continue;
			}
			boolean down = InputConstants.isKeyDown(mc.getWindow(), code);
			boolean wasDown = this.previousKeyState.getOrDefault(code, false);
			if (down && !wasDown) {
				m.toggle();
			}
			this.previousKeyState.put(code, down);
		}
	}
}
