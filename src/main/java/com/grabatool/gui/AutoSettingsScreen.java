package com.grabatool.gui;

import com.grabatool.AutoSettingsController.OptionSpec;
import com.grabatool.AutoSettingsController;
import com.grabatool.GrabAToolConfig;
import java.util.List;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

public final class AutoSettingsScreen extends OptionsSubScreen {
	private static final Component TITLE = Component.literal("Auto Settings");
	private static final int CONTROL_WIDTH = 150;

	private GrabAToolOptionsList autoList;

	public AutoSettingsScreen(Screen lastScreen, Options options) {
		super(lastScreen, options, TITLE);
	}

	@Override
	protected void addContents() {
		this.autoList = this.layout.addToContents(new GrabAToolOptionsList(this.minecraft, this.width, this));
		this.list = this.autoList;
		this.addOptions();
	}

	@Override
	protected void addOptions() {
		GrabAToolConfig config = GrabAToolConfig.get();
		List<OptionSpec> specs = AutoSettingsController.buildOptionSpecs(this.minecraft);
		AutoSettingsController.ensureAllOptionsInitialized(config, specs);
		String currentCategory = "General";
		this.autoList.addSectionHeader(currentCategory);

		CycleButton<Boolean> masterToggle = CycleButton.onOffBuilder(config.autoSettingsEnabled)
			.displayOnlyValue()
			.create(0, 0, CONTROL_WIDTH, 20, Component.empty(), (btn, val) -> {
				config.autoSettingsEnabled = val;
				config.save();
			});
		this.autoList.addLabeledWidget(Component.literal("Use Auto Settings"), masterToggle, CONTROL_WIDTH);

		for (OptionSpec spec : specs) {
			String cat = spec.category();
			if (!cat.isEmpty() && !cat.equals(currentCategory)) {
				currentCategory = cat;
				this.autoList.addSectionHeader(currentCategory);
			}

			AbstractWidget control = spec.createValueWidget(this.minecraft, config, CONTROL_WIDTH);
			this.autoList.addLabeledWidget(spec.displayLabel(), control, CONTROL_WIDTH);
		}
	}
}
