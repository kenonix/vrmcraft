package com.vrmcraft.animation;

import com.vrmcraft.vrm.HumanoidBone;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmNodeData;
import com.vrmcraft.vrm.VrmVersion;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Retargets {@link VrmPoseState} onto a {@link VrmSkeletonInstance}'s humanoid bones.
 * Supports both VRM 0.x (-Z forward, +X right) and VRM 1.0 (+Z forward, -X right) rest spaces.
 */
public final class VrmPoseSolver {
	private static final float ARM_RELAX_ANGLE_RAD = 1.28f; // ~73 deg down from T-pose

	private VrmPoseSolver() {
	}

	public static void solve(VrmSkeletonInstance instance, VrmPoseState state, boolean springBoneEnabled) {
		instance.resetToRestPose();

		VrmModelData model = instance.model;
		boolean isVrm1 = model.version == VrmVersion.VRM_1_0;

		Vector3f axisRight = isVrm1 ? new Vector3f(-1f, 0f, 0f) : new Vector3f(1f, 0f, 0f);
		Vector3f axisUp = new Vector3f(0f, 1f, 0f);
		Vector3f worldZ = new Vector3f(0f, 0f, 1f);

		float dt = clamp(state.deltaSeconds, 0.001f, 0.05f);
		float smoothFactor = 1f - (float) Math.exp(-14.0f * dt);

		float targetWalk = clamp(state.walkSpeed, 0f, 1.25f);
		instance.smoothedWalkSpeed += (targetWalk - instance.smoothedWalkSpeed) * smoothFactor;
		float walkAmt = clamp(instance.smoothedWalkSpeed, 0f, 1.0f);

		float targetSprint = (state.isSprinting && targetWalk > 0.12f && !state.isCrouching) ? 1.0f : 0.0f;
		instance.smoothedSprint += (targetSprint - instance.smoothedSprint) * smoothFactor;
		float sprintAmt = clamp(instance.smoothedSprint, 0f, 1.0f);

		float targetCrouch = state.isCrouching ? 1.0f : 0.0f;
		instance.smoothedCrouch += (targetCrouch - instance.smoothedCrouch) * smoothFactor;
		float crouchAmt = instance.smoothedCrouch;

		float targetSwim = clamp(state.swimAmount, 0f, 1.0f);
		instance.smoothedSwim += (targetSwim - instance.smoothedSwim) * smoothFactor;
		float swimAmt = instance.smoothedSwim;

		float targetFly = state.isFallFlying ? clamp(Math.max(0.25f, state.fallFlyingScale), 0f, 1.0f) : 0.0f;
		instance.smoothedFly += (targetFly - instance.smoothedFly) * smoothFactor;
		float flyAmt = instance.smoothedFly;

		boolean rawAir = !state.onGround && !state.isInWater && !state.isPassenger && !state.isFallFlying && swimAmt < 0.05f;
		if (rawAir) {
			instance.airborneTime += dt;
		} else {
			instance.airborneTime = 0f;
		}
		float targetAir = (rawAir && (state.verticalVelocity > 0.08f || state.isCreativeFlying || instance.airborneTime > 0.07f)) ? 1.0f : 0.0f;
		float airRate = targetAir > instance.smoothedAir ? 18.0f : 22.0f;
		instance.smoothedAir += (targetAir - instance.smoothedAir) * (1f - (float) Math.exp(-airRate * dt));
		float airAmt = clamp(instance.smoothedAir, 0f, 1.0f);

		float locomotionSuppress = clamp(1.0f - Math.max(swimAmt, flyAmt), 0f, 1f);
		float effectiveWalk = walkAmt * locomotionSuppress * (1.0f - airAmt);
		float waterSwimAmt = state.isInWater ? swimAmt : 0f;
		float crawlAmt = state.isInWater ? 0f : swimAmt;
		float crawlMove = clamp(walkAmt, 0f, 1f);
		float crawlPhase = state.walkPosition * 0.95f;

		float phase = state.walkPosition * 0.6662f;
		float timeSec = state.ageInTicks / 20.0f;
		float swimPhase = state.ageInTicks * 0.22f;
		float cosS = (float) Math.cos(swimPhase);
		float sinS = (float) Math.sin(swimPhase);

		// Subtle idle breathing
		float breath = (float) Math.sin(timeSec * 2.1f) * 0.022f;

		// Hips: exact geometric crouch drop (so feet remain planted at y=0), riding drop, walk bounce & pelvic sway
		float crouchThighPitch = 0.68f;
		float crouchKneeBend = -1.25f;
		float crouchShinNet = crouchThighPitch + crouchKneeBend; // -0.57 rad
		float exactCrouchLegDrop = instance.thighLength * (1.0f - (float) Math.cos(crouchThighPitch))
				+ instance.shinLength * (1.0f - (float) Math.cos(crouchShinNet));

		float crouchPitch = crouchAmt * 0.56f * locomotionSuppress;
		float hipsDrop = crouchAmt * -exactCrouchLegDrop * locomotionSuppress;
		if (state.isPassenger) {
			hipsDrop = -0.14f + state.sitOffsetY;
		}
		float hipsBounce = 0f;
		float hipsYaw = 0f;
		float hipsRoll = 0f;
		if (!state.isPassenger && effectiveWalk > 0.005f) {
			float walkBounce = (-(float) Math.cos(phase * 2.0f) * 0.022f - 0.008f) * effectiveWalk;
			float runBounce = ((float) Math.sin(phase * 2.0f - 0.4f) * 0.045f - 0.035f) * effectiveWalk;
			hipsBounce = lerp(walkBounce, runBounce, sprintAmt);
			hipsYaw = (float) Math.cos(phase) * lerp(0.08f, 0.12f, sprintAmt) * effectiveWalk;
			hipsRoll = (float) Math.sin(phase) * lerp(0.03f, 0.035f, sprintAmt) * effectiveWalk;
		}

		// Archer / firearm shooter side-stance (+yaw turns body left so right shoulder aligns behind weapon)
		float bowHipsYaw = 0f;
		float bowTorsoYaw = 0f;
		if (state.rightArmPose == VrmPoseState.ArmPose.BOW) {
			float rawPull = clamp(state.ticksUsingItem / 20.0f, 0f, 1f);
			float stanceBlend = 0.55f + 0.45f * rawPull;
			bowHipsYaw = 0.32f * stanceBlend;
			bowTorsoYaw = 0.30f * stanceBlend;
		} else if (state.leftArmPose == VrmPoseState.ArmPose.BOW) {
			float rawPull = clamp(state.ticksUsingItem / 20.0f, 0f, 1f);
			float stanceBlend = 0.55f + 0.45f * rawPull;
			bowHipsYaw = -0.32f * stanceBlend;
			bowTorsoYaw = -0.30f * stanceBlend;
		} else if (state.holdingGun && crawlAmt < 0.5f) {
			float gunStance = lerp(0.12f, 0.24f, clamp(state.gunAimProgress, 0f, 1f)) * (1f - crawlAmt);
			float sideSign = state.mainHandRight ? 1f : -1f;
			bowHipsYaw = sideSign * gunStance * 0.45f;
			bowTorsoYaw = sideSign * gunStance * 0.55f;
		}
		if (crawlAmt > 0.01f && crawlMove > 0.01f) {
			hipsYaw += (float) Math.cos(crawlPhase) * 0.09f * crawlMove * crawlAmt;
		}
		hipsYaw += bowHipsYaw;

		int hipsIdx = model.getHumanoidNode(HumanoidBone.HIPS);
		if (hipsIdx >= 0) {
			instance.localTranslations[hipsIdx].y += hipsDrop + hipsBounce;
		}
		if (Math.abs(hipsYaw) > 1e-4f || Math.abs(hipsRoll) > 1e-4f) {
			Quaternionf hipsDelta = new Quaternionf()
					.rotateAxis(hipsYaw, axisUp)
					.rotateAxis(hipsRoll, worldZ);
			applyWorldDelta(instance, HumanoidBone.HIPS, hipsDelta);
		}

		// Spine & Chest: crouch/walk/run lean, breaststroke chest undulation, prone arch, elytra arch, stance twist
		float breaststrokeChest = (-0.14f - 0.12f * sinS) * waterSwimAmt - 0.10f * crawlAmt;
		float locoLean = effectiveWalk * lerp(0.05f, 0.26f, sprintAmt);
		float forwardLean = crouchPitch + locoLean - flyAmt * 0.15f + breaststrokeChest;
		if (state.isPassenger) {
			forwardLean = 0.06f;
		}
		float attackTorsoTwist = 0f;
		if (state.attackProgress > 0f && state.rightArmPose != VrmPoseState.ArmPose.BOW && state.leftArmPose != VrmPoseState.ArmPose.BOW && !state.holdingGun) {
			float ap = clamp(state.attackProgress, 0f, 1f);
			// Smooth wind-up slightly open, then follow through inward into strike
			float twist = (float) Math.sin((ap - 0.22f) * Math.PI);
			boolean attackRight = (state.attackMainHand == state.mainHandRight);
			attackTorsoTwist = (attackRight ? 0.14f : -0.14f) * twist;
			forwardLean += 0.08f * (float) Math.sin(ap * Math.PI);
		}
		float chestCounterYaw = -(hipsYaw - bowHipsYaw) * 0.90f + bowTorsoYaw + attackTorsoTwist;
		float totalUpperBodyYaw = hipsYaw + chestCounterYaw;
		float chestRoll = -hipsRoll * 0.55f
				+ (float) Math.sin(timeSec * 2.4f) * 0.05f * flyAmt;

		boolean hasChest = model.getHumanoidNode(HumanoidBone.CHEST) >= 0;
		if (hasChest) {
			Quaternionf spineDelta = new Quaternionf()
					.rotateAxis(-forwardLean * 0.55f - breath * 0.35f, axisRight)
					.rotateAxis(chestCounterYaw * 0.45f, axisUp)
					.rotateAxis(chestRoll * 0.4f, worldZ);
			applyWorldDelta(instance, HumanoidBone.SPINE, spineDelta);

			Quaternionf chestDelta = new Quaternionf()
					.rotateAxis(-forwardLean * 0.45f - breath * 0.55f, axisRight)
					.rotateAxis(chestCounterYaw * 0.55f, axisUp)
					.rotateAxis(chestRoll * 0.6f, worldZ);
			applyWorldDelta(instance, HumanoidBone.CHEST, chestDelta);
		} else {
			Quaternionf spineDelta = new Quaternionf()
					.rotateAxis(-forwardLean - breath * 0.8f, axisRight)
					.rotateAxis(chestCounterYaw, axisUp)
					.rotateAxis(chestRoll, worldZ);
			applyWorldDelta(instance, HumanoidBone.SPINE, spineDelta);
		}

		// Neck & Head: look forward when swimming/crawling/flying horizontally, counter-pitch lean, cancel body twist
		float clampedPitch = clamp(state.headPitchRad, -1.2f, 1.2f);
		float clampedYaw = clamp(state.headYawRad, -1.35f, 1.35f);
		float headWalkBob = (float) Math.cos(phase * 2.0f) * 0.022f * effectiveWalk;
		float horizontalLookUp = waterSwimAmt * (0.82f + 0.12f * Math.max(0f, sinS)) + crawlAmt * 0.92f + flyAmt * 0.85f;
		float headPitchRot = -clampedPitch + forwardLean + headWalkBob + horizontalLookUp;
		float headYawRot = -clampedYaw - totalUpperBodyYaw * 0.85f;

		boolean hasNeck = model.getHumanoidNode(HumanoidBone.NECK) >= 0;
		if (hasNeck) {
			Quaternionf neckDelta = new Quaternionf()
					.rotateAxis(headYawRot * 0.32f, axisUp)
					.rotateAxis(headPitchRot * 0.32f, axisRight);
			applyWorldDelta(instance, HumanoidBone.NECK, neckDelta);

			Quaternionf headDelta = new Quaternionf()
					.rotateAxis(headYawRot * 0.68f, axisUp)
					.rotateAxis(headPitchRot * 0.68f, axisRight);
			applyWorldDelta(instance, HumanoidBone.HEAD, headDelta);
		} else {
			Quaternionf headDelta = new Quaternionf()
					.rotateAxis(headYawRot, axisUp)
					.rotateAxis(headPitchRot, axisRight);
			applyWorldDelta(instance, HumanoidBone.HEAD, headDelta);
		}

		if (state.firstPersonHiddenHead) {
			int headIdx = model.getHumanoidNode(HumanoidBone.HEAD);
			if (headIdx >= 0) {
				instance.localScales[headIdx].set(0f, 0f, 0f);
			}
		}

		// Legs: passenger sitting, breaststroke frog kick, elytra glide, or natural gait
		float leftLegPitch;
		float rightLegPitch;
		float leftLegRoll = 0f;
		float rightLegRoll = 0f;
		float leftKneeBend;
		float rightKneeBend;
		float leftAnklePitch;
		float rightAnklePitch;

		if (state.isPassenger) {
			float legOutSign = isVrm1 ? 1f : -1f;
			leftLegPitch = 1.56f;
			rightLegPitch = 1.56f;
			leftLegRoll = legOutSign * 0.08f;
			rightLegRoll = -legOutSign * 0.08f;
			leftKneeBend = -1.05f;
			rightKneeBend = -1.05f;
			leftAnklePitch = -0.22f;
			rightAnklePitch = -0.22f;
		} else {
			// Walk vs Dedicated Athletic Run gait
			float phaseL = phase + (float) Math.PI;
			float phaseR = phase;
			float rawL = (float) Math.cos(phaseL);
			float rawR = (float) Math.cos(phaseR);
			float swingLiftL = Math.max(0f, -(float) Math.sin(phaseL));
			float swingLiftR = Math.max(0f, -(float) Math.sin(phaseR));

			// Walk cycle
			float walkLegL = (rawL > 0 ? rawL * 0.56f : rawL * 0.44f) * effectiveWalk + crouchAmt * crouchThighPitch * locomotionSuppress;
			float walkLegR = (rawR > 0 ? rawR * 0.56f : rawR * 0.44f) * effectiveWalk + crouchAmt * crouchThighPitch * locomotionSuppress;
			float walkKneeL = -((swingLiftL * 0.72f + Math.max(0f, rawL) * 0.16f) * effectiveWalk + crouchAmt * (-crouchKneeBend) * locomotionSuppress + 0.04f);
			float walkKneeR = -((swingLiftR * 0.72f + Math.max(0f, rawR) * 0.16f) * effectiveWalk + crouchAmt * (-crouchKneeBend) * locomotionSuppress + 0.04f);
			float walkAnkleL = ((-rawL * 0.22f) + swingLiftL * 0.18f) * effectiveWalk + crouchAmt * (-crouchShinNet) * locomotionSuppress;
			float walkAnkleR = ((-rawR * 0.22f) + swingLiftR * 0.18f) * effectiveWalk + crouchAmt * (-crouchShinNet) * locomotionSuppress;

			// Dedicated Run cycle: organic curved stride (smooth swing acceleration + natural deceleration before heel strike)
			float runStrideL = (float) Math.cos(phaseL) + 0.14f * (float) Math.sin(phaseL * 2.0f);
			float runStrideR = (float) Math.cos(phaseR) + 0.14f * (float) Math.sin(phaseR * 2.0f);
			float runLegL = (runStrideL > 0 ? runStrideL * 0.80f : runStrideL * 0.62f) * effectiveWalk + 0.10f * effectiveWalk;
			float runLegR = (runStrideR > 0 ? runStrideR * 0.80f : runStrideR * 0.62f) * effectiveWalk + 0.10f * effectiveWalk;
			float heelKickL = 0.5f - 0.5f * (float) Math.sin(phaseL - 0.28f);
			float heelKickR = 0.5f - 0.5f * (float) Math.sin(phaseR - 0.28f);
			float runKneeL = -((heelKickL * 1.28f + Math.max(0f, runStrideL) * 0.16f + 0.10f) * effectiveWalk + 0.08f);
			float runKneeR = -((heelKickR * 1.28f + Math.max(0f, runStrideR) * 0.16f + 0.10f) * effectiveWalk + 0.08f);
			float runAnkleL = ((-runStrideL * 0.30f) + heelKickL * 0.24f) * effectiveWalk;
			float runAnkleR = ((-runStrideR * 0.30f) + heelKickR * 0.24f) * effectiveWalk;
			float runOutSign = isVrm1 ? 1f : -1f;
			leftLegRoll = runOutSign * (0.035f * effectiveWalk * sprintAmt);
			rightLegRoll = -runOutSign * (0.035f * effectiveWalk * sprintAmt);

			float groundLegL = lerp(walkLegL, runLegL, sprintAmt);
			float groundLegR = lerp(walkLegR, runLegR, sprintAmt);
			float groundKneeL = lerp(walkKneeL, runKneeL, sprintAmt);
			float groundKneeR = lerp(walkKneeR, runKneeR, sprintAmt);
			float groundAnkleL = lerp(walkAnkleL, runAnkleL, sprintAmt);
			float groundAnkleR = lerp(walkAnkleR, runAnkleR, sprintAmt);

			// Jump / Fall / Creative Hover leg pose
			if (airAmt > 0.01f) {
				float jumpLegL, jumpLegR, jumpKneeL, jumpKneeR, jumpAnkleL, jumpAnkleR;
				if (state.isCreativeFlying) {
					float floatWave = (float) Math.sin(timeSec * 2.2f) * 0.05f;
					jumpLegL = 0.18f + floatWave;
					jumpLegR = -0.08f - floatWave;
					jumpKneeL = -0.38f;
					jumpKneeR = -0.20f;
					jumpAnkleL = -0.32f;
					jumpAnkleR = -0.32f;
				} else {
					float velNorm = clamp(state.verticalVelocity / 0.42f, -1.0f, 1.0f);
					float riseAmt = clamp(velNorm, 0f, 1f);
					float fallAmt = clamp(-velNorm, 0f, 1f);
					// Asymmetric athletic jump split rising, balanced soft tuck falling
					jumpLegL = lerp(0.55f, 0.36f, fallAmt) + riseAmt * 0.16f;
					jumpLegR = lerp(-0.14f, 0.14f, fallAmt) - riseAmt * 0.06f;
					jumpKneeL = lerp(-1.05f, -0.72f, fallAmt) - riseAmt * 0.14f;
					jumpKneeR = lerp(-0.28f, -0.48f, fallAmt);
					jumpAnkleL = -0.25f;
					jumpAnkleR = -0.35f;
				}
				groundLegL = lerp(groundLegL, jumpLegL, airAmt);
				groundLegR = lerp(groundLegR, jumpLegR, airAmt);
				groundKneeL = lerp(groundKneeL, jumpKneeL, airAmt);
				groundKneeR = lerp(groundKneeR, jumpKneeR, airAmt);
				groundAnkleL = lerp(groundAnkleL, jumpAnkleL, airAmt);
				groundAnkleR = lerp(groundAnkleR, jumpAnkleR, airAmt);
			}

			// Breaststroke curved elliptical whip-kick (only when actually swimming in water)
			float frogCycle = swimPhase - 0.55f;
			float cosF = (float) Math.cos(frogCycle);
			float sinF = (float) Math.sin(frogCycle);
			float frogKickLegPitch = 0.14f + 0.34f * sinF - 0.16f * cosF;
			float frogKickKnee = -0.56f + 0.48f * cosF - 0.12f * sinF;
			float frogKickAnkle = -0.25f - 0.25f * cosF + 0.15f * sinF;
			// Positive around +Z moves downward leg toward +X, so VRM 0.x left leg (-X) needs negative roll
			float legOutSign = isVrm1 ? 1f : -1f;
			float frogSpread = (0.24f - 0.18f * cosF + 0.04f * sinF) * waterSwimAmt;

			// Land prone / army-crawl legs: flat and still when stationary, alternating knee push when moving
			float crawlPushL = Math.max(0f, (float) Math.sin(crawlPhase));
			float crawlPushR = Math.max(0f, (float) Math.sin(crawlPhase + Math.PI));
			float crawlLegL = -0.04f + crawlPushL * 0.42f * crawlMove;
			float crawlLegR = -0.04f + crawlPushR * 0.42f * crawlMove;
			float crawlKneeL = -0.06f - crawlPushL * 0.95f * crawlMove;
			float crawlKneeR = -0.06f - crawlPushR * 0.95f * crawlMove;
			float crawlAnkleL = -0.45f + crawlPushL * 0.25f * crawlMove;
			float crawlAnkleR = -0.45f + crawlPushR * 0.25f * crawlMove;
			float crawlSpreadL = (0.06f + crawlPushL * 0.34f * crawlMove) * crawlAmt;
			float crawlSpreadR = (0.06f + crawlPushR * 0.34f * crawlMove) * crawlAmt;

			leftLegRoll = lerp(leftLegRoll, legOutSign * (frogSpread + crawlSpreadL), swimAmt);
			rightLegRoll = lerp(rightLegRoll, -legOutSign * (frogSpread + crawlSpreadR), swimAmt);

			// Elytra glide leg trail
			float flyLegL = -0.14f + (float) Math.sin(timeSec * 5.8f) * 0.03f;
			float flyLegR = -0.14f - (float) Math.sin(timeSec * 5.8f) * 0.03f;

			float horizLegL = lerp(lerp(groundLegL, frogKickLegPitch, waterSwimAmt), crawlLegL, crawlAmt);
			float horizLegR = lerp(lerp(groundLegR, frogKickLegPitch, waterSwimAmt), crawlLegR, crawlAmt);
			float horizKneeL = lerp(lerp(groundKneeL, frogKickKnee, waterSwimAmt), crawlKneeL, crawlAmt);
			float horizKneeR = lerp(lerp(groundKneeR, frogKickKnee, waterSwimAmt), crawlKneeR, crawlAmt);
			float horizAnkleL = lerp(lerp(groundAnkleL, frogKickAnkle, waterSwimAmt), crawlAnkleL, crawlAmt);
			float horizAnkleR = lerp(lerp(groundAnkleR, frogKickAnkle, waterSwimAmt), crawlAnkleR, crawlAmt);

			leftLegPitch = lerp(horizLegL, flyLegL, flyAmt);
			rightLegPitch = lerp(horizLegR, flyLegR, flyAmt);
			leftKneeBend = lerp(horizKneeL, -0.12f, flyAmt);
			rightKneeBend = lerp(horizKneeR, -0.12f, flyAmt);
			leftAnklePitch = lerp(horizAnkleL, -0.40f, flyAmt);
			rightAnklePitch = lerp(horizAnkleR, -0.40f, flyAmt);
		}

		applyWorldDelta(instance, HumanoidBone.LEFT_UPPER_LEG, new Quaternionf()
				.rotateAxis(leftLegPitch, axisRight)
				.rotateAxis(leftLegRoll, worldZ));
		applyWorldDelta(instance, HumanoidBone.RIGHT_UPPER_LEG, new Quaternionf()
				.rotateAxis(rightLegPitch, axisRight)
				.rotateAxis(rightLegRoll, worldZ));
		applyWorldDelta(instance, HumanoidBone.LEFT_LOWER_LEG, new Quaternionf().rotateAxis(leftKneeBend, axisRight));
		applyWorldDelta(instance, HumanoidBone.RIGHT_LOWER_LEG, new Quaternionf().rotateAxis(rightKneeBend, axisRight));
		applyWorldDelta(instance, HumanoidBone.LEFT_FOOT, new Quaternionf().rotateAxis(leftAnklePitch, axisRight));
		applyWorldDelta(instance, HumanoidBone.RIGHT_FOOT, new Quaternionf().rotateAxis(rightAnklePitch, axisRight));

		// Arms: relaxed idle, walk swing vs curved 3D runner's arm arc, breaststroke, or elytra wing-sweep
		float cosArmL = (float) Math.cos(phase);
		float cosArmR = (float) Math.cos(phase + Math.PI);
		float sinArmL = (float) Math.sin(phase);
		float sinArmR = (float) Math.sin(phase + Math.PI);
		float walkArmSwingL = cosArmL * 0.42f * effectiveWalk;
		float walkArmSwingR = cosArmR * 0.42f * effectiveWalk;
		float runCurveL = cosArmL + 0.12f * (float) Math.sin(phase * 2.0f);
		float runCurveR = cosArmR + 0.12f * (float) Math.sin((phase + Math.PI) * 2.0f);
		float runArmSwingL = (runCurveL > 0 ? runCurveL * 0.74f : runCurveL * 0.62f) * effectiveWalk + 0.10f * effectiveWalk;
		float runArmSwingR = (runCurveR > 0 ? runCurveR * 0.74f : runCurveR * 0.62f) * effectiveWalk + 0.10f * effectiveWalk;
		float leftArmSwing = lerp(walkArmSwingL, runArmSwingL, sprintAmt);
		float rightArmSwing = lerp(walkArmSwingR, runArmSwingR, sprintAmt);

		float idleArmFwd = 0.06f + (float) Math.sin(timeSec * 1.6f) * 0.015f;
		float leftArmPitch = leftArmSwing + idleArmFwd + crouchAmt * 0.24f * locomotionSuppress;
		float rightArmPitch = rightArmSwing + idleArmFwd + crouchAmt * 0.24f * locomotionSuppress;
		if (state.isPassenger) {
			leftArmPitch = 0.38f;
			rightArmPitch = 0.38f;
		}

		// Curved inward-outward arm arc while running (sweeps softly across chest on upswing, opens slightly on backswing)
		float walkInwardYawL = -Math.max(0f, leftArmSwing) * 0.24f;
		float walkInwardYawR = Math.max(0f, rightArmSwing) * 0.24f;
		float runArcYawL = -(0.16f + 0.24f * (0.5f + 0.5f * cosArmL)) * effectiveWalk;
		float runArcYawR = (0.16f + 0.24f * (0.5f + 0.5f * cosArmR)) * effectiveWalk;
		float leftArmYaw = lerp(walkInwardYawL, runArcYawL, sprintAmt);
		float rightArmYaw = lerp(walkInwardYawR, runArcYawR, sprintAmt);

		// True elbow flexion: walk swings softly, run pumps in a natural 75-100 deg curve
		float leftSwingFactor = (float) Math.cos(phase - 0.45f) * 0.5f + 0.5f;
		float rightSwingFactor = (float) Math.cos(phase + Math.PI - 0.45f) * 0.5f + 0.5f;
		float walkElbowL = 0.24f + (0.14f + leftSwingFactor * 0.48f) * effectiveWalk;
		float walkElbowR = 0.24f + (0.14f + rightSwingFactor * 0.48f) * effectiveWalk;
		float runElbowL = 0.24f + (0.98f + leftSwingFactor * 0.52f) * effectiveWalk;
		float runElbowR = 0.24f + (0.98f + rightSwingFactor * 0.52f) * effectiveWalk;
		float leftElbowBend = lerp(walkElbowL, runElbowL, sprintAmt);
		float rightElbowBend = lerp(walkElbowR, runElbowR, sprintAmt);
		if (state.isPassenger) {
			leftElbowBend = 0.55f;
			rightElbowBend = 0.55f;
		}

		// Treading water upright gently sculls arms
		if (state.isInWater && swimAmt < 0.05f && !state.isPassenger && !state.isFallFlying) {
			leftArmPitch += 0.25f + (float) Math.sin(timeSec * 3.5f) * 0.22f;
			rightArmPitch += 0.25f - (float) Math.sin(timeSec * 3.5f) * 0.22f;
			leftElbowBend = 0.55f;
			rightElbowBend = 0.55f;
		}

		// Curved arm flare while running + breaststroke base
		float leftArmOutExtra = sprintAmt * effectiveWalk * (0.04f + 0.06f * Math.max(0f, -sinArmL));
		float rightArmOutExtra = sprintAmt * effectiveWalk * (0.04f + 0.06f * Math.max(0f, -sinArmR));

		// Jump / Fall / Creative Hover arm pose
		if (airAmt > 0.01f && swimAmt < 0.5f && flyAmt < 0.5f) {
			float airArmPitchL, airArmPitchR, airOut, airElbow;
			if (state.isCreativeFlying) {
				float floatSway = (float) Math.sin(timeSec * 2.2f) * 0.04f;
				airArmPitchL = 0.10f + floatSway;
				airArmPitchR = 0.10f - floatSway;
				airOut = 0.24f;
				airElbow = 0.35f;
			} else {
				float velNorm = clamp(state.verticalVelocity / 0.42f, -1.0f, 1.0f);
				float fallAmt = clamp(-velNorm, 0f, 1f);
				float windFlutter = (float) Math.sin(timeSec * 10.0f) * 0.05f * fallAmt;
				// Rising: right arm leads up/forward slightly, left balances; Falling: arms spread out for balance
				airArmPitchL = lerp(0.45f, 0.22f + windFlutter, fallAmt);
				airArmPitchR = lerp(0.62f, 0.22f - windFlutter, fallAmt);
				airOut = lerp(0.40f, 0.62f, fallAmt);
				airElbow = lerp(0.62f, 0.42f, fallAmt);
			}
			leftArmPitch = lerp(leftArmPitch, airArmPitchL, airAmt);
			rightArmPitch = lerp(rightArmPitch, airArmPitchR, airAmt);
			leftArmOutExtra = lerp(leftArmOutExtra, airOut, airAmt);
			rightArmOutExtra = lerp(rightArmOutExtra, airOut, airAmt);
			leftElbowBend = lerp(leftElbowBend, airElbow, airAmt);
			rightElbowBend = lerp(rightElbowBend, airElbow, airAmt);
			leftArmYaw = lerp(leftArmYaw, 0f, airAmt);
			rightArmYaw = lerp(rightArmYaw, 0f, airAmt);
		}
		if (waterSwimAmt > 0.01f) {
			float swimPitch = 1.55f + 1.05f * cosS - 0.25f * sinS;
			float swimOut = Math.max(0f, 0.38f + 0.54f * sinS);
			float swimInwardYaw = 0.26f * Math.max(0f, -sinS) + 0.14f * Math.max(0f, cosS);
			float swimElbow = 0.62f - 0.36f * cosS + 0.25f * Math.max(0f, -sinS);

			leftArmPitch = lerp(leftArmPitch, swimPitch, waterSwimAmt);
			rightArmPitch = lerp(rightArmPitch, swimPitch, waterSwimAmt);
			leftArmOutExtra = lerp(leftArmOutExtra, swimOut, waterSwimAmt);
			rightArmOutExtra = lerp(rightArmOutExtra, swimOut, waterSwimAmt);
			leftArmYaw = lerp(leftArmYaw, -swimInwardYaw, waterSwimAmt);
			rightArmYaw = lerp(rightArmYaw, swimInwardYaw, waterSwimAmt);
			leftElbowBend = lerp(leftElbowBend, swimElbow, waterSwimAmt);
			rightElbowBend = lerp(rightElbowBend, swimElbow, waterSwimAmt);
		}
		if (crawlAmt > 0.01f) {
			// Land prone / army crawl: propped on forearms when stationary, alternating reach-and-pull when moving
			float reachL = (float) Math.cos(crawlPhase + Math.PI) * crawlMove;
			float reachR = (float) Math.cos(crawlPhase) * crawlMove;
			float crawlPitchL = 2.05f + reachL * 0.55f;
			float crawlPitchR = 2.05f + reachR * 0.55f;
			float crawlOutL = 0.28f + Math.max(0f, -reachL) * 0.22f;
			float crawlOutR = 0.28f + Math.max(0f, -reachR) * 0.22f;
			float crawlYawL = -(0.22f + Math.max(0f, -reachL) * 0.16f);
			float crawlYawR = 0.22f + Math.max(0f, -reachR) * 0.16f;
			float crawlElbowL = 1.38f - reachL * 0.45f;
			float crawlElbowR = 1.38f - reachR * 0.45f;

			leftArmPitch = lerp(leftArmPitch, crawlPitchL, crawlAmt);
			rightArmPitch = lerp(rightArmPitch, crawlPitchR, crawlAmt);
			leftArmOutExtra = lerp(leftArmOutExtra, crawlOutL, crawlAmt);
			rightArmOutExtra = lerp(rightArmOutExtra, crawlOutR, crawlAmt);
			leftArmYaw = lerp(leftArmYaw, crawlYawL, crawlAmt);
			rightArmYaw = lerp(rightArmYaw, crawlYawR, crawlAmt);
			leftElbowBend = lerp(leftElbowBend, crawlElbowL, crawlAmt);
			rightElbowBend = lerp(rightElbowBend, crawlElbowR, crawlAmt);
		}

		// Elytra glide pose blend
		if (flyAmt > 0.01f) {
			float windFlutter = (float) Math.sin(timeSec * 7.5f) * 0.045f;
			leftArmPitch = lerp(leftArmPitch, -0.58f + windFlutter, flyAmt);
			rightArmPitch = lerp(rightArmPitch, -0.58f - windFlutter, flyAmt);
			leftArmOutExtra = lerp(leftArmOutExtra, 0.52f, flyAmt);
			rightArmOutExtra = lerp(rightArmOutExtra, 0.52f, flyAmt);
			leftElbowBend = lerp(leftElbowBend, 0.12f, flyAmt);
			rightElbowBend = lerp(rightElbowBend, 0.12f, flyAmt);
			leftArmYaw = lerp(leftArmYaw, 0f, flyAmt);
			rightArmYaw = lerp(rightArmYaw, 0f, flyAmt);
		}

		// Item / Gun (TaCZ) / Bow / Crossbow / Shield / Block poses
		// Note: around axisUp (+Y), POSITIVE yaw rotates forward toward character's LEFT, NEGATIVE toward RIGHT
		if (state.holdingGun || state.rightArmPose == VrmPoseState.ArmPose.GUN_HOLD || state.leftArmPose == VrmPoseState.ArmPose.GUN_HOLD) {
			boolean rightMain = state.rightArmPose == VrmPoseState.ArmPose.GUN_HOLD || state.mainHandRight;
			float aimT = clamp(state.gunAimProgress, 0f, 1f);
			float gunSprint = Math.max(clamp(state.gunSprintTime, 0f, 1f), sprintAmt * effectiveWalk) * (1f - aimT) * (1f - crawlAmt);
			float recoilPitch = clamp(state.gunRecoil, 0f, 1f) * 0.09f;
			float gunBob = (float) Math.sin(phase * 2.0f) * 0.025f * effectiveWalk * (1f - aimT * 0.7f);
			float aimYaw = -clampedYaw - totalUpperBodyYaw * 0.65f;
			// When prone, torso is pitched -90 deg horizontally, so arms must pitch forward by ~+1.32 rad
			float pronePitchShift = crawlAmt * 1.32f;

			float mainPitch;
			float mainYaw;
			float mainElbow;
			float mainOut;
			float suppPitch;
			float suppYaw;
			float suppElbow;
			float suppOut;

			if (state.gunIsPistol) {
				float hipPitch = 1.18f - clampedPitch * 0.55f + gunBob;
				float adsPitch = 1.52f - clampedPitch + recoilPitch;
				mainPitch = lerp(hipPitch, adsPitch, aimT) + pronePitchShift;
				mainYaw = aimYaw + lerp(0.24f, 0.16f, aimT);
				mainElbow = lerp(0.36f, 0.16f, aimT);
				mainOut = lerp(-0.18f, -0.24f, aimT);

				suppPitch = lerp(hipPitch, adsPitch, aimT) + pronePitchShift;
				suppYaw = aimYaw - lerp(0.30f, 0.24f, aimT);
				suppElbow = lerp(0.38f, 0.20f, aimT);
				suppOut = lerp(-0.18f, -0.22f, aimT);
			} else {
				// Two-handed rifle / SMG / shotgun / sniper pose matching TaCZ 3rd-person posture
				float hipPitch = 1.18f - clampedPitch * 0.55f + gunBob;
				float adsPitch = 1.52f - clampedPitch + recoilPitch;
				mainPitch = lerp(hipPitch, adsPitch, aimT) + pronePitchShift;
				mainYaw = aimYaw + lerp(0.42f, 0.16f, aimT);
				mainElbow = lerp(0.55f, 0.24f, aimT);
				mainOut = lerp(-0.18f, -0.24f, aimT);

				suppPitch = lerp(1.26f - clampedPitch * 0.55f + gunBob, adsPitch + 0.04f, aimT) + pronePitchShift;
				suppYaw = aimYaw - lerp(0.58f, 0.50f, aimT);
				suppElbow = lerp(0.45f, 0.36f, aimT);
				suppOut = lerp(-0.20f, -0.22f, aimT);

				if (gunSprint > 0.01f && !state.gunReloading) {
					float sprintBob = (float) Math.cos(phase) * 0.06f * effectiveWalk;
					mainPitch = lerp(mainPitch, 0.96f + sprintBob, gunSprint);
					mainYaw = lerp(mainYaw, 0.64f, gunSprint);
					mainElbow = lerp(mainElbow, 0.82f, gunSprint);

					suppPitch = lerp(suppPitch, 1.14f - sprintBob, gunSprint);
					suppYaw = lerp(suppYaw, -0.68f, gunSprint);
					suppElbow = lerp(suppElbow, 0.78f, gunSprint);
				}
			}

			if (state.gunReloading) {
				float reloadWave = 0.5f - 0.5f * (float) Math.cos(timeSec * 4.5f);
				mainPitch = 1.12f - clampedPitch * 0.35f + pronePitchShift;
				mainYaw = aimYaw + 0.48f;
				mainElbow = 0.65f;
				// Support hand dips toward waist/mag pouch and returns to receiver
				suppPitch = lerp(1.20f, 0.58f, reloadWave) + pronePitchShift * 0.7f;
				suppYaw = aimYaw - lerp(0.55f, 0.18f, reloadWave);
				suppElbow = lerp(0.55f, 1.15f, reloadWave);
			}

			if (rightMain) {
				rightArmPitch = mainPitch;
				rightArmYaw = mainYaw;
				rightElbowBend = mainElbow;
				rightArmOutExtra = mainOut;

				leftArmPitch = suppPitch;
				leftArmYaw = suppYaw;
				leftElbowBend = suppElbow;
				leftArmOutExtra = suppOut;
			} else {
				leftArmPitch = mainPitch;
				leftArmYaw = -mainYaw;
				leftElbowBend = mainElbow;
				leftArmOutExtra = mainOut;

				rightArmPitch = suppPitch;
				rightArmYaw = -suppYaw;
				rightElbowBend = suppElbow;
				rightArmOutExtra = suppOut;
			}
		} else if (state.rightArmPose == VrmPoseState.ArmPose.BOW || state.leftArmPose == VrmPoseState.ArmPose.BOW) {
			boolean bowInRight = (state.rightArmPose == VrmPoseState.ArmPose.BOW);
			float rawPull = clamp(state.ticksUsingItem / 20.0f, 0f, 1f);
			float drawT = 1f - (1f - rawPull) * (1f - rawPull);
			float fullDrawQuiver = rawPull >= 0.95f ? (float) Math.sin(timeSec * 36.0f) * 0.015f : 0f;
			float aimPitch = 1.54f - clampedPitch + fullDrawQuiver;
			float aimYaw = -clampedYaw - totalUpperBodyYaw; // cancel sideways stance twist so bow aims dead ahead

			if (bowInRight) {
				// Right arm points straight forward at cursor; left arm draws bowstring back to cheek
				rightArmPitch = aimPitch;
				rightArmYaw = aimYaw + 0.04f;
				rightElbowBend = 0.10f;
				rightArmOutExtra = -0.26f; // drop horizontal splay so arm aligns straight ahead

				leftArmPitch = lerp(aimPitch * 0.9f, -clampedPitch * 0.35f, drawT);
				leftArmYaw = aimYaw + lerp(-0.42f, 0.52f, drawT);
				leftElbowBend = lerp(0.35f, 2.22f, drawT);
				leftArmOutExtra = lerp(0.0f, 1.12f, drawT);
			} else {
				// Left arm points straight forward at cursor; right arm draws bowstring back to cheek
				leftArmPitch = aimPitch;
				leftArmYaw = aimYaw - 0.04f;
				leftElbowBend = 0.10f;
				leftArmOutExtra = -0.26f;

				rightArmPitch = lerp(aimPitch * 0.9f, -clampedPitch * 0.35f, drawT);
				rightArmYaw = aimYaw + lerp(0.42f, -0.52f, drawT);
				rightElbowBend = lerp(0.35f, 2.22f, drawT);
				rightArmOutExtra = lerp(0.0f, 1.12f, drawT);
			}
		} else if (state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_CHARGE || state.leftArmPose == VrmPoseState.ArmPose.CROSSBOW_CHARGE) {
			boolean rightMain = (state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_CHARGE);
			float maxDur = Math.max(1.0f, state.maxCrossbowChargeDuration);
			float chargeT = clamp(state.ticksUsingItem / maxDur, 0f, 1f);
			if (rightMain) {
				// Crossbow held pointing toward character's front-left-down (+yaw = left, pitch 0.85 = down-forward)
				rightArmPitch = 0.85f;
				rightArmYaw = 0.52f;
				rightElbowBend = 0.35f;
				rightArmOutExtra = -0.24f;

				// Left hand starts at front-left-down end of crossbow, slides up-right along barrel to top latch
				leftArmPitch = lerp(0.65f, 1.32f, chargeT);
				leftArmYaw = lerp(0.18f, -0.52f, chargeT);
				leftElbowBend = lerp(0.45f, 1.45f, chargeT);
				leftArmOutExtra = -0.18f;
			} else {
				// Mirror for off-hand crossbow
				leftArmPitch = 0.85f;
				leftArmYaw = -0.52f;
				leftElbowBend = 0.35f;
				leftArmOutExtra = -0.24f;

				rightArmPitch = lerp(0.65f, 1.32f, chargeT);
				rightArmYaw = lerp(-0.18f, 0.52f, chargeT);
				rightElbowBend = lerp(0.45f, 1.45f, chargeT);
				rightArmOutExtra = -0.18f;
			}
		} else if (state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_HOLD || state.leftArmPose == VrmPoseState.ArmPose.CROSSBOW_HOLD) {
			boolean rightMain = (state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_HOLD);
			float aimPitch = 1.50f - clampedPitch;
			float aimYaw = -clampedYaw;
			if (rightMain) {
				// Both hands aim loaded crossbow straight forward at cursor
				rightArmPitch = aimPitch;
				rightArmYaw = aimYaw + 0.14f;
				rightElbowBend = 0.22f;
				rightArmOutExtra = -0.24f;

				leftArmPitch = aimPitch;
				leftArmYaw = aimYaw - 0.42f;
				leftElbowBend = 0.35f;
				leftArmOutExtra = -0.20f;
			} else {
				leftArmPitch = aimPitch;
				leftArmYaw = aimYaw - 0.14f;
				leftElbowBend = 0.22f;
				leftArmOutExtra = -0.24f;

				rightArmPitch = aimPitch;
				rightArmYaw = aimYaw + 0.42f;
				rightElbowBend = 0.35f;
				rightArmOutExtra = -0.20f;
			}
		} else {
			if (state.rightArmPose == VrmPoseState.ArmPose.ITEM) {
				rightArmPitch = rightArmPitch * 0.5f + 0.30f;
				rightElbowBend = Math.max(rightElbowBend, 0.38f);
			} else if (state.rightArmPose == VrmPoseState.ArmPose.BLOCK) {
				rightArmPitch = 0.75f;
				rightArmYaw = 0.35f;
				rightElbowBend = 0.65f;
			} else if (state.rightArmPose == VrmPoseState.ArmPose.SPEAR) {
				rightArmPitch = 2.6f;
			} else if (state.rightArmPose == VrmPoseState.ArmPose.SPYGLASS) {
				rightArmPitch = 1.75f - clampedPitch;
				rightArmYaw = -clampedYaw + 0.25f;
				rightElbowBend = 0.85f;
			}

			if (state.leftArmPose == VrmPoseState.ArmPose.ITEM) {
				leftArmPitch = leftArmPitch * 0.5f + 0.30f;
				leftElbowBend = Math.max(leftElbowBend, 0.38f);
			} else if (state.leftArmPose == VrmPoseState.ArmPose.BLOCK) {
				leftArmPitch = 0.75f;
				leftArmYaw = -0.35f;
				leftElbowBend = 0.65f;
			} else if (state.leftArmPose == VrmPoseState.ArmPose.SPEAR) {
				leftArmPitch = 2.6f;
			} else if (state.leftArmPose == VrmPoseState.ArmPose.SPYGLASS) {
				leftArmPitch = 1.75f - clampedPitch;
				leftArmYaw = -clampedYaw - 0.25f;
				leftElbowBend = 0.85f;
			}
		}

		// Attack / mining / block-place swing: smooth blend (not additive over run!) with natural downward diagonal arc
		if (state.attackProgress > 0f) {
			float p = clamp(state.attackProgress, 0f, 1f);
			float envelope = (float) Math.sin(p * Math.PI);
			// Quick raise up to p=0.3, then smooth slash down-and-inward from p=0.3..0.85, then settle
			float slashPhase = clamp((p - 0.15f) / 0.70f, 0f, 1f);
			float smoothSlash = slashPhase * slashPhase * (3f - 2f * slashPhase);
			float swingPitch = lerp(1.55f, 0.35f, smoothSlash) - clampedPitch * 0.55f;
			float swingYawInward = lerp(-0.22f, 0.48f, smoothSlash) - clampedYaw * 0.4f;
			float swingElbow = lerp(0.75f, 0.32f, smoothSlash);

			if (state.attackMainHand == state.mainHandRight) {
				rightArmPitch = lerp(rightArmPitch, swingPitch, envelope);
				rightArmYaw = lerp(rightArmYaw, swingYawInward, envelope);
				rightElbowBend = lerp(rightElbowBend, swingElbow, envelope);
				rightArmOutExtra = lerp(rightArmOutExtra, 0.08f * (1f - smoothSlash), envelope);
			} else {
				leftArmPitch = lerp(leftArmPitch, swingPitch, envelope);
				leftArmYaw = lerp(leftArmYaw, -swingYawInward, envelope);
				leftElbowBend = lerp(leftElbowBend, swingElbow, envelope);
				leftArmOutExtra = lerp(leftArmOutExtra, 0.08f * (1f - smoothSlash), envelope);
			}
		}

		float baseArmRelax = ARM_RELAX_ANGLE_RAD - (float) Math.sin(timeSec * 1.8f) * 0.02f;
		float leftRelaxAngle = clamp(baseArmRelax - leftArmOutExtra, 0.12f, 1.57f);
		float rightRelaxAngle = clamp(baseArmRelax - rightArmOutExtra, 0.12f, 1.57f);
		float leftRelaxZ = isVrm1 ? -leftRelaxAngle : leftRelaxAngle;
		float rightRelaxZ = isVrm1 ? rightRelaxAngle : -rightRelaxAngle;

		// Subtle clavicle/shoulder motion so shoulders never pinch or pop unnaturally during attack/run
		applyWorldDelta(instance, HumanoidBone.LEFT_SHOULDER, new Quaternionf()
				.rotateAxis(leftArmSwing * 0.06f, axisRight)
				.rotateAxis(isVrm1 ? -0.04f : 0.04f, worldZ));
		applyWorldDelta(instance, HumanoidBone.RIGHT_SHOULDER, new Quaternionf()
				.rotateAxis(rightArmSwing * 0.06f, axisRight)
				.rotateAxis(isVrm1 ? 0.04f : -0.04f, worldZ));

		// Apply world yaw outermost so aiming left/right works cleanly at horizontal arm pitch
		Quaternionf leftArmDelta = new Quaternionf()
				.rotateAxis(leftArmYaw, axisUp)
				.rotateAxis(leftArmPitch, axisRight)
				.rotateAxis(leftRelaxZ, worldZ);
		applyWorldDelta(instance, HumanoidBone.LEFT_UPPER_ARM, leftArmDelta);

		Quaternionf rightArmDelta = new Quaternionf()
				.rotateAxis(rightArmYaw, axisUp)
				.rotateAxis(rightArmPitch, axisRight)
				.rotateAxis(rightRelaxZ, worldZ);
		applyWorldDelta(instance, HumanoidBone.RIGHT_UPPER_ARM, rightArmDelta);

		// True anatomical elbow flexion around axisUp in T-pose rest space (- for left, + for right)
		applyWorldDelta(instance, HumanoidBone.LEFT_LOWER_ARM, new Quaternionf().rotateAxis(-leftElbowBend, axisUp));
		applyWorldDelta(instance, HumanoidBone.RIGHT_LOWER_ARM, new Quaternionf().rotateAxis(rightElbowBend, axisUp));

		// Subtle inward hand relaxation & gentle finger curl
		float leftHandCurlZ = isVrm1 ? -0.08f : 0.08f;
		float rightHandCurlZ = isVrm1 ? 0.08f : -0.08f;
		applyWorldDelta(instance, HumanoidBone.LEFT_HAND, new Quaternionf().rotateAxis(leftHandCurlZ, worldZ));
		applyWorldDelta(instance, HumanoidBone.RIGHT_HAND, new Quaternionf().rotateAxis(rightHandCurlZ, worldZ));

		applyFingerCurl(instance, isVrm1, axisUp, worldZ);

		instance.updateWorldMatrices();

		if (springBoneEnabled && !model.springBoneData.chains.isEmpty()) {
			SpringBoneSolver.solve(instance, state);
		}

		instance.updateSkinMatrices();
		updateExpressions(instance, state);
	}

	public static void applyFingerCurl(VrmSkeletonInstance instance, boolean isVrm1, Vector3f axisUp, Vector3f worldZ) {
		// Natural relaxed semi-open hand (graduated curl across phalanges from index -> pinky, not a closed fist)
		float leftSign = isVrm1 ? -1f : 1f;
		float rightSign = isVrm1 ? 1f : -1f;

		applySingleFinger(instance, leftSign, 0.30f, 0.38f, 0.22f, worldZ,
				HumanoidBone.LEFT_INDEX_PROXIMAL, HumanoidBone.LEFT_INDEX_INTERMEDIATE, HumanoidBone.LEFT_INDEX_DISTAL);
		applySingleFinger(instance, leftSign, 0.38f, 0.46f, 0.28f, worldZ,
				HumanoidBone.LEFT_MIDDLE_PROXIMAL, HumanoidBone.LEFT_MIDDLE_INTERMEDIATE, HumanoidBone.LEFT_MIDDLE_DISTAL);
		applySingleFinger(instance, leftSign, 0.46f, 0.54f, 0.32f, worldZ,
				HumanoidBone.LEFT_RING_PROXIMAL, HumanoidBone.LEFT_RING_INTERMEDIATE, HumanoidBone.LEFT_RING_DISTAL);
		applySingleFinger(instance, leftSign, 0.54f, 0.62f, 0.36f, worldZ,
				HumanoidBone.LEFT_LITTLE_PROXIMAL, HumanoidBone.LEFT_LITTLE_INTERMEDIATE, HumanoidBone.LEFT_LITTLE_DISTAL);

		applySingleFinger(instance, rightSign, 0.30f, 0.38f, 0.22f, worldZ,
				HumanoidBone.RIGHT_INDEX_PROXIMAL, HumanoidBone.RIGHT_INDEX_INTERMEDIATE, HumanoidBone.RIGHT_INDEX_DISTAL);
		applySingleFinger(instance, rightSign, 0.38f, 0.46f, 0.28f, worldZ,
				HumanoidBone.RIGHT_MIDDLE_PROXIMAL, HumanoidBone.RIGHT_MIDDLE_INTERMEDIATE, HumanoidBone.RIGHT_MIDDLE_DISTAL);
		applySingleFinger(instance, rightSign, 0.46f, 0.54f, 0.32f, worldZ,
				HumanoidBone.RIGHT_RING_PROXIMAL, HumanoidBone.RIGHT_RING_INTERMEDIATE, HumanoidBone.RIGHT_RING_DISTAL);
		applySingleFinger(instance, rightSign, 0.54f, 0.62f, 0.36f, worldZ,
				HumanoidBone.RIGHT_LITTLE_PROXIMAL, HumanoidBone.RIGHT_LITTLE_INTERMEDIATE, HumanoidBone.RIGHT_LITTLE_DISTAL);

		// Gentle thumb tuck inward toward palm (+Y rot moves -Z toward -X on left arm, -Y rot moves -Z toward +X on right arm)
		applyWorldDelta(instance, HumanoidBone.LEFT_THUMB_METACARPAL,
				new Quaternionf().rotateAxis(leftSign * 0.24f, axisUp).rotateAxis(leftSign * 0.18f, worldZ));
		applyWorldDelta(instance, HumanoidBone.LEFT_THUMB_PROXIMAL,
				new Quaternionf().rotateAxis(leftSign * 0.22f, axisUp).rotateAxis(leftSign * 0.14f, worldZ));
		applyWorldDelta(instance, HumanoidBone.LEFT_THUMB_DISTAL,
				new Quaternionf().rotateAxis(leftSign * 0.24f, axisUp));

		applyWorldDelta(instance, HumanoidBone.RIGHT_THUMB_METACARPAL,
				new Quaternionf().rotateAxis(rightSign * 0.24f, axisUp).rotateAxis(rightSign * 0.18f, worldZ));
		applyWorldDelta(instance, HumanoidBone.RIGHT_THUMB_PROXIMAL,
				new Quaternionf().rotateAxis(rightSign * 0.22f, axisUp).rotateAxis(rightSign * 0.14f, worldZ));
		applyWorldDelta(instance, HumanoidBone.RIGHT_THUMB_DISTAL,
				new Quaternionf().rotateAxis(rightSign * 0.24f, axisUp));
	}

	private static void applySingleFinger(
			VrmSkeletonInstance instance,
			float sign,
			float prox,
			float inter,
			float dist,
			Vector3f worldZ,
			HumanoidBone bProx,
			HumanoidBone bInter,
			HumanoidBone bDist
	) {
		applyWorldDelta(instance, bProx, new Quaternionf().rotateAxis(sign * prox, worldZ));
		applyWorldDelta(instance, bInter, new Quaternionf().rotateAxis(sign * inter, worldZ));
		applyWorldDelta(instance, bDist, new Quaternionf().rotateAxis(sign * dist, worldZ));
	}

	/**
	 * Retargets an external animation mod pose (e.g. Epic Fight or playerAnimator) onto the VRM humanoid skeleton
	 * while preserving finger curl, first-person head hiding, SpringBone physics, and facial expressions.
	 */
	public static void solveExternalPose(
			VrmSkeletonInstance instance,
			VrmPoseState state,
			ExternalPoseData ext,
			boolean springBoneEnabled
	) {
		instance.resetToRestPose();
		boolean isVrm1 = instance.model.version == VrmVersion.VRM_1_0;
		float dt = clamp(state.deltaSeconds, 0.001f, 0.05f);

		HumanoidBone[] order = {
				HumanoidBone.HIPS,
				HumanoidBone.SPINE,
				HumanoidBone.CHEST,
				HumanoidBone.UPPER_CHEST,
				HumanoidBone.NECK,
				HumanoidBone.HEAD,
				HumanoidBone.LEFT_SHOULDER,
				HumanoidBone.LEFT_UPPER_ARM,
				HumanoidBone.LEFT_LOWER_ARM,
				HumanoidBone.LEFT_HAND,
				HumanoidBone.RIGHT_SHOULDER,
				HumanoidBone.RIGHT_UPPER_ARM,
				HumanoidBone.RIGHT_LOWER_ARM,
				HumanoidBone.RIGHT_HAND,
				HumanoidBone.LEFT_UPPER_LEG,
				HumanoidBone.LEFT_LOWER_LEG,
				HumanoidBone.RIGHT_UPPER_LEG,
				HumanoidBone.RIGHT_LOWER_LEG
		};

		Quaternionf chestEfDelta = ext.worldDeltaRotations.get(HumanoidBone.CHEST);
		if (chestEfDelta == null) {
			chestEfDelta = ext.worldDeltaRotations.get(HumanoidBone.SPINE);
		}
		for (HumanoidBone bone : order) {
			Quaternionf efDelta = ext.worldDeltaRotations.get(bone);
			if (efDelta == null) {
				continue;
			}
			// Dampen Epic Fight's wide Steve shoulder rotation on narrow anime clavicles to prevent arms crossing/pinching
			if ((bone == HumanoidBone.LEFT_SHOULDER || bone == HumanoidBone.RIGHT_SHOULDER) && chestEfDelta != null) {
				efDelta = new Quaternionf(chestEfDelta).slerp(efDelta, 0.35f).normalize();
			}
			Quaternionf vrmWorldDelta = isVrm1
					? new Quaternionf(-efDelta.x, efDelta.y, -efDelta.z, efDelta.w).normalize()
					: new Quaternionf(efDelta).normalize();

			if (ext.armsRestPoseDown && isArmBone(bone)) {
				boolean isRight = (bone == HumanoidBone.RIGHT_UPPER_ARM
						|| bone == HumanoidBone.RIGHT_LOWER_ARM
						|| bone == HumanoidBone.RIGHT_HAND);
				float armDownZ = (isRight ^ isVrm1) ? -(float) (Math.PI / 2.0) : (float) (Math.PI / 2.0);
				vrmWorldDelta.mul(new Quaternionf().rotateZ(armDownZ)).normalize();
			}
			setWorldDeltaTarget(instance, bone, vrmWorldDelta);
		}

		int hipsIdx = instance.model.getHumanoidNode(HumanoidBone.HIPS);
		if (hipsIdx >= 0 && ext.rootTranslation.lengthSquared() > 1e-8f) {
			float heightScale = instance.model.modelHeightMeters / 1.80f;
			Vector3f offset = new Vector3f(
					(isVrm1 ? -ext.rootTranslation.x : ext.rootTranslation.x) * heightScale,
					ext.rootTranslation.y * heightScale,
					(isVrm1 ? -ext.rootTranslation.z : ext.rootTranslation.z) * heightScale
			);
			VrmNodeData hipsNode = instance.model.nodes.get(hipsIdx);
			if (hipsNode.parentIndex >= 0) {
				computeCurrentWorldRotation(instance, hipsNode.parentIndex).conjugate().transform(offset);
			}
			instance.localTranslations[hipsIdx].add(offset);
		}

		// Natural relaxed finger curl so anime hands look lifelike during mod combat animations
		applyFingerCurl(instance, isVrm1, new Vector3f(0f, 1f, 0f), new Vector3f(0f, 0f, 1f));

		if (state.firstPersonHiddenHead) {
			int headIdx = instance.model.getHumanoidNode(HumanoidBone.HEAD);
			if (headIdx >= 0) {
				instance.localScales[headIdx].set(0.0001f, 0.0001f, 0.0001f);
			}
		}

		instance.updateWorldMatrices();

		if (ext.hasEfHandPositions) {
			solveTwoHandedLeftArmIk(instance, ext, isVrm1);
		}

		if (springBoneEnabled && !instance.model.springBoneData.chains.isEmpty()) {
			SpringBoneSolver.solve(instance, state);
		}

		instance.updateSkinMatrices();
		updateExpressions(instance, state);
	}

	private static boolean isArmBone(HumanoidBone bone) {
		return bone == HumanoidBone.LEFT_UPPER_ARM
				|| bone == HumanoidBone.LEFT_LOWER_ARM
				|| bone == HumanoidBone.LEFT_HAND
				|| bone == HumanoidBone.RIGHT_UPPER_ARM
				|| bone == HumanoidBone.RIGHT_LOWER_ARM
				|| bone == HumanoidBone.RIGHT_HAND;
	}

	/**
	 * Epic Fight's Steve rig has 75cm wide shoulders vs ~22cm on VRM anime models.
	 * 1. When hands reach behind the back toward the spine (e.g. clasped-hands floating idles),
	 *    pure FK overshoots past the opposite waist; solve twist-free 2-bone IK to the proportional
	 *    chest-relative back target for each arm.
	 * 2. When both hands grip a two-handed weapon in front of the chest (greatswords, katanas,
	 *    crossbows, spears), solve twist-free 2-bone IK on the left arm so the left hand lands on
	 *    the exact relative grip point on the weapon handle.
	 */
	private static void solveTwoHandedLeftArmIk(VrmSkeletonInstance instance, ExternalPoseData ext, boolean isVrm1) {
		Quaternionf chestEfDelta = ext.worldDeltaRotations.get(HumanoidBone.CHEST);
		if (chestEfDelta == null) {
			chestEfDelta = ext.worldDeltaRotations.get(HumanoidBone.SPINE);
		}
		Quaternionf invChestEf = chestEfDelta != null ? new Quaternionf(chestEfDelta).conjugate() : new Quaternionf();
		Vector3f efRightInChest = invChestEf.transform(new Vector3f(ext.efRightToolPos).sub(ext.efChestPos));
		Vector3f efLeftInChest = invChestEf.transform(new Vector3f(ext.efLeftToolPos).sub(ext.efChestPos));

		// Case 1: Arms reaching behind the back (+Z in Epic Fight chest space) toward the spine centerline
		boolean rightBehindBack = efRightInChest.z > 0.08f && efRightInChest.x < 0.25f;
		boolean leftBehindBack = efLeftInChest.z > 0.08f && efLeftInChest.x > -0.25f;
		if (rightBehindBack || leftBehindBack) {
			if (rightBehindBack) {
				solveBehindBackArmIk(instance, true, efRightInChest, isVrm1);
			}
			if (leftBehindBack) {
				solveBehindBackArmIk(instance, false, efLeftInChest, isVrm1);
			}
			return;
		}

		// Case 2: Two-handed weapon held in front of the chest
		float efDist = ext.efLeftToolPos.distance(ext.efRightToolPos);
		if (efDist >= 0.60f) {
			return;
		}
		int rightHandNode = instance.model.getHumanoidNode(HumanoidBone.RIGHT_HAND);
		int leftHandNode = instance.model.getHumanoidNode(HumanoidBone.LEFT_HAND);
		if (rightHandNode < 0 || leftHandNode < 0) {
			return;
		}

		float t = clamp((0.60f - efDist) / (0.60f - 0.45f), 0.0f, 1.0f);
		float blend = t * t * (3.0f - 2.0f * t);
		if (blend <= 1e-4f) {
			return;
		}

		Vector3f rightGrip = computeIkGripPos(instance, true, rightHandNode);
		float efToVrm = (0.9375f / 1.75f) * Math.max(0.4f, instance.model.modelHeightMeters);
		Vector3f efDiff = new Vector3f(ext.efLeftToolPos).sub(ext.efRightToolPos).mul(efToVrm);
		if (isVrm1) {
			efDiff.x = -efDiff.x;
			efDiff.z = -efDiff.z;
		}
		Vector3f desiredLeftGrip = new Vector3f(rightGrip).add(efDiff);
		Vector3f poleInChest = new Vector3f(isVrm1 ? 0.65f : -0.65f, -0.70f, isVrm1 ? -0.30f : 0.30f);
		solveArmIkToGripTarget(instance, false, desiredLeftGrip, poleInChest, blend, isVrm1);
	}

	private static void solveBehindBackArmIk(
			VrmSkeletonInstance instance,
			boolean isRight,
			Vector3f efInChest,
			boolean isVrm1
	) {
		int chestNode = instance.model.getHumanoidNode(HumanoidBone.CHEST);
		if (chestNode < 0) {
			chestNode = instance.model.getHumanoidNode(HumanoidBone.SPINE);
		}
		int upperNode = instance.model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_UPPER_ARM : HumanoidBone.LEFT_UPPER_ARM);
		if (chestNode < 0 || upperNode < 0) {
			return;
		}

		Vector3f chestPos = instance.worldMatrices[chestNode].getTranslation(new Vector3f());
		Quaternionf chestWorldRot = computeCurrentWorldRotation(instance, chestNode);
		Vector3f shoulderPos = instance.worldMatrices[upperNode].getTranslation(new Vector3f());
		Vector3f shoulderInChest = new Quaternionf(chestWorldRot).conjugate().transform(new Vector3f(shoulderPos).sub(chestPos));
		float vrmShoulderHalfWidth = Math.max(0.08f, Math.abs(shoulderInChest.x));

		float xScale = vrmShoulderHalfWidth / 0.375f;
		float yzScale = (0.9375f / 1.75f) * Math.max(0.4f, instance.model.modelHeightMeters);

		// Smooth blend as hand moves behind back (+Z > 0.08..0.18) and inward toward spine
		float zT = clamp((efInChest.z - 0.08f) / 0.12f, 0.0f, 1.0f);
		float xInward = isRight ? (0.25f - efInChest.x) : (efInChest.x + 0.25f);
		float xT = clamp(xInward / 0.15f, 0.0f, 1.0f);
		float blend = zT * zT * (3.0f - 2.0f * zT) * xT * xT * (3.0f - 2.0f * xT);
		if (blend <= 1e-4f) {
			return;
		}

		float tx = efInChest.x * xScale;
		float ty = efInChest.y * yzScale;
		float tz = Math.max(0.16f, efInChest.z * yzScale);
		if (isVrm1) {
			tx = -tx;
			tz = -tz;
		}
		Vector3f targetWorld = new Vector3f(tx, ty, tz);
		chestWorldRot.transform(targetWorld).add(chestPos);

		float outX = (isRight ^ isVrm1) ? 0.80f : -0.80f;
		Vector3f poleInChest = new Vector3f(outX, -0.45f, isVrm1 ? -0.40f : 0.40f);
		solveArmIkToGripTarget(instance, isRight, targetWorld, poleInChest, blend, isVrm1);
	}

	private static void solveArmIkToGripTarget(
			VrmSkeletonInstance instance,
			boolean isRight,
			Vector3f desiredGripWorld,
			Vector3f poleInChest,
			float blend,
			boolean isVrm1
	) {
		int upperNode = instance.model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_UPPER_ARM : HumanoidBone.LEFT_UPPER_ARM);
		int lowerNode = instance.model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_LOWER_ARM : HumanoidBone.LEFT_LOWER_ARM);
		int handNode = instance.model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_HAND : HumanoidBone.LEFT_HAND);
		if (upperNode < 0 || lowerNode < 0 || handNode < 0) {
			return;
		}

		Vector3f shoulder = instance.worldMatrices[upperNode].getTranslation(new Vector3f());
		Vector3f elbowFk = instance.worldMatrices[lowerNode].getTranslation(new Vector3f());
		Vector3f wristFk = instance.worldMatrices[handNode].getTranslation(new Vector3f());

		float l1 = elbowFk.distance(shoulder);
		float l2 = wristFk.distance(elbowFk);
		if (l1 < 1e-4f || l2 < 1e-4f) {
			return;
		}

		Vector3f gripFk = computeIkGripPos(instance, isRight, handNode);
		Vector3f gripOffset = new Vector3f(gripFk).sub(wristFk);
		Vector3f targetGrip = new Vector3f(gripFk).lerp(desiredGripWorld, blend);
		Vector3f targetWrist = new Vector3f(targetGrip).sub(gripOffset);

		Vector3f toTarget = new Vector3f(targetWrist).sub(shoulder);
		float rawDist = toTarget.length();
		if (rawDist < 1e-4f) {
			return;
		}
		float minDist = Math.abs(l1 - l2) + 0.01f;
		float maxDist = (l1 + l2) * 0.995f;
		float d = clamp(rawDist, minDist, maxDist);
		Vector3f dir = new Vector3f(toTarget).div(rawDist);

		float cosAlpha = clamp((l1 * l1 + d * d - l2 * l2) / (2.0f * l1 * d), -1.0f, 1.0f);
		float sinAlpha = (float) Math.sqrt(Math.max(0.0f, 1.0f - cosAlpha * cosAlpha));

		int chestNode = instance.model.getHumanoidNode(HumanoidBone.CHEST);
		if (chestNode < 0) {
			chestNode = instance.model.getHumanoidNode(HumanoidBone.SPINE);
		}
		Quaternionf chestWorldRot = chestNode >= 0
				? computeCurrentWorldRotation(instance, chestNode)
				: new Quaternionf();
		Vector3f pole = new Vector3f(poleInChest);
		chestWorldRot.transform(pole);
		pole.fma(-pole.dot(dir), dir);
		if (pole.lengthSquared() < 1e-6f) {
			pole.set(0.0f, -1.0f, 0.0f);
			pole.fma(-pole.dot(dir), dir);
		}
		if (pole.lengthSquared() < 1e-6f) {
			return;
		}
		pole.normalize();

		Vector3f elbowNew = new Vector3f(shoulder)
				.fma(l1 * cosAlpha, dir)
				.fma(l1 * sinAlpha, pole);
		Vector3f wristNew = new Vector3f(shoulder).fma(d, dir);

		Vector3f v1New = new Vector3f(elbowNew).sub(shoulder);
		Vector3f v2New = new Vector3f(wristNew).sub(elbowNew);
		if (v1New.lengthSquared() < 1e-8f || v2New.lengthSquared() < 1e-8f) {
			return;
		}
		v1New.normalize();
		v2New.normalize();

		// Anatomical hinge axis: dir x pole for left arm, pole x dir for right arm
		Vector3f yAxis = isRight ? new Vector3f(pole).cross(dir) : new Vector3f(dir).cross(pole);
		if (yAxis.lengthSquared() < 1e-8f) {
			return;
		}
		yAxis.normalize();

		Quaternionf upperDeltaWorld = buildArmWorldDelta(v1New, yAxis, isRight, isVrm1);
		Quaternionf lowerDeltaWorld = buildArmWorldDelta(v2New, yAxis, isRight, isVrm1);

		Quaternionf upperFkWorld = computeCurrentWorldRotation(instance, upperNode);
		Quaternionf handFkWorld = computeCurrentWorldRotation(instance, handNode);
		int upperParent = instance.model.nodes.get(upperNode).parentIndex;
		Quaternionf upperParentWorld = computeCurrentWorldRotation(instance, upperParent);

		Quaternionf upperTargetWorld = new Quaternionf(upperDeltaWorld).mul(instance.restWorldRotations[upperNode]).normalize();
		Quaternionf upperNewWorld = new Quaternionf(upperFkWorld).slerp(upperTargetWorld, blend).normalize();
		instance.localRotations[upperNode].set(new Quaternionf(upperParentWorld).conjugate().mul(upperNewWorld).normalize());

		Quaternionf lowerFkWorldAfterUpper = new Quaternionf(upperNewWorld).mul(instance.localRotations[lowerNode]).normalize();
		Quaternionf lowerTargetWorld = new Quaternionf(lowerDeltaWorld).mul(instance.restWorldRotations[lowerNode]).normalize();
		Quaternionf lowerNewWorld = new Quaternionf(lowerFkWorldAfterUpper).slerp(lowerTargetWorld, blend).normalize();
		instance.localRotations[lowerNode].set(new Quaternionf(upperNewWorld).conjugate().mul(lowerNewWorld).normalize());

		Quaternionf handNeutralWorld = new Quaternionf(lowerDeltaWorld).mul(instance.restWorldRotations[handNode]).normalize();
		Quaternionf handTargetWorld = new Quaternionf(handNeutralWorld).slerp(handFkWorld, 0.35f).normalize();
		Quaternionf handNewWorld = new Quaternionf(handFkWorld).slerp(handTargetWorld, blend).normalize();
		instance.localRotations[handNode].set(new Quaternionf(lowerNewWorld).conjugate().mul(handNewWorld).normalize());
		instance.updateWorldMatrices();
	}

	private static Quaternionf buildArmWorldDelta(Vector3f boneDir, Vector3f yAxis, boolean isRight, boolean isVrm1) {
		boolean positiveX = isRight ^ isVrm1;
		Vector3f xAxis = positiveX ? new Vector3f(boneDir) : new Vector3f(boneDir).negate();
		Vector3f zAxis = new Vector3f(xAxis).cross(yAxis).normalize();
		Vector3f orthoY = new Vector3f(zAxis).cross(xAxis).normalize();
		org.joml.Matrix3f basis = new org.joml.Matrix3f(
				xAxis.x, xAxis.y, xAxis.z,
				orthoY.x, orthoY.y, orthoY.z,
				zAxis.x, zAxis.y, zAxis.z
		);
		return new Quaternionf().setFromNormalized(basis).normalize();
	}

	private static Vector3f computeIkGripPos(VrmSkeletonInstance instance, boolean isRight, int handNode) {
		int interNode = instance.model.getHumanoidNode(
				isRight ? HumanoidBone.RIGHT_MIDDLE_INTERMEDIATE : HumanoidBone.LEFT_MIDDLE_INTERMEDIATE
		);
		if (interNode >= 0) {
			return instance.worldMatrices[interNode].getTranslation(new Vector3f());
		}
		Vector3f wrist = instance.worldMatrices[handNode].getTranslation(new Vector3f());
		int lowerNode = instance.model.getHumanoidNode(
				isRight ? HumanoidBone.RIGHT_LOWER_ARM : HumanoidBone.LEFT_LOWER_ARM
		);
		if (lowerNode >= 0) {
			Vector3f elbow = instance.worldMatrices[lowerNode].getTranslation(new Vector3f());
			Vector3f dir = new Vector3f(wrist).sub(elbow);
			if (dir.lengthSquared() > 1e-6f) {
				return wrist.add(dir.normalize().mul(0.09f));
			}
		}
		return wrist;
	}

	private static void setWorldDeltaTarget(VrmSkeletonInstance instance, HumanoidBone bone, Quaternionf worldDelta) {
		int nodeIdx = instance.model.getHumanoidNode(bone);
		if (nodeIdx < 0) {
			return;
		}
		VrmNodeData node = instance.model.nodes.get(nodeIdx);
		Quaternionf targetWorld = new Quaternionf(worldDelta).mul(instance.restWorldRotations[nodeIdx]).normalize();
		Quaternionf parentCurWorld = computeCurrentWorldRotation(instance, node.parentIndex);
		instance.localRotations[nodeIdx].set(parentCurWorld.conjugate().mul(targetWorld).normalize());
	}

	private static Quaternionf computeCurrentWorldRotation(VrmSkeletonInstance instance, int nodeIdx) {
		if (nodeIdx < 0) {
			return new Quaternionf();
		}
		VrmNodeData node = instance.model.nodes.get(nodeIdx);
		Quaternionf parent = computeCurrentWorldRotation(instance, node.parentIndex);
		return parent.mul(instance.localRotations[nodeIdx]).normalize();
	}

	/**
	 * Applies a world-space delta rotation (in VRM rest-pose space) to the given humanoid bone,
	 * properly conjugated into the bone's local coordinate frame regardless of exporter bone roll.
	 */
	public static void applyWorldDelta(VrmSkeletonInstance instance, HumanoidBone bone, Quaternionf worldDelta) {
		int nodeIdx = instance.model.getHumanoidNode(bone);
		if (nodeIdx < 0) {
			return;
		}
		VrmNodeData node = instance.model.nodes.get(nodeIdx);
		Quaternionf parentRestWorld = node.parentIndex >= 0
				? instance.restWorldRotations[node.parentIndex]
				: new Quaternionf();

		Quaternionf local = new Quaternionf(parentRestWorld).conjugate()
				.mul(worldDelta)
				.mul(parentRestWorld)
				.mul(node.restRotation)
				.normalize();
		instance.localRotations[nodeIdx].set(local);
	}

	private static void updateExpressions(VrmSkeletonInstance instance, VrmPoseState state) {
		instance.expressionWeights.clear();

		String active = instance.manualExpression;
		if (active != null && !active.isBlank() && !"neutral".equalsIgnoreCase(active)) {
			instance.expressionWeights.put(active, 1.0f);
		}

		if (state.hurtTime > 0f && (active == null || "neutral".equalsIgnoreCase(active))) {
			if (instance.model.expressions.containsKey("sad")) {
				instance.expressionWeights.put("sad", Math.min(1f, state.hurtTime / 10f));
			} else if (instance.model.expressions.containsKey("angry")) {
				instance.expressionWeights.put("angry", Math.min(1f, state.hurtTime / 10f));
			}
		}

		if (instance.autoBlinkEnabled) {
			instance.blinkTimer += state.deltaSeconds;
			float blinkWeight = 0f;
			float blinkDuration = 0.16f;
			if (instance.blinkTimer >= instance.nextBlinkInterval) {
				float elapsed = instance.blinkTimer - instance.nextBlinkInterval;
				if (elapsed < blinkDuration) {
					float half = blinkDuration * 0.5f;
					blinkWeight = elapsed < half ? (elapsed / half) : (1f - (elapsed - half) / half);
					blinkWeight = clamp(blinkWeight, 0f, 1f);
				} else {
					instance.blinkTimer = 0f;
					instance.nextBlinkInterval = 2.6f + ((state.ageInTicks * 0.37f) % 2.8f);
				}
			}
			if (blinkWeight > 0.001f) {
				if (instance.model.expressions.containsKey("blink")) {
					instance.expressionWeights.put("blink", blinkWeight);
				} else {
					if (instance.model.expressions.containsKey("blinkLeft")) {
						instance.expressionWeights.put("blinkLeft", blinkWeight);
					}
					if (instance.model.expressions.containsKey("blinkRight")) {
						instance.expressionWeights.put("blinkRight", blinkWeight);
					}
				}
			}
		}
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	private static float clamp(float v, float min, float max) {
		return Math.max(min, Math.min(max, v));
	}
}
