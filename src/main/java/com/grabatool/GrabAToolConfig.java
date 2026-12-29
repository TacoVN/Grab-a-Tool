package com.grabatool;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.grabatool.gui.ThinModeHud;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class GrabAToolConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("Grab a Tool!");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static GrabAToolConfig instance;

	public boolean vanillaVideoSettings = true;
	public boolean simpleVideoSettings = false;
	public boolean f3F = true;
	public boolean cleanF3 = true;
	public boolean eyeMeasurement = true;
	public boolean autoSettingsEnabled = false;
	public Map<String, JsonElement> autoSettings = new LinkedHashMap<>();
	public String thinModeKey = InputConstants.UNKNOWN.getName();
	public double thinECounterX = ThinModeHud.LEFT_STRIP_SNAP;
	public double thinECounterY = -1.0;
	public double thinEntitiesX = ThinModeHud.RIGHT_STRIP_SNAP;
	public double thinEntitiesY = -1.0;
	public double thinBlockEntitiesX = ThinModeHud.RIGHT_STRIP_SNAP;
	public double thinBlockEntitiesY = -1.0;
	public double thinPie2dX = ThinModeHud.RIGHT_STRIP_SNAP;
	public double thinPie2dY = -1.0;

	private transient InputConstants.Key cachedThinModeKey = InputConstants.UNKNOWN;

	public static GrabAToolConfig get() {
		if (instance == null) {
			load();
		}
		return instance;
	}

	public static void load() {
		Path path = path();
		GrabAToolConfig loaded = null;
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				loaded = GSON.fromJson(reader, GrabAToolConfig.class);
			} catch (IOException | RuntimeException exception) {
				LOGGER.warn("Could not read {}", path, exception);
			}
		}

		instance = loaded != null ? loaded : new GrabAToolConfig();
		if (instance.autoSettings == null) {
			instance.autoSettings = new LinkedHashMap<>();
		} else {
			instance.autoSettings.values().removeIf(el -> el == null || el.isJsonNull());
		}
		instance.setThinModeKey(parseKey(instance.thinModeKey));
		instance.thinECounterX = sanitizeThinCounterX(instance.thinECounterX, ThinModeHud.LEFT_STRIP_SNAP);
		instance.thinECounterY = sanitizeOptionalAxis(instance.thinECounterY);
		instance.thinEntitiesX = sanitizeThinCounterX(instance.thinEntitiesX, ThinModeHud.RIGHT_STRIP_SNAP);
		instance.thinEntitiesY = sanitizeOptionalAxis(instance.thinEntitiesY);
		instance.thinBlockEntitiesX = sanitizeThinCounterX(instance.thinBlockEntitiesX, ThinModeHud.RIGHT_STRIP_SNAP);
		instance.thinBlockEntitiesY = sanitizeOptionalAxis(instance.thinBlockEntitiesY);
		instance.thinPie2dX = sanitizeThinCounterX(instance.thinPie2dX, ThinModeHud.RIGHT_STRIP_SNAP);
		instance.thinPie2dY = sanitizeOptionalAxis(instance.thinPie2dY);
	}

	private static double sanitizeThinCounterX(double value, double defaultSnap) {
		if (!Double.isFinite(value)) {
			return defaultSnap;
		}
		if (Math.abs(value - ThinModeHud.RIGHT_STRIP_SNAP) < 0.001) {
			return ThinModeHud.RIGHT_STRIP_SNAP;
		}
		if (value < 0.0) {
			return ThinModeHud.LEFT_STRIP_SNAP;
		}
		return Math.clamp(value, 0.0, 1.0);
	}

	private static double sanitizeOptionalAxis(double value) {
		return (!Double.isFinite(value) || value < 0.0) ? -1.0 : Math.clamp(value, 0.0, 1.0);
	}

	public InputConstants.Key thinModeKey() {
		return this.cachedThinModeKey;
	}

	public void setThinModeKey(InputConstants.@Nullable Key key) {
		this.cachedThinModeKey = key != null ? key : InputConstants.UNKNOWN;
		this.thinModeKey = this.cachedThinModeKey.getName();
	}

	private static InputConstants.Key parseKey(@Nullable String name) {
		if (name == null || name.isBlank()) {
			return InputConstants.UNKNOWN;
		}
		try {
			return InputConstants.getKey(name);
		} catch (IllegalArgumentException exception) {
			return InputConstants.UNKNOWN;
		}
	}

	public void save() {
		Path path = path();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException exception) {
			LOGGER.warn("Could not save {}", path, exception);
		}
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("grabatool.json");
	}
}
