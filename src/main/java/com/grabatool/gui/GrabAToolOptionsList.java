package com.grabatool.gui;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

public class GrabAToolOptionsList extends OptionsList {
	private static final int HEADER_HEIGHT = 14;
	private static final int HEADER_TEXT_OFFSET = -4;
	private static final int FIRST_HEADER_TEXT_OFFSET = -3;
	private final OptionsSubScreen screen;

	public GrabAToolOptionsList(Minecraft minecraft, int width, OptionsSubScreen screen) {
		super(minecraft, width, screen);
		this.screen = screen;
	}

	public void addSectionHeader(String title) {
		this.addHeader(Component.literal(title).withStyle(ChatFormatting.UNDERLINE, ChatFormatting.BOLD));
	}

	@Override
	public void addHeader(Component text) {
		int paddingTop = this.children().isEmpty() ? FIRST_HEADER_TEXT_OFFSET : HEADER_TEXT_OFFSET;
		this.addEntry(new OptionsList.HeaderEntry(this.screen, text, paddingTop) {}, HEADER_HEIGHT);
	}

	@Override
	public void applyUnsavedChanges() {
		super.applyUnsavedChanges();
		for (OptionsList.AbstractEntry child : this.children()) {
			if (child instanceof LabeledWidgetEntry entry
				&& entry.control instanceof OptionInstance.OptionInstanceSliderButton<?> slider) {
				slider.applyUnsavedValue();
			}
		}
	}

	public void addLabeledWidget(Component label, AbstractWidget control, int controlWidth) {
		this.addEntry(new LabeledWidgetEntry(label, control, controlWidth));
	}

	public void addKeyBind(
		Component label,
		Supplier<InputConstants.Key> getter,
		BooleanSupplier isSelected,
		Runnable onSelect,
		Runnable onReset
	) {
		KeyBindEntry entry = new KeyBindEntry(label, getter, isSelected, onSelect, onReset);
		this.addEntry(entry);
	}

	public void refreshKeyBinds() {
		for (OptionsList.AbstractEntry child : this.children()) {
			if (child instanceof KeyBindEntry entry) {
				entry.refreshEntry();
			}
		}
	}

	private final class KeyBindEntry extends OptionsList.AbstractEntry {
		private static final Component RESET_BUTTON_TITLE = Component.translatable("controls.reset");
		private final Component label;
		private final Supplier<InputConstants.Key> getter;
		private final BooleanSupplier isSelected;
		private final Button changeButton;
		private final Button resetButton;
		private boolean hasCollision;

		private KeyBindEntry(
			Component label,
			Supplier<InputConstants.Key> getter,
			BooleanSupplier isSelected,
			Runnable onSelect,
			Runnable onReset
		) {
			this.label = label;
			this.getter = getter;
			this.isSelected = isSelected;
			this.changeButton = Button.builder(label, button -> onSelect.run())
				.bounds(0, 0, 75, 20)
				.createNarration(defaultNarrationSupplier -> {
					InputConstants.Key current = getter.get();
					return current.equals(InputConstants.UNKNOWN)
						? Component.translatable("narrator.controls.unbound", label)
						: Component.translatable("narrator.controls.bound", label, defaultNarrationSupplier.get());
				})
				.build();
			this.resetButton = Button.builder(RESET_BUTTON_TITLE, button -> onReset.run())
				.bounds(0, 0, 50, 20)
				.createNarration(defaultNarrationSupplier -> Component.translatable("narrator.controls.reset", label))
				.build();
			this.refreshEntry();
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			int rowLeft = GrabAToolOptionsList.this.screen.width / 2 - 155;
			int rowRight = rowLeft + 310;
			int buttonY = this.getContentY();

			int resetButtonX = rowRight - this.resetButton.getWidth();
			this.resetButton.setPosition(resetButtonX, buttonY);
			this.resetButton.extractRenderState(graphics);

			int changeButtonX = resetButtonX - 5 - this.changeButton.getWidth();
			this.changeButton.setPosition(changeButtonX, buttonY);
			this.changeButton.extractRenderState(graphics);

			graphics.text(GrabAToolOptionsList.this.minecraft.font, this.label, rowLeft, buttonY + (20 - 9) / 2, -1);

			if (this.hasCollision) {
				int stripeLeft = this.changeButton.getX() - 6;
				graphics.fill(stripeLeft, buttonY, stripeLeft + 3, buttonY + 20, -256);
			}
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return List.of(this.changeButton, this.resetButton);
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return List.of(this.changeButton, this.resetButton);
		}

		public void refreshEntry() {
			InputConstants.Key current = this.getter.get();
			this.resetButton.active = !current.equals(InputConstants.UNKNOWN);
			this.hasCollision = false;

			if (!current.equals(InputConstants.UNKNOWN)) {
				for (KeyMapping otherKey : GrabAToolOptionsList.this.minecraft.options.keyMappings) {
					if (otherKey.matches(current)) {
						this.hasCollision = true;
						break;
					}
				}
			}

			this.updateChangeButtonMessage();
		}

		private void updateChangeButtonMessage() {
			Component message = this.getter.get().getDisplayName();
			if (this.hasCollision) {
				message = Component.literal("[ ").append(message.copy().withStyle(ChatFormatting.WHITE)).append(" ]").withStyle(ChatFormatting.YELLOW);
			}

			if (this.isSelected.getAsBoolean()) {
				message = Component.literal("> ")
					.append(message.copy().withStyle(ChatFormatting.WHITE, ChatFormatting.UNDERLINE))
					.append(" <")
					.withStyle(ChatFormatting.YELLOW);
			}

			this.changeButton.setMessage(message);
		}
	}

	private final class LabeledWidgetEntry extends OptionsList.AbstractEntry {
		private final Component label;
		private final AbstractWidget control;
		private final int controlWidth;

		private LabeledWidgetEntry(Component label, AbstractWidget control, int controlWidth) {
			this.label = label;
			this.control = control;
			this.controlWidth = controlWidth;
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			int rowLeft = GrabAToolOptionsList.this.screen.width / 2 - 155;
			int y = this.getContentY();
			Font font = GrabAToolOptionsList.this.minecraft.font;
			int maxWidth = 310 - this.controlWidth - 8;
			graphics.text(font, fitLabel(font, this.label, maxWidth), rowLeft, y + (20 - 9) / 2, -1);

			this.control.setPosition(rowLeft + 310 - this.controlWidth, y);
			this.control.extractRenderState(graphics);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return List.of(this.control);
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return List.of(this.control);
		}

		private static String fitLabel(Font font, Component label, int maxWidth) {
			String raw = label.getString();
			if (font.width(raw) <= maxWidth) {
				return raw;
			}
			String ellipsis = "...";
			int ellipsisW = font.width(ellipsis);
			if (maxWidth <= ellipsisW) {
				return ellipsis;
			}
			return font.plainSubstrByWidth(raw, maxWidth - ellipsisW) + ellipsis;
		}
	}
}
