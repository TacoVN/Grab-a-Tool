package com.grabatool.gui;

import com.grabatool.GrabAToolConfig;
import com.grabatool.ThinModeController;
import com.grabatool.mixin.GuiGraphicsExtractorAccessor;
import com.grabatool.mixin.ProfilerPieChartAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.profiling.ProfileResults;
import net.minecraft.util.profiling.ResultField;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.jspecify.annotations.Nullable;

public final class ThinModeHud {
	public static final float THIN_ASPECT = 340.0F / 1080.0F;
	public static final double LEFT_STRIP_SNAP = -1.0;
	public static final double RIGHT_STRIP_SNAP = -2.0;

	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int IDLE_CHAT_BORDER_COLOR = 0x66FFFFFF;
	private static final int ACTIVE_BORDER_COLOR = 0xEEFFFFFF;

	private static final int MARGIN = 4;
	private static final int BORDER_PX = 1;
	private static final int INNER_PAD = 1;
	private static final float COUNTER_TEXT_SCALE = 2.0F;
	private static final int COUNTER_TEXT_OFFSET = BORDER_PX + INNER_PAD;
	private static final int DEFAULT_GLYPH_HEIGHT = 7;
	private static final int UNICODE_GLYPH_HEIGHT = 8;
	private static final int COUNTER_GAP = 8;
	private static final int STRIP_GAP = 12;
	private static final int PIE_TEXT_GAP = 8;
	private static final float PIE_3D_WIDTH = 260.0F;
	private static final float PIE_3D_DISC_HEIGHT = 115.0F;
	private static final double SNAP_THRESHOLD = 6.0;
	private static final String PIE_LEVEL_PATH = "root\u001eframe\u001eextract\u001elevel";
	private static final int UNSPECIFIED_COLOR = new ResultField("unspecified", 0.0, 0.0, 0L).getColor();
	private static final int ENTITIES_COLOR = new ResultField("entities", 0.0, 0.0, 0L).getColor();
	private static final int BLOCK_ENTITIES_COLOR = new ResultField("blockEntities", 0.0, 0.0, 0L).getColor();
	private static final DecimalFormat PERCENTAGE_FORMAT = new DecimalFormat(
		"##0.00",
		DecimalFormatSymbols.getInstance(Locale.ROOT)
	);

	private record DebugSpace(
		int effectiveScale,
		float scale,
		int debugWidth,
		int debugHeight,
		int physThinW,
		int stripLeft,
		int stripRight,
		float stripLeftExact,
		float stripRightExact
	) {
	}

	private static final class HudBox {
		boolean visible;
		int x;
		int y;
		int w;
		int h;

		void set(int x, int y, int w, int h) {
			this.visible = true;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}

		void clear() {
			this.visible = false;
		}

		boolean contains(double mouseX, double mouseY) {
			return this.visible && mouseX >= this.x && mouseX <= this.x + this.w && mouseY >= this.y && mouseY <= this.y + this.h;
		}
	}

	@FunctionalInterface
	private interface SlotPosSaver {
		void save(GrabAToolConfig config, double x, double y);
	}

	private enum HudSlot {
		E_COUNTER(LEFT_STRIP_SNAP, c -> c.thinECounterX, c -> c.thinECounterY, (c, x, y) -> {
			c.thinECounterX = x;
			c.thinECounterY = y;
		}),
		PIE_2D(RIGHT_STRIP_SNAP, c -> c.thinPie2dX, c -> c.thinPie2dY, (c, x, y) -> {
			c.thinPie2dX = x;
			c.thinPie2dY = y;
		}),
		PIE_ENTITIES(RIGHT_STRIP_SNAP, c -> c.thinEntitiesX, c -> c.thinEntitiesY, (c, x, y) -> {
			c.thinEntitiesX = x;
			c.thinEntitiesY = y;
		}),
		PIE_BLOCK_ENTITIES(RIGHT_STRIP_SNAP, c -> c.thinBlockEntitiesX, c -> c.thinBlockEntitiesY, (c, x, y) -> {
			c.thinBlockEntitiesX = x;
			c.thinBlockEntitiesY = y;
		});

		final HudBox box = new HudBox();
		final double defaultSnap;
		final ToDoubleFunction<GrabAToolConfig> savedX;
		final ToDoubleFunction<GrabAToolConfig> savedY;
		final SlotPosSaver posSaver;

		HudSlot(
			double defaultSnap,
			ToDoubleFunction<GrabAToolConfig> savedX,
			ToDoubleFunction<GrabAToolConfig> savedY,
			SlotPosSaver posSaver
		) {
			this.defaultSnap = defaultSnap;
			this.savedX = savedX;
			this.savedY = savedY;
			this.posSaver = posSaver;
		}

		double savedX(GrabAToolConfig config) {
			return this.savedX.applyAsDouble(config);
		}

		double savedY(GrabAToolConfig config) {
			return this.savedY.applyAsDouble(config);
		}

		void savePos(GrabAToolConfig config, double x, double y) {
			this.posSaver.save(config, x, y);
		}

		void resetPos(GrabAToolConfig config) {
			this.posSaver.save(config, this.defaultSnap, -1.0);
		}

		void clearBox() {
			this.box.clear();
			if (dragTarget == this) {
				endDrag();
			}
		}
	}

	private record FlatPieRenderState(
		Matrix3x2fc pose,
		float centerX,
		float centerY,
		float radius,
		float aaHalf,
		double entitiesPct,
		double blockEntitiesPct,
		double unspecifiedPct,
		ScreenRectangle bounds
	) implements GuiElementRenderState {
		private static final int CIRCLE_SEGMENTS = 90;

		private static FlatPieRenderState create(
			Matrix3x2fc pose,
			float centerX,
			float centerY,
			float radius,
			float aaHalf,
			double entitiesPct,
			double blockEntitiesPct,
			double unspecifiedPct
		) {
			Matrix3x2f poseCopy = new Matrix3x2f(pose);
			int x0 = (int) Math.floor(centerX - radius - aaHalf - 1.0F);
			int y0 = (int) Math.floor(centerY - radius - aaHalf - 1.0F);
			int x1 = (int) Math.ceil(centerX + radius + aaHalf + 1.0F);
			int y1 = (int) Math.ceil(centerY + radius + aaHalf + 1.0F);
			ScreenRectangle bounds = new ScreenRectangle(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0)).transformMaxBounds(poseCopy);
			return new FlatPieRenderState(
				poseCopy,
				centerX,
				centerY,
				radius,
				aaHalf,
				entitiesPct,
				blockEntitiesPct,
				unspecifiedPct,
				bounds
			);
		}

		@Override
		public void buildVertices(VertexConsumer consumer) {
			double[] activePcts = new double[3];
			int[] activeColors = new int[3];
			int count = 0;
			double totalPct = 0.0;
			if (this.entitiesPct > 0.01) {
				activePcts[count] = this.entitiesPct;
				activeColors[count] = ENTITIES_COLOR;
				totalPct += this.entitiesPct;
				count++;
			}
			if (this.blockEntitiesPct > 0.01) {
				activePcts[count] = this.blockEntitiesPct;
				activeColors[count] = BLOCK_ENTITIES_COLOR;
				totalPct += this.blockEntitiesPct;
				count++;
			}
			if (this.unspecifiedPct > 0.01) {
				activePcts[count] = this.unspecifiedPct;
				activeColors[count] = UNSPECIFIED_COLOR;
				totalPct += this.unspecifiedPct;
				count++;
			}
			if (count == 0) {
				return;
			}

			double[] starts = new double[count];
			double[] sweeps = new double[count];
			double angle = -Math.PI * 0.5;
			for (int i = 0; i < count; i++) {
				starts[i] = angle;
				sweeps[i] = (activePcts[i] / totalPct) * Math.PI * 2.0;
				emitSlice(consumer, angle, sweeps[i], activeColors[i]);
				angle += sweeps[i];
			}

			if (count >= 2) {
				float innerR = Math.max(0.5F, this.radius - this.aaHalf);
				float seamHalf = this.aaHalf * 0.75F;
				for (int i = 0; i < count; i++) {
					int prev = (i + count - 1) % count;
					float c = (float) Math.cos(starts[i]);
					float s = (float) Math.sin(starts[i]);
					emitRadialSeamHalf(consumer, c, s, innerR, seamHalf, sweeps[prev], activeColors[i], false);
					emitRadialSeamHalf(consumer, c, s, innerR, seamHalf, sweeps[i], activeColors[prev], true);
				}
			}
		}

		private void emitQuad(
			VertexConsumer consumer,
			float x0,
			float y0,
			int c0,
			float x1,
			float y1,
			int c1,
			float x2,
			float y2,
			int c2,
			float x3,
			float y3,
			int c3
		) {
			consumer.addVertexWith2DPose(this.pose, x0, y0).setColor(c0);
			consumer.addVertexWith2DPose(this.pose, x1, y1).setColor(c1);
			consumer.addVertexWith2DPose(this.pose, x2, y2).setColor(c2);
			consumer.addVertexWith2DPose(this.pose, x3, y3).setColor(c3);
		}

		private void emitSlice(VertexConsumer consumer, double startAngle, double sweep, int rawColor) {
			int steps = Math.max(1, (int) Math.ceil(sweep / (Math.PI * 2.0 / CIRCLE_SEGMENTS)));
			float innerR = Math.max(0.5F, this.radius - this.aaHalf);
			float outerR = this.radius + this.aaHalf;
			int argbOpaque = ARGB.opaque(rawColor);
			int argbClear = ARGB.transparent(rawColor);
			double a0 = startAngle;
			float c0 = (float) Math.cos(a0);
			float s0 = (float) Math.sin(a0);
			for (int i = 0; i < steps; i++) {
				double a1 = startAngle + (sweep * (i + 1)) / steps;
				double aMid = (a0 + a1) * 0.5;

				float cMid = (float) Math.cos(aMid);
				float sMid = (float) Math.sin(aMid);
				float c1 = (float) Math.cos(a1);
				float s1 = (float) Math.sin(a1);

				float ix0 = this.centerX + c0 * innerR;
				float iy0 = this.centerY + s0 * innerR;
				float ixM = this.centerX + cMid * innerR;
				float iyM = this.centerY + sMid * innerR;
				float ix1 = this.centerX + c1 * innerR;
				float iy1 = this.centerY + s1 * innerR;
				float ox0 = this.centerX + c0 * outerR;
				float oy0 = this.centerY + s0 * outerR;
				float oxM = this.centerX + cMid * outerR;
				float oyM = this.centerY + sMid * outerR;
				float ox1 = this.centerX + c1 * outerR;
				float oy1 = this.centerY + s1 * outerR;

				// Solid inner wedge (CCW pixel winding matching ColoredRectangleRenderState).
				this.emitQuad(consumer, this.centerX, this.centerY, argbOpaque, ix1, iy1, argbOpaque, ixM, iyM, argbOpaque, ix0, iy0, argbOpaque);
				// Anti-aliased outer edge feather (a0 -> aMid, aMid -> a1).
				this.emitQuad(consumer, ix0, iy0, argbOpaque, ixM, iyM, argbOpaque, oxM, oyM, argbClear, ox0, oy0, argbClear);
				this.emitQuad(consumer, ixM, iyM, argbOpaque, ix1, iy1, argbOpaque, ox1, oy1, argbClear, oxM, oyM, argbClear);

				a0 = a1;
				c0 = c1;
				s0 = s1;
			}
		}

		private void emitRadialSeamHalf(
			VertexConsumer consumer,
			float c,
			float s,
			float innerR,
			float seamHalf,
			double sweep,
			int rawColor,
			boolean towardNext
		) {
			float rStart = Math.min(innerR, seamHalf / (float) Math.sin(Math.min(Math.PI * 0.5, sweep * 0.5)));
			if (rStart >= innerR - 0.01F) {
				return;
			}
			int half = ARGB.color(0x80, rawColor);
			int clear = ARGB.transparent(rawColor);
			float x0 = this.centerX + c * rStart;
			float y0 = this.centerY + s * rStart;
			float x1 = this.centerX + c * innerR;
			float y1 = this.centerY + s * innerR;
			float ox = (towardNext ? -s : s) * seamHalf;
			float oy = (towardNext ? c : -c) * seamHalf;
			if (towardNext) {
				this.emitQuad(consumer, x0 + ox, y0 + oy, clear, x1 + ox, y1 + oy, clear, x1, y1, half, x0, y0, half);
			} else {
				this.emitQuad(consumer, x0, y0, half, x1, y1, half, x1 + ox, y1 + oy, clear, x0 + ox, y0 + oy, clear);
			}
		}

		@Override
		public GuiPipeline pipeline() {
			return GuiPipeline.DEFAULT;
		}

		@Override
		public TextureSetup textureSetup() {
			return TextureSetup.noTexture();
		}

		@Override
		public @Nullable ScreenRectangle scissorArea() {
			return null;
		}
	}

	private static @Nullable DebugSpace lastSpace;
	private static @Nullable HudSlot dragTarget;
	private static double dragOffsetX;
	private static double dragOffsetY;

	private ThinModeHud() {
	}

	public static void resetState() {
		clearAllBoxes();
		endDrag();
		lastSpace = null;
	}

	private static void clearAllBoxes() {
		for (HudSlot slot : HudSlot.values()) {
			slot.box.clear();
		}
	}

	public static boolean shouldRenderThinLayout(@Nullable Minecraft minecraft) {
		return ThinModeController.isThinModeActive()
			&& ThinModeController.isThinEnvironmentValid(minecraft)
			&& StripTransition.computeStripMetrics(minecraft) != null;
	}

	private static @Nullable DebugSpace computeDebugSpace(@Nullable Minecraft minecraft) {
		if (minecraft == null) {
			return null;
		}
		StripTransition.StripMetrics metrics = StripTransition.computeStripMetrics(minecraft);
		if (metrics == null) {
			return null;
		}
		Window window = minecraft.getWindow();
		int guiScale = metrics.guiScale();
		int debugScale = resolveDebugScale(minecraft, window, guiScale);
		boolean scaled = debugScale < guiScale && debugScale > 0;
		float scale = scaled ? (float) debugScale / (float) guiScale : 1.0F;
		int effectiveScale = scaled ? debugScale : guiScale;
		int debugWidth = Math.max(1, scaled ? metrics.physW() / debugScale : window.getGuiScaledWidth());
		int debugHeight = Math.max(1, scaled ? metrics.physH() / debugScale : window.getGuiScaledHeight());
		int physLeftBarW = (metrics.physW() - metrics.physThinW()) / 2;
		int physRightBarX = physLeftBarW + metrics.physThinW();
		int stripLeft = Math.round((float) physLeftBarW * debugWidth / (float) metrics.physW());
		int stripRight = Math.round((float) physRightBarX * debugWidth / (float) metrics.physW());
		float stripLeftExact = (float) physLeftBarW / (float) effectiveScale;
		float stripRightExact = (float) physRightBarX / (float) effectiveScale;
		return new DebugSpace(
			effectiveScale,
			scale,
			debugWidth,
			debugHeight,
			metrics.physThinW(),
			stripLeft,
			stripRight,
			stripLeftExact,
			stripRightExact
		);
	}

	private static @Nullable DebugSpace beginThinTransformSpace(@Nullable Minecraft minecraft) {
		return StripTransition.isTransitionVisible() ? computeDebugSpace(minecraft) : null;
	}

	public static boolean beginThinF3Transform(
		GuiGraphicsExtractor graphics,
		boolean isLeft,
		int screenWidth
	) {
		DebugSpace space = beginThinTransformSpace(Minecraft.getInstance());
		if (space == null) {
			return false;
		}
		int targetF3Scale = Math.min(space.effectiveScale(), Math.max(1, space.physThinW() / 320));
		float targetRatio = (float) targetF3Scale / (float) space.effectiveScale();
		StripTransition.applyAnchoredTransform(
			graphics,
			space.stripLeftExact(),
			space.stripRightExact(),
			StripTransition.easedProgress(),
			screenWidth,
			space.debugHeight(),
			isLeft ? 0.0F : (float) screenWidth,
			0.0F,
			isLeft ? space.stripLeftExact() : space.stripRightExact(),
			0.0F,
			targetRatio
		);
		return true;
	}

	public static boolean beginThinDebugChartTransform(
		GuiGraphicsExtractor graphics,
		int left,
		int width,
		int bottom
	) {
		DebugSpace space = beginThinTransformSpace(Minecraft.getInstance());
		if (space == null) {
			return false;
		}
		float stripW = Math.max(1.0F, space.stripRightExact() - space.stripLeftExact());
		boolean isLeft = left == 0;
		float targetScale = Math.clamp((stripW * 0.5F) / Math.max(1.0F, (float) width), 0.15F, 1.0F);
		StripTransition.applyAnchoredTransform(
			graphics,
			space.stripLeftExact(),
			space.stripRightExact(),
			StripTransition.easedProgress(),
			space.debugWidth(),
			space.debugHeight(),
			isLeft ? 0.0F : (float) (left + width),
			(float) bottom,
			isLeft ? space.stripLeftExact() : space.stripRightExact(),
			(float) bottom,
			targetScale
		);
		return true;
	}

	private static int resolveDebugScale(Minecraft minecraft, Window window, int guiScale) {
		int rawDebugScale = minecraft.options.debugGuiScale().get();
		if (rawDebugScale == Options.DEBUG_GUI_SCALE_UNCHANGED) {
			return guiScale;
		}
		if (rawDebugScale == Options.AUTO_GUI_SCALE) {
			return window.calculateScale(0, minecraft.isEnforceUnicode()) / 2;
		}
		return window.calculateScale(rawDebugScale, minecraft.isEnforceUnicode());
	}

	public static void extractCounters(@Nullable Minecraft minecraft, GuiGraphicsExtractor graphics) {
		if (!ThinModeController.areThinCountersVisible(minecraft)) {
			clearAllBoxes();
			endDrag();
			return;
		}

		String eText = "E: " + minecraft.levelExtractor.getRenderedEntityCount() + "/" + minecraft.levelExtractor.getTotalEntityCount();

		String entText = null;
		String beText = null;
		double entPct = 0.0;
		double bePct = 0.0;
		double unspecPct = 0.0;
		boolean sampleReady = false;
		ProfileResults results = ((ProfilerPieChartAccessor) minecraft.getDebugOverlay().getProfilerPieChart()).grabatool$getProfilerPieChartResults();
		if (results != null) {
			double rawEntPct = 0.0;
			double rawBePct = 0.0;
			List<ResultField> times = results.getTimes(PIE_LEVEL_PATH);
			for (int i = 1; i < times.size(); i++) {
				ResultField field = times.get(i);
				if ("entities".equals(field.name)) {
					rawEntPct = field.percentage;
				} else if ("blockEntities".equals(field.name)) {
					rawBePct = field.percentage;
				}
			}
			entPct = Math.clamp(rawEntPct, 0.0, 100.0);
			bePct = Math.clamp(rawBePct, 0.0, Math.max(0.0, 100.0 - entPct));
			unspecPct = Math.max(0.0, 100.0 - entPct - bePct);
			entText = PERCENTAGE_FORMAT.format(entPct);
			beText = PERCENTAGE_FORMAT.format(bePct);
			sampleReady = true;
		}

		DebugSpace space = computeDebugSpace(minecraft);
		if (space == null) {
			clearAllBoxes();
			endDrag();
			return;
		}
		lastSpace = space;

		int glyphHeight = minecraft.isEnforceUnicode() ? UNICODE_GLYPH_HEIGHT : DEFAULT_GLYPH_HEIGHT;
		int boxH = Math.round((glyphHeight + 1) * COUNTER_TEXT_SCALE) + COUNTER_TEXT_OFFSET * 2;
		int maxY = Math.max(MARGIN, space.debugHeight() - boxH - MARGIN);

		int defaultEY = Math.clamp((space.debugHeight() - boxH) / 2, MARGIN, maxY);

		GrabAToolConfig config = GrabAToolConfig.get();
		int stripRightAnchor = space.stripRight() + STRIP_GAP;

		placeAndRenderCounter(minecraft, graphics, space, config, HudSlot.E_COUNTER, eText, boxH, defaultEY, maxY, stripRightAnchor, TEXT_COLOR);

		if (sampleReady) {
			int pieDiameter = compute2dPieDiameter(space);
			int calcPieSize = pieDiameter + COUNTER_TEXT_OFFSET * 2;
			int maxPieX = Math.max(MARGIN, space.debugWidth() - calcPieSize - MARGIN);
			int maxPieY = Math.max(MARGIN, space.debugHeight() - calcPieSize - MARGIN);
			int defaultPieY = Math.clamp((space.debugHeight() - calcPieSize) / 2, MARGIN, maxPieY);
			int resolvedPieX = resolveCounterX(HudSlot.PIE_2D.savedX(config), calcPieSize, maxPieX, space, HudSlot.PIE_2D.defaultSnap, stripRightAnchor);
			int resolvedPieY = resolveCounterY(HudSlot.PIE_2D.savedY(config), defaultPieY, maxPieY);
			HudSlot.PIE_2D.box.set(resolvedPieX, resolvedPieY, calcPieSize, calcPieSize);
			renderFlatPieChart(graphics, space, resolvedPieX, resolvedPieY, calcPieSize, pieDiameter * 0.5F, entPct, bePct, unspecPct);

			int piePairTopY = defaultPairTopY(resolvedPieY, calcPieSize, boxH, maxY);
			int piePairBottomY = Math.clamp(piePairTopY + boxH + COUNTER_GAP, MARGIN, maxY);
			int nextToPieX = resolvePieCounterRightAnchor(resolvedPieX, calcPieSize, space);

			placeAndRenderCounter(minecraft, graphics, space, config, HudSlot.PIE_ENTITIES, entText, boxH, piePairTopY, maxY, nextToPieX, ENTITIES_COLOR);
			placeAndRenderCounter(minecraft, graphics, space, config, HudSlot.PIE_BLOCK_ENTITIES, beText, boxH, piePairBottomY, maxY, nextToPieX, BLOCK_ENTITIES_COLOR);
		} else {
			HudSlot.PIE_2D.clearBox();
			HudSlot.PIE_ENTITIES.clearBox();
			HudSlot.PIE_BLOCK_ENTITIES.clearBox();
		}
	}

	private static void placeAndRenderCounter(
		Minecraft minecraft,
		GuiGraphicsExtractor graphics,
		DebugSpace space,
		GrabAToolConfig config,
		HudSlot slot,
		String text,
		int boxH,
		int defaultY,
		int maxY,
		int rightSideAnchorX,
		int textColor
	) {
		int calcW = counterBoxWidth(minecraft, text);
		int maxX = Math.max(MARGIN, space.debugWidth() - calcW - MARGIN);
		int boxX = resolveCounterX(slot.savedX(config), calcW, maxX, space, slot.defaultSnap, rightSideAnchorX);
		int boxY = resolveCounterY(slot.savedY(config), defaultY, maxY);
		slot.box.set(boxX, boxY, calcW, boxH);
		renderCounterBox(minecraft, graphics, space, text, boxX, boxY, calcW, textColor);
	}

	private static int compute2dPieDiameter(DebugSpace space) {
		float stripW = Math.max(1.0F, space.stripRightExact() - space.stripLeftExact());
		float availW = Math.max(24.0F, stripW - 4.0F);
		float pie3dScale = Math.clamp(availW / PIE_3D_WIDTH, 0.15F, 1.0F);
		return Math.max(24, Math.round(PIE_3D_DISC_HEIGHT * pie3dScale));
	}

	private static int defaultPairTopY(int containerTop, int containerHeight, int boxH, int maxY) {
		int pairH = boxH * 2 + COUNTER_GAP;
		return Math.clamp(containerTop + (containerHeight - pairH) / 2, MARGIN, maxY);
	}

	private static void withDebugScale(GuiGraphicsExtractor graphics, float scale, Runnable action) {
		graphics.pose().pushMatrix();
		try {
			if (scale != 1.0F) {
				graphics.pose().scale(scale, scale);
			}
			action.run();
		} finally {
			graphics.pose().popMatrix();
		}
	}

	private static void renderFlatPieChart(
		GuiGraphicsExtractor graphics,
		DebugSpace space,
		int boxX,
		int boxY,
		int boxSize,
		float radius,
		double entPct,
		double bePct,
		double unspecPct
	) {
		float aaHalf = 0.75F / (float) space.effectiveScale();
		float slideX = StripTransition.horizontalSlideOffset(boxX, boxSize, space.debugWidth());
		float centerX = boxX + boxSize * 0.5F + slideX;
		float centerY = boxY + boxSize * 0.5F;
		withDebugScale(graphics, space.scale(), () ->
			((GuiGraphicsExtractorAccessor) graphics).grabatool$getGuiRenderState().addGuiElement(
				FlatPieRenderState.create(
					graphics.pose(),
					centerX,
					centerY,
					radius,
					aaHalf,
					entPct,
					bePct,
					unspecPct
				)
			)
		);
	}

	private static int resolvePieCounterRightAnchor(int pieX, int pieW, DebugSpace space) {
		int stripRightAnchor = space.stripRight() + STRIP_GAP;
		return pieX >= space.stripRight() ? (pieX + pieW + PIE_TEXT_GAP) : stripRightAnchor;
	}

	private static int resolveCounterX(
		double savedX,
		int boxW,
		int maxX,
		DebugSpace space,
		double defaultSnap,
		int rightSideAnchorX
	) {
		double effective = Double.isFinite(savedX) ? savedX : defaultSnap;
		if (Math.abs(effective - RIGHT_STRIP_SNAP) < 0.001) {
			return Math.clamp(rightSideAnchorX, MARGIN, maxX);
		}
		if (effective < 0.0) {
			return Math.clamp(space.stripLeft() - boxW - STRIP_GAP, MARGIN, maxX);
		}
		return (int) Math.round(MARGIN + Math.clamp(effective, 0.0, 1.0) * (maxX - MARGIN));
	}

	private static int resolveCounterY(double savedY, int defaultY, int maxY) {
		return savedY < 0.0
			? defaultY
			: (int) Math.round(MARGIN + Math.clamp(savedY, 0.0, 1.0) * (maxY - MARGIN));
	}

	private static int counterBoxWidth(Minecraft minecraft, String text) {
		int textWidth = Math.max(1, minecraft.font.width(text) - 1);
		return Math.round((textWidth + 1) * COUNTER_TEXT_SCALE) + COUNTER_TEXT_OFFSET * 2;
	}

	private static void renderCounterBox(
		Minecraft minecraft,
		GuiGraphicsExtractor graphics,
		DebugSpace space,
		String text,
		int boxX,
		int boxY,
		int boxW,
		int textColor
	) {
		float slideX = StripTransition.horizontalSlideOffset(boxX, boxW, space.debugWidth());
		withDebugScale(graphics, space.scale(), () -> {
			graphics.pose().translate((float) (boxX + COUNTER_TEXT_OFFSET) + slideX, (float) (boxY + COUNTER_TEXT_OFFSET));
			graphics.pose().scale(COUNTER_TEXT_SCALE, COUNTER_TEXT_SCALE);
			graphics.text(minecraft.font, text, 0, 0, textColor);
		});
	}

	public static boolean beginThinPieTransform(
		GuiGraphicsExtractor graphics,
		int origX0,
		int origY0,
		int boxW,
		int boxH
	) {
		Minecraft minecraft = Minecraft.getInstance();
		DebugSpace space = beginThinTransformSpace(minecraft);
		if (space == null) {
			return false;
		}
		float stripW = space.stripRightExact() - space.stripLeftExact();
		if (stripW < 16.0F) {
			return false;
		}
		float availW = Math.max(24.0F, stripW - 4.0F);
		float availH = Math.max(40.0F, space.debugHeight() * 0.55F);
		float targetScale = Math.clamp(
			Math.min(availW / (float) Math.max(1, boxW), availH / (float) Math.max(1, boxH)),
			0.15F,
			1.0F
		);
		float hotbarClearanceDebug = StripTransition.computeStripHotbarClearance(minecraft) / space.scale();
		float targetX = space.stripLeftExact() + (stripW - boxW * targetScale) * 0.5F;
		float targetY = Math.max((float) MARGIN, space.debugHeight() - boxH * targetScale - hotbarClearanceDebug);
		StripTransition.applyAnchoredTransform(
			graphics,
			space.stripLeftExact(),
			space.stripRightExact(),
			StripTransition.easedProgress(),
			space.debugWidth(),
			space.debugHeight(),
			(float) origX0,
			(float) origY0,
			targetX,
			targetY,
			targetScale
		);
		return true;
	}

	private static @Nullable HudSlot findHitSlot(double scaledX, double scaledY) {
		for (HudSlot slot : HudSlot.values()) {
			if (slot.box.contains(scaledX, scaledY)) {
				return slot;
			}
		}
		return null;
	}

	public static boolean onChatMouseClicked(double mouseX, double mouseY, int button) {
		if (lastSpace == null || !shouldRenderThinLayout(Minecraft.getInstance())) {
			return false;
		}
		double scale = lastSpace.scale();
		double scaledX = mouseX / scale;
		double scaledY = mouseY / scale;

		HudSlot hit = findHitSlot(scaledX, scaledY);
		if (hit == null) {
			return false;
		}

		if (button == InputConstants.MOUSE_BUTTON_LEFT) {
			dragTarget = hit;
			dragOffsetX = scaledX - hit.box.x;
			dragOffsetY = scaledY - hit.box.y;
			return true;
		}

		if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
			dragTarget = null;
			GrabAToolConfig config = GrabAToolConfig.get();
			hit.resetPos(config);
			config.save();
			return true;
		}

		return false;
	}

	public static void onChatRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (!shouldRenderThinLayout(Minecraft.getInstance()) || lastSpace == null) {
			endDrag();
			return;
		}

		float scale = lastSpace.scale();
		double scaledMouseX = mouseX / (double) scale;
		double scaledMouseY = mouseY / (double) scale;

		if (dragTarget != null && dragTarget.box.visible) {
			applyDrag(scaledMouseX, scaledMouseY, dragTarget);
		}

		HudSlot hoveredSlot = dragTarget == null ? findHitSlot(scaledMouseX, scaledMouseY) : null;

		withDebugScale(graphics, scale, () -> {
			for (HudSlot slot : HudSlot.values()) {
				if (slot.box.visible) {
					int borderColor = (dragTarget == slot || hoveredSlot == slot) ? ACTIVE_BORDER_COLOR : IDLE_CHAT_BORDER_COLOR;
					graphics.outline(slot.box.x, slot.box.y, slot.box.w, slot.box.h, borderColor);
				}
			}
		});
	}

	private static void applyDrag(double scaledMouseX, double scaledMouseY, HudSlot target) {
		DebugSpace space = lastSpace;
		if (space == null) {
			return;
		}
		int boxW = target.box.w;
		int boxH = target.box.h;
		int maxX = Math.max(MARGIN, space.debugWidth() - boxW - MARGIN);
		int maxY = Math.max(MARGIN, space.debugHeight() - boxH - MARGIN);

		HudBox pieBox = HudSlot.PIE_2D.box;
		boolean isPieCounter = target == HudSlot.PIE_ENTITIES || target == HudSlot.PIE_BLOCK_ENTITIES;
		int rightSideAnchor = isPieCounter
			? resolvePieCounterRightAnchor(pieBox.x, pieBox.w, space)
			: (space.stripRight() + STRIP_GAP);
		double leftStripAnchor = Math.clamp(space.stripLeft() - boxW - STRIP_GAP, MARGIN, maxX);
		double rightStripAnchor = Math.clamp(rightSideAnchor, MARGIN, maxX);
		int centerY = Math.clamp((space.debugHeight() - boxH) / 2, MARGIN, maxY);
		int defaultY;
		double[] yAnchors;
		if (isPieCounter) {
			int pairTopY = defaultPairTopY(pieBox.y, pieBox.h, boxH, maxY);
			int pairBottomY = Math.clamp(pairTopY + boxH + COUNTER_GAP, MARGIN, maxY);
			defaultY = target == HudSlot.PIE_ENTITIES ? pairTopY : pairBottomY;
			yAnchors = new double[]{MARGIN, pairTopY, centerY, pairBottomY, maxY};
		} else {
			defaultY = centerY;
			yAnchors = new double[]{MARGIN, centerY, maxY};
		}
		double clampedX = snapNearest(
			Math.clamp(scaledMouseX - dragOffsetX, MARGIN, maxX),
			maxX,
			leftStripAnchor,
			rightStripAnchor,
			MARGIN,
			(MARGIN + maxX) * 0.5,
			maxX,
			(space.stripLeft() - boxW) * 0.5,
			space.stripRight() + STRIP_GAP,
			(space.stripRight() + space.debugWidth() - boxW) * 0.5
		);
		double clampedY = snapNearest(Math.clamp(scaledMouseY - dragOffsetY, MARGIN, maxY), maxY, yAnchors);

		double normX = maxX > MARGIN ? (clampedX - MARGIN) / (maxX - MARGIN) : 0.0;
		double normY = maxY > MARGIN ? (clampedY - MARGIN) / (maxY - MARGIN) : 0.5;
		double storedX;
		if (Math.abs(clampedX - leftStripAnchor) < 0.5) {
			storedX = LEFT_STRIP_SNAP;
		} else if (Math.abs(clampedX - rightStripAnchor) < 0.5) {
			storedX = RIGHT_STRIP_SNAP;
		} else {
			storedX = normX;
		}
		double storedY = Math.abs(clampedY - defaultY) < 0.5 ? -1.0 : normY;

		target.box.x = (int) Math.round(clampedX);
		target.box.y = (int) Math.round(clampedY);
		target.savePos(GrabAToolConfig.get(), storedX, storedY);
	}

	private static double snapNearest(double value, int max, double... anchors) {
		if (max <= MARGIN) {
			return MARGIN;
		}
		double bestAnchor = value;
		double bestDist = Double.POSITIVE_INFINITY;
		for (double anchor : anchors) {
			double clampedAnchor = Math.clamp(anchor, MARGIN, max);
			double dist = Math.abs(value - clampedAnchor);
			if (dist <= SNAP_THRESHOLD && dist < bestDist) {
				bestDist = dist;
				bestAnchor = clampedAnchor;
			}
		}
		return bestAnchor;
	}

	public static void endDrag() {
		if (dragTarget != null) {
			dragTarget = null;
			GrabAToolConfig.get().save();
		}
	}
}
