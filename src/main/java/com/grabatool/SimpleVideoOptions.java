package com.grabatool;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;

public final class SimpleVideoOptions {
	public record Entry<T>(String id, OptionInstance<T> option, T defaultValue) {
	}

	private SimpleVideoOptions() {
	}

	public static List<Entry<?>> displayEntries(Options options) {
		return List.of(
			new Entry<>("framerateLimit", options.framerateLimit(), 120),
			new Entry<>("gamma", options.gamma(), 1.0),
			new Entry<>("guiScale", options.guiScale(), 3)
		);
	}

	public static List<Entry<?>> qualityEntries(Options options) {
		return List.of(
			new Entry<>("renderDistance", options.renderDistance(), 8),
			new Entry<>("simulationDistance", options.simulationDistance(), 5),
			new Entry<>("entityDistanceScaling", options.entityDistanceScaling(), 0.5),
			new Entry<>("particles", options.particles(), ParticleStatus.DECREASED)
		);
	}

	public static OptionInstance<?>[] toOptionArray(List<Entry<?>> entries) {
		OptionInstance<?>[] array = new OptionInstance<?>[entries.size()];
		for (int i = 0; i < entries.size(); i++) {
			array[i] = entries.get(i).option();
		}
		return array;
	}

	public static List<Entry<?>> allEntries(Options options) {
		List<Entry<?>> display = displayEntries(options);
		List<Entry<?>> quality = qualityEntries(options);
		List<Entry<?>> all = new ArrayList<>(display.size() + quality.size());
		all.addAll(display);
		all.addAll(quality);
		return all;
	}
}
