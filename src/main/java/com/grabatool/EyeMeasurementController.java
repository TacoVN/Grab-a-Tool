package com.grabatool;

import com.grabatool.gui.StripTransition;
import com.grabatool.mixin.GuiGraphicsExtractorAccessor;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

public final class EyeMeasurementController {
	private static final int COLOR_GREEN = 0x1FFF1F;
	private static final int COLOR_YELLOW = 0xFFDE21;
	private static final int COLOR_RED = 0xFF0B0B;
	private static final int COLOR_GRAY = 0xAAAAAA;
	private static final int COLOR_WHITE = 0xFFFFFF;
	private static final int ACTION_BAR_BASE_Y = 68;
	private static final int ACTION_BAR_BACKDROP_PAD = 2;
	private static final int ACTION_BAR_STACK_GAP = 14;
	private static final int ACTION_BAR_MAX_SHIFTS = 4;
	private static final Component ACTION_BAR_SEPARATOR = Component.literal(" | ").withColor(COLOR_GRAY);

	private static final long LOCAL_THROW_TTL_TICKS = 30L;
	private static final int MAX_LOCAL_THROWS = 4;
	private static final double LOCAL_THROW_CLICK_RADIUS_SQ = 4.5 * 4.5;
	private static final double LOCAL_THROW_LIVE_RADIUS_SQ = 3.0 * 3.0;
	private static final double LOCAL_THROW_MAX_DY = 3.0;

	private static final double PACKET_QUANT_SCALE = 4096.0;
	private static final double PACKET_HALF_CELL = (0.5 / PACKET_QUANT_SCALE) + 1e-7;
	private static final double MIN_BOX_SAMPLE_DIST_SQ = 0.25 * 0.25;
	private static final double MIN_SAMPLE_DIST = 1.5;
	private static final double SAMPLE_STEP_DIST = 1.5;
	private static final int SOLVE_SAMPLE_STEP = 2;
	private static final double MIN_TAIL_SIGMA_DEG = 0.00010;
	private static final double DIRECT_OVERHEAD_MAX_DIST = 11.5;
	private static final int DIRECT_OVERHEAD_MIN_TICKS = 50;
	private static final int MAX_EYE_AGE_TICKS = 90;

	private static final double SAME_SPOT_RADIUS_SQ = 2.0 * 2.0;
	private static final double RESET_DISTANCE_SQ = 1500.0 * 1500.0;
	private static final int MAX_RAYS = 4;
	private static final double MAX_MULTI_RAY_ERROR_DEG = 1.0;

	private static final double BIOME_SNAP_CHUNKS = 7.0;
	private static final double MAX_BIOME_SNAP_CHUNKS = 10.0;
	private static final double MIN_CONE_HALF_ANGLE_DEG = 0.05;
	private static final double MAX_CONE_HALF_ANGLE_DEG = 0.75;
	private static final double CONE_SCAN_STEP = 0.7;
	private static final int MAX_CONE_HALF_WIDTH = 120;
	private static final int INTERSECTION_SEARCH_RADIUS = 6;
	private static final int RADIAL_SAMPLES = 5;

	private record StrongholdRing(int count, double rMin, double rMax) {
	}

	private record LocalThrow(double x, double y, double z, long gameTime) {
	}

	private record EyeRay(
		int entityId,
		double startX,
		double startZ,
		double dirX,
		double dirZ,
		double halfWidthRad,
		double sigmaDeg
	) {
	}

	private record Result(int owX, int owZ, int netherX, int netherZ, double accuracy, double maxErrorDeg) {
	}

	private record IntersectionPoint(double x, double z) {
	}

	private static final class TrackedEye {
		final int entityId;
		final double originX;
		final double originZ;
		double lastX;
		double lastZ;
		double bestX;
		double bestZ;
		double bestDist;
		double refAngle;
		double lo = -Math.PI;
		double hi = Math.PI;
		boolean intervalValid = true;
		double sxx;
		double szz;
		double sxz;
		int sampleCount;
		int lastSolvedSamples;
		double lastSolvedDist;
		int ageTicks;

		private TrackedEye(int entityId, double originX, double originZ) {
			this.entityId = entityId;
			this.originX = originX;
			this.originZ = originZ;
			this.lastX = quantizeCoord(originX);
			this.lastZ = quantizeCoord(originZ);
			this.bestX = originX;
			this.bestZ = originZ;
		}

		private boolean recordSample(double px, double pz) {
			double qx = quantizeCoord(px);
			double qz = quantizeCoord(pz);
			if (qx == this.lastX && qz == this.lastZ) {
				return false;
			}
			this.lastX = qx;
			this.lastZ = qz;

			double dx = qx - this.originX;
			double dz = qz - this.originZ;
			double distSq = dx * dx + dz * dz;
			double dist = Math.sqrt(distSq);
			if (dist > this.bestDist) {
				this.bestX = qx;
				this.bestZ = qz;
				this.bestDist = dist;
			}
			if (distSq < MIN_BOX_SAMPLE_DIST_SQ) {
				return false;
			}

			this.sxx += dx * dx;
			this.szz += dz * dz;
			this.sxz += dx * dz;
			if (this.sampleCount == 0) {
				this.refAngle = Math.atan2(dz, dx);
			}
			this.sampleCount++;

			if (this.intervalValid) {
				double cMin = Double.POSITIVE_INFINITY;
				double cMax = Double.NEGATIVE_INFINITY;
				for (int sx = -1; sx <= 1; sx += 2) {
					for (int sz = -1; sz <= 1; sz += 2) {
						double cornerAngle = Math.IEEEremainder(
							Math.atan2(dz + sz * PACKET_HALF_CELL, dx + sx * PACKET_HALF_CELL) - this.refAngle,
							2.0 * Math.PI
						);
						if (cornerAngle < cMin) {
							cMin = cornerAngle;
						}
						if (cornerAngle > cMax) {
							cMax = cornerAngle;
						}
					}
				}
				double nextLo = Math.max(this.lo, cMin);
				double nextHi = Math.min(this.hi, cMax);
				if (nextLo <= nextHi) {
					this.lo = nextLo;
					this.hi = nextHi;
				} else {
					this.intervalValid = false;
				}
			}
			return true;
		}
	}

	private static final StrongholdRing[] RINGS = {
		new StrongholdRing(3, 88.0, 168.0),
		new StrongholdRing(6, 280.0, 360.0),
		new StrongholdRing(10, 472.0, 552.0),
		new StrongholdRing(15, 664.0, 744.0),
		new StrongholdRing(21, 856.0, 936.0),
		new StrongholdRing(28, 1048.0, 1128.0),
		new StrongholdRing(36, 1240.0, 1320.0),
		new StrongholdRing(9, 1432.0, 1512.0)
	};

	private static final Map<Integer, TrackedEye> TRACKED_EYES = new HashMap<>();
	private static final List<LocalThrow> LOCAL_THROWS = new ArrayList<>();
	private static final List<EyeRay> RECORDED_RAYS = new ArrayList<>();
	private static @Nullable Result lastResult;

	private EyeMeasurementController() {
	}

	public static void clearResult() {
		TRACKED_EYES.clear();
		LOCAL_THROWS.clear();
		RECORDED_RAYS.clear();
		lastResult = null;
	}

	public static void onLocalUseEnderEye(@Nullable Minecraft minecraft, @Nullable Player player) {
		if (!GrabAToolConfig.get().eyeMeasurement
			|| minecraft == null
			|| minecraft.level == null
			|| player == null
			|| !Level.OVERWORLD.equals(minecraft.level.dimension())) {
			return;
		}
		long now = minecraft.level.getGameTime();
		pruneLocalThrows(now);
		if (LOCAL_THROWS.size() >= MAX_LOCAL_THROWS) {
			LOCAL_THROWS.removeFirst();
		}
		LOCAL_THROWS.add(new LocalThrow(player.getX(), player.getY(0.5), player.getZ(), now));
	}

	public static void onEntityAdded(@Nullable Minecraft minecraft, @Nullable Entity entity) {
		if (!GrabAToolConfig.get().eyeMeasurement
			|| !(entity instanceof EyeOfEnder eye)
			|| minecraft == null
			|| minecraft.level == null
			|| minecraft.player == null
			|| !Level.OVERWORLD.equals(minecraft.level.dimension())) {
			return;
		}
		pruneLocalThrows(minecraft.level.getGameTime());
		if (LOCAL_THROWS.isEmpty()) {
			return;
		}
		Vec3 origin = eye.getPositionCodec().getBase();
		int bestIdx = -1;
		double bestDistSq = Double.MAX_VALUE;
		double liveDistSq = distSq(origin.x, origin.z, minecraft.player.getX(), minecraft.player.getZ());
		boolean nearLivePlayer = liveDistSq <= LOCAL_THROW_LIVE_RADIUS_SQ
			&& Math.abs(origin.y - minecraft.player.getY(0.5)) <= LOCAL_THROW_MAX_DY;
		for (int i = 0; i < LOCAL_THROWS.size(); i++) {
			LocalThrow localThrow = LOCAL_THROWS.get(i);
			double d3 = origin.distanceToSqr(localThrow.x(), localThrow.y(), localThrow.z());
			if ((d3 <= LOCAL_THROW_CLICK_RADIUS_SQ || nearLivePlayer) && d3 < bestDistSq) {
				bestDistSq = d3;
				bestIdx = i;
			}
		}
		if (bestIdx < 0) {
			return;
		}
		LOCAL_THROWS.remove(bestIdx);
		TRACKED_EYES.put(eye.getId(), new TrackedEye(eye.getId(), origin.x, origin.z));
	}

	public static void onClientTick(@Nullable Minecraft minecraft) {
		if (!GrabAToolConfig.get().eyeMeasurement) {
			clearResult();
			return;
		}
		if (minecraft == null || minecraft.level == null || !Level.OVERWORLD.equals(minecraft.level.dimension())) {
			TRACKED_EYES.clear();
			LOCAL_THROWS.clear();
			return;
		}
		pruneLocalThrows(minecraft.level.getGameTime());
		if (TRACKED_EYES.isEmpty()) {
			return;
		}

		Iterator<TrackedEye> it = TRACKED_EYES.values().iterator();
		while (it.hasNext()) {
			TrackedEye tracked = it.next();
			Entity entity = minecraft.level.getEntity(tracked.entityId);
			if (!(entity instanceof EyeOfEnder eye) || !eye.isAlive() || tracked.ageTicks > MAX_EYE_AGE_TICKS) {
				if (tracked.ageTicks >= DIRECT_OVERHEAD_MIN_TICKS
					&& tracked.bestDist < DIRECT_OVERHEAD_MAX_DIST) {
					RECORDED_RAYS.clear();
					int cx = (int) Math.round(tracked.lastX / 16.0);
					int cz = (int) Math.round(tracked.lastZ / 16.0);
					lastResult = new Result(cx * 16 + 4, cz * 16 + 4, cx * 2, cz * 2, 100.0, 0.0);
				} else if (tracked.bestDist >= MIN_SAMPLE_DIST && tracked.sampleCount > tracked.lastSolvedSamples) {
					submitTrackedRay(tracked);
				}
				it.remove();
				continue;
			}

			tracked.ageTicks++;
			Vec3 pos = eye.getPositionCodec().getBase();
			boolean added = tracked.recordSample(pos.x, pos.z);
			if (added
				&& tracked.bestDist >= MIN_SAMPLE_DIST
				&& (tracked.lastSolvedSamples == 0
					|| tracked.bestDist - tracked.lastSolvedDist >= SAMPLE_STEP_DIST
					|| tracked.sampleCount - tracked.lastSolvedSamples >= SOLVE_SAMPLE_STEP)) {
				submitTrackedRay(tracked);
				tracked.lastSolvedDist = tracked.bestDist;
				tracked.lastSolvedSamples = tracked.sampleCount;
			}
		}
	}

	public static void extractActionBar(@Nullable Minecraft minecraft, GuiGraphicsExtractor graphics) {
		if (minecraft == null) {
			return;
		}
		Component actionBar = buildActionBarComponent(minecraft);
		if (actionBar == null) {
			return;
		}
		int msgW = minecraft.font.width(actionBar);
		float scale = StripTransition.computeFittedStripTextScale(minecraft, msgW);
		StripTransition.withStripTransform(
			minecraft,
			graphics,
			0.5F,
			1.0F,
			scale,
			StripTransition.computeStripReserveLiftY(minecraft, ACTION_BAR_BASE_Y * scale),
			() -> {
				int yFromBottom = resolveActionBarY(graphics, msgW);
				graphics.nextStratum();
				graphics.pose().pushMatrix();
				graphics.pose().translate(graphics.guiWidth() * 0.5F, graphics.guiHeight() - yFromBottom);
				graphics.textWithBackdrop(minecraft.font, actionBar, -msgW / 2, -4, msgW, -1);
				graphics.pose().popMatrix();
			}
		);
	}

	private static int resolveActionBarY(GuiGraphicsExtractor graphics, int msgW) {
		GuiRenderState renderState = ((GuiGraphicsExtractorAccessor) graphics).grabatool$getGuiRenderState();
		int guiW = graphics.guiWidth();
		int guiH = graphics.guiHeight();
		int maxOverlayW = (int) (guiW * 0.85F);
		int maxOverlayH = (int) (guiH * 0.45F);
		ScreenRectangle localBox = new ScreenRectangle(
			-msgW / 2 - ACTION_BAR_BACKDROP_PAD,
			-4 - ACTION_BAR_BACKDROP_PAD,
			msgW + ACTION_BAR_BACKDROP_PAD * 2,
			9 + ACTION_BAR_BACKDROP_PAD * 2
		);
		Matrix3x2f candidatePose = new Matrix3x2f();
		int yFromBottom = ACTION_BAR_BASE_Y;
		for (int shift = 0; shift < ACTION_BAR_MAX_SHIFTS; shift++) {
			candidatePose.set(graphics.pose()).translate(guiW * 0.5F, guiH - yFromBottom);
			ScreenRectangle candidate = localBox.transformMaxBounds(candidatePose);
			if (candidate.top() < ACTION_BAR_STACK_GAP) {
				break;
			}
			boolean[] hit = new boolean[1];
			renderState.forEachText(text -> {
				if (!hit[0]) {
					ScreenRectangle bounds = text.bounds();
					if (bounds != null && bounds.width() > 0 && bounds.height() > 0 && candidate.intersects(bounds)) {
						hit[0] = true;
					}
				}
			});
			if (!hit[0]) {
				renderState.forEachElement(element -> {
					if (!hit[0]) {
						ScreenRectangle bounds = element.bounds();
						if (bounds != null
							&& bounds.width() > 0 && bounds.height() > 0
							&& bounds.width() < maxOverlayW && bounds.height() < maxOverlayH
							&& candidate.intersects(bounds)) {
							hit[0] = true;
						}
					}
				}, GuiRenderState.TraverseRange.ALL);
			}
			if (!hit[0]) {
				break;
			}
			yFromBottom += ACTION_BAR_STACK_GAP;
		}
		return yFromBottom;
	}

	private static @Nullable Component buildActionBarComponent(Minecraft minecraft) {
		Result result = lastResult;
		if (!GrabAToolConfig.get().eyeMeasurement
			|| result == null
			|| minecraft.level == null
			|| minecraft.player == null) {
			return null;
		}

		boolean inOverworld = Level.OVERWORLD.equals(minecraft.level.dimension());
		boolean inNether = Level.NETHER.equals(minecraft.level.dimension());
		if (!inOverworld && !inNether) {
			return null;
		}

		int targetBlockX = inNether ? result.netherX() : result.owX();
		int targetBlockZ = inNether ? result.netherZ() : result.owZ();
		double dx = (targetBlockX + 0.5) - minecraft.player.getX();
		double dz = (targetBlockZ + 0.5) - minecraft.player.getZ();
		boolean atTargetBlock = minecraft.player.getBlockX() == targetBlockX && minecraft.player.getBlockZ() == targetBlockZ;
		long distance = atTargetBlock ? 0L : Math.round(Math.hypot(dx, dz));

		double accuracy = result.accuracy();
		String accuracyStr = accuracy >= 99.95 ? "100%" : String.format(Locale.ROOT, "%.1f%%", accuracy);
		int accuracyColor = accuracy >= 90.0 ? COLOR_GREEN : (accuracy >= 50.0 ? COLOR_YELLOW : COLOR_RED);

		String angleStr;
		int angleColor;
		if (atTargetBlock) {
			angleStr = "0.0\u00B0";
			angleColor = COLOR_GREEN;
		} else {
			double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
			double deltaYaw = Mth.wrapDegrees(targetYaw - minecraft.player.getYRot());
			double absDelta = Math.abs(deltaYaw);
			if (absDelta < 0.05) {
				angleStr = "0.0\u00B0";
			} else {
				String arrow = deltaYaw > 0.0 ? "\u2192 " : "\u2190 ";
				angleStr = String.format(Locale.ROOT, "%s%.1f\u00B0", arrow, absDelta);
			}
			angleColor = absDelta <= 1.0 ? COLOR_GREEN : COLOR_WHITE;
		}

		MutableComponent bar = Component.empty();
		appendSegment(bar, result.owX() + ", " + result.owZ(), COLOR_GREEN);
		appendSegment(bar, result.netherX() + ", " + result.netherZ(), COLOR_RED);
		appendSegment(bar, accuracyStr, accuracyColor);
		appendSegment(bar, distance + "m", COLOR_WHITE);
		return appendSegment(bar, angleStr, angleColor);
	}

	private static MutableComponent appendSegment(MutableComponent out, String text, int color) {
		if (!out.getSiblings().isEmpty()) {
			out.append(ACTION_BAR_SEPARATOR);
		}
		return out.append(Component.literal(text).withColor(color));
	}

	private static void pruneLocalThrows(long now) {
		LOCAL_THROWS.removeIf(localThrow -> now < localThrow.gameTime() || now - localThrow.gameTime() > LOCAL_THROW_TTL_TICKS);
	}

	private static void submitTrackedRay(TrackedEye tracked) {
		if (tracked.sampleCount <= 0) {
			return;
		}
		if (tracked.intervalValid) {
			double midAngle = tracked.refAngle + 0.5 * (tracked.lo + tracked.hi);
			double halfWidthRad = Math.max(1e-7, 0.5 * (tracked.hi - tracked.lo));
			double sigmaDeg = Math.max(MIN_TAIL_SIGMA_DEG, Math.toDegrees(halfWidthRad) * 0.35);
			recordAndSolve(new EyeRay(
				tracked.entityId,
				tracked.originX,
				tracked.originZ,
				Math.cos(midAngle),
				Math.sin(midAngle),
				halfWidthRad,
				sigmaDeg
			));
			return;
		}

		double bestDx = tracked.bestX - tracked.originX;
		double bestDz = tracked.bestZ - tracked.originZ;
		if (Math.hypot(bestDx, bestDz) < 1e-4) {
			return;
		}
		double olsAngle = 0.5 * Math.atan2(2.0 * tracked.sxz, tracked.sxx - tracked.szz);
		double dirX = Math.cos(olsAngle);
		double dirZ = Math.sin(olsAngle);
		if (dirX * bestDx + dirZ * bestDz < 0.0) {
			dirX = -dirX;
			dirZ = -dirZ;
		}
		double sigmaDeg = Math.clamp(Math.toDegrees(Math.atan2(0.002, Math.max(1.0, tracked.bestDist))), 0.004, 0.25);
		recordAndSolve(new EyeRay(tracked.entityId, tracked.originX, tracked.originZ, dirX, dirZ, 0.0, sigmaDeg));
	}

	private static void recordAndSolve(EyeRay newRay) {
		int matchedIndex = -1;
		for (int i = 0; i < RECORDED_RAYS.size(); i++) {
			EyeRay existing = RECORDED_RAYS.get(i);
			if (existing.entityId() == newRay.entityId()
				|| distSq(newRay.startX(), newRay.startZ(), existing.startX(), existing.startZ()) <= SAME_SPOT_RADIUS_SQ) {
				matchedIndex = i;
				break;
			}
		}

		if (matchedIndex >= 0) {
			RECORDED_RAYS.set(matchedIndex, newRay);
		} else {
			if (!RECORDED_RAYS.isEmpty()) {
				EyeRay first = RECORDED_RAYS.getFirst();
				if (distSq(newRay.startX(), newRay.startZ(), first.startX(), first.startZ()) > RESET_DISTANCE_SQ) {
					RECORDED_RAYS.clear();
				} else if (RECORDED_RAYS.size() >= MAX_RAYS) {
					RECORDED_RAYS.removeFirst();
				}
			}
			RECORDED_RAYS.add(newRay);
		}

		Result solved = solve(RECORDED_RAYS);
		if (RECORDED_RAYS.size() >= 2) {
			double maxSigma = 0.0;
			for (EyeRay ray : RECORDED_RAYS) {
				if (ray.sigmaDeg() > maxSigma) {
					maxSigma = ray.sigmaDeg();
				}
			}
			double consistencyLimit = Math.min(MAX_MULTI_RAY_ERROR_DEG, Math.max(0.25, 6.0 * maxSigma));
			if (solved == null || solved.maxErrorDeg() > consistencyLimit) {
				RECORDED_RAYS.clear();
				RECORDED_RAYS.add(newRay);
				solved = solve(RECORDED_RAYS);
			}
		}

		if (solved != null) {
			lastResult = solved;
		}
	}

	private static @Nullable Result solve(List<EyeRay> rays) {
		IntersectionPoint intersection = rays.size() >= 2 ? findBestIntersection(rays) : null;

		LongOpenHashSet candidateKeys = new LongOpenHashSet();
		collectRingConeCandidates(rays.getLast(), candidateKeys);
		if (intersection != null) {
			int centerCx = (int) Math.round(intersection.x() / 16.0);
			int centerCz = (int) Math.round(intersection.z() / 16.0);
			for (int dx = -INTERSECTION_SEARCH_RADIUS; dx <= INTERSECTION_SEARCH_RADIUS; dx++) {
				for (int dz = -INTERSECTION_SEARCH_RADIUS; dz <= INTERSECTION_SEARCH_RADIUS; dz++) {
					candidateKeys.add(ChunkPos.pack(centerCx + dx, centerCz + dz));
				}
			}
		}

		if (candidateKeys.isEmpty()) {
			return null;
		}

		EyeRay first = rays.getFirst();
		double firstChunkX = first.startX() / 16.0;
		double firstChunkZ = first.startZ() / 16.0;
		double firstOriginRadius = Math.hypot(firstChunkX, firstChunkZ);

		double bestLogScore = Double.NEGATIVE_INFINITY;
		double weightSum = 0.0;
		int bestCx = 0;
		int bestCz = 0;
		double bestMaxErr = 0.0;

		for (LongIterator it = candidateKeys.iterator(); it.hasNext(); ) {
			long key = it.nextLong();
			int cx = ChunkPos.getX(key);
			int cz = ChunkPos.getZ(key);
			double targetX = cx * 16.0;
			double targetZ = cz * 16.0;

			boolean inFrontOfAll = true;
			double logLikelihood = 0.0;
			double maxErr = 0.0;
			for (EyeRay ray : rays) {
				double dx = targetX - ray.startX();
				double dz = targetZ - ray.startZ();
				double forward = dx * ray.dirX() + dz * ray.dirZ();
				if (forward <= 0.0) {
					inFrontOfAll = false;
					break;
				}
				double absErrRad = Math.abs(Math.atan2(ray.dirX() * dz - ray.dirZ() * dx, forward));
				double errDeg = Math.toDegrees(absErrRad);
				if (errDeg > maxErr) {
					maxErr = errDeg;
				}
				double outOfBoxDeg = Math.toDegrees(Math.max(0.0, absErrRad - ray.halfWidthRad()));
				double ratio = outOfBoxDeg / ray.sigmaDeg();
				logLikelihood -= 0.5 * ratio * ratio;
			}

			if (!inFrontOfAll) {
				continue;
			}

			double prior = computeChunkPrior(cx, cz, firstChunkX, firstChunkZ, firstOriginRadius);
			if (prior <= 0.0) {
				continue;
			}
			double logScore = Math.log(prior) + logLikelihood;
			if (logScore > bestLogScore) {
				weightSum = weightSum > 0.0 ? weightSum * Math.exp(bestLogScore - logScore) + 1.0 : 1.0;
				bestLogScore = logScore;
				bestCx = cx;
				bestCz = cz;
				bestMaxErr = maxErr;
			} else {
				weightSum += Math.exp(logScore - bestLogScore);
			}
		}

		if (weightSum == 0.0) {
			return null;
		}

		double accuracy = Math.clamp(100.0 / weightSum, 0.0, 100.0);
		return new Result(
			bestCx * 16 + 4,
			bestCz * 16 + 4,
			bestCx * 2,
			bestCz * 2,
			accuracy,
			bestMaxErr
		);
	}

	private static @Nullable IntersectionPoint findBestIntersection(List<EyeRay> rays) {
		double bestAbsDet = 0.0;
		double bestX = 0.0;
		double bestZ = 0.0;
		for (int i = 0; i < rays.size(); i++) {
			EyeRay a = rays.get(i);
			for (int j = i + 1; j < rays.size(); j++) {
				EyeRay b = rays.get(j);
				double det = a.dirX() * b.dirZ() - a.dirZ() * b.dirX();
				double absDet = Math.abs(det);
				if (absDet < 1e-4 || absDet <= bestAbsDet) {
					continue;
				}
				double dx = b.startX() - a.startX();
				double dz = b.startZ() - a.startZ();
				double tA = (dx * b.dirZ() - dz * b.dirX()) / det;
				double tB = (dx * a.dirZ() - dz * a.dirX()) / det;
				if (tA > 0.0 && tB > 0.0 && tA < 30000.0 && tB < 30000.0) {
					bestAbsDet = absDet;
					bestX = a.startX() + tA * a.dirX();
					bestZ = a.startZ() + tA * a.dirZ();
				}
			}
		}
		return bestAbsDet > 0.0 ? new IntersectionPoint(bestX, bestZ) : null;
	}

	private static void collectRingConeCandidates(EyeRay ray, LongOpenHashSet outKeys) {
		double originX = ray.startX() / 16.0;
		double originZ = ray.startZ() / 16.0;
		double coneHalfAngleDeg = Math.clamp(
			Math.toDegrees(ray.halfWidthRad()) * 6.0 + ray.sigmaDeg() * 8.0,
			MIN_CONE_HALF_ANGLE_DEG,
			MAX_CONE_HALF_ANGLE_DEG
		);
		double tanHalfAngle = Math.tan(Math.toRadians(coneHalfAngleDeg));
		double perpX = -ray.dirZ();
		double perpZ = ray.dirX();

		for (StrongholdRing ring : RINGS) {
			double outerR = ring.rMax() + MAX_BIOME_SNAP_CHUNKS;
			double innerR = ring.rMin() - MAX_BIOME_SNAP_CHUNKS;
			double bDot = originX * ray.dirX() + originZ * ray.dirZ();
			double cOuter = originX * originX + originZ * originZ - outerR * outerR;
			double discOuter = bDot * bDot - cOuter;
			if (discOuter < 0.0) {
				continue;
			}
			double sqrtOuter = Math.sqrt(discOuter);
			double tMax = -bDot + sqrtOuter;
			if (tMax <= 0.0) {
				continue;
			}
			double tMin = Math.max(0.0, -bDot - sqrtOuter);

			double cInner = originX * originX + originZ * originZ - innerR * innerR;
			double discInner = bDot * bDot - cInner;
			if (discInner > 0.0) {
				double sqrtInner = Math.sqrt(discInner);
				double tHoleStart = -bDot - sqrtInner;
				double tHoleEnd = -bDot + sqrtInner;
				scanRaySegment(originX, originZ, ray.dirX(), ray.dirZ(), perpX, perpZ, tanHalfAngle, tMin, Math.min(tMax, tHoleStart), outKeys);
				scanRaySegment(originX, originZ, ray.dirX(), ray.dirZ(), perpX, perpZ, tanHalfAngle, Math.max(tMin, tHoleEnd), tMax, outKeys);
			} else {
				scanRaySegment(originX, originZ, ray.dirX(), ray.dirZ(), perpX, perpZ, tanHalfAngle, tMin, tMax, outKeys);
			}
		}
	}

	private static void scanRaySegment(
		double originX,
		double originZ,
		double dirX,
		double dirZ,
		double perpX,
		double perpZ,
		double tanHalfAngle,
		double tStart,
		double tEnd,
		LongOpenHashSet outKeys
	) {
		if (tEnd <= tStart) {
			return;
		}
		for (double t = tStart; t <= tEnd + 0.5; t += CONE_SCAN_STEP) {
			double clampedT = Math.min(t, tEnd);
			double cxBase = originX + clampedT * dirX;
			double czBase = originZ + clampedT * dirZ;
			int halfSpan = Math.min(MAX_CONE_HALF_WIDTH, (int) Math.ceil(clampedT * tanHalfAngle) + 2);
			for (int s = -halfSpan; s <= halfSpan; s++) {
				int cx = (int) Math.round(cxBase + s * perpX);
				int cz = (int) Math.round(czBase + s * perpZ);
				outKeys.add(ChunkPos.pack(cx, cz));
			}
		}
	}

	private static double computeChunkPrior(int cx, int cz, double originCx, double originCz, double originR) {
		double r = Math.hypot(cx, cz);
		StrongholdRing ownerRing = null;
		double ringDensity = 0.0;
		for (StrongholdRing ring : RINGS) {
			if (r < ring.rMin() - MAX_BIOME_SNAP_CHUNKS) {
				break;
			}
			double radialDensity = ringRadialDensity(r, ring);
			if (radialDensity > 0.0) {
				ownerRing = ring;
				ringDensity = (ring.count() * radialDensity) / (2.0 * Math.PI * r);
				break;
			}
		}

		if (ownerRing == null) {
			return 0.0;
		}

		double distFromOrigin = Math.hypot(cx - originCx, cz - originCz);
		double nearestSurvival = 1.0;
		for (StrongholdRing ring : RINGS) {
			int otherCount = (ring == ownerRing) ? (ring.count() - 1) : ring.count();
			double avgFracInside = 0.0;
			for (int s = 0; s < RADIAL_SAMPLES; s++) {
				double sampleR = ring.rMin() + (ring.rMax() - ring.rMin()) * (s + 0.5) / RADIAL_SAMPLES;
				avgFracInside += circleIntersectionFraction(originR, sampleR, distFromOrigin);
			}
			avgFracInside /= RADIAL_SAMPLES;
			double ringSurvival = Math.pow(Math.max(0.0, 1.0 - avgFracInside), otherCount);
			nearestSurvival *= Math.max(1e-4, ringSurvival);
		}

		return Math.max(1e-12, ringDensity * nearestSurvival);
	}

	private static double circleIntersectionFraction(double d0, double rRing, double maxDist) {
		if (maxDist <= Math.abs(rRing - d0)) {
			return 0.0;
		}
		if (maxDist >= rRing + d0) {
			return 1.0;
		}
		if (d0 <= 1e-6) {
			return maxDist >= rRing ? 1.0 : 0.0;
		}
		double cosAlpha = Math.clamp((rRing * rRing + d0 * d0 - maxDist * maxDist) / (2.0 * rRing * d0), -1.0, 1.0);
		return Math.acos(cosAlpha) / Math.PI;
	}

	private static double ringRadialDensity(double r, StrongholdRing ring) {
		double span = ring.rMax() - ring.rMin();
		if (r >= ring.rMin() && r <= ring.rMax()) {
			return 1.0 / span;
		}
		double delta = r < ring.rMin() ? (ring.rMin() - r) : (r - ring.rMax());
		if (delta > MAX_BIOME_SNAP_CHUNKS) {
			return 0.0;
		}
		if (delta <= BIOME_SNAP_CHUNKS) {
			double norm = delta / (BIOME_SNAP_CHUNKS * 0.4);
			return (1.0 / span) * Math.exp(-0.5 * norm * norm) * 0.65;
		}
		double norm = delta / (BIOME_SNAP_CHUNKS * 0.45);
		return (1.0 / span) * Math.exp(-0.5 * norm * norm) * 0.25;
	}

	private static double quantizeCoord(double value) {
		return Math.round(value * PACKET_QUANT_SCALE) / PACKET_QUANT_SCALE;
	}

	private static double distSq(double ax, double az, double bx, double bz) {
		double dx = ax - bx;
		double dz = az - bz;
		return dx * dx + dz * dz;
	}
}
