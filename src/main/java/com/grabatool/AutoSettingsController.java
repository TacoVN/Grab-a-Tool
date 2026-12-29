package com.grabatool;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.grabatool.mixin.DebugScreenOverlayAccessor;
import com.grabatool.mixin.OptionInstanceAccessor;
import com.grabatool.mixin.ProfilerPieChartAccessor;
import com.grabatool.mixin.ToggleKeyMappingAccessor;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.ToggleKeyMapping;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import org.jspecify.annotations.Nullable;

public final class AutoSettingsController {
	@FunctionalInterface
	public interface WidgetFactory {
		AbstractWidget create(Minecraft minecraft, GrabAToolConfig config, int width);
	}

	public record OptionSpec(
		String id,
		String category,
		Component displayLabel,
		boolean isPostJoinState,
		Supplier<JsonElement> defaultValueSupplier,
		WidgetFactory widgetFactory,
		BiConsumer<Minecraft, JsonElement> applier,
		Function<Minecraft, JsonElement> capturer
	) {
		public AbstractWidget createValueWidget(Minecraft minecraft, GrabAToolConfig config, int width) {
			return this.widgetFactory.create(minecraft, config, width);
		}

		public JsonElement defaultValue() {
			return this.defaultValueSupplier.get();
		}

		public void applyToMinecraft(Minecraft minecraft, JsonElement value) {
			this.applier.accept(minecraft, value);
		}

		public JsonElement captureFromMinecraft(Minecraft minecraft) {
			return this.capturer.apply(minecraft);
		}
	}

	private static @Nullable String activeWorldName;
	private static @Nullable String cachedPreviousWorldName;
	private static @Nullable Boolean cachedPreviousRenderProfilerChart;
	private static final Map<String, JsonElement> PREVIOUS_WORLD_CACHE = new LinkedHashMap<>();

	private static final Map<String, JsonElement> PENDING_POST_JOIN_VALUES = new LinkedHashMap<>();
	private static @Nullable Boolean pendingRenderProfilerChart;
	private static @Nullable String lastLevelPostJoinWorld;
	private static final Map<String, JsonElement> LAST_LEVEL_POST_JOIN_STATES = new LinkedHashMap<>();

	private AutoSettingsController() {
	}

	public static List<OptionSpec> buildOptionSpecs(Minecraft minecraft) {
		Options options = minecraft.options;
		List<OptionSpec> list = new ArrayList<>();

		// General
		list.add(vanillaOption("fov", "General", options.fov(), 90));
		list.add(vanillaOption("showSubtitles", "General", options.showSubtitles(), true));
		list.add(perspectiveOption());
		list.add(sprintToggledOption());

		// Video Settings (synced 1:1 with Simple Mode's 7 streamlined options)
		for (SimpleVideoOptions.Entry<?> entry : SimpleVideoOptions.allEntries(options)) {
			list.add(vanillaVideoOption(entry));
		}

		// F3
		list.add(debugEntryOption("hitboxes", "F3", "Hitboxes", DebugScreenEntries.ENTITY_HITBOXES, false));
		list.add(debugEntryOption("chunkBorders", "F3", "Chunk Borders", DebugScreenEntries.CHUNK_BORDERS, true));
		list.add(pieDirectoryOption());

		return list;
	}

	public static void ensureAllOptionsInitialized(GrabAToolConfig config, List<OptionSpec> specs) {
		boolean dirty = false;
		Set<String> validIds = new HashSet<>(specs.size());
		for (OptionSpec spec : specs) {
			validIds.add(spec.id());
		}
		if (config.autoSettings.keySet().retainAll(validIds)) {
			dirty = true;
		}
		for (OptionSpec spec : specs) {
			JsonElement existing = config.autoSettings.get(spec.id());
			if (existing == null || !existing.isJsonPrimitive()) {
				config.autoSettings.put(spec.id(), spec.defaultValue());
				dirty = true;
			}
		}
		if (dirty) {
			config.save();
		}
	}

	public static void onSingleplayerWorldLoad(@Nullable Minecraft minecraft, @Nullable String levelId, boolean newWorld) {
		if (minecraft == null || levelId == null) {
			return;
		}
		GrabAToolConfig config = GrabAToolConfig.get();
		PENDING_POST_JOIN_VALUES.clear();
		pendingRenderProfilerChart = null;

		if (!config.autoSettingsEnabled) {
			clearPreviousWorldCache();
			lastLevelPostJoinWorld = null;
			LAST_LEVEL_POST_JOIN_STATES.clear();
			activeWorldName = levelId;
			return;
		}

		List<OptionSpec> specs = buildOptionSpecs(minecraft);
		ensureAllOptionsInitialized(config, specs);
		if (!newWorld) {
			if (levelId.equals(cachedPreviousWorldName)) {
				restoreCachedWorldSettings(minecraft, specs);
			}
			clearPreviousWorldCache();
			lastLevelPostJoinWorld = null;
			LAST_LEVEL_POST_JOIN_STATES.clear();
			activeWorldName = levelId;
			return;
		}

		JsonElement pieEl = config.autoSettings.get("pieDirectory");
		String pieDir = (pieEl != null && pieEl.isJsonPrimitive()) ? normalizePiePathForConfig(pieEl.getAsString()) : "root";
		boolean autoOpenPie = !"root".equals(pieDir);

		if (activeWorldName != null) {
			cachedPreviousWorldName = activeWorldName;
			cachedPreviousRenderProfilerChart = autoOpenPie
				? ((DebugScreenOverlayAccessor) minecraft.getDebugOverlay()).grabatool$isRenderProfilerChart()
				: null;
			PREVIOUS_WORLD_CACHE.clear();
			boolean usePostJoinSnapshot = activeWorldName.equals(lastLevelPostJoinWorld);
			for (OptionSpec spec : specs) {
				JsonElement captured = (usePostJoinSnapshot && spec.isPostJoinState() && LAST_LEVEL_POST_JOIN_STATES.containsKey(spec.id()))
					? LAST_LEVEL_POST_JOIN_STATES.get(spec.id())
					: spec.captureFromMinecraft(minecraft);
				PREVIOUS_WORLD_CACHE.put(spec.id(), captured);
			}
		} else {
			clearPreviousWorldCache();
		}
		lastLevelPostJoinWorld = null;
		LAST_LEVEL_POST_JOIN_STATES.clear();
		activeWorldName = levelId;

		applyOptionMap(minecraft, specs, config.autoSettings);
		pendingRenderProfilerChart = autoOpenPie ? Boolean.TRUE : null;
	}

	public static void tryApplyPendingJoinState(@Nullable Minecraft minecraft) {
		if (minecraft == null || minecraft.level == null || minecraft.gui.screen() != null) {
			return;
		}
		if (!GrabAToolConfig.get().autoSettingsEnabled) {
			PENDING_POST_JOIN_VALUES.clear();
			pendingRenderProfilerChart = null;
			return;
		}

		if (!PENDING_POST_JOIN_VALUES.isEmpty()) {
			Map<String, JsonElement> toApply = new LinkedHashMap<>(PENDING_POST_JOIN_VALUES);
			PENDING_POST_JOIN_VALUES.clear();
			Map<String, OptionSpec> byId = new HashMap<>();
			for (OptionSpec spec : buildOptionSpecs(minecraft)) {
				byId.put(spec.id(), spec);
			}
			for (Map.Entry<String, JsonElement> pending : toApply.entrySet()) {
				OptionSpec spec = byId.get(pending.getKey());
				if (spec != null && pending.getValue() != null) {
					spec.applyToMinecraft(minecraft, pending.getValue());
				}
			}
		}

		if (pendingRenderProfilerChart != null) {
			boolean openChart = pendingRenderProfilerChart;
			pendingRenderProfilerChart = null;
			((DebugScreenOverlayAccessor) minecraft.getDebugOverlay()).grabatool$setRenderProfilerChart(openChart);
			ThinModeController.requestProfilerReset();
		}
	}

	public static void onDisconnect(@Nullable Minecraft minecraft) {
		PENDING_POST_JOIN_VALUES.clear();
		pendingRenderProfilerChart = null;
		if (minecraft != null && minecraft.level != null && minecraft.isLocalServer() && activeWorldName != null) {
			lastLevelPostJoinWorld = activeWorldName;
			LAST_LEVEL_POST_JOIN_STATES.clear();
			for (OptionSpec spec : buildOptionSpecs(minecraft)) {
				if (spec.isPostJoinState()) {
					LAST_LEVEL_POST_JOIN_STATES.put(spec.id(), spec.captureFromMinecraft(minecraft));
				}
			}
		}
	}

	private static void applyOptionMap(Minecraft minecraft, List<OptionSpec> specs, Map<String, JsonElement> values) {
		for (OptionSpec spec : specs) {
			JsonElement value = values.get(spec.id());
			if (value == null || value.isJsonNull()) {
				continue;
			}
			if (spec.isPostJoinState()) {
				PENDING_POST_JOIN_VALUES.put(spec.id(), value);
				continue;
			}
			spec.applyToMinecraft(minecraft, value);
		}
		minecraft.options.save();
	}

	private static void clearPreviousWorldCache() {
		cachedPreviousWorldName = null;
		cachedPreviousRenderProfilerChart = null;
		PREVIOUS_WORLD_CACHE.clear();
	}

	private static void restoreCachedWorldSettings(Minecraft minecraft, List<OptionSpec> specs) {
		applyOptionMap(minecraft, specs, PREVIOUS_WORLD_CACHE);
		pendingRenderProfilerChart = cachedPreviousRenderProfilerChart;
	}

	private static <T> OptionSpec vanillaVideoOption(SimpleVideoOptions.Entry<T> entry) {
		return vanillaOption(entry.id(), "Video Settings", entry.option(), entry.defaultValue());
	}

	private static <T> OptionSpec vanillaOption(String id, String category, OptionInstance<T> live, T defaultVal) {
		String captionStr = live.toString();
		@SuppressWarnings("unchecked")
		OptionInstanceAccessor<T> accessor = (OptionInstanceAccessor<T>) (Object) live;
		return new OptionSpec(
			id,
			category,
			Component.literal(captionStr),
			false,
			() -> encodeValue(live.codec(), defaultVal),
			(minecraft, config, width) -> {
				Function<T, Component> liveToString = accessor.grabatool$getToString();
				T currentValue = decodeValue(live.codec(), config.autoSettings.get(id), defaultVal);
				OptionInstance.ValueSet<T> values = live.values();

				if (values instanceof OptionInstance.CycleableValueSet<T> cycleSet) {
					return CycleButton.builder(
						val -> extractValueText(liveToString.apply(val), captionStr),
						currentValue
					)
						.displayOnlyValue()
						.withValues(cycleSet.valueListSupplier())
						.create(0, 0, width, 20, Component.empty(), (btn, newVal) -> saveOption(config, id, encodeValue(live.codec(), newVal)));
				}

				if ((OptionInstance.ValueSet<?>) values instanceof OptionInstance.IntRange range && !range.applyValueImmediately()) {
					@SuppressWarnings("unchecked")
					OptionInstance.ValueSet<T> immediate = (OptionInstance.ValueSet<T>) (OptionInstance.ValueSet<?>) new OptionInstance.IntRange(
						range.minInclusive(),
						range.maxInclusive(),
						true
					);
					values = immediate;
				}
				OptionInstance<T> shadow = new OptionInstance<>(
					"",
					OptionInstance.noTooltip(),
					(ignored, val) -> extractValueText(liveToString.apply(val), captionStr),
					values,
					live.codec(),
					currentValue,
					newVal -> saveOption(config, id, encodeValue(live.codec(), newVal))
				);
				return shadow.createButton(minecraft.options, 0, 0, width);
			},
			(minecraft, value) -> {
				T decoded = decodeValue(live.codec(), value, null);
				if (decoded != null) {
					live.set(decoded);
				}
			},
			minecraft -> encodeValue(live.codec(), live.get())
		);
	}

	private static void saveOption(GrabAToolConfig config, String id, JsonElement value) {
		config.autoSettings.put(id, value);
		config.save();
	}

	private static String readStringOption(GrabAToolConfig config, String id, String defaultValue) {
		JsonElement raw = config.autoSettings.get(id);
		return raw != null && raw.isJsonPrimitive() ? raw.getAsString() : defaultValue;
	}

	private static Component extractValueText(Component formatted, String rawCaptionStr) {
		String raw = formatted.getString();
		String prefix = rawCaptionStr + ": ";
		if (raw.startsWith(prefix)) {
			return Component.literal(raw.substring(prefix.length()));
		}
		int sep = raw.indexOf(": ");
		if (sep >= 0 && sep + 2 < raw.length()) {
			return Component.literal(raw.substring(sep + 2));
		}
		return formatted;
	}

	private static AbstractWidget createBooleanToggle(GrabAToolConfig config, String id, boolean defaultValue, int width) {
		JsonElement raw = config.autoSettings.get(id);
		boolean current = raw != null && raw.isJsonPrimitive() ? raw.getAsBoolean() : defaultValue;
		return CycleButton.onOffBuilder(current)
			.displayOnlyValue()
			.create(0, 0, width, 20, Component.empty(), (button, val) -> saveOption(config, id, new JsonPrimitive(val)));
	}

	private static OptionSpec booleanOption(
		String id,
		String category,
		String label,
		Predicate<Minecraft> getter,
		BiConsumer<Minecraft, Boolean> setter,
		boolean defaultValue,
		boolean postJoin
	) {
		return new OptionSpec(
			id,
			category,
			Component.literal(label),
			postJoin,
			() -> new JsonPrimitive(defaultValue),
			(minecraft, config, width) -> createBooleanToggle(config, id, defaultValue, width),
			(minecraft, value) -> {
				if (value.isJsonPrimitive()) {
					setter.accept(minecraft, value.getAsBoolean());
				}
			},
			minecraft -> new JsonPrimitive(getter.test(minecraft))
		);
	}

	private static OptionSpec debugEntryOption(
		String id,
		String category,
		String label,
		ResourceKey<DebugScreenEntry> key,
		boolean defaultValue
	) {
		return new OptionSpec(
			id,
			category,
			Component.literal(label),
			false,
			() -> new JsonPrimitive(defaultValue),
			(minecraft, config, width) -> createBooleanToggle(config, id, defaultValue, width),
			(minecraft, value) -> minecraft.debugEntries.setStatus(key, parseDebugEntryStatus(value, defaultValue)),
			minecraft -> new JsonPrimitive(minecraft.debugEntries.getStatus(key).name())
		);
	}

	private static OptionSpec pieDirectoryOption() {
		Component label = Component.literal("Pie Directory");
		return new OptionSpec(
			"pieDirectory",
			"F3",
			label,
			false,
			() -> new JsonPrimitive("root"),
			(minecraft, config, width) -> {
				PieDirectoryEditBox box = new PieDirectoryEditBox(minecraft, width, label);
				box.setMaxLength(160);
				box.setValue(normalizePiePathForConfig(readStringOption(config, "pieDirectory", "root")));
				box.moveCursorToStart(false);
				box.setResponder(rawText -> {
					String cleaned = rawText != null ? rawText.trim() : "";
					if (!"root".equals(cleaned) && !cleaned.startsWith("root.")) {
						cleaned = normalizePiePathForConfig(cleaned);
						box.setValue(cleaned);
						return;
					}
					String normalized = normalizePiePathForConfig(cleaned);
					if (!normalized.equals(readStringOption(config, "pieDirectory", ""))) {
						saveOption(config, "pieDirectory", new JsonPrimitive(normalized));
					}
				});
				return box;
			},
			(minecraft, value) -> {
				String raw = value.isJsonPrimitive() ? value.getAsString() : "root";
				String normalized = normalizePiePathForConfig(raw).replace('.', '\u001e');
				((ProfilerPieChartAccessor) minecraft.getDebugOverlay().getProfilerPieChart()).grabatool$setProfilerTreePath(normalized);
			},
			minecraft -> {
				String path = ((ProfilerPieChartAccessor) minecraft.getDebugOverlay().getProfilerPieChart()).grabatool$getProfilerTreePath();
				if (path != null && !path.isBlank()) {
					return new JsonPrimitive(normalizePiePathForConfig(path.replace('\u001e', '.')));
				}
				return new JsonPrimitive("root");
			}
		);
	}

	private static OptionSpec perspectiveOption() {
		return new OptionSpec(
			"perspective",
			"General",
			Component.literal("Perspective"),
			true,
			() -> new JsonPrimitive(CameraType.FIRST_PERSON.name()),
			(minecraft, config, width) -> {
				CameraType current = parseCameraType(config.autoSettings.get("perspective"), CameraType.FIRST_PERSON);
				return CycleButton.<CameraType>builder(AutoSettingsController::cameraTypeLabel, current)
					.displayOnlyValue()
					.withValues(CameraType.values())
					.create(0, 0, width, 20, Component.empty(), (button, val) -> saveOption(config, "perspective", new JsonPrimitive(val.name())));
			},
			(minecraft, value) -> minecraft.options.setCameraType(parseCameraType(value, minecraft.options.getCameraType())),
			minecraft -> new JsonPrimitive(minecraft.options.getCameraType().name())
		);
	}

	private static OptionSpec sprintToggledOption() {
		return booleanOption(
			"sprintToggled",
			"General",
			"Sprint Toggled",
			minecraft -> {
				KeyMapping mapping = minecraft.options.keySprint;
				return mapping.isDown()
					|| (mapping instanceof ToggleKeyMapping toggle && ((ToggleKeyMappingAccessor) toggle).grabatool$isReleasedByScreenWhenDown());
			},
			(minecraft, val) -> {
				KeyMapping mapping = minecraft.options.keySprint;
				if (mapping.isDown() != val) {
					mapping.setDown(minecraft.options.toggleSprint().get() || val);
				}
				if (mapping instanceof ToggleKeyMapping toggle) {
					toggle.shouldRestoreStateOnScreenClosed();
				}
			},
			false,
			true
		);
	}

	private static final class PieDirectoryEditBox extends EditBox {
		private static final int ROOT_PREFIX_LEN = 4;
		private int highlightPos;

		private PieDirectoryEditBox(Minecraft minecraft, int width, Component label) {
			super(minecraft.font, 0, 0, width, 20, label);
		}

		@Override
		public void setHighlightPos(int pos) {
			super.setHighlightPos(pos);
			this.highlightPos = Math.clamp(pos, 0, this.getValue().length());
		}

		@Override
		public void deleteCharsToPos(int pos) {
			if (!this.getHighlighted().isEmpty()) {
				super.deleteCharsToPos(pos);
				return;
			}
			String value = this.getValue();
			int cursor = this.getCursorPosition();
			int start = Math.min(cursor, pos);
			int end = Math.max(cursor, pos);
			if (end <= ROOT_PREFIX_LEN) {
				return;
			}
			int clampedStart = Math.max(ROOT_PREFIX_LEN, start);
			if (clampedStart == ROOT_PREFIX_LEN && end < value.length() && value.charAt(end) != '.') {
				clampedStart = ROOT_PREFIX_LEN + 1;
			}
			if (clampedStart >= end) {
				return;
			}
			if (clampedStart != start) {
				if (cursor < clampedStart) {
					this.moveCursorTo(clampedStart, false);
					super.deleteCharsToPos(end);
				} else {
					super.deleteCharsToPos(clampedStart);
				}
				return;
			}
			super.deleteCharsToPos(pos);
		}

		@Override
		public void insertText(String text) {
			String value = this.getValue();
			if (!value.startsWith("root")) {
				super.insertText(text);
				return;
			}
			int cursor = this.getCursorPosition();
			int highlight = Math.clamp(this.highlightPos, 0, value.length());
			int selStart = Math.min(cursor, highlight);
			int selEnd = Math.max(cursor, highlight);
			boolean hasSel = selStart != selEnd;
			int effectiveStart = Math.max(ROOT_PREFIX_LEN, selStart);
			int effectiveEnd = Math.max(ROOT_PREFIX_LEN, selEnd);

			if (text.isEmpty()) {
				if (effectiveStart == ROOT_PREFIX_LEN) {
					if (hasSel) {
						String suffix = value.substring(effectiveEnd);
						if (!suffix.isEmpty() && suffix.charAt(0) != '.') {
							super.setValue("root." + suffix);
							this.moveCursorTo(ROOT_PREFIX_LEN + 1, false);
							return;
						}
						if (selStart < ROOT_PREFIX_LEN) {
							super.setValue("root" + suffix);
							this.moveCursorTo(ROOT_PREFIX_LEN, false);
							return;
						}
					} else if (selStart < ROOT_PREFIX_LEN) {
						return;
					}
				}
				super.insertText(text);
				return;
			}

			if (hasSel && selStart == 0 && selEnd == value.length()) {
				if (".".equals(text)) {
					super.setValue("root.");
					return;
				}
				String trimmed = text.trim();
				if ("root".equals(trimmed) || trimmed.indexOf('.') >= 0) {
					super.setValue(normalizePiePathForConfig(text));
				}
				return;
			}

			if (effectiveStart == ROOT_PREFIX_LEN) {
				if (text.startsWith("root.")) {
					text = text.substring(ROOT_PREFIX_LEN);
				} else if ("root".equals(text)) {
					if (effectiveEnd == value.length() && effectiveEnd > ROOT_PREFIX_LEN) {
						super.setValue("root");
						this.moveCursorTo(ROOT_PREFIX_LEN, false);
					}
					return;
				}
				if (text.charAt(0) != '.') {
					if (text.length() <= 1 || text.indexOf('.') < 0) {
						return;
					}
					text = "." + text;
				}
			}

			if (selStart < ROOT_PREFIX_LEN) {
				this.moveCursorTo(ROOT_PREFIX_LEN, false);
				if (hasSel) {
					this.setHighlightPos(effectiveEnd);
				}
			}
			super.insertText(text);
		}
	}

	private static String normalizePiePathForConfig(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return "root";
		}
		String cleaned = raw.trim().replace('\u001e', '.');
		if (cleaned.startsWith("[0]")) {
			cleaned = cleaned.substring(3).trim();
		}
		StringBuilder out = new StringBuilder("root");
		boolean first = true;
		for (String part : cleaned.split("\\.")) {
			String seg = part.trim();
			if (seg.isEmpty()) {
				continue;
			}
			if (first && "root".equals(seg)) {
				first = false;
				continue;
			}
			first = false;
			out.append('.').append(seg);
		}
		return out.toString();
	}

	private static DebugScreenEntryStatus parseDebugEntryStatus(@Nullable JsonElement el, boolean defaultEnabled) {
		if (el == null || !el.isJsonPrimitive()) {
			return defaultEnabled ? DebugScreenEntryStatus.ALWAYS_ON : DebugScreenEntryStatus.NEVER;
		}
		JsonPrimitive primitive = el.getAsJsonPrimitive();
		if (primitive.isString()) {
			String raw = primitive.getAsString().toUpperCase(Locale.ROOT);
			for (DebugScreenEntryStatus status : DebugScreenEntryStatus.values()) {
				if (status.name().equals(raw)) {
					return status;
				}
			}
			return DebugScreenEntryStatus.NEVER;
		}
		boolean enabled = primitive.isBoolean() ? primitive.getAsBoolean() : defaultEnabled;
		return enabled ? DebugScreenEntryStatus.ALWAYS_ON : DebugScreenEntryStatus.NEVER;
	}

	private static CameraType parseCameraType(@Nullable JsonElement el, CameraType defaultValue) {
		if (el == null || !el.isJsonPrimitive()) {
			return defaultValue;
		}
		String raw = el.getAsString().toUpperCase(Locale.ROOT);
		for (CameraType type : CameraType.values()) {
			if (type.name().equals(raw)) {
				return type;
			}
		}
		return defaultValue;
	}

	private static Component cameraTypeLabel(CameraType type) {
		return switch (type) {
			case FIRST_PERSON -> Component.literal("1st Person");
			case THIRD_PERSON_BACK -> Component.literal("3rd Person (Back)");
			case THIRD_PERSON_FRONT -> Component.literal("3rd Person (Front)");
		};
	}

	private static <T> JsonElement encodeValue(Codec<T> codec, T value) {
		return codec.encodeStart(JsonOps.INSTANCE, value).result().orElseGet(() -> new JsonPrimitive(String.valueOf(value)));
	}

	private static <T> T decodeValue(Codec<T> codec, @Nullable JsonElement el, T defaultValue) {
		if (el == null || el.isJsonNull()) {
			return defaultValue;
		}
		return codec.parse(JsonOps.INSTANCE, el).result().orElse(defaultValue);
	}
}
