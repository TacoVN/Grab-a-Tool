package com.grabatool.gui;

import com.grabatool.EyeMeasurementController;
import com.grabatool.GrabAToolConfig;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public class GrabAToolSettingsScreen extends OptionsSubScreen {
	private static final Component TITLE = Component.literal("Grab a Tool! Settings");
	private GrabAToolOptionsList grabAToolList;
	private boolean editingThinModeKey;

	public GrabAToolSettingsScreen(Screen lastScreen, Options options) {
		super(lastScreen, options, TITLE);
	}

	@Override
	protected void addOptions() {
		GrabAToolConfig config = GrabAToolConfig.get();
		this.addGeneralSection(config);
		this.addToolsSection(config);
	}

	@Override
	protected void addContents() {
		this.grabAToolList = this.layout.addToContents(new GrabAToolOptionsList(this.minecraft, this.width, this));
		this.list = this.grabAToolList;
		this.addOptions();
	}

	private void addGeneralSection(GrabAToolConfig config) {
		CycleButton<Boolean> simpleModeButton = createToggle(
			"Simple Mode",
			config.simpleVideoSettings,
			value -> config.simpleVideoSettings = value,
			config
		);
		simpleModeButton.active = config.vanillaVideoSettings;
		CycleButton<Boolean> vanillaVideoButton = createToggle("Vanilla Video Settings", config.vanillaVideoSettings, value -> {
			config.vanillaVideoSettings = value;
			simpleModeButton.active = value;
		}, config);
		this.addToggleSection(
			"General",
			vanillaVideoButton,
			simpleModeButton,
			createToggle("F3 + F", config.f3F, value -> config.f3F = value, config),
			createToggle("Clean F3", config.cleanF3, value -> config.cleanF3 = value, config)
		);
	}

	private void addToolsSection(GrabAToolConfig config) {
		Button autoSettingsButton = Button.builder(
			Component.literal("Auto Settings"),
			button -> this.minecraft.gui.setScreen(new AutoSettingsScreen(this, this.options))
		).build();
		this.addToggleSection(
			"Tools",
			autoSettingsButton,
			createToggle("Eye Measurement", config.eyeMeasurement, value -> {
				config.eyeMeasurement = value;
				if (!value) {
					EyeMeasurementController.clearResult();
				}
			}, config)
		);
		this.grabAToolList.addKeyBind(
			Component.literal("Thin Mode"),
			config::thinModeKey,
			() -> this.editingThinModeKey,
			() -> {
				this.editingThinModeKey = true;
				this.grabAToolList.refreshKeyBinds();
			},
			() -> this.applyKeyBind(InputConstants.UNKNOWN)
		);
	}

	private void addToggleSection(String title, AbstractWidget... widgets) {
		this.grabAToolList.addSectionHeader(title);
		this.list.addSmall(List.of(widgets));
	}

	private CycleButton<Boolean> createToggle(String label, boolean initialValue, Consumer<Boolean> setter, GrabAToolConfig config) {
		return CycleButton.onOffBuilder(initialValue).create(Component.literal(label), (button, value) -> {
			setter.accept(value);
			config.save();
		});
	}

	private void applyKeyBind(InputConstants.Key key) {
		GrabAToolConfig config = GrabAToolConfig.get();
		this.editingThinModeKey = false;
		config.setThinModeKey(key);
		config.save();
		this.grabAToolList.refreshKeyBinds();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (this.editingThinModeKey) {
			this.applyKeyBind(InputConstants.Type.MOUSE.getOrCreate(event.button()));
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.editingThinModeKey) {
			this.applyKeyBind(event.isEscape() ? InputConstants.UNKNOWN : InputConstants.getKey(event));
			return true;
		}
		return super.keyPressed(event);
	}
}
