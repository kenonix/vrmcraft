package com.vrmcraft.client.compat;

import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.client.render.VrmRenderStateExt;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;

/**
 * Reflection-based soft-compatibility bridge for TaCZ (Timeless and Classics Zero) on Fabric 26.3.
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
				for (Method m : timelessApi.getMethods()) {
					if ("getCommonGunIndex".equals(m.getName()) && m.getParameterCount() == 1) {
						timelessGetCommonGunIndex = m;
						break;
					}
				}
				Class<?> commonGunIndex = Class.forName("com.tacz.guns.resource.index.CommonGunIndex");
				commonGunIndexGetType = commonGunIndex.getMethod("getType");
			} catch (Throwable ignored) {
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
			}

			taczAvailable = true;
			VrmCraftMod.LOGGER.info("VRMCraft: TaCZ compatibility bridge enabled (Fabric 26.3)");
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
		Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
		if (id != null && "tacz".equals(id.getNamespace())) {
			return id.getPath().toLowerCase(Locale.ROOT).contains("gun");
		}
		return false;
	}

	public static void extractToRenderState(AbstractClientPlayer player, VrmRenderStateExt ext) {
		ext.vrmcraft$setHoldingGun(false);
		ext.vrmcraft$setGunIsPistol(false);
		ext.vrmcraft$setGunAimProgress(0f);
		ext.vrmcraft$setGunSprintTime(0f);
		ext.vrmcraft$setGunReloading(false);
		ext.vrmcraft$setGunRecoil(0f);

		if (player == null) {
			return;
		}
		ItemStack mainStack = player.getMainHandItem();
		if (!isTaczGun(mainStack)) {
			return;
		}

		ext.vrmcraft$setHoldingGun(true);
		if (!taczAvailable) {
			return;
		}

		try {
			Object iGun = iGunGetOrNull != null ? iGunGetOrNull.invoke(null, mainStack) : null;
			if (iGun != null && iGunGetGunId != null && timelessGetCommonGunIndex != null && commonGunIndexGetType != null) {
				Object gunIdObj = iGunGetGunId.invoke(iGun, mainStack);
				if (gunIdObj != null) {
					Object opt = timelessGetCommonGunIndex.invoke(null, gunIdObj);
					if (opt instanceof Optional<?> optional && optional.isPresent()) {
						Object typeObj = commonGunIndexGetType.invoke(optional.get());
						if (typeObj instanceof String typeStr) {
							ext.vrmcraft$setGunIsPistol(typeStr.toLowerCase(Locale.ROOT).contains("pistol"));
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
							ext.vrmcraft$setGunAimProgress(Math.max(0f, Math.min(1f, n.floatValue())));
						}
					} else if (opGetSynIsAiming != null && Boolean.TRUE.equals(opGetSynIsAiming.invoke(op))) {
						ext.vrmcraft$setGunAimProgress(1.0f);
					}

					if (opGetSynSprintTime != null) {
						Object val = opGetSynSprintTime.invoke(op);
						if (val instanceof Number n) {
							ext.vrmcraft$setGunSprintTime(Math.max(0f, Math.min(1f, n.floatValue())));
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
										ext.vrmcraft$setGunReloading(Boolean.TRUE.equals(reloadStateTypeIsReloading.invoke(stateType)));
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
								ext.vrmcraft$setGunRecoil(Math.max(0f, Math.min(1f, cd / 120.0f)));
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
