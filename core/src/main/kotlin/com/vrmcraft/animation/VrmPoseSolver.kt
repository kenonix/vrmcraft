package com.vrmcraft.animation

import com.vrmcraft.vrm.HumanoidBone
import com.vrmcraft.vrm.VrmVersion
import org.joml.Matrix3f
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Retargets [VrmPoseState] and [ExternalPoseData] onto a [VrmSkeletonInstance]'s humanoid bones.
 * Supports both VRM 0.x (-Z forward, +X right) and VRM 1.0 (+Z forward, -X right) rest spaces.
 */
object VrmPoseSolver {
	private const val ARM_RELAX_ANGLE_RAD = 1.28f // ~73 deg down from T-pose

	@JvmStatic
	fun solve(instance: VrmSkeletonInstance, state: VrmPoseState, springBoneEnabled: Boolean) {
		instance.resetToRestPose()

		val model = instance.model
		val isVrm1 = model.version == VrmVersion.VRM_1_0

		val axisRight = if (isVrm1) Vector3f(-1f, 0f, 0f) else Vector3f(1f, 0f, 0f)
		val axisUp = Vector3f(0f, 1f, 0f)
		val worldZ = Vector3f(0f, 0f, 1f)

		val dt = clamp(state.deltaSeconds, 0.001f, 0.05f)
		val smoothFactor = 1f - exp(-14.0f * dt)

		val targetWalk = clamp(state.walkSpeed, 0f, 1.25f)
		instance.smoothedWalkSpeed += (targetWalk - instance.smoothedWalkSpeed) * smoothFactor
		val walkAmt = clamp(instance.smoothedWalkSpeed, 0f, 1.0f)

		val targetSprint = if (state.isSprinting && targetWalk > 0.12f && !state.isCrouching) 1.0f else 0.0f
		instance.smoothedSprint += (targetSprint - instance.smoothedSprint) * smoothFactor
		val sprintAmt = clamp(instance.smoothedSprint, 0f, 1.0f)

		val targetCrouch = if (state.isCrouching) 1.0f else 0.0f
		instance.smoothedCrouch += (targetCrouch - instance.smoothedCrouch) * smoothFactor
		val crouchAmt = instance.smoothedCrouch

		val targetSwim = clamp(state.swimAmount, 0f, 1.0f)
		instance.smoothedSwim += (targetSwim - instance.smoothedSwim) * smoothFactor
		val swimAmt = instance.smoothedSwim

		val targetFly = if (state.isFallFlying) clamp(max(0.25f, state.fallFlyingScale), 0f, 1.0f) else 0.0f
		instance.smoothedFly += (targetFly - instance.smoothedFly) * smoothFactor
		val flyAmt = instance.smoothedFly

		val rawAir = !state.onGround && !state.isInWater && !state.isPassenger && !state.isFallFlying && swimAmt < 0.05f
		if (rawAir) {
			instance.airborneTime += dt
		} else {
			instance.airborneTime = 0f
		}
		val targetAir = if (rawAir && (state.verticalVelocity > 0.08f || state.isCreativeFlying || instance.airborneTime > 0.07f)) 1.0f else 0.0f
		val airRate = if (targetAir > instance.smoothedAir) 18.0f else 22.0f
		instance.smoothedAir += (targetAir - instance.smoothedAir) * (1f - exp(-airRate * dt))
		val airAmt = clamp(instance.smoothedAir, 0f, 1.0f)

		val locomotionSuppress = clamp(1.0f - max(swimAmt, flyAmt), 0f, 1f)
		val effectiveWalk = walkAmt * locomotionSuppress * (1.0f - airAmt)
		val waterSwimAmt = if (state.isInWater) swimAmt else 0f
		val crawlAmt = if (state.isInWater) 0f else swimAmt
		val crawlMove = clamp(walkAmt, 0f, 1f)
		val crawlPhase = state.walkPosition * 0.95f

		val phase = state.walkPosition * 0.6662f
		val timeSec = state.ageInTicks / 20.0f
		val swimPhase = state.ageInTicks * 0.22f
		val cosS = cos(swimPhase.toDouble()).toFloat()
		val sinS = sin(swimPhase.toDouble()).toFloat()

		val breath = sin(timeSec * 2.1f) * 0.022f

		val crouchThighPitch = 0.68f
		val crouchKneeBend = -1.25f
		val crouchShinNet = crouchThighPitch + crouchKneeBend
		val exactCrouchLegDrop = instance.thighLength * (1.0f - cos(crouchThighPitch)) +
			instance.shinLength * (1.0f - cos(crouchShinNet))

		// TaCZ tactical kneeling shooting stance (one knee on ground when stationary, smooth crouch-walk when moving)
		val gunCrouchAmt = if (state.holdingGun) crouchAmt * locomotionSuppress * (1.0f - airAmt) else 0f
		val kneelStaticAmt = gunCrouchAmt * (1.0f - clamp(effectiveWalk * 2.2f, 0f, 1f))
		val kneelBackThighPitch = -0.18f
		val exactKneelDrop = instance.shinLength + instance.thighLength * (1.0f - cos(kneelBackThighPitch)) - 0.05f

		val crouchPitch = lerp(crouchAmt * 0.56f * locomotionSuppress, 0.16f, kneelStaticAmt)
		var hipsDrop = lerp(crouchAmt * -exactCrouchLegDrop * locomotionSuppress, -exactKneelDrop, kneelStaticAmt)
		if (state.isPassenger) {
			hipsDrop = -0.14f + state.sitOffsetY
		}
		var hipsBounce = 0f
		var hipsYaw = 0f
		var hipsRoll = 0f
		if (!state.isPassenger && effectiveWalk > 0.005f) {
			val walkBounce = (-cos(phase * 2.0f) * 0.022f - 0.008f) * effectiveWalk
			val runBounce = (sin(phase * 2.0f - 0.4f) * 0.045f - 0.035f) * effectiveWalk
			hipsBounce = lerp(walkBounce, runBounce, sprintAmt)
			hipsYaw = cos(phase) * lerp(0.08f, 0.12f, sprintAmt) * effectiveWalk
			hipsRoll = sin(phase) * lerp(0.03f, 0.035f, sprintAmt) * effectiveWalk
		}

		var bowHipsYaw = 0f
		var bowTorsoYaw = 0f
		if (state.rightArmPose == VrmPoseState.ArmPose.BOW) {
			val rawPull = clamp(state.ticksUsingItem / 20.0f, 0f, 1f)
			val stanceBlend = 0.55f + 0.45f * rawPull
			bowHipsYaw = 0.32f * stanceBlend
			bowTorsoYaw = 0.30f * stanceBlend
		} else if (state.leftArmPose == VrmPoseState.ArmPose.BOW) {
			val rawPull = clamp(state.ticksUsingItem / 20.0f, 0f, 1f)
			val stanceBlend = 0.55f + 0.45f * rawPull
			bowHipsYaw = -0.32f * stanceBlend
			bowTorsoYaw = -0.30f * stanceBlend
		} else if (state.holdingGun && crawlAmt < 0.5f) {
			val gunStance = lerp(0.12f, 0.24f, clamp(state.gunAimProgress, 0f, 1f)) * (1f - crawlAmt)
			val sideSign = if (state.mainHandRight) 1f else -1f
			bowHipsYaw = sideSign * gunStance * 0.45f
			bowTorsoYaw = sideSign * gunStance * 0.55f
		}
		if (crawlAmt > 0.01f && crawlMove > 0.01f) {
			hipsYaw += cos(crawlPhase) * 0.09f * crawlMove * crawlAmt
		}
		hipsYaw += bowHipsYaw

		val hipsIdx = model.getHumanoidNode(HumanoidBone.HIPS)
		if (hipsIdx >= 0) {
			instance.localTranslations[hipsIdx].y += hipsDrop + hipsBounce
		}
		if (abs(hipsYaw) > 1e-4f || abs(hipsRoll) > 1e-4f) {
			val hipsDelta = Quaternionf()
				.rotateAxis(hipsYaw, axisUp)
				.rotateAxis(hipsRoll, worldZ)
			applyWorldDelta(instance, HumanoidBone.HIPS, hipsDelta)
		}

		val breaststrokeChest = (-0.14f - 0.12f * sinS) * waterSwimAmt - 0.10f * crawlAmt
		val locoLean = effectiveWalk * lerp(0.05f, 0.26f, sprintAmt)
		var forwardLean = crouchPitch + locoLean - flyAmt * 0.15f + breaststrokeChest
		if (state.isPassenger) {
			forwardLean = 0.06f
		}
		var attackTorsoTwist = 0f
		if (state.attackProgress > 0f && state.rightArmPose != VrmPoseState.ArmPose.BOW &&
			state.leftArmPose != VrmPoseState.ArmPose.BOW && !state.holdingGun
		) {
			val ap = clamp(state.attackProgress, 0f, 1f)
			val twist = sin((ap - 0.22f) * PI).toFloat()
			val attackRight = (state.attackMainHand == state.mainHandRight)
			attackTorsoTwist = (if (attackRight) 0.14f else -0.14f) * twist
			forwardLean += 0.08f * sin(ap * PI).toFloat()
		}
		val chestCounterYaw = -(hipsYaw - bowHipsYaw) * 0.90f + bowTorsoYaw + attackTorsoTwist
		val totalUpperBodyYaw = hipsYaw + chestCounterYaw
		val chestRoll = -hipsRoll * 0.55f + sin(timeSec * 2.4f) * 0.05f * flyAmt

		val hasChest = model.getHumanoidNode(HumanoidBone.CHEST) >= 0
		if (hasChest) {
			applyWorldDelta(
				instance, HumanoidBone.SPINE,
				Quaternionf()
					.rotateAxis(-forwardLean * 0.55f - breath * 0.35f, axisRight)
					.rotateAxis(chestCounterYaw * 0.45f, axisUp)
					.rotateAxis(chestRoll * 0.4f, worldZ)
			)
			applyWorldDelta(
				instance, HumanoidBone.CHEST,
				Quaternionf()
					.rotateAxis(-forwardLean * 0.45f - breath * 0.55f, axisRight)
					.rotateAxis(chestCounterYaw * 0.55f, axisUp)
					.rotateAxis(chestRoll * 0.6f, worldZ)
			)
		} else {
			applyWorldDelta(
				instance, HumanoidBone.SPINE,
				Quaternionf()
					.rotateAxis(-forwardLean - breath * 0.8f, axisRight)
					.rotateAxis(chestCounterYaw, axisUp)
					.rotateAxis(chestRoll, worldZ)
			)
		}

		val clampedPitch = clamp(state.headPitchRad, -1.2f, 1.2f)
		val clampedYaw = clamp(state.headYawRad, -1.35f, 1.35f)
		val headWalkBob = cos(phase * 2.0f) * 0.022f * effectiveWalk
		val horizontalLookUp = waterSwimAmt * (0.82f + 0.12f * max(0f, sinS)) + crawlAmt * 0.92f + flyAmt * 0.85f
		val headPitchRot = -clampedPitch + forwardLean + headWalkBob + horizontalLookUp
		val headYawRot = -clampedYaw - totalUpperBodyYaw * 0.85f

		if (model.getHumanoidNode(HumanoidBone.NECK) >= 0) {
			applyWorldDelta(
				instance, HumanoidBone.NECK,
				Quaternionf().rotateAxis(headYawRot * 0.32f, axisUp).rotateAxis(headPitchRot * 0.32f, axisRight)
			)
			applyWorldDelta(
				instance, HumanoidBone.HEAD,
				Quaternionf().rotateAxis(headYawRot * 0.68f, axisUp).rotateAxis(headPitchRot * 0.68f, axisRight)
			)
		} else {
			applyWorldDelta(
				instance, HumanoidBone.HEAD,
				Quaternionf().rotateAxis(headYawRot, axisUp).rotateAxis(headPitchRot, axisRight)
			)
		}

		if (state.firstPersonHiddenHead) {
			val headIdx = model.getHumanoidNode(HumanoidBone.HEAD)
			if (headIdx >= 0) {
				instance.localScales[headIdx].set(0f, 0f, 0f)
			}
		}

		// Legs
		val leftLegPitch: Float
		val rightLegPitch: Float
		var leftLegRoll = 0f
		var rightLegRoll = 0f
		val leftKneeBend: Float
		val rightKneeBend: Float
		val leftAnklePitch: Float
		val rightAnklePitch: Float

		if (state.isPassenger) {
			val legOutSign = if (isVrm1) 1f else -1f
			leftLegPitch = 1.56f
			rightLegPitch = 1.56f
			leftLegRoll = legOutSign * 0.08f
			rightLegRoll = -legOutSign * 0.08f
			leftKneeBend = -1.05f
			rightKneeBend = -1.05f
			leftAnklePitch = -0.22f
			rightAnklePitch = -0.22f
		} else {
			val phaseL = phase + PI.toFloat()
			val phaseR = phase
			val rawL = cos(phaseL)
			val rawR = cos(phaseR)
			val swingLiftL = max(0f, -sin(phaseL))
			val swingLiftR = max(0f, -sin(phaseR))

			val walkLegL = (if (rawL > 0) rawL * 0.56f else rawL * 0.44f) * effectiveWalk + crouchAmt * crouchThighPitch * locomotionSuppress
			val walkLegR = (if (rawR > 0) rawR * 0.56f else rawR * 0.44f) * effectiveWalk + crouchAmt * crouchThighPitch * locomotionSuppress
			val walkKneeL = -((swingLiftL * 0.72f + max(0f, rawL) * 0.16f) * effectiveWalk + crouchAmt * (-crouchKneeBend) * locomotionSuppress + 0.04f)
			val walkKneeR = -((swingLiftR * 0.72f + max(0f, rawR) * 0.16f) * effectiveWalk + crouchAmt * (-crouchKneeBend) * locomotionSuppress + 0.04f)
			val walkAnkleL = ((-rawL * 0.22f) + swingLiftL * 0.18f) * effectiveWalk + crouchAmt * (-crouchShinNet) * locomotionSuppress
			val walkAnkleR = ((-rawR * 0.22f) + swingLiftR * 0.18f) * effectiveWalk + crouchAmt * (-crouchShinNet) * locomotionSuppress

			val runStrideL = cos(phaseL) + 0.14f * sin(phaseL * 2.0f)
			val runStrideR = cos(phaseR) + 0.14f * sin(phaseR * 2.0f)
			val runLegL = (if (runStrideL > 0) runStrideL * 0.80f else runStrideL * 0.62f) * effectiveWalk + 0.10f * effectiveWalk
			val runLegR = (if (runStrideR > 0) runStrideR * 0.80f else runStrideR * 0.62f) * effectiveWalk + 0.10f * effectiveWalk
			val heelKickL = 0.5f - 0.5f * sin(phaseL - 0.28f)
			val heelKickR = 0.5f - 0.5f * sin(phaseR - 0.28f)
			val runKneeL = -((heelKickL * 1.28f + max(0f, runStrideL) * 0.16f + 0.10f) * effectiveWalk + 0.08f)
			val runKneeR = -((heelKickR * 1.28f + max(0f, runStrideR) * 0.16f + 0.10f) * effectiveWalk + 0.08f)
			val runAnkleL = ((-runStrideL * 0.30f) + heelKickL * 0.24f) * effectiveWalk
			val runAnkleR = ((-runStrideR * 0.30f) + heelKickR * 0.24f) * effectiveWalk
			val runOutSign = if (isVrm1) 1f else -1f
			leftLegRoll = runOutSign * (0.035f * effectiveWalk * sprintAmt)
			rightLegRoll = -runOutSign * (0.035f * effectiveWalk * sprintAmt)

			var groundLegL = lerp(walkLegL, runLegL, sprintAmt)
			var groundLegR = lerp(walkLegR, runLegR, sprintAmt)
			var groundKneeL = lerp(walkKneeL, runKneeL, sprintAmt)
			var groundKneeR = lerp(walkKneeR, runKneeR, sprintAmt)
			var groundAnkleL = lerp(walkAnkleL, runAnkleL, sprintAmt)
			var groundAnkleR = lerp(walkAnkleR, runAnkleR, sprintAmt)

			// Tactical one-knee-down kneeling stance when stationary while crouched with a TaCZ gun
			if (kneelStaticAmt > 0.005f) {
				val frontThigh = 1.50f
				val frontKnee = -1.52f
				val frontAnkle = 0.05f
				val backThigh = kneelBackThighPitch
				val backKnee = -1.38f
				val backAnkle = 0.85f
				val kneeOutSign = if (isVrm1) 1f else -1f

				if (state.mainHandRight) {
					// Right-handed shooter: left foot forward, right knee resting on ground
					groundLegL = lerp(groundLegL, frontThigh, kneelStaticAmt)
					groundKneeL = lerp(groundKneeL, frontKnee, kneelStaticAmt)
					groundAnkleL = lerp(groundAnkleL, frontAnkle, kneelStaticAmt)
					leftLegRoll = lerp(leftLegRoll, kneeOutSign * 0.14f, kneelStaticAmt)

					groundLegR = lerp(groundLegR, backThigh, kneelStaticAmt)
					groundKneeR = lerp(groundKneeR, backKnee, kneelStaticAmt)
					groundAnkleR = lerp(groundAnkleR, backAnkle, kneelStaticAmt)
					rightLegRoll = lerp(rightLegRoll, -kneeOutSign * 0.08f, kneelStaticAmt)
				} else {
					// Left-handed shooter: right foot forward, left knee resting on ground
					groundLegR = lerp(groundLegR, frontThigh, kneelStaticAmt)
					groundKneeR = lerp(groundKneeR, frontKnee, kneelStaticAmt)
					groundAnkleR = lerp(groundAnkleR, frontAnkle, kneelStaticAmt)
					rightLegRoll = lerp(rightLegRoll, -kneeOutSign * 0.14f, kneelStaticAmt)

					groundLegL = lerp(groundLegL, backThigh, kneelStaticAmt)
					groundKneeL = lerp(groundKneeL, backKnee, kneelStaticAmt)
					groundAnkleL = lerp(groundAnkleL, backAnkle, kneelStaticAmt)
					leftLegRoll = lerp(leftLegRoll, kneeOutSign * 0.08f, kneelStaticAmt)
				}
			}

			if (airAmt > 0.01f) {
				val jumpLegL: Float
				val jumpLegR: Float
				val jumpKneeL: Float
				val jumpKneeR: Float
				val jumpAnkleL: Float
				val jumpAnkleR: Float
				if (state.isCreativeFlying) {
					val floatWave = sin(timeSec * 2.2f) * 0.05f
					jumpLegL = 0.18f + floatWave
					jumpLegR = -0.08f - floatWave
					jumpKneeL = -0.38f
					jumpKneeR = -0.20f
					jumpAnkleL = -0.32f
					jumpAnkleR = -0.32f
				} else {
					val velNorm = clamp(state.verticalVelocity / 0.42f, -1.0f, 1.0f)
					val riseAmt = clamp(velNorm, 0f, 1f)
					val fallAmt = clamp(-velNorm, 0f, 1f)
					jumpLegL = lerp(0.55f, 0.36f, fallAmt) + riseAmt * 0.16f
					jumpLegR = lerp(-0.14f, 0.14f, fallAmt) - riseAmt * 0.06f
					jumpKneeL = lerp(-1.05f, -0.72f, fallAmt) - riseAmt * 0.14f
					jumpKneeR = lerp(-0.28f, -0.48f, fallAmt)
					jumpAnkleL = -0.25f
					jumpAnkleR = -0.35f
				}
				groundLegL = lerp(groundLegL, jumpLegL, airAmt)
				groundLegR = lerp(groundLegR, jumpLegR, airAmt)
				groundKneeL = lerp(groundKneeL, jumpKneeL, airAmt)
				groundKneeR = lerp(groundKneeR, jumpKneeR, airAmt)
				groundAnkleL = lerp(groundAnkleL, jumpAnkleL, airAmt)
				groundAnkleR = lerp(groundAnkleR, jumpAnkleR, airAmt)
			}

			val frogCycle = swimPhase - 0.55f
			val cosF = cos(frogCycle)
			val sinF = sin(frogCycle)
			val frogKickLegPitch = 0.14f + 0.34f * sinF - 0.16f * cosF
			val frogKickKnee = -0.56f + 0.48f * cosF - 0.12f * sinF
			val frogKickAnkle = -0.25f - 0.25f * cosF + 0.15f * sinF
			val legOutSign = if (isVrm1) 1f else -1f
			val frogSpread = (0.24f - 0.18f * cosF + 0.04f * sinF) * waterSwimAmt

			val crawlPushL = max(0f, sin(crawlPhase))
			val crawlPushR = max(0f, sin(crawlPhase + PI.toFloat()))
			val crawlLegL = -0.04f + crawlPushL * 0.42f * crawlMove
			val crawlLegR = -0.04f + crawlPushR * 0.42f * crawlMove
			val crawlKneeL = -0.06f - crawlPushL * 0.95f * crawlMove
			val crawlKneeR = -0.06f - crawlPushR * 0.95f * crawlMove
			val crawlAnkleL = -0.45f + crawlPushL * 0.25f * crawlMove
			val crawlAnkleR = -0.45f + crawlPushR * 0.25f * crawlMove
			val crawlSpreadL = (0.06f + crawlPushL * 0.34f * crawlMove) * crawlAmt
			val crawlSpreadR = (0.06f + crawlPushR * 0.34f * crawlMove) * crawlAmt

			leftLegRoll = lerp(leftLegRoll, legOutSign * (frogSpread + crawlSpreadL), swimAmt)
			rightLegRoll = lerp(rightLegRoll, -legOutSign * (frogSpread + crawlSpreadR), swimAmt)

			val flyLegL = -0.14f + sin(timeSec * 5.8f) * 0.03f
			val flyLegR = -0.14f - sin(timeSec * 5.8f) * 0.03f

			val horizLegL = lerp(lerp(groundLegL, frogKickLegPitch, waterSwimAmt), crawlLegL, crawlAmt)
			val horizLegR = lerp(lerp(groundLegR, frogKickLegPitch, waterSwimAmt), crawlLegR, crawlAmt)
			val horizKneeL = lerp(lerp(groundKneeL, frogKickKnee, waterSwimAmt), crawlKneeL, crawlAmt)
			val horizKneeR = lerp(lerp(groundKneeR, frogKickKnee, waterSwimAmt), crawlKneeR, crawlAmt)
			val horizAnkleL = lerp(lerp(groundAnkleL, frogKickAnkle, waterSwimAmt), crawlAnkleL, crawlAmt)
			val horizAnkleR = lerp(lerp(groundAnkleR, frogKickAnkle, waterSwimAmt), crawlAnkleR, crawlAmt)

			leftLegPitch = lerp(horizLegL, flyLegL, flyAmt)
			rightLegPitch = lerp(horizLegR, flyLegR, flyAmt)
			leftKneeBend = lerp(horizKneeL, -0.12f, flyAmt)
			rightKneeBend = lerp(horizKneeR, -0.12f, flyAmt)
			leftAnklePitch = lerp(horizAnkleL, -0.40f, flyAmt)
			rightAnklePitch = lerp(horizAnkleR, -0.40f, flyAmt)
		}

		applyWorldDelta(instance, HumanoidBone.LEFT_UPPER_LEG, Quaternionf().rotateAxis(leftLegPitch, axisRight).rotateAxis(leftLegRoll, worldZ))
		applyWorldDelta(instance, HumanoidBone.RIGHT_UPPER_LEG, Quaternionf().rotateAxis(rightLegPitch, axisRight).rotateAxis(rightLegRoll, worldZ))
		applyWorldDelta(instance, HumanoidBone.LEFT_LOWER_LEG, Quaternionf().rotateAxis(leftKneeBend, axisRight))
		applyWorldDelta(instance, HumanoidBone.RIGHT_LOWER_LEG, Quaternionf().rotateAxis(rightKneeBend, axisRight))
		applyWorldDelta(instance, HumanoidBone.LEFT_FOOT, Quaternionf().rotateAxis(leftAnklePitch, axisRight))
		applyWorldDelta(instance, HumanoidBone.RIGHT_FOOT, Quaternionf().rotateAxis(rightAnklePitch, axisRight))

		// Arms
		val cosArmL = cos(phase)
		val cosArmR = cos(phase + PI.toFloat())
		val sinArmL = sin(phase)
		val sinArmR = sin(phase + PI.toFloat())
		val walkArmSwingL = cosArmL * 0.42f * effectiveWalk
		val walkArmSwingR = cosArmR * 0.42f * effectiveWalk
		val runCurveL = cosArmL + 0.12f * sin(phase * 2.0f)
		val runCurveR = cosArmR + 0.12f * sin((phase + PI.toFloat()) * 2.0f)
		val runArmSwingL = (if (runCurveL > 0) runCurveL * 0.74f else runCurveL * 0.62f) * effectiveWalk + 0.10f * effectiveWalk
		val runArmSwingR = (if (runCurveR > 0) runCurveR * 0.74f else runCurveR * 0.62f) * effectiveWalk + 0.10f * effectiveWalk
		val leftArmSwing = lerp(walkArmSwingL, runArmSwingL, sprintAmt)
		val rightArmSwing = lerp(walkArmSwingR, runArmSwingR, sprintAmt)

		val idleArmFwd = 0.06f + sin(timeSec * 1.6f) * 0.015f
		var leftArmPitch = leftArmSwing + idleArmFwd + crouchAmt * 0.24f * locomotionSuppress
		var rightArmPitch = rightArmSwing + idleArmFwd + crouchAmt * 0.24f * locomotionSuppress
		if (state.isPassenger) {
			leftArmPitch = 0.38f
			rightArmPitch = 0.38f
		}

		val walkInwardYawL = -max(0f, leftArmSwing) * 0.24f
		val walkInwardYawR = max(0f, rightArmSwing) * 0.24f
		val runArcYawL = -(0.16f + 0.24f * (0.5f + 0.5f * cosArmL)) * effectiveWalk
		val runArcYawR = (0.16f + 0.24f * (0.5f + 0.5f * cosArmR)) * effectiveWalk
		var leftArmYaw = lerp(walkInwardYawL, runArcYawL, sprintAmt)
		var rightArmYaw = lerp(walkInwardYawR, runArcYawR, sprintAmt)

		val leftSwingFactor = cos(phase - 0.45f) * 0.5f + 0.5f
		val rightSwingFactor = cos(phase + PI.toFloat() - 0.45f) * 0.5f + 0.5f
		val walkElbowL = 0.24f + (0.14f + leftSwingFactor * 0.48f) * effectiveWalk
		val walkElbowR = 0.24f + (0.14f + rightSwingFactor * 0.48f) * effectiveWalk
		val runElbowL = 0.24f + (0.98f + leftSwingFactor * 0.52f) * effectiveWalk
		val runElbowR = 0.24f + (0.98f + rightSwingFactor * 0.52f) * effectiveWalk
		var leftElbowBend = lerp(walkElbowL, runElbowL, sprintAmt)
		var rightElbowBend = lerp(walkElbowR, runElbowR, sprintAmt)
		if (state.isPassenger) {
			leftElbowBend = 0.55f
			rightElbowBend = 0.55f
		}

		if (state.isInWater && swimAmt < 0.05f && !state.isPassenger && !state.isFallFlying) {
			leftArmPitch += 0.25f + sin(timeSec * 3.5f) * 0.22f
			rightArmPitch += 0.25f - sin(timeSec * 3.5f) * 0.22f
			leftElbowBend = 0.55f
			rightElbowBend = 0.55f
		}

		var leftArmOutExtra = sprintAmt * effectiveWalk * (0.04f + 0.06f * max(0f, -sinArmL))
		var rightArmOutExtra = sprintAmt * effectiveWalk * (0.04f + 0.06f * max(0f, -sinArmR))

		if (airAmt > 0.01f && swimAmt < 0.5f && flyAmt < 0.5f) {
			val airArmPitchL: Float
			val airArmPitchR: Float
			val airOut: Float
			val airElbow: Float
			if (state.isCreativeFlying) {
				val floatSway = sin(timeSec * 2.2f) * 0.04f
				airArmPitchL = 0.10f + floatSway
				airArmPitchR = 0.10f - floatSway
				airOut = 0.24f
				airElbow = 0.35f
			} else {
				val velNorm = clamp(state.verticalVelocity / 0.42f, -1.0f, 1.0f)
				val fallAmt = clamp(-velNorm, 0f, 1f)
				val windFlutter = sin(timeSec * 10.0f) * 0.05f * fallAmt
				airArmPitchL = lerp(0.45f, 0.22f + windFlutter, fallAmt)
				airArmPitchR = lerp(0.62f, 0.22f - windFlutter, fallAmt)
				airOut = lerp(0.40f, 0.62f, fallAmt)
				airElbow = lerp(0.62f, 0.42f, fallAmt)
			}
			leftArmPitch = lerp(leftArmPitch, airArmPitchL, airAmt)
			rightArmPitch = lerp(rightArmPitch, airArmPitchR, airAmt)
			leftArmOutExtra = lerp(leftArmOutExtra, airOut, airAmt)
			rightArmOutExtra = lerp(rightArmOutExtra, airOut, airAmt)
			leftElbowBend = lerp(leftElbowBend, airElbow, airAmt)
			rightElbowBend = lerp(rightElbowBend, airElbow, airAmt)
			leftArmYaw = lerp(leftArmYaw, 0f, airAmt)
			rightArmYaw = lerp(rightArmYaw, 0f, airAmt)
		}

		if (waterSwimAmt > 0.01f) {
			val swimPitch = 1.55f + 1.05f * cosS - 0.25f * sinS
			val swimOut = max(0f, 0.38f + 0.54f * sinS)
			val swimInwardYaw = 0.26f * max(0f, -sinS) + 0.14f * max(0f, cosS)
			val swimElbow = 0.62f - 0.36f * cosS + 0.25f * max(0f, -sinS)

			leftArmPitch = lerp(leftArmPitch, swimPitch, waterSwimAmt)
			rightArmPitch = lerp(rightArmPitch, swimPitch, waterSwimAmt)
			leftArmOutExtra = lerp(leftArmOutExtra, swimOut, waterSwimAmt)
			rightArmOutExtra = lerp(rightArmOutExtra, swimOut, waterSwimAmt)
			leftArmYaw = lerp(leftArmYaw, -swimInwardYaw, waterSwimAmt)
			rightArmYaw = lerp(rightArmYaw, swimInwardYaw, waterSwimAmt)
			leftElbowBend = lerp(leftElbowBend, swimElbow, waterSwimAmt)
			rightElbowBend = lerp(rightElbowBend, swimElbow, waterSwimAmt)
		}
		if (crawlAmt > 0.01f) {
			val reachL = cos(crawlPhase + PI.toFloat()) * crawlMove
			val reachR = cos(crawlPhase) * crawlMove
			leftArmPitch = lerp(leftArmPitch, 2.05f + reachL * 0.55f, crawlAmt)
			rightArmPitch = lerp(rightArmPitch, 2.05f + reachR * 0.55f, crawlAmt)
			leftArmOutExtra = lerp(leftArmOutExtra, 0.28f + max(0f, -reachL) * 0.22f, crawlAmt)
			rightArmOutExtra = lerp(rightArmOutExtra, 0.28f + max(0f, -reachR) * 0.22f, crawlAmt)
			leftArmYaw = lerp(leftArmYaw, -(0.22f + max(0f, -reachL) * 0.16f), crawlAmt)
			rightArmYaw = lerp(rightArmYaw, 0.22f + max(0f, -reachR) * 0.16f, crawlAmt)
			leftElbowBend = lerp(leftElbowBend, 1.38f - reachL * 0.45f, crawlAmt)
			rightElbowBend = lerp(rightElbowBend, 1.38f - reachR * 0.45f, crawlAmt)
		}

		if (flyAmt > 0.01f) {
			val windFlutter = sin(timeSec * 7.5f) * 0.045f
			leftArmPitch = lerp(leftArmPitch, -0.58f + windFlutter, flyAmt)
			rightArmPitch = lerp(rightArmPitch, -0.58f - windFlutter, flyAmt)
			leftArmOutExtra = lerp(leftArmOutExtra, 0.52f, flyAmt)
			rightArmOutExtra = lerp(rightArmOutExtra, 0.52f, flyAmt)
			leftElbowBend = lerp(leftElbowBend, 0.12f, flyAmt)
			rightElbowBend = lerp(rightElbowBend, 0.12f, flyAmt)
			leftArmYaw = lerp(leftArmYaw, 0f, flyAmt)
			rightArmYaw = lerp(rightArmYaw, 0f, flyAmt)
		}

		// Item / Gun (TaCZ) / Bow / Crossbow / Shield / Block poses
		if (state.holdingGun || state.rightArmPose == VrmPoseState.ArmPose.GUN_HOLD || state.leftArmPose == VrmPoseState.ArmPose.GUN_HOLD) {
			val rightMain = state.rightArmPose == VrmPoseState.ArmPose.GUN_HOLD || state.mainHandRight
			val aimT = clamp(state.gunAimProgress, 0f, 1f)
			val gunSprint = max(clamp(state.gunSprintTime, 0f, 1f), sprintAmt * effectiveWalk) * (1f - aimT) * (1f - crawlAmt)
			val recoilPitch = clamp(state.gunRecoil, 0f, 1f) * 0.09f
			val gunBob = sin(phase * 2.0f) * 0.025f * effectiveWalk * (1f - aimT * 0.7f)
			val aimYaw = -clampedYaw - totalUpperBodyYaw * 0.65f
			val pronePitchShift = crawlAmt * 1.32f

			var mainPitch: Float
			var mainYaw: Float
			var mainElbow: Float
			val mainOut: Float
			var suppPitch: Float
			var suppYaw: Float
			var suppElbow: Float
			val suppOut: Float

			if (state.gunIsPistol) {
				val hipPitch = 1.18f - clampedPitch * 0.55f + gunBob
				val adsPitch = 1.52f - clampedPitch + recoilPitch
				mainPitch = lerp(hipPitch, adsPitch, aimT) + pronePitchShift
				mainYaw = aimYaw + lerp(0.24f, 0.16f, aimT)
				mainElbow = lerp(0.36f, 0.16f, aimT)
				mainOut = lerp(-0.18f, -0.24f, aimT)

				suppPitch = lerp(hipPitch, adsPitch, aimT) + pronePitchShift
				suppYaw = aimYaw - lerp(0.30f, 0.24f, aimT)
				suppElbow = lerp(0.38f, 0.20f, aimT)
				suppOut = lerp(-0.18f, -0.22f, aimT)
			} else {
				val hipPitch = 1.18f - clampedPitch * 0.55f + gunBob
				val adsPitch = 1.52f - clampedPitch + recoilPitch
				mainPitch = lerp(hipPitch, adsPitch, aimT) + pronePitchShift
				mainYaw = aimYaw + lerp(0.42f, 0.16f, aimT)
				mainElbow = lerp(0.55f, 0.24f, aimT)
				mainOut = lerp(-0.18f, -0.24f, aimT)

				suppPitch = lerp(1.26f - clampedPitch * 0.55f + gunBob, adsPitch + 0.04f, aimT) + pronePitchShift
				suppYaw = aimYaw - lerp(0.58f, 0.50f, aimT)
				suppElbow = lerp(0.45f, 0.36f, aimT)
				suppOut = lerp(-0.20f, -0.22f, aimT)

				if (gunSprint > 0.01f && !state.gunReloading) {
					val sprintBob = cos(phase) * 0.06f * effectiveWalk
					mainPitch = lerp(mainPitch, 0.96f + sprintBob, gunSprint)
					mainYaw = lerp(mainYaw, 0.64f, gunSprint)
					mainElbow = lerp(mainElbow, 0.82f, gunSprint)

					suppPitch = lerp(suppPitch, 1.14f - sprintBob, gunSprint)
					suppYaw = lerp(suppYaw, -0.68f, gunSprint)
					suppElbow = lerp(suppElbow, 0.78f, gunSprint)
				}
			}

			if (state.gunReloading) {
				val reloadWave = 0.5f - 0.5f * cos(timeSec * 4.5f)
				mainPitch = 1.12f - clampedPitch * 0.35f + pronePitchShift
				mainYaw = aimYaw + 0.48f
				mainElbow = 0.65f
				suppPitch = lerp(1.20f, 0.58f, reloadWave) + pronePitchShift * 0.7f
				suppYaw = aimYaw - lerp(0.55f, 0.18f, reloadWave)
				suppElbow = lerp(0.55f, 1.15f, reloadWave)
			}

			if (rightMain) {
				rightArmPitch = mainPitch; rightArmYaw = mainYaw; rightElbowBend = mainElbow; rightArmOutExtra = mainOut
				leftArmPitch = suppPitch; leftArmYaw = suppYaw; leftElbowBend = suppElbow; leftArmOutExtra = suppOut
			} else {
				leftArmPitch = mainPitch; leftArmYaw = -mainYaw; leftElbowBend = mainElbow; leftArmOutExtra = mainOut
				rightArmPitch = suppPitch; rightArmYaw = -suppYaw; rightElbowBend = suppElbow; rightArmOutExtra = suppOut
			}
		} else if (state.rightArmPose == VrmPoseState.ArmPose.BOW || state.leftArmPose == VrmPoseState.ArmPose.BOW) {
			val bowInRight = state.rightArmPose == VrmPoseState.ArmPose.BOW
			val rawPull = clamp(state.ticksUsingItem / 20.0f, 0f, 1f)
			val drawT = 1f - (1f - rawPull) * (1f - rawPull)
			val fullDrawQuiver = if (rawPull >= 0.95f) sin(timeSec * 36.0f) * 0.015f else 0f
			val aimPitch = 1.54f - clampedPitch + fullDrawQuiver
			val aimYaw = -clampedYaw - totalUpperBodyYaw

			if (bowInRight) {
				rightArmPitch = aimPitch; rightArmYaw = aimYaw + 0.04f; rightElbowBend = 0.10f; rightArmOutExtra = -0.26f
				leftArmPitch = lerp(aimPitch * 0.9f, -clampedPitch * 0.35f, drawT)
				leftArmYaw = aimYaw + lerp(-0.42f, 0.52f, drawT)
				leftElbowBend = lerp(0.35f, 2.22f, drawT)
				leftArmOutExtra = lerp(0.0f, 1.12f, drawT)
			} else {
				leftArmPitch = aimPitch; leftArmYaw = aimYaw - 0.04f; leftElbowBend = 0.10f; leftArmOutExtra = -0.26f
				rightArmPitch = lerp(aimPitch * 0.9f, -clampedPitch * 0.35f, drawT)
				rightArmYaw = aimYaw + lerp(0.42f, -0.52f, drawT)
				rightElbowBend = lerp(0.35f, 2.22f, drawT)
				rightArmOutExtra = lerp(0.0f, 1.12f, drawT)
			}
		} else if (state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_CHARGE || state.leftArmPose == VrmPoseState.ArmPose.CROSSBOW_CHARGE) {
			val rightMain = state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_CHARGE
			val maxDur = max(1.0f, state.maxCrossbowChargeDuration)
			val chargeT = clamp(state.ticksUsingItem / maxDur, 0f, 1f)
			if (rightMain) {
				rightArmPitch = 0.85f; rightArmYaw = 0.52f; rightElbowBend = 0.35f; rightArmOutExtra = -0.24f
				leftArmPitch = lerp(0.65f, 1.32f, chargeT); leftArmYaw = lerp(0.18f, -0.52f, chargeT)
				leftElbowBend = lerp(0.45f, 1.45f, chargeT); leftArmOutExtra = -0.18f
			} else {
				leftArmPitch = 0.85f; leftArmYaw = -0.52f; leftElbowBend = 0.35f; leftArmOutExtra = -0.24f
				rightArmPitch = lerp(0.65f, 1.32f, chargeT); rightArmYaw = lerp(-0.18f, 0.52f, chargeT)
				rightElbowBend = lerp(0.45f, 1.45f, chargeT); rightArmOutExtra = -0.18f
			}
		} else if (state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_HOLD || state.leftArmPose == VrmPoseState.ArmPose.CROSSBOW_HOLD) {
			val rightMain = state.rightArmPose == VrmPoseState.ArmPose.CROSSBOW_HOLD
			val aimPitch = 1.50f - clampedPitch
			val aimYaw = -clampedYaw
			if (rightMain) {
				rightArmPitch = aimPitch; rightArmYaw = aimYaw + 0.14f; rightElbowBend = 0.22f; rightArmOutExtra = -0.24f
				leftArmPitch = aimPitch; leftArmYaw = aimYaw - 0.42f; leftElbowBend = 0.35f; leftArmOutExtra = -0.20f
			} else {
				leftArmPitch = aimPitch; leftArmYaw = aimYaw - 0.14f; leftElbowBend = 0.22f; leftArmOutExtra = -0.24f
				rightArmPitch = aimPitch; rightArmYaw = aimYaw + 0.42f; rightElbowBend = 0.35f; rightArmOutExtra = -0.20f
			}
		} else {
			when (state.rightArmPose) {
				VrmPoseState.ArmPose.ITEM -> { rightArmPitch = rightArmPitch * 0.5f + 0.30f; rightElbowBend = max(rightElbowBend, 0.38f) }
				VrmPoseState.ArmPose.BLOCK -> { rightArmPitch = 0.75f; rightArmYaw = 0.35f; rightElbowBend = 0.65f }
				VrmPoseState.ArmPose.SPEAR -> { rightArmPitch = 2.6f }
				VrmPoseState.ArmPose.SPYGLASS -> { rightArmPitch = 1.75f - clampedPitch; rightArmYaw = -clampedYaw + 0.25f; rightElbowBend = 0.85f }
				else -> {}
			}
			when (state.leftArmPose) {
				VrmPoseState.ArmPose.ITEM -> { leftArmPitch = leftArmPitch * 0.5f + 0.30f; leftElbowBend = max(leftElbowBend, 0.38f) }
				VrmPoseState.ArmPose.BLOCK -> { leftArmPitch = 0.75f; leftArmYaw = -0.35f; leftElbowBend = 0.65f }
				VrmPoseState.ArmPose.SPEAR -> { leftArmPitch = 2.6f }
				VrmPoseState.ArmPose.SPYGLASS -> { leftArmPitch = 1.75f - clampedPitch; leftArmYaw = -clampedYaw - 0.25f; leftElbowBend = 0.85f }
				else -> {}
			}
		}

		if (state.attackProgress > 0f) {
			val p = clamp(state.attackProgress, 0f, 1f)
			val envelope = sin(p * PI).toFloat()
			val slashPhase = clamp((p - 0.15f) / 0.70f, 0f, 1f)
			val smoothSlash = slashPhase * slashPhase * (3f - 2f * slashPhase)
			val swingPitch = lerp(1.55f, 0.35f, smoothSlash) - clampedPitch * 0.55f
			val swingYawInward = lerp(-0.22f, 0.48f, smoothSlash) - clampedYaw * 0.4f
			val swingElbow = lerp(0.75f, 0.32f, smoothSlash)

			if (state.attackMainHand == state.mainHandRight) {
				rightArmPitch = lerp(rightArmPitch, swingPitch, envelope)
				rightArmYaw = lerp(rightArmYaw, swingYawInward, envelope)
				rightElbowBend = lerp(rightElbowBend, swingElbow, envelope)
				rightArmOutExtra = lerp(rightArmOutExtra, 0.08f * (1f - smoothSlash), envelope)
			} else {
				leftArmPitch = lerp(leftArmPitch, swingPitch, envelope)
				leftArmYaw = lerp(leftArmYaw, -swingYawInward, envelope)
				leftElbowBend = lerp(leftElbowBend, swingElbow, envelope)
				leftArmOutExtra = lerp(leftArmOutExtra, 0.08f * (1f - smoothSlash), envelope)
			}
		}

		val baseArmRelax = ARM_RELAX_ANGLE_RAD - sin(timeSec * 1.8f) * 0.02f
		val leftRelaxAngle = clamp(baseArmRelax - leftArmOutExtra, 0.12f, 1.57f)
		val rightRelaxAngle = clamp(baseArmRelax - rightArmOutExtra, 0.12f, 1.57f)
		val leftRelaxZ = if (isVrm1) -leftRelaxAngle else leftRelaxAngle
		val rightRelaxZ = if (isVrm1) rightRelaxAngle else -rightRelaxAngle

		applyWorldDelta(instance, HumanoidBone.LEFT_SHOULDER, Quaternionf().rotateAxis(leftArmSwing * 0.06f, axisRight).rotateAxis(if (isVrm1) -0.04f else 0.04f, worldZ))
		applyWorldDelta(instance, HumanoidBone.RIGHT_SHOULDER, Quaternionf().rotateAxis(rightArmSwing * 0.06f, axisRight).rotateAxis(if (isVrm1) 0.04f else -0.04f, worldZ))

		applyWorldDelta(instance, HumanoidBone.LEFT_UPPER_ARM, Quaternionf().rotateAxis(leftArmYaw, axisUp).rotateAxis(leftArmPitch, axisRight).rotateAxis(leftRelaxZ, worldZ))
		applyWorldDelta(instance, HumanoidBone.RIGHT_UPPER_ARM, Quaternionf().rotateAxis(rightArmYaw, axisUp).rotateAxis(rightArmPitch, axisRight).rotateAxis(rightRelaxZ, worldZ))

		applyWorldDelta(instance, HumanoidBone.LEFT_LOWER_ARM, Quaternionf().rotateAxis(-leftElbowBend, axisUp))
		applyWorldDelta(instance, HumanoidBone.RIGHT_LOWER_ARM, Quaternionf().rotateAxis(rightElbowBend, axisUp))

		applyWorldDelta(instance, HumanoidBone.LEFT_HAND, Quaternionf().rotateAxis(if (isVrm1) -0.08f else 0.08f, worldZ))
		applyWorldDelta(instance, HumanoidBone.RIGHT_HAND, Quaternionf().rotateAxis(if (isVrm1) 0.08f else -0.08f, worldZ))

		applyFingerCurl(instance, isVrm1, axisUp, worldZ)

		instance.updateWorldMatrices()

		if (springBoneEnabled && model.springBoneData.chains.isNotEmpty()) {
			SpringBoneSolver.solve(instance, state)
		}

		instance.updateSkinMatrices()
		updateExpressions(instance, state)
	}

	@JvmStatic
	fun applyFingerCurl(instance: VrmSkeletonInstance, isVrm1: Boolean, axisUp: Vector3f, worldZ: Vector3f) {
		val leftSign = if (isVrm1) -1f else 1f
		val rightSign = if (isVrm1) 1f else -1f

		applySingleFinger(instance, leftSign, 0.30f, 0.38f, 0.22f, worldZ, HumanoidBone.LEFT_INDEX_PROXIMAL, HumanoidBone.LEFT_INDEX_INTERMEDIATE, HumanoidBone.LEFT_INDEX_DISTAL)
		applySingleFinger(instance, leftSign, 0.38f, 0.46f, 0.28f, worldZ, HumanoidBone.LEFT_MIDDLE_PROXIMAL, HumanoidBone.LEFT_MIDDLE_INTERMEDIATE, HumanoidBone.LEFT_MIDDLE_DISTAL)
		applySingleFinger(instance, leftSign, 0.46f, 0.54f, 0.32f, worldZ, HumanoidBone.LEFT_RING_PROXIMAL, HumanoidBone.LEFT_RING_INTERMEDIATE, HumanoidBone.LEFT_RING_DISTAL)
		applySingleFinger(instance, leftSign, 0.54f, 0.62f, 0.36f, worldZ, HumanoidBone.LEFT_LITTLE_PROXIMAL, HumanoidBone.LEFT_LITTLE_INTERMEDIATE, HumanoidBone.LEFT_LITTLE_DISTAL)

		applySingleFinger(instance, rightSign, 0.30f, 0.38f, 0.22f, worldZ, HumanoidBone.RIGHT_INDEX_PROXIMAL, HumanoidBone.RIGHT_INDEX_INTERMEDIATE, HumanoidBone.RIGHT_INDEX_DISTAL)
		applySingleFinger(instance, rightSign, 0.38f, 0.46f, 0.28f, worldZ, HumanoidBone.RIGHT_MIDDLE_PROXIMAL, HumanoidBone.RIGHT_MIDDLE_INTERMEDIATE, HumanoidBone.RIGHT_MIDDLE_DISTAL)
		applySingleFinger(instance, rightSign, 0.46f, 0.54f, 0.32f, worldZ, HumanoidBone.RIGHT_RING_PROXIMAL, HumanoidBone.RIGHT_RING_INTERMEDIATE, HumanoidBone.RIGHT_RING_DISTAL)
		applySingleFinger(instance, rightSign, 0.54f, 0.62f, 0.36f, worldZ, HumanoidBone.RIGHT_LITTLE_PROXIMAL, HumanoidBone.RIGHT_LITTLE_INTERMEDIATE, HumanoidBone.RIGHT_LITTLE_DISTAL)

		applyWorldDelta(instance, HumanoidBone.LEFT_THUMB_METACARPAL, Quaternionf().rotateAxis(leftSign * 0.24f, axisUp).rotateAxis(leftSign * 0.18f, worldZ))
		applyWorldDelta(instance, HumanoidBone.LEFT_THUMB_PROXIMAL, Quaternionf().rotateAxis(leftSign * 0.22f, axisUp).rotateAxis(leftSign * 0.14f, worldZ))
		applyWorldDelta(instance, HumanoidBone.LEFT_THUMB_DISTAL, Quaternionf().rotateAxis(leftSign * 0.24f, axisUp))

		applyWorldDelta(instance, HumanoidBone.RIGHT_THUMB_METACARPAL, Quaternionf().rotateAxis(rightSign * 0.24f, axisUp).rotateAxis(rightSign * 0.18f, worldZ))
		applyWorldDelta(instance, HumanoidBone.RIGHT_THUMB_PROXIMAL, Quaternionf().rotateAxis(rightSign * 0.22f, axisUp).rotateAxis(rightSign * 0.14f, worldZ))
		applyWorldDelta(instance, HumanoidBone.RIGHT_THUMB_DISTAL, Quaternionf().rotateAxis(rightSign * 0.24f, axisUp))
	}

	private fun applySingleFinger(
		instance: VrmSkeletonInstance,
		sign: Float,
		prox: Float,
		inter: Float,
		dist: Float,
		worldZ: Vector3f,
		bProx: HumanoidBone,
		bInter: HumanoidBone,
		bDist: HumanoidBone
	) {
		applyWorldDelta(instance, bProx, Quaternionf().rotateAxis(sign * prox, worldZ))
		applyWorldDelta(instance, bInter, Quaternionf().rotateAxis(sign * inter, worldZ))
		applyWorldDelta(instance, bDist, Quaternionf().rotateAxis(sign * dist, worldZ))
	}

	@JvmStatic
	fun solveExternalPose(
		instance: VrmSkeletonInstance,
		state: VrmPoseState,
		ext: ExternalPoseData,
		springBoneEnabled: Boolean
	) {
		instance.resetToRestPose()
		val isVrm1 = instance.model.version == VrmVersion.VRM_1_0

		val order = arrayOf(
			HumanoidBone.HIPS, HumanoidBone.SPINE, HumanoidBone.CHEST, HumanoidBone.UPPER_CHEST,
			HumanoidBone.NECK, HumanoidBone.HEAD,
			HumanoidBone.LEFT_SHOULDER, HumanoidBone.LEFT_UPPER_ARM, HumanoidBone.LEFT_LOWER_ARM, HumanoidBone.LEFT_HAND,
			HumanoidBone.RIGHT_SHOULDER, HumanoidBone.RIGHT_UPPER_ARM, HumanoidBone.RIGHT_LOWER_ARM, HumanoidBone.RIGHT_HAND,
			HumanoidBone.LEFT_UPPER_LEG, HumanoidBone.LEFT_LOWER_LEG, HumanoidBone.RIGHT_UPPER_LEG, HumanoidBone.RIGHT_LOWER_LEG
		)

		val chestEfDelta = ext.worldDeltaRotations[HumanoidBone.CHEST] ?: ext.worldDeltaRotations[HumanoidBone.SPINE]
		for (bone in order) {
			var efDelta = ext.worldDeltaRotations[bone] ?: continue
			if ((bone == HumanoidBone.LEFT_SHOULDER || bone == HumanoidBone.RIGHT_SHOULDER) && chestEfDelta != null) {
				efDelta = Quaternionf(chestEfDelta).slerp(efDelta, 0.35f).normalize()
			}
			val vrmWorldDelta = if (isVrm1) {
				Quaternionf(-efDelta.x, efDelta.y, -efDelta.z, efDelta.w).normalize()
			} else {
				Quaternionf(efDelta).normalize()
			}

			if (ext.armsRestPoseDown && isArmBone(bone)) {
				val isRight = bone == HumanoidBone.RIGHT_UPPER_ARM || bone == HumanoidBone.RIGHT_LOWER_ARM || bone == HumanoidBone.RIGHT_HAND
				val armDownZ = if (isRight xor isVrm1) -(PI / 2.0).toFloat() else (PI / 2.0).toFloat()
				vrmWorldDelta.mul(Quaternionf().rotateZ(armDownZ)).normalize()
			}
			setWorldDeltaTarget(instance, bone, vrmWorldDelta)
		}

		val hipsIdx = instance.model.getHumanoidNode(HumanoidBone.HIPS)
		if (hipsIdx >= 0 && ext.rootTranslation.lengthSquared() > 1e-8f) {
			val heightScale = instance.model.modelHeightMeters / 1.80f
			val offset = Vector3f(
				(if (isVrm1) -ext.rootTranslation.x else ext.rootTranslation.x) * heightScale,
				ext.rootTranslation.y * heightScale,
				(if (isVrm1) -ext.rootTranslation.z else ext.rootTranslation.z) * heightScale
			)
			val hipsNode = instance.model.nodes[hipsIdx]
			if (hipsNode.parentIndex >= 0) {
				computeCurrentWorldRotation(instance, hipsNode.parentIndex).conjugate().transform(offset)
			}
			instance.localTranslations[hipsIdx].add(offset)
		}

		applyFingerCurl(instance, isVrm1, Vector3f(0f, 1f, 0f), Vector3f(0f, 0f, 1f))

		if (state.firstPersonHiddenHead) {
			val headIdx = instance.model.getHumanoidNode(HumanoidBone.HEAD)
			if (headIdx >= 0) {
				instance.localScales[headIdx].set(0.0001f, 0.0001f, 0.0001f)
			}
		}

		instance.updateWorldMatrices()

		if (ext.hasEfHandPositions) {
			solveTwoHandedLeftArmIk(instance, ext, isVrm1)
		}

		if (springBoneEnabled && instance.model.springBoneData.chains.isNotEmpty()) {
			SpringBoneSolver.solve(instance, state)
		}

		instance.updateSkinMatrices()
		updateExpressions(instance, state)
	}

	private fun isArmBone(bone: HumanoidBone): Boolean =
		bone == HumanoidBone.LEFT_UPPER_ARM || bone == HumanoidBone.LEFT_LOWER_ARM || bone == HumanoidBone.LEFT_HAND ||
			bone == HumanoidBone.RIGHT_UPPER_ARM || bone == HumanoidBone.RIGHT_LOWER_ARM || bone == HumanoidBone.RIGHT_HAND

	private fun solveTwoHandedLeftArmIk(instance: VrmSkeletonInstance, ext: ExternalPoseData, isVrm1: Boolean) {
		val chestEfDelta = ext.worldDeltaRotations[HumanoidBone.CHEST] ?: ext.worldDeltaRotations[HumanoidBone.SPINE]
		val invChestEf = if (chestEfDelta != null) Quaternionf(chestEfDelta).conjugate() else Quaternionf()
		val efRightInChest = invChestEf.transform(Vector3f(ext.efRightToolPos).sub(ext.efChestPos))
		val efLeftInChest = invChestEf.transform(Vector3f(ext.efLeftToolPos).sub(ext.efChestPos))

		val rightBehindBack = efRightInChest.z > 0.08f && efRightInChest.x < 0.25f
		val leftBehindBack = efLeftInChest.z > 0.08f && efLeftInChest.x > -0.25f
		if (rightBehindBack || leftBehindBack) {
			if (rightBehindBack) solveBehindBackArmIk(instance, true, efRightInChest, isVrm1)
			if (leftBehindBack) solveBehindBackArmIk(instance, false, efLeftInChest, isVrm1)
			return
		}

		val efDist = ext.efLeftToolPos.distance(ext.efRightToolPos)
		if (efDist >= 0.60f) return
		val rightHandNode = instance.model.getHumanoidNode(HumanoidBone.RIGHT_HAND)
		val leftHandNode = instance.model.getHumanoidNode(HumanoidBone.LEFT_HAND)
		if (rightHandNode < 0 || leftHandNode < 0) return

		val t = clamp((0.60f - efDist) / (0.60f - 0.45f), 0.0f, 1.0f)
		val blend = t * t * (3.0f - 2.0f * t)
		if (blend <= 1e-4f) return

		val rightGrip = computeIkGripPos(instance, true, rightHandNode)
		val efToVrm = (0.9375f / 1.75f) * max(0.4f, instance.model.modelHeightMeters)
		val efDiff = Vector3f(ext.efLeftToolPos).sub(ext.efRightToolPos).mul(efToVrm)
		if (isVrm1) {
			efDiff.x = -efDiff.x
			efDiff.z = -efDiff.z
		}
		val desiredLeftGrip = Vector3f(rightGrip).add(efDiff)
		val poleInChest = Vector3f(if (isVrm1) 0.65f else -0.65f, -0.70f, if (isVrm1) -0.30f else 0.30f)
		solveArmIkToGripTarget(instance, false, desiredLeftGrip, poleInChest, blend, isVrm1)
	}

	private fun solveBehindBackArmIk(instance: VrmSkeletonInstance, isRight: Boolean, efInChest: Vector3f, isVrm1: Boolean) {
		var chestNode = instance.model.getHumanoidNode(HumanoidBone.CHEST)
		if (chestNode < 0) chestNode = instance.model.getHumanoidNode(HumanoidBone.SPINE)
		val upperNode = instance.model.getHumanoidNode(if (isRight) HumanoidBone.RIGHT_UPPER_ARM else HumanoidBone.LEFT_UPPER_ARM)
		if (chestNode < 0 || upperNode < 0) return

		val chestPos = instance.worldMatrices[chestNode].getTranslation(Vector3f())
		val chestWorldRot = computeCurrentWorldRotation(instance, chestNode)
		val shoulderPos = instance.worldMatrices[upperNode].getTranslation(Vector3f())
		val shoulderInChest = Quaternionf(chestWorldRot).conjugate().transform(Vector3f(shoulderPos).sub(chestPos))
		val vrmShoulderHalfWidth = max(0.08f, abs(shoulderInChest.x))

		val xScale = vrmShoulderHalfWidth / 0.375f
		val yzScale = (0.9375f / 1.75f) * max(0.4f, instance.model.modelHeightMeters)

		val zT = clamp((efInChest.z - 0.08f) / 0.12f, 0.0f, 1.0f)
		val xInward = if (isRight) (0.25f - efInChest.x) else (efInChest.x + 0.25f)
		val xT = clamp(xInward / 0.15f, 0.0f, 1.0f)
		val blend = zT * zT * (3.0f - 2.0f * zT) * xT * xT * (3.0f - 2.0f * xT)
		if (blend <= 1e-4f) return

		var tx = efInChest.x * xScale
		val ty = efInChest.y * yzScale
		var tz = max(0.16f, efInChest.z * yzScale)
		if (isVrm1) {
			tx = -tx
			tz = -tz
		}
		val targetWorld = Vector3f(tx, ty, tz)
		chestWorldRot.transform(targetWorld).add(chestPos)

		val outX = if (isRight xor isVrm1) 0.80f else -0.80f
		val poleInChest = Vector3f(outX, -0.45f, if (isVrm1) -0.40f else 0.40f)
		solveArmIkToGripTarget(instance, isRight, targetWorld, poleInChest, blend, isVrm1)
	}

	private fun solveArmIkToGripTarget(
		instance: VrmSkeletonInstance,
		isRight: Boolean,
		desiredGripWorld: Vector3f,
		poleInChest: Vector3f,
		blend: Float,
		isVrm1: Boolean
	) {
		val upperNode = instance.model.getHumanoidNode(if (isRight) HumanoidBone.RIGHT_UPPER_ARM else HumanoidBone.LEFT_UPPER_ARM)
		val lowerNode = instance.model.getHumanoidNode(if (isRight) HumanoidBone.RIGHT_LOWER_ARM else HumanoidBone.LEFT_LOWER_ARM)
		val handNode = instance.model.getHumanoidNode(if (isRight) HumanoidBone.RIGHT_HAND else HumanoidBone.LEFT_HAND)
		if (upperNode < 0 || lowerNode < 0 || handNode < 0) return

		val shoulder = instance.worldMatrices[upperNode].getTranslation(Vector3f())
		val elbowFk = instance.worldMatrices[lowerNode].getTranslation(Vector3f())
		val wristFk = instance.worldMatrices[handNode].getTranslation(Vector3f())

		val l1 = elbowFk.distance(shoulder)
		val l2 = wristFk.distance(elbowFk)
		if (l1 < 1e-4f || l2 < 1e-4f) return

		val gripFk = computeIkGripPos(instance, isRight, handNode)
		val gripOffset = Vector3f(gripFk).sub(wristFk)
		val targetGrip = Vector3f(gripFk).lerp(desiredGripWorld, blend)
		val targetWrist = Vector3f(targetGrip).sub(gripOffset)

		val toTarget = Vector3f(targetWrist).sub(shoulder)
		val rawDist = toTarget.length()
		if (rawDist < 1e-4f) return
		val minDist = abs(l1 - l2) + 0.01f
		val maxDist = (l1 + l2) * 0.995f
		val d = clamp(rawDist, minDist, maxDist)
		val dir = Vector3f(toTarget).div(rawDist)

		val cosAlpha = clamp((l1 * l1 + d * d - l2 * l2) / (2.0f * l1 * d), -1.0f, 1.0f)
		val sinAlpha = sqrt(max(0.0f, 1.0f - cosAlpha * cosAlpha))

		var chestNode = instance.model.getHumanoidNode(HumanoidBone.CHEST)
		if (chestNode < 0) chestNode = instance.model.getHumanoidNode(HumanoidBone.SPINE)
		val chestWorldRot = if (chestNode >= 0) computeCurrentWorldRotation(instance, chestNode) else Quaternionf()
		val pole = Vector3f(poleInChest)
		chestWorldRot.transform(pole)
		pole.fma(-pole.dot(dir), dir)
		if (pole.lengthSquared() < 1e-6f) {
			pole.set(0.0f, -1.0f, 0.0f)
			pole.fma(-pole.dot(dir), dir)
		}
		if (pole.lengthSquared() < 1e-6f) return
		pole.normalize()

		val elbowNew = Vector3f(shoulder).fma(l1 * cosAlpha, dir).fma(l1 * sinAlpha, pole)
		val wristNew = Vector3f(shoulder).fma(d, dir)

		val v1New = Vector3f(elbowNew).sub(shoulder)
		val v2New = Vector3f(wristNew).sub(elbowNew)
		if (v1New.lengthSquared() < 1e-8f || v2New.lengthSquared() < 1e-8f) return
		v1New.normalize()
		v2New.normalize()

		val yAxis = if (isRight) Vector3f(pole).cross(dir) else Vector3f(dir).cross(pole)
		if (yAxis.lengthSquared() < 1e-8f) return
		yAxis.normalize()

		val upperDeltaWorld = buildArmWorldDelta(v1New, yAxis, isRight, isVrm1)
		val lowerDeltaWorld = buildArmWorldDelta(v2New, yAxis, isRight, isVrm1)

		val upperFkWorld = computeCurrentWorldRotation(instance, upperNode)
		val handFkWorld = computeCurrentWorldRotation(instance, handNode)
		val upperParent = instance.model.nodes[upperNode].parentIndex
		val upperParentWorld = computeCurrentWorldRotation(instance, upperParent)

		val upperTargetWorld = Quaternionf(upperDeltaWorld).mul(instance.restWorldRotations[upperNode]).normalize()
		val upperNewWorld = Quaternionf(upperFkWorld).slerp(upperTargetWorld, blend).normalize()
		instance.localRotations[upperNode].set(Quaternionf(upperParentWorld).conjugate().mul(upperNewWorld).normalize())

		val lowerFkWorldAfterUpper = Quaternionf(upperNewWorld).mul(instance.localRotations[lowerNode]).normalize()
		val lowerTargetWorld = Quaternionf(lowerDeltaWorld).mul(instance.restWorldRotations[lowerNode]).normalize()
		val lowerNewWorld = Quaternionf(lowerFkWorldAfterUpper).slerp(lowerTargetWorld, blend).normalize()
		instance.localRotations[lowerNode].set(Quaternionf(upperNewWorld).conjugate().mul(lowerNewWorld).normalize())

		val handNeutralWorld = Quaternionf(lowerDeltaWorld).mul(instance.restWorldRotations[handNode]).normalize()
		val handTargetWorld = Quaternionf(handNeutralWorld).slerp(handFkWorld, 0.35f).normalize()
		val handNewWorld = Quaternionf(handFkWorld).slerp(handTargetWorld, blend).normalize()
		instance.localRotations[handNode].set(Quaternionf(lowerNewWorld).conjugate().mul(handNewWorld).normalize())
		instance.updateWorldMatrices()
	}

	private fun buildArmWorldDelta(boneDir: Vector3f, yAxis: Vector3f, isRight: Boolean, isVrm1: Boolean): Quaternionf {
		val positiveX = isRight xor isVrm1
		val xAxis = if (positiveX) Vector3f(boneDir) else Vector3f(boneDir).negate()
		val zAxis = Vector3f(xAxis).cross(yAxis).normalize()
		val orthoY = Vector3f(zAxis).cross(xAxis).normalize()
		val basis = Matrix3f(
			xAxis.x, xAxis.y, xAxis.z,
			orthoY.x, orthoY.y, orthoY.z,
			zAxis.x, zAxis.y, zAxis.z
		)
		return Quaternionf().setFromNormalized(basis).normalize()
	}

	private fun computeIkGripPos(instance: VrmSkeletonInstance, isRight: Boolean, handNode: Int): Vector3f {
		val interNode = instance.model.getHumanoidNode(
			if (isRight) HumanoidBone.RIGHT_MIDDLE_INTERMEDIATE else HumanoidBone.LEFT_MIDDLE_INTERMEDIATE
		)
		if (interNode >= 0) {
			return instance.worldMatrices[interNode].getTranslation(Vector3f())
		}
		val wrist = instance.worldMatrices[handNode].getTranslation(Vector3f())
		val lowerNode = instance.model.getHumanoidNode(
			if (isRight) HumanoidBone.RIGHT_LOWER_ARM else HumanoidBone.LEFT_LOWER_ARM
		)
		if (lowerNode >= 0) {
			val elbow = instance.worldMatrices[lowerNode].getTranslation(Vector3f())
			val dir = Vector3f(wrist).sub(elbow)
			if (dir.lengthSquared() > 1e-6f) {
				return wrist.add(dir.normalize().mul(0.09f))
			}
		}
		return wrist
	}

	private fun setWorldDeltaTarget(instance: VrmSkeletonInstance, bone: HumanoidBone, worldDelta: Quaternionf) {
		val nodeIdx = instance.model.getHumanoidNode(bone)
		if (nodeIdx < 0) return
		val node = instance.model.nodes[nodeIdx]
		val targetWorld = Quaternionf(worldDelta).mul(instance.restWorldRotations[nodeIdx]).normalize()
		val parentCurWorld = computeCurrentWorldRotation(instance, node.parentIndex)
		instance.localRotations[nodeIdx].set(parentCurWorld.conjugate().mul(targetWorld).normalize())
	}

	private fun computeCurrentWorldRotation(instance: VrmSkeletonInstance, nodeIdx: Int): Quaternionf {
		if (nodeIdx < 0) return Quaternionf()
		val node = instance.model.nodes[nodeIdx]
		val parent = computeCurrentWorldRotation(instance, node.parentIndex)
		return parent.mul(instance.localRotations[nodeIdx]).normalize()
	}

	@JvmStatic
	fun applyWorldDelta(instance: VrmSkeletonInstance, bone: HumanoidBone, worldDelta: Quaternionf) {
		val nodeIdx = instance.model.getHumanoidNode(bone)
		if (nodeIdx < 0) return
		val node = instance.model.nodes[nodeIdx]
		val parentRestWorld = if (node.parentIndex >= 0) instance.restWorldRotations[node.parentIndex] else Quaternionf()
		val local = Quaternionf(parentRestWorld).conjugate()
			.mul(worldDelta)
			.mul(parentRestWorld)
			.mul(node.restRotation)
			.normalize()
		instance.localRotations[nodeIdx].set(local)
	}

	private fun updateExpressions(instance: VrmSkeletonInstance, state: VrmPoseState) {
		instance.expressionWeights.clear()

		val active = instance.manualExpression
		if (!active.isNullOrBlank() && !"neutral".equals(active, ignoreCase = true)) {
			instance.expressionWeights[active] = 1.0f
		}

		if (state.hurtTime > 0f && (active == null || "neutral".equals(active, ignoreCase = true))) {
			when {
				instance.model.expressions.containsKey("sad") -> instance.expressionWeights["sad"] = min(1f, state.hurtTime / 10f)
				instance.model.expressions.containsKey("angry") -> instance.expressionWeights["angry"] = min(1f, state.hurtTime / 10f)
			}
		}

		if (instance.autoBlinkEnabled) {
			instance.blinkTimer += state.deltaSeconds
			var blinkWeight = 0f
			val blinkDuration = 0.16f
			if (instance.blinkTimer >= instance.nextBlinkInterval) {
				val elapsed = instance.blinkTimer - instance.nextBlinkInterval
				if (elapsed < blinkDuration) {
					val half = blinkDuration * 0.5f
					blinkWeight = clamp(if (elapsed < half) (elapsed / half) else (1f - (elapsed - half) / half), 0f, 1f)
				} else {
					instance.blinkTimer = 0f
					instance.nextBlinkInterval = 2.6f + ((state.ageInTicks * 0.37f) % 2.8f)
				}
			}
			if (blinkWeight > 0.001f) {
				if (instance.model.expressions.containsKey("blink")) {
					instance.expressionWeights["blink"] = blinkWeight
				} else {
					if (instance.model.expressions.containsKey("blinkLeft")) {
						instance.expressionWeights["blinkLeft"] = blinkWeight
					}
					if (instance.model.expressions.containsKey("blinkRight")) {
						instance.expressionWeights["blinkRight"] = blinkWeight
					}
				}
			}
		}
	}

	private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

	private fun clamp(v: Float, minVal: Float, maxVal: Float): Float = max(minVal, min(maxVal, v))
}
