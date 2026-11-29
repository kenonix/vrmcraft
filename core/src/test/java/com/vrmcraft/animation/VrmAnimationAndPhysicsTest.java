package com.vrmcraft.animation;

import com.vrmcraft.vrm.HumanoidBone;
import com.vrmcraft.vrm.VrmExpressionData;
import com.vrmcraft.vrm.VrmMeshData;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmNodeData;
import com.vrmcraft.vrm.VrmSkinData;
import com.vrmcraft.vrm.VrmSpringBoneData;
import com.vrmcraft.vrm.VrmVersion;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VrmAnimationAndPhysicsTest {

	private static VrmModelData createTestSkeleton(VrmVersion version) {
		VrmModelData model = new VrmModelData(version, "UnitAvatar", "Tester", "0".repeat(64));

		VrmNodeData hips = new VrmNodeData(0, "hips");
		hips.restTranslation.set(0f, 0.9f, 0f);
		hips.children.add(1);

		VrmNodeData spine = new VrmNodeData(1, "spine");
		spine.parentIndex = 0;
		spine.restTranslation.set(0f, 0.2f, 0f);
		spine.children.add(2);
		spine.children.add(3);
		spine.children.add(5);

		VrmNodeData head = new VrmNodeData(2, "head");
		head.parentIndex = 1;
		head.restTranslation.set(0f, 0.4f, 0f);

		float leftSign = (version == VrmVersion.VRM_1_0) ? 1f : -1f;
		VrmNodeData leftUpperArm = new VrmNodeData(3, "leftUpperArm");
		leftUpperArm.parentIndex = 1;
		leftUpperArm.restTranslation.set(leftSign * 0.2f, 0.3f, 0f);
		leftUpperArm.children.add(4);

		VrmNodeData leftLowerArm = new VrmNodeData(4, "leftLowerArm");
		leftLowerArm.parentIndex = 3;
		leftLowerArm.restTranslation.set(leftSign * 0.28f, 0f, 0f);
		leftLowerArm.children.add(7);

		VrmNodeData hairRoot = new VrmNodeData(5, "hairRoot");
		hairRoot.parentIndex = 1;
		hairRoot.restTranslation.set(0f, 0.35f, 0f);
		hairRoot.children.add(6);

		VrmNodeData hairTip = new VrmNodeData(6, "hairTip");
		hairTip.parentIndex = 5;
		hairTip.restTranslation.set(0f, -0.2f, 0f);

		VrmNodeData leftHand = new VrmNodeData(7, "leftHand");
		leftHand.parentIndex = 4;
		leftHand.restTranslation.set(leftSign * 0.26f, 0f, 0f);

		VrmNodeData leftUpperLeg = new VrmNodeData(8, "leftUpperLeg");
		leftUpperLeg.parentIndex = 0;
		leftUpperLeg.restTranslation.set(leftSign * 0.10f, -0.05f, 0f);
		leftUpperLeg.children.add(9);

		VrmNodeData leftLowerLeg = new VrmNodeData(9, "leftLowerLeg");
		leftLowerLeg.parentIndex = 8;
		leftLowerLeg.restTranslation.set(0f, -0.42f, 0f);
		leftLowerLeg.children.add(10);

		VrmNodeData leftFoot = new VrmNodeData(10, "leftFoot");
		leftFoot.parentIndex = 9;
		leftFoot.restTranslation.set(0f, -0.42f, 0f);

		model.nodes.add(hips);
		model.nodes.add(spine);
		model.nodes.add(head);
		model.nodes.add(leftUpperArm);
		model.nodes.add(leftLowerArm);
		model.nodes.add(hairRoot);
		model.nodes.add(hairTip);
		model.nodes.add(leftHand);
		model.nodes.add(leftUpperLeg);
		model.nodes.add(leftLowerLeg);
		model.nodes.add(leftFoot);

		for (int i = 0; i < model.nodes.size(); i++) {
			model.nodes.get(i).computeRestLocalMatrix();
			model.topologicalNodeOrder.add(i);
		}
		model.rootNodeIndices.add(0);

		model.humanoidBones.put(HumanoidBone.HIPS, 0);
		model.humanoidBones.put(HumanoidBone.SPINE, 1);
		model.humanoidBones.put(HumanoidBone.HEAD, 2);
		model.humanoidBones.put(HumanoidBone.LEFT_UPPER_ARM, 3);
		model.humanoidBones.put(HumanoidBone.LEFT_LOWER_ARM, 4);
		model.humanoidBones.put(HumanoidBone.LEFT_HAND, 7);
		model.humanoidBones.put(HumanoidBone.LEFT_UPPER_LEG, 8);
		model.humanoidBones.put(HumanoidBone.LEFT_LOWER_LEG, 9);
		model.humanoidBones.put(HumanoidBone.LEFT_FOOT, 10);
		return model;
	}

	@Test
	void lowersTPoseArmsAndRotatesHeadInBothVrmVersions() {
		for (VrmVersion version : VrmVersion.values()) {
			VrmModelData model = createTestSkeleton(version);
			VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

			VrmPoseState pose = new VrmPoseState();
			pose.headPitchRad = 0.5f; // look down
			VrmPoseSolver.solve(inst, pose, false);

			// Left lower arm should have dropped well below shoulder height (y < spine+0.3)
			Vector3f shoulderPos = new Vector3f();
			Vector3f elbowPos = new Vector3f();
			inst.worldMatrices[3].getTranslation(shoulderPos);
			inst.worldMatrices[4].getTranslation(elbowPos);
			assertTrue(elbowPos.y < shoulderPos.y - 0.18f,
					"Expected T-pose arm relaxed downward for " + version + ", elbowY=" + elbowPos.y + ", shoulderY=" + shoulderPos.y);

			// Head forward direction should tilt downward (-Y) when looking down
			Vector3f forwardLocal = (version == VrmVersion.VRM_1_0) ? new Vector3f(0f, 0f, 1f) : new Vector3f(0f, 0f, -1f);
			Vector3f headLookDir = new Vector3f(forwardLocal);
			inst.worldMatrices[2].transformDirection(headLookDir);
			assertTrue(headLookDir.y < -0.3f,
					"Expected head to look down for " + version + ", got dir=" + headLookDir);
		}
	}

	@Test
	void crouchTiltsSpineForwardAndFirstPersonHidesHead() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		VrmPoseState pose = new VrmPoseState();
		pose.isCrouching = true;
		pose.firstPersonHiddenHead = true;
		pose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 10; i++) {
			VrmPoseSolver.solve(inst, pose, false);
		}

		Vector3f headPos = new Vector3f();
		Vector3f restFootPos = new Vector3f();
		Vector3f crouchFootPos = new Vector3f();
		inst.restWorldMatrices[10].getTranslation(restFootPos);
		inst.worldMatrices[2].getTranslation(headPos);
		inst.worldMatrices[10].getTranslation(crouchFootPos);
		// VRM 0.x forward is -Z, so crouching moves head toward -Z and keeps ankles above ground
		assertTrue(headPos.z < -0.05f, "Expected crouch to lean spine toward -Z, got z=" + headPos.z);
		assertTrue(crouchFootPos.y >= restFootPos.y - 0.015f, "Crouching ankles should not sink below ground, restY=" + restFootPos.y + ", crouchY=" + crouchFootPos.y);
		assertEquals(0f, inst.localScales[2].x, 1e-6f);
	}

	@Test
	void walkSpeedSmoothsGradually() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		VrmPoseState pose = new VrmPoseState();
		pose.walkSpeed = 1.0f;
		pose.walkPosition = 1.5f;
		pose.deltaSeconds = 1f / 60f;
		VrmPoseSolver.solve(inst, pose, false);
		float firstFrame = inst.smoothedWalkSpeed;
		assertTrue(firstFrame > 0f && firstFrame < 0.5f, "Expected smooth ramp-up, got " + firstFrame);

		for (int i = 0; i < 25; i++) {
			pose.walkPosition += 0.2f;
			VrmPoseSolver.solve(inst, pose, false);
		}
		assertTrue(inst.smoothedWalkSpeed > 0.9f, "Expected walk speed to converge toward 1.0");
	}

	@Test
	void elbowBendsForwardInBothVrmVersionsDuringWalk() {
		for (VrmVersion version : VrmVersion.values()) {
			VrmModelData model = createTestSkeleton(version);
			VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

			VrmPoseState pose = new VrmPoseState();
			pose.walkSpeed = 1.0f;
			pose.walkPosition = 0.0f;
			pose.deltaSeconds = 1f / 30f;
			for (int i = 0; i < 15; i++) {
				VrmPoseSolver.solve(inst, pose, false);
			}

			Vector3f elbowPos = new Vector3f();
			Vector3f handPos = new Vector3f();
			inst.worldMatrices[4].getTranslation(elbowPos);
			inst.worldMatrices[7].getTranslation(handPos);

			// Forward in VRM 0.x is -Z, forward in VRM 1.0 is +Z
			if (version == VrmVersion.VRM_0_X) {
				assertTrue(handPos.z < elbowPos.z - 0.05f, "VRM 0.x hand should bend forward (-Z), handZ=" + handPos.z + ", elbowZ=" + elbowPos.z);
			} else {
				assertTrue(handPos.z > elbowPos.z + 0.05f, "VRM 1.0 hand should bend forward (+Z), handZ=" + handPos.z + ", elbowZ=" + elbowPos.z);
			}
		}
	}

	@Test
	void passengerSitsLowerAndSwimAndElytraLookForward() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		VrmPoseState sitPose = new VrmPoseState();
		sitPose.isPassenger = true;
		VrmPoseSolver.solve(inst, sitPose, false);
		Vector3f hipsPos = new Vector3f();
		inst.worldMatrices[0].getTranslation(hipsPos);
		assertTrue(hipsPos.y > 0.72f && hipsPos.y < 0.80f, "Sitting hips should sit cleanly on seat surface (~0.76m), got " + hipsPos.y);

		sitPose.sitOffsetY = 0.15f;
		VrmPoseSolver.solve(inst, sitPose, false);
		Vector3f raisedHipsPos = new Vector3f();
		inst.worldMatrices[0].getTranslation(raisedHipsPos);
		assertEquals(hipsPos.y + 0.15f, raisedHipsPos.y, 1e-4f, "sitOffsetY should shift sitting hips vertically");

		VrmSkeletonInstance swimInst = new VrmSkeletonInstance(model);
		VrmPoseState swimPose = new VrmPoseState();
		swimPose.swimAmount = 1.0f;
		swimPose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 15; i++) {
			swimPose.ageInTicks += 1f;
			VrmPoseSolver.solve(swimInst, swimPose, false);
		}
		Vector3f swimHeadDir = new Vector3f(0f, 0f, -1f);
		swimInst.worldMatrices[2].transformDirection(swimHeadDir);
		assertTrue(swimHeadDir.y > 0.35f, "Swimming head should pitch upward relative to torso, dir=" + swimHeadDir);

		// Verify swimming frog kick spreads left knee outward (-X in VRM 0.x), never crossing inward
		Vector3f leftHipPos = new Vector3f();
		Vector3f leftKneePos = new Vector3f();
		swimInst.worldMatrices[8].getTranslation(leftHipPos);
		swimInst.worldMatrices[9].getTranslation(leftKneePos);
		assertTrue(leftKneePos.x <= leftHipPos.x + 1e-4f, "Swimming left knee should spread outward (-X), hipX=" + leftHipPos.x + ", kneeX=" + leftKneePos.x);

		VrmSkeletonInstance flyInst = new VrmSkeletonInstance(model);
		VrmPoseState flyPose = new VrmPoseState();
		flyPose.isFallFlying = true;
		flyPose.fallFlyingScale = 1.0f;
		flyPose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 15; i++) {
			flyPose.ageInTicks += 1f;
			VrmPoseSolver.solve(flyInst, flyPose, false);
		}
		Vector3f flyHeadDir = new Vector3f(0f, 0f, -1f);
		flyInst.worldMatrices[2].transformDirection(flyHeadDir);
		assertTrue(flyHeadDir.y > 0.45f, "Elytra gliding head should pitch upward relative to torso, dir=" + flyHeadDir);

		Vector3f shoulderPos = new Vector3f();
		Vector3f handPos = new Vector3f();
		flyInst.worldMatrices[3].getTranslation(shoulderPos);
		flyInst.worldMatrices[7].getTranslation(handPos);
		assertTrue(handPos.z > shoulderPos.z + 0.05f, "Elytra arms should sweep backward (+Z in VRM 0.x)");

		// Bow drawing: torso turns sideways (+yaw left), right hand points forward (-Z), left elbow pulls back (+Z)
		VrmSkeletonInstance bowInst = new VrmSkeletonInstance(model);
		VrmPoseState bowPose = new VrmPoseState();
		bowPose.rightArmPose = VrmPoseState.ArmPose.BOW;
		bowPose.ticksUsingItem = 20;
		VrmPoseSolver.solve(bowInst, bowPose, false);
		Vector3f bowShoulder = new Vector3f();
		Vector3f bowElbow = new Vector3f();
		Vector3f bowDrawHand = new Vector3f();
		bowInst.worldMatrices[3].getTranslation(bowShoulder);
		bowInst.worldMatrices[4].getTranslation(bowElbow);
		bowInst.worldMatrices[7].getTranslation(bowDrawHand);
		assertTrue(bowElbow.z > bowShoulder.z + 0.08f, "Full bow draw should pull draw elbow back (+Z), elbow=" + bowElbow);
		assertTrue(bowDrawHand.z > -0.15f && bowDrawHand.x > bowElbow.x, "Draw hand should pull inward near cheek, hand=" + bowDrawHand);

		// Crossbow charge: left loading hand moves up (+Y) and right (+X) from start to end of charge
		VrmSkeletonInstance cbStart = new VrmSkeletonInstance(model);
		VrmPoseState cbStartPose = new VrmPoseState();
		cbStartPose.rightArmPose = VrmPoseState.ArmPose.CROSSBOW_CHARGE;
		cbStartPose.ticksUsingItem = 0;
		cbStartPose.maxCrossbowChargeDuration = 25f;
		VrmPoseSolver.solve(cbStart, cbStartPose, false);
		Vector3f startHand = new Vector3f();
		cbStart.worldMatrices[7].getTranslation(startHand);

		VrmSkeletonInstance cbEnd = new VrmSkeletonInstance(model);
		VrmPoseState cbEndPose = new VrmPoseState();
		cbEndPose.rightArmPose = VrmPoseState.ArmPose.CROSSBOW_CHARGE;
		cbEndPose.ticksUsingItem = 25;
		cbEndPose.maxCrossbowChargeDuration = 25f;
		VrmPoseSolver.solve(cbEnd, cbEndPose, false);
		Vector3f endHand = new Vector3f();
		cbEnd.worldMatrices[7].getTranslation(endHand);
		assertTrue(endHand.y > startHand.y + 0.05f && endHand.x > startHand.x + 0.05f,
				"Crossbow loading hand should move up and right along barrel, start=" + startHand + ", end=" + endHand);

		// Running / Sprinting: dedicated forward lean & tight ~90deg elbow pump
		VrmSkeletonInstance walkInst = new VrmSkeletonInstance(model);
		VrmPoseState walkPose = new VrmPoseState();
		walkPose.walkSpeed = 0.8f;
		walkPose.walkPosition = 0.0f;
		walkPose.deltaSeconds = 1f / 30f;

		VrmSkeletonInstance runInst = new VrmSkeletonInstance(model);
		VrmPoseState runPose = new VrmPoseState();
		runPose.walkSpeed = 1.0f;
		runPose.isSprinting = true;
		runPose.walkPosition = 0.0f;
		runPose.deltaSeconds = 1f / 30f;

		for (int i = 0; i < 15; i++) {
			VrmPoseSolver.solve(walkInst, walkPose, false);
			VrmPoseSolver.solve(runInst, runPose, false);
		}
		Vector3f walkHead = new Vector3f();
		Vector3f runHead = new Vector3f();
		walkInst.worldMatrices[2].getTranslation(walkHead);
		runInst.worldMatrices[2].getTranslation(runHead);
		assertTrue(runHead.z < walkHead.z - 0.06f, "Sprinting should lean torso further forward (-Z) than walking");
		assertTrue(runInst.smoothedSprint > 0.85f, "Sprinting should ramp up smoothedSprint");

		// Airborne jump: suppresses running leg oscillation and raises left knee / spreads arms
		VrmSkeletonInstance jumpInst = new VrmSkeletonInstance(model);
		VrmPoseState jumpPose = new VrmPoseState();
		jumpPose.onGround = false;
		jumpPose.verticalVelocity = 0.42f;
		jumpPose.walkSpeed = 1.0f;
		jumpPose.isSprinting = true;
		jumpPose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 10; i++) {
			VrmPoseSolver.solve(jumpInst, jumpPose, false);
		}
		Vector3f jumpHip = new Vector3f();
		Vector3f jumpKnee = new Vector3f();
		jumpInst.worldMatrices[8].getTranslation(jumpHip);
		jumpInst.worldMatrices[9].getTranslation(jumpKnee);
		assertTrue(jumpInst.smoothedAir > 0.9f, "Jumping should activate smoothedAir");
		assertTrue(jumpKnee.z < jumpHip.z - 0.10f, "Jumping lead knee should tuck forward (-Z), knee=" + jumpKnee);

		// Attack while running: arm swing should stay within natural strike arc (not shoot above head)
		VrmSkeletonInstance atkInst = new VrmSkeletonInstance(model);
		VrmPoseState atkPose = new VrmPoseState();
		atkPose.walkSpeed = 1.0f;
		atkPose.isSprinting = true;
		atkPose.attackProgress = 0.5f;
		atkPose.attackMainHand = false; // left hand attack
		atkPose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 10; i++) {
			VrmPoseSolver.solve(atkInst, atkPose, false);
		}
		Vector3f atkShoulder = new Vector3f();
		Vector3f atkElbow = new Vector3f();
		atkInst.worldMatrices[3].getTranslation(atkShoulder);
		atkInst.worldMatrices[4].getTranslation(atkElbow);
		assertTrue(atkElbow.z < atkShoulder.z - 0.05f && atkElbow.y < atkShoulder.y + 0.15f,
				"Attacking while running should strike forward cleanly without shooting above head, elbow=" + atkElbow);
	}

	@Test
	void springBonePreservesLengthAndRespectsCollider() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		// Place a sphere collider right where the hair tail wants to rest
		model.springBoneData.colliders.add(
				new VrmSpringBoneData.Collider(1, new Vector3f(0f, 0.15f, 0f), new Vector3f(), 0.25f, false)
		);
		VrmSpringBoneData.ColliderGroup cg = new VrmSpringBoneData.ColliderGroup();
		cg.colliderIndices.add(0);
		model.springBoneData.colliderGroups.add(cg);

		VrmSpringBoneData.SpringChain chain = new VrmSpringBoneData.SpringChain("hair", -1);
		chain.colliderGroupIndices.add(0);
		chain.joints.add(new VrmSpringBoneData.Joint(5, 0.03f, 0.5f, 1.0f, new Vector3f(0f, -1f, 0f), 0.3f));
		model.springBoneData.chains.add(chain);

		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);
		VrmPoseState pose = new VrmPoseState();
		pose.deltaSeconds = 1f / 60f;
		for (int frame = 0; frame < 10; frame++) {
			VrmPoseSolver.solve(inst, pose, true);
		}

		SpringBoneSolver.JointState js = inst.springState.chainJoints.get(0).get(0);
		Vector3f rootPos = new Vector3f();
		inst.worldMatrices[5].getTranslation(rootPos);
		assertEquals(js.boneLength, js.currentTail.distance(rootPos), 1e-3f);

		Vector3f colWorld = new Vector3f();
		inst.worldMatrices[1].transformPosition(new Vector3f(0f, 0.15f, 0f), colWorld);
		assertTrue(js.currentTail.distance(colWorld) >= 0.25f + 0.03f - 1e-3f,
				"Tail should stay pushed outside collider radius");
	}

	@Test
	void bustSpringBoneOnlyMovesVerticallyUnderLateralMovement() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmNodeData bust = new VrmNodeData(11, "J_Sec_L_Bust1");
		bust.parentIndex = 1; // under spine/chest
		bust.restTranslation.set(-0.08f, 0.22f, -0.10f);
		bust.children.add(12);
		bust.computeRestLocalMatrix();

		VrmNodeData bustTip = new VrmNodeData(12, "J_Sec_L_Bust1_end");
		bustTip.parentIndex = 11;
		bustTip.restTranslation.set(0f, 0f, -0.10f);
		bustTip.computeRestLocalMatrix();

		model.nodes.add(bust);
		model.nodes.add(bustTip);
		model.topologicalNodeOrder.add(11);
		model.topologicalNodeOrder.add(12);

		VrmSpringBoneData.SpringChain bustChain = new VrmSpringBoneData.SpringChain("Bust", -1);
		bustChain.joints.add(new VrmSpringBoneData.Joint(11, 0.02f, 1.0f, 0.5f, new Vector3f(0f, -1f, 0f), 0.4f));
		model.springBoneData.chains.add(bustChain);

		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);
		assertTrue(inst.springState.chainVerticalOnly.get(0), "Bust chain should be detected as verticalOnly");

		VrmPoseState pose = new VrmPoseState();
		pose.deltaSeconds = 1f / 60f;
		pose.worldX = 0.0;
		VrmPoseSolver.solve(inst, pose, true);
		float initialX = inst.springState.chainJoints.get(0).get(0).currentTail.x;

		// Simulate strong lateral X movement
		for (int f = 1; f <= 10; f++) {
			pose.worldX += 0.35;
			VrmPoseSolver.solve(inst, pose, true);
		}
		float afterLateralX = inst.springState.chainJoints.get(0).get(0).currentTail.x;
		assertEquals(initialX, afterLateralX, 1e-4f, "Bust spring tail should not drift sideways in X");
	}

	@Test
	void cpuSkinnerAppliesMorphTargetsAndSkinMatrix() {
		VrmModelData model = new VrmModelData(VrmVersion.VRM_0_X, "SkinTest", "T", "1".repeat(64));
		VrmNodeData joint = new VrmNodeData(0, "joint");
		joint.restTranslation.set(0f, 1f, 0f);
		joint.meshIndex = 0;
		joint.skinIndex = 0;
		joint.computeRestLocalMatrix();
		model.nodes.add(joint);
		model.topologicalNodeOrder.add(0);

		VrmMeshData mesh = new VrmMeshData("body");
		VrmMeshData.Primitive prim = new VrmMeshData.Primitive(
				new float[]{1f, 0f, 0f},
				new float[]{0f, 1f, 0f},
				new float[]{0f, 0f},
				new int[]{0, 0, 0, 0},
				new float[]{1f, 0f, 0f, 0f},
				new int[]{0, 0, 0},
				-1
		);
		prim.morphTargets.add(new VrmMeshData.MorphTarget(
				new float[]{0.5f, 0f, 0f},
				new float[]{0f, 0f, 0f}
		));
		mesh.primitives.add(prim);
		model.meshes.add(mesh);

		model.skins.add(new VrmSkinData(new int[]{0}, new Matrix4f[]{new Matrix4f()}, 0));
		VrmExpressionData happy = new VrmExpressionData("happy", false);
		happy.morphBinds.add(new VrmExpressionData.MorphBind(0, 0, 1.0f));
		model.expressions.put("happy", happy);

		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);
		assertFalse(inst.headVertexMasks.get(0).get(0)[0], "Non-head joint should not be marked as head vertex");
		inst.updateWorldMatrices();
		inst.updateSkinMatrices();
		inst.expressionWeights.put("happy", 1.0f);

		CpuSkinner.skinAll(inst);
		VrmSkeletonInstance.SkinnedPrimitiveBuffer out = inst.skinnedBuffers.get(0).get(0);
		// x = 1.0 + 0.5 (morph) = 1.5; y = 0 + 1.0 (joint translation) = 1.0
		assertEquals(1.5f, out.positions[0], 1e-5f);
		assertEquals(1.0f, out.positions[1], 1e-5f);
		assertEquals(0.0f, out.positions[2], 1e-5f);
	}

	@Test
	void headVertexMaskMarksHeadWeightedVertices() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmMeshData mesh = new VrmMeshData("merged");
		VrmMeshData.Primitive prim = new VrmMeshData.Primitive(
				new float[]{0, 1.5f, 0, 0, 0.9f, 0},
				new float[]{0, 0, -1, 0, 0, -1},
				new float[]{0, 0, 0, 0},
				new int[]{0, 0, 0, 0, 1, 0, 0, 0},
				new float[]{1, 0, 0, 0, 1, 0, 0, 0},
				new int[]{0, 1, 0},
				-1
		);
		mesh.primitives.add(prim);
		model.meshes.add(mesh);
		model.nodes.get(1).meshIndex = 0;
		model.nodes.get(1).skinIndex = 0;
		model.skins.add(new VrmSkinData(new int[]{2, 0}, new Matrix4f[]{new Matrix4f(), new Matrix4f()}, 0)); // joint 0 = head(2), joint 1 = hips(0)

		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);
		assertTrue(inst.headVertexMasks.get(0).get(0)[0], "Head-weighted vertex should be masked flat");
		assertFalse(inst.headVertexMasks.get(0).get(0)[1], "Hips-weighted vertex should keep shading");
	}

	@Test
	void retargetsExternalModPoseForBothVrmVersions() {
		for (VrmVersion ver : new VrmVersion[]{VrmVersion.VRM_0_X, VrmVersion.VRM_1_0}) {
			VrmModelData model = createTestSkeleton(ver);
			VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

			// 1. Identity Epic Fight rest pose (arms hanging straight down) should pull T-pose VRM arms down (-Y)
			ExternalPoseData restExt = new ExternalPoseData();
			restExt.armsRestPoseDown = true;
			restExt.worldDeltaRotations.put(HumanoidBone.HIPS, new Quaternionf());
			restExt.worldDeltaRotations.put(HumanoidBone.SPINE, new Quaternionf());
			restExt.worldDeltaRotations.put(HumanoidBone.CHEST, new Quaternionf());
			restExt.worldDeltaRotations.put(HumanoidBone.LEFT_UPPER_ARM, new Quaternionf());
			restExt.worldDeltaRotations.put(HumanoidBone.LEFT_LOWER_ARM, new Quaternionf());

			VrmPoseSolver.solveExternalPose(inst, new VrmPoseState(), restExt, false);
			Vector3f shoulder = new Vector3f();
			Vector3f elbow = new Vector3f();
			inst.worldMatrices[3].getTranslation(shoulder);
			inst.worldMatrices[4].getTranslation(elbow);
			assertTrue(elbow.y < shoulder.y - 0.25f,
					"External identity rest pose should hang VRM arm straight down for " + ver + ", shoulder=" + shoulder + ", elbow=" + elbow);

			// 2. 90 deg forward arm swing in Epic Fight (-Z forward => RotX(+90 deg) maps -Y down to -Z forward)
			ExternalPoseData swingExt = new ExternalPoseData();
			swingExt.armsRestPoseDown = true;
			swingExt.worldDeltaRotations.put(HumanoidBone.HIPS, new Quaternionf());
			swingExt.worldDeltaRotations.put(HumanoidBone.LEFT_UPPER_ARM, new Quaternionf().rotateX((float) (Math.PI / 2.0)));
			swingExt.worldDeltaRotations.put(HumanoidBone.LEFT_LOWER_ARM, new Quaternionf().rotateX((float) (Math.PI / 2.0)));
			swingExt.rootTranslation.set(0.0f, 0.18f, -0.18f);

			VrmPoseSolver.solveExternalPose(inst, new VrmPoseState(), swingExt, false);
			inst.worldMatrices[3].getTranslation(shoulder);
			inst.worldMatrices[4].getTranslation(elbow);
			float expectedForwardZ = (ver == VrmVersion.VRM_1_0) ? 1.0f : -1.0f;
			assertTrue((elbow.z - shoulder.z) * expectedForwardZ > 0.25f,
					"External 90deg forward swing should point arm forward for " + ver + ", shoulder=" + shoulder + ", elbow=" + elbow);

			Vector3f hipsPos = new Vector3f();
			inst.worldMatrices[0].getTranslation(hipsPos);
			assertTrue(hipsPos.y > 1.0f, "Positive root Y translation should lift hips for " + ver + ", hips=" + hipsPos);
		}
	}

	@Test
	void twoHandedExternalPoseAlignsLeftHandToRelativeGrip() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		// Add right arm chain (nodes 10, 11, 12) so both hands exist for two-handed IK
		int chestIdx = 1;
		int rUpperIdx = model.nodes.size();
		VrmNodeData rUpper = new VrmNodeData(rUpperIdx, "rightUpperArm");
		rUpper.parentIndex = chestIdx;
		rUpper.restTranslation.set(0.11f, 0.25f, 0.0f);
		model.nodes.add(rUpper);
		model.nodes.get(chestIdx).children.add(rUpperIdx);

		int rLowerIdx = model.nodes.size();
		VrmNodeData rLower = new VrmNodeData(rLowerIdx, "rightLowerArm");
		rLower.parentIndex = rUpperIdx;
		rLower.restTranslation.set(0.22f, 0.0f, 0.0f);
		model.nodes.add(rLower);
		rUpper.children.add(rLowerIdx);

		int rHandIdx = model.nodes.size();
		VrmNodeData rHand = new VrmNodeData(rHandIdx, "rightHand");
		rHand.parentIndex = rLowerIdx;
		rHand.restTranslation.set(0.22f, 0.0f, 0.0f);
		model.nodes.add(rHand);
		rLower.children.add(rHandIdx);

		model.humanoidBones.put(HumanoidBone.RIGHT_UPPER_ARM, rUpperIdx);
		model.humanoidBones.put(HumanoidBone.RIGHT_LOWER_ARM, rLowerIdx);
		model.humanoidBones.put(HumanoidBone.RIGHT_HAND, rHandIdx);
		for (int idx : new int[]{rUpperIdx, rLowerIdx, rHandIdx}) {
			model.nodes.get(idx).computeRestLocalMatrix();
			model.topologicalNodeOrder.add(idx);
		}

		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		// Simulate ng_great_idle where FK left arm swings far across (+X) past right hand,
		// while Epic Fight's Tool_L is 0.28m to the left/below Tool_R on the greatsword handle.
		ExternalPoseData ext = new ExternalPoseData();
		ext.armsRestPoseDown = true;
		ext.worldDeltaRotations.put(HumanoidBone.HIPS, new Quaternionf());
		ext.worldDeltaRotations.put(HumanoidBone.SPINE, new Quaternionf());
		ext.worldDeltaRotations.put(HumanoidBone.CHEST, new Quaternionf());
		ext.worldDeltaRotations.put(HumanoidBone.RIGHT_UPPER_ARM, new Quaternionf().rotateZ(0.6f).rotateX(0.4f));
		ext.worldDeltaRotations.put(HumanoidBone.RIGHT_LOWER_ARM, new Quaternionf().rotateX(1.2f));
		ext.worldDeltaRotations.put(HumanoidBone.RIGHT_HAND, new Quaternionf().rotateX(1.2f));
		// Left arm aggressively swung across chest (+X)
		ext.worldDeltaRotations.put(HumanoidBone.LEFT_UPPER_ARM, new Quaternionf().rotateZ(1.1f).rotateX(0.5f));
		ext.worldDeltaRotations.put(HumanoidBone.LEFT_LOWER_ARM, new Quaternionf().rotateZ(1.4f));
		ext.worldDeltaRotations.put(HumanoidBone.LEFT_HAND, new Quaternionf().rotateZ(1.4f));
		ext.hasEfHandPositions = true;
		ext.efChestPos.set(0.0f, 1.114f, 0.0f);
		ext.efRightToolPos.set(0.439f, 1.396f, -0.355f);
		ext.efLeftToolPos.set(0.231f, 1.236f, -0.461f);

		VrmPoseSolver.solveExternalPose(inst, new VrmPoseState(), ext, false);
		Vector3f rightHandPos = inst.worldMatrices[rHandIdx].getTranslation(new Vector3f());
		Vector3f leftShoulderPos = inst.worldMatrices[3].getTranslation(new Vector3f());
		Vector3f leftElbowPos = inst.worldMatrices[4].getTranslation(new Vector3f());
		Vector3f leftHandPos = inst.worldMatrices[7].getTranslation(new Vector3f());

		// Left hand must stay to the left (-X) of right hand instead of overshooting past +X
		assertTrue(leftHandPos.x < rightHandPos.x - 0.05f,
				"Two-handed IK should pull left hand back onto handle (-X of right hand), left=" + leftHandPos + ", right=" + rightHandPos);
		// Left elbow must bend outward (-X of left hand) and downward (-Y), never inverted across the chest
		assertTrue(leftElbowPos.x < leftHandPos.x - 0.05f,
				"Left elbow should bend outward (-X of hand), elbow=" + leftElbowPos + ", hand=" + leftHandPos);
		assertTrue(leftElbowPos.y < leftShoulderPos.y,
				"Left elbow should stay below shoulder (-Y), elbow=" + leftElbowPos + ", shoulder=" + leftShoulderPos);

		// Also verify behind-the-back clasped hands stay centered behind back instead of poking out opposite waist
		ExternalPoseData backExt = new ExternalPoseData();
		backExt.armsRestPoseDown = true;
		backExt.worldDeltaRotations.put(HumanoidBone.HIPS, new Quaternionf());
		backExt.worldDeltaRotations.put(HumanoidBone.SPINE, new Quaternionf());
		backExt.worldDeltaRotations.put(HumanoidBone.CHEST, new Quaternionf());
		backExt.worldDeltaRotations.put(HumanoidBone.RIGHT_UPPER_ARM, new Quaternionf().rotateX(-0.6f).rotateZ(-0.5f));
		backExt.worldDeltaRotations.put(HumanoidBone.RIGHT_LOWER_ARM, new Quaternionf().rotateX(-0.6f).rotateZ(-1.1f));
		backExt.worldDeltaRotations.put(HumanoidBone.RIGHT_HAND, new Quaternionf().rotateX(-0.6f).rotateZ(-1.1f));
		backExt.worldDeltaRotations.put(HumanoidBone.LEFT_UPPER_ARM, new Quaternionf().rotateX(-0.6f).rotateZ(0.5f));
		backExt.worldDeltaRotations.put(HumanoidBone.LEFT_LOWER_ARM, new Quaternionf().rotateX(-0.6f).rotateZ(1.1f));
		backExt.worldDeltaRotations.put(HumanoidBone.LEFT_HAND, new Quaternionf().rotateX(-0.6f).rotateZ(1.1f));
		backExt.hasEfHandPositions = true;
		backExt.efChestPos.set(0.0f, 1.114f, 0.0f);
		backExt.efRightToolPos.set(-0.02f, 0.95f, 0.28f);
		backExt.efLeftToolPos.set(0.02f, 0.95f, 0.28f);

		VrmPoseSolver.solveExternalPose(inst, new VrmPoseState(), backExt, false);
		Vector3f backRightHand = inst.worldMatrices[rHandIdx].getTranslation(new Vector3f());
		Vector3f backLeftHand = inst.worldMatrices[7].getTranslation(new Vector3f());
		Vector3f backRightElbow = inst.worldMatrices[rLowerIdx].getTranslation(new Vector3f());
		Vector3f backLeftElbow = inst.worldMatrices[4].getTranslation(new Vector3f());
		assertTrue(Math.abs(backRightHand.x) < 0.10f && backRightHand.z > 0.08f,
				"Right hand behind back should stay centered behind spine, got " + backRightHand);
		assertTrue(Math.abs(backLeftHand.x) < 0.10f && backLeftHand.z > 0.08f,
				"Left hand behind back should stay centered behind spine, got " + backLeftHand);
		assertTrue(backRightElbow.x > 0.08f && backLeftElbow.x < -0.08f,
				"Both elbows behind back should stay outward, rightEl=" + backRightElbow + ", leftEl=" + backLeftElbow);
	}

	@Test
	void proneCrawlStaysStillWhenStationaryAndAlternatesWhenMoving() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		// Stationary prone on land (isInWater == false, walkSpeed == 0): must NOT doggy-paddle with ageInTicks
		VrmPoseState pose = new VrmPoseState();
		pose.swimAmount = 1.0f;
		pose.isInWater = false;
		pose.walkSpeed = 0.0f;
		pose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 25; i++) {
			pose.ageInTicks += 1f;
			VrmPoseSolver.solve(inst, pose, false);
		}
		Vector3f handAtT1 = new Vector3f();
		Vector3f kneeAtT1 = new Vector3f();
		inst.worldMatrices[7].getTranslation(handAtT1);
		inst.worldMatrices[9].getTranslation(kneeAtT1);

		for (int i = 0; i < 20; i++) {
			pose.ageInTicks += 1f;
			VrmPoseSolver.solve(inst, pose, false);
		}
		Vector3f handAtT2 = new Vector3f();
		Vector3f kneeAtT2 = new Vector3f();
		inst.worldMatrices[7].getTranslation(handAtT2);
		inst.worldMatrices[9].getTranslation(kneeAtT2);

		assertTrue(handAtT1.distance(handAtT2) < 0.03f,
				"Stationary prone arm should stay steady (not doggy-paddle), drift=" + handAtT1.distance(handAtT2));
		assertTrue(kneeAtT1.distance(kneeAtT2) < 0.02f,
				"Stationary prone leg should stay steady (not frog-kick), drift=" + kneeAtT1.distance(kneeAtT2));

		// Moving while prone: arms and legs should actively crawl with walkPosition
		pose.walkSpeed = 1.0f;
		pose.walkPosition = 1.2f;
		for (int i = 0; i < 20; i++) {
			VrmPoseSolver.solve(inst, pose, false);
		}
		Vector3f crawlHandA = new Vector3f();
		inst.worldMatrices[7].getTranslation(crawlHandA);
		pose.walkPosition += 3.3f;
		VrmPoseSolver.solve(inst, pose, false);
		Vector3f crawlHandB = new Vector3f();
		inst.worldMatrices[7].getTranslation(crawlHandB);
		assertTrue(crawlHandA.distance(crawlHandB) > 0.05f,
				"Moving prone should animate alternating crawl arms, dist=" + crawlHandA.distance(crawlHandB));
	}

	@Test
	void taczGunPoseRaisesBothArmsAndAimsForwardOnAds() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		// Hip-fire TaCZ rifle hold: left support arm should raise forward (-Z in VRM 0.x)
		VrmPoseState hipPose = new VrmPoseState();
		hipPose.holdingGun = true;
		hipPose.rightArmPose = VrmPoseState.ArmPose.GUN_HOLD;
		hipPose.gunAimProgress = 0.0f;
		VrmPoseSolver.solve(inst, hipPose, false);
		Vector3f shoulderPos = new Vector3f();
		Vector3f leftHandHip = new Vector3f();
		inst.worldMatrices[3].getTranslation(shoulderPos);
		inst.worldMatrices[7].getTranslation(leftHandHip);
		assertTrue(leftHandHip.z < shoulderPos.z - 0.15f,
				"TaCZ hip-fire should raise support hand forward (-Z), handZ=" + leftHandHip.z + ", shoulderZ=" + shoulderPos.z);

		// ADS aiming straight ahead: hand should rise higher toward eye/shoulder level
		VrmPoseState adsPose = new VrmPoseState();
		adsPose.holdingGun = true;
		adsPose.rightArmPose = VrmPoseState.ArmPose.GUN_HOLD;
		adsPose.gunAimProgress = 1.0f;
		VrmPoseSolver.solve(inst, adsPose, false);
		Vector3f leftHandAds = new Vector3f();
		inst.worldMatrices[7].getTranslation(leftHandAds);
		assertTrue(leftHandAds.y > leftHandHip.y + 0.03f,
				"TaCZ ADS should raise gun higher than hip-fire, adsY=" + leftHandAds.y + ", hipY=" + leftHandHip.y);
	}

	@Test
	void frontHairLockAndBodyCollisionWorkInForge() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		int bangsRootIdx = model.nodes.size();
		VrmNodeData bangsRoot = new VrmNodeData(bangsRootIdx, "HairJoint-a01");
		bangsRoot.parentIndex = 2;
		bangsRoot.restTranslation.set(0.02f, 0.10f, -0.08f);
		int bangsTipIdx = bangsRootIdx + 1;
		bangsRoot.children.add(bangsTipIdx);
		bangsRoot.computeRestLocalMatrix();

		VrmNodeData bangsTip = new VrmNodeData(bangsTipIdx, "HairJoint-a02");
		bangsTip.parentIndex = bangsRootIdx;
		bangsTip.restTranslation.set(0f, -0.10f, -0.01f);
		bangsTip.computeRestLocalMatrix();

		int backRootIdx = bangsTipIdx + 1;
		VrmNodeData backRoot = new VrmNodeData(backRootIdx, "BackHair_01");
		backRoot.parentIndex = 2;
		backRoot.restTranslation.set(0f, -0.05f, 0.14f);
		int backTipIdx = backRootIdx + 1;
		backRoot.children.add(backTipIdx);
		backRoot.computeRestLocalMatrix();

		VrmNodeData backTip = new VrmNodeData(backTipIdx, "BackHair_02");
		backTip.parentIndex = backRootIdx;
		backTip.restTranslation.set(0f, -0.35f, 0f);
		backTip.computeRestLocalMatrix();

		model.nodes.get(2).children.add(bangsRootIdx);
		model.nodes.get(2).children.add(backRootIdx);
		model.nodes.add(bangsRoot);
		model.nodes.add(bangsTip);
		model.nodes.add(backRoot);
		model.nodes.add(backTip);
		model.topologicalNodeOrder.add(bangsRootIdx);
		model.topologicalNodeOrder.add(bangsTipIdx);
		model.topologicalNodeOrder.add(backRootIdx);
		model.topologicalNodeOrder.add(backTipIdx);

		VrmSpringBoneData.SpringChain bangsChain = new VrmSpringBoneData.SpringChain("HairGroup_0", -1);
		bangsChain.joints.add(new VrmSpringBoneData.Joint(bangsRootIdx, 0.01f, 0.5f, 0.3f, new Vector3f(0f, -1f, 0f), 0.5f));
		model.springBoneData.chains.add(bangsChain);

		VrmSpringBoneData.SpringChain backChain = new VrmSpringBoneData.SpringChain("BackHair", -1);
		backChain.joints.add(new VrmSpringBoneData.Joint(backRootIdx, 0.02f, 0.2f, 0.1f, new Vector3f(0f, -1f, 0f), 0.2f));
		model.springBoneData.chains.add(backChain);

		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);
		assertTrue(inst.springState.chainFrontHair.get(0));
		assertTrue(inst.springState.chainIsHair.get(1));

		VrmPoseState pose = new VrmPoseState();
		pose.deltaSeconds = 1f / 30f;
		for (int f = 0; f < 10; f++) {
			pose.worldZ -= 0.4;
			VrmPoseSolver.solve(inst, pose, true);
		}
		assertEquals(0f, inst.localRotations[bangsRootIdx].angle(), 1e-4f);
		assertTrue(inst.springState.chainJoints.get(1).get(0).currentTail.z > 0.08f);
	}

	@Test
	void taczCrouchDropsToOneKneeWhenStationaryAndWalksWhenMoving() {
		VrmModelData model = createTestSkeleton(VrmVersion.VRM_0_X);
		VrmSkeletonInstance inst = new VrmSkeletonInstance(model);

		// Right-handed shooter crouched & stationary with TaCZ gun -> left leg raised forward into kneeling stance
		VrmPoseState kneelPose = new VrmPoseState();
		kneelPose.holdingGun = true;
		kneelPose.rightArmPose = VrmPoseState.ArmPose.GUN_HOLD;
		kneelPose.isCrouching = true;
		kneelPose.walkSpeed = 0.0f;
		kneelPose.deltaSeconds = 1f / 30f;
		for (int i = 0; i < 20; i++) {
			VrmPoseSolver.solve(inst, kneelPose, false);
		}
		Vector3f hipsKneel = inst.worldMatrices[0].getTranslation(new Vector3f());
		Vector3f leftKneeKneel = inst.worldMatrices[9].getTranslation(new Vector3f());
		// Left knee should be forward (-Z in VRM 0.x) and nearly at hip height in kneeling stance
		assertTrue(leftKneeKneel.z < hipsKneel.z - 0.30f,
				"Kneeling front (left) knee should extend forward (-Z), kneeZ=" + leftKneeKneel.z + ", hipsZ=" + hipsKneel.z);
		assertTrue(hipsKneel.y < 0.62f && hipsKneel.y > 0.42f,
				"Kneeling hips should drop cleanly to one-knee height (~0.52m), got " + hipsKneel.y);

		// Moving while crouched with TaCZ gun -> transitions smoothly into crouch-walk
		kneelPose.walkSpeed = 0.7f;
		kneelPose.walkPosition = 0.5f;
		for (int i = 0; i < 20; i++) {
			VrmPoseSolver.solve(inst, kneelPose, false);
		}
		Vector3f walkKneeA = inst.worldMatrices[9].getTranslation(new Vector3f());
		kneelPose.walkPosition += 3.0f;
		VrmPoseSolver.solve(inst, kneelPose, false);
		Vector3f walkKneeB = inst.worldMatrices[9].getTranslation(new Vector3f());
		assertTrue(walkKneeA.distance(walkKneeB) > 0.05f,
				"Crouch-walking with TaCZ gun should stride legs smoothly, dist=" + walkKneeA.distance(walkKneeB));
	}
}
