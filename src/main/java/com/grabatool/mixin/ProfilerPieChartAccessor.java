package com.grabatool.mixin;

import net.minecraft.client.gui.components.debugchart.ProfilerPieChart;
import net.minecraft.util.profiling.ProfileResults;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ProfilerPieChart.class)
public interface ProfilerPieChartAccessor {
	@Accessor("profilerPieChartResults")
	@Nullable ProfileResults grabatool$getProfilerPieChartResults();

	@Accessor("profilerTreePath")
	String grabatool$getProfilerTreePath();

	@Accessor("profilerTreePath")
	void grabatool$setProfilerTreePath(String path);
}
