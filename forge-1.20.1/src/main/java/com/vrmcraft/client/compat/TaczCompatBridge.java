package com.vrmcraft.client.compat;

import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.animation.VrmPoseState;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;

/**
 * Reflection-based soft-compatibility bridge for TaCZ (Timeless and Classics Zero) on Forge 1.20.1.
 * Extracts gun type (rifle/pistol), aiming progress (ADS), tactical sprint, reload state, and recoil
 * without requiring TaCZ at compile time.
 */
public final class TaczCompatBridge {
	private static boolean initialized = false;
	private static boolean taczAvailable = false;

	private static Class<?> iGunClass;
	private static Method iGunGetOrNull;
	private static Method iGunGetGunId;

	private static Method timelessGetCommonGunIndex;
	private static Method commonGunIndexGetType;

	private static Method gunOperatorFromLiving;
	private static Method opGetSynAimingProgress;
	private static Method opGetSynIsAiming;
	private static Method opGetSynSprintTime;
	private static Method opGetSynReloadState;
	private static Method reloadStateGetStateType;
	private static Method reloadStateTypeIsReloading;
	private static Method opGetSynShootCoolDown;

	private static boolean warnedError = false;

	private TaczCompatBridge() {
	}

	private static void ensureInit() {
		if (initialized) {
			return;
		}
		initialized = true;
		try {
			iGunClass = Class.forName("com.tacz.guns.api.item.IGun");
			iGunGetOrNull = iGunClass.getMethod("getIGunOrNull", ItemStack.class);
			iGunGetGunId = iGunClass.getMethod("getGunId", ItemStack.class);

			try {
				Class<?> timelessApi = Class.forName("com.tacz.guns.api.TimelessAPI");
				timelessGetCommonGunIndex = timelessApi.getMethod("getCommonGunIndex", ResourceLocation.class);
				Class<?> commonGunIndex = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
				commonGunIndexGetType = commonGunIndex.getMethod("getType");
			} catch (Throwable ignored) {
				// Optional: gun type falls back to rifle
			}

			try {
				Class<?> iGunOp = Class.forName("com.tacz.guns.api.entity.IGunOperator");
				gunOperatorFromLiving = iGunOp.getMethod("fromLivingEntity", LivingEntity.class);
				opGetSynAimingProgress = findMethod(iGunOp, "getSynAimingProgress");
				opGetSynIsAiming = findMethod(iGunOp, "getSynIsAiming");
				opGetSynSprintTime = findMethod(iGunOp, "getSynSprintTime");
				opGetSynReloadState = findMethod(iGunOp, "getSynReloadState");
				opGetSynShootCoolDown = findMethod(iGunOp, "getSynShootCoolDown");
			} catch (Throwable ignored) {
				// Optional: operator state falls back to hip-fire
			}

			taczAvailable = true;
			VrmCraftMod.LOGGER.info("VRMCraft: TaCZ (Timeless and Classics Zero) compatibility bridge enabled");
		} catch (Throwable ignored) {
			taczAvailable = false;
		}
	}

	private static Method findMethod(Class<?> cls, String name) {
		try {
			return cls.getMethod(name);
		} catch (Throwable ignored) {
			return null;
		}
	}

	/**
	 * Returns true if the given ItemStack is a TaCZ firearm.
	 */
	public static boolean isTaczGun(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		ensureInit();
		if (taczAvailable && iGunGetOrNull != null) {
			try {
				if (iGunGetOrNull.invoke(null, stack) != null) {
					return true;
				}
			} catch (Throwable ignored) {
			}
		}
		ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
		if (id != null && "tacz".equals(id.getNamespace())) {
			String path = id.getPath().toLowerCase(Locale.ROOT);
			return path.contains("gun");
		}
		return false;
	}

	/**
	 * Populates TaCZ gun pose fields on {@link VrmPoseState} if the player is holding a TaCZ gun.
	 */
	public static void populateGunPose(AbstractClientPlayer player, VrmPoseState pose) {
		if (player == null || pose == null) {
			return;
		}
		ItemStack mainStack = player.getMainHandItem();
		if (!isTaczGun(mainStack)) {
			return;
		}

		pose.holdingGun = true;
		boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT;
		if (mainRight) {
			pose.rightArmPose = VrmPoseState.ArmPose.GUN_HOLD;
		} else {
			pose.leftArmPose = VrmPoseState.ArmPose.GUN_HOLD;
		}

		if (!taczAvailable) {
			return;
		}

		try {
			Object iGun = iGunGetOrNull != null ? iGunGetOrNull.invoke(null, mainStack) : null;
			if (iGun != null && iGunGetGunId != null && timelessGetCommonGunIndex != null && commonGunIndexGetType != null) {
				Object gunIdObj = iGunGetGunId.invoke(iGun, mainStack);
				if (gunIdObj instanceof ResourceLocation gunId) {
					Object opt = timelessGetCommonGunIndex.invoke(null, gunId);
					if (opt instanceof Optional<?> optional && optional.isPresent()) {
						Object typeObj = commonGunIndexGetType.invoke(optional.get());
						if (typeObj instanceof String typeStr) {
							String lower = typeStr.toLowerCase(Locale.ROOT);
							pose.gunIsPistol = lower.contains("pistol");
						}
					}
				}
			}

			if (gunOperatorFromLiving != null) {
				Object op = gunOperatorFromLiving.invoke(null, player);
				if (op != null) {
					if (opGetSynAimingProgress != null) {
						Object val = opGetSynAimingProgress.invoke(op);
						if (val instanceof Number n) {
							pose.gunAimProgress = Math.max(0f, Math.min(1f, n.floatValue()));
						}
					} else if (opGetSynIsAiming != null && Boolean.TRUE.equals(opGetSynIsAiming.invoke(op))) {
						pose.gunAimProgress = 1.0f;
					}

					if (opGetSynSprintTime != null) {
						Object val = opGetSynSprintTime.invoke(op);
						if (val instanceof Number n) {
							pose.gunSprintTime = Math.max(0f, Math.min(1f, n.floatValue()));
						}
					}

					if (opGetSynReloadState != null) {
						Object reloadState = opGetSynReloadState.invoke(op);
						if (reloadState != null) {
							if (reloadStateGetStateType == null) {
								reloadStateGetStateType = findMethod(reloadState.getClass(), "getStateType");
							}
							if (reloadStateGetStateType != null) {
								Object stateType = reloadStateGetStateType.invoke(reloadState);
								if (stateType != null) {
									if (reloadStateTypeIsReloading == null) {
										reloadStateTypeIsReloading = findMethod(stateType.getClass(), "isReloading");
									}
									if (reloadStateTypeIsReloading != null) {
										pose.gunReloading = Boolean.TRUE.equals(reloadStateTypeIsReloading.invoke(stateType));
									}
								}
							}
						}
					}

					if (opGetSynShootCoolDown != null) {
						Object val = opGetSynShootCoolDown.invoke(op);
						if (val instanceof Number n) {
							long cd = n.longValue();
							if (cd > 0L) {
								pose.gunRecoil = Math.max(0f, Math.min(1f, cd / 120.0f));
							}
						}
					}
				}
			}
		} catch (Throwable t) {
			if (!warnedError) {
				warnedError = true;
				VrmCraftMod.LOGGER.warn("VRMCraft: TaCZ state extraction warning: {}", t.toString());
			}
		}
	}
}
