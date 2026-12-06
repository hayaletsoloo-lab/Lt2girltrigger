package com.zen.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Optional;
import java.util.Random;

public class Triggerbot {
    private boolean enabled = false;
    private LivingEntity lockedTarget = null;
    private long shieldDropWindowStart = 0L;
    private boolean wasBlocking = false;
    private int swordCooldownTicks = 100;

    private final Random random = new Random();
    private long targetAcquiredTime = 0L;
    private long currentReactionDelay = 0L;
    private float targetCooldownThreshold = 0.90f;

    private static final double MAX_LOCK_DISTANCE = 15.0;
    private static final double MAX_REACH = 3.0;
    private static final int SWORD_COOLDOWN_TICKS = 13;

    public boolean isEnabled() { return enabled; }

    public void toggle() {
        enabled = !enabled;
        if (!enabled) reset();
    }

    private void reset() {
        lockedTarget = null;
        wasBlocking = false;
        shieldDropWindowStart = 0L;
        swordCooldownTicks = 100;
        targetAcquiredTime = 0L;
    }

    public void onEndTick(MinecraftClient mc) {
        if (!enabled) return;
        if (mc.player == null || mc.world == null) return;
        if (mc.currentScreen != null) return;
        if (mc.player.isDead() || mc.player.getHealth() <= 0.0f) return;

        // Kendi işlemlerini yaparken (yemek yeme, kalkan tutma vb.) vurmayı engelle
        if (mc.player.isUsingItem() || mc.player.isBlocking()) {
            lockedTarget = null;
            targetAcquiredTime = 0;
            return;
        }

        if (swordCooldownTicks < 100) swordCooldownTicks++;

        boolean blockingNow = mc.player.isBlocking();
        if (wasBlocking && !blockingNow) {
            shieldDropWindowStart = System.currentTimeMillis();
            currentReactionDelay = 0;
        }
        wasBlocking = blockingNow;

        LivingEntity crosshairTarget = getCrosshairTarget(mc);

        if (lockedTarget != null) {
            if (!lockedTarget.isAlive() || lockedTarget.isRemoved() 
                    || mc.player.distanceTo(lockedTarget) > MAX_LOCK_DISTANCE
                    || !hasLineOfSight(mc, lockedTarget)) {
                lockedTarget = null;
                targetAcquiredTime = 0;
            }
        }

        if (lockedTarget == null && crosshairTarget != null) {
            lockedTarget = crosshairTarget;
            targetAcquiredTime = System.currentTimeMillis();
            currentReactionDelay = 150 + random.nextInt(101); 
            targetCooldownThreshold = 0.80f + (random.nextFloat() * 0.10f);
        }

        if (lockedTarget == null) return;

        LivingEntity currentCrosshair = getCrosshairTarget(mc);
        if (currentCrosshair != lockedTarget) return;

        if (mc.player.distanceTo(lockedTarget) > MAX_REACH) return;
        if (!hasLineOfSight(mc, lockedTarget)) return;

        if (System.currentTimeMillis() - targetAcquiredTime < currentReactionDelay) {
            return;
        }

        if (!isCooldownReady(mc)) return;

        boolean targetBlocking = lockedTarget.isBlocking();
        boolean hasAxe = mc.player.getMainHandStack().getItem() instanceof AxeItem;
        boolean inShieldDropWindow = (System.currentTimeMillis() - shieldDropWindowStart) < (1500 + random.nextInt(1001));

        if (targetBlocking) {
            // Balta varsa direkt vur (kalkanı kır)
            if (hasAxe) {
                attack(mc, lockedTarget);
                return;
            }
            // Balta yoksa ve 1-2 saniyelik kalkan kırma penceresi aktifse vur
            if (inShieldDropWindow) {
                attack(mc, lockedTarget);
            }
            // Pencere bittiyse veya yoksa vurma, bekle.
            return;
        }

        // Rakip kalkan tutmuyorsa normal vur
        attack(mc, lockedTarget);
    }

    private LivingEntity getCrosshairTarget(MinecraftClient mc) {
        Entity camera = mc.getCameraEntity();
        if (camera == null) return null;

        double reach = MAX_REACH;
        Vec3d eyePos = camera.getEyePos();
        Vec3d lookVec = camera.getRotationVec(1.0f);
        Vec3d endPos = eyePos.add(lookVec.multiply(reach));

        BlockHitResult blockHit = mc.world.raycast(new RaycastContext(
                eyePos, endPos,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                camera
        ));

        if (blockHit.getType() != HitResult.Type.MISS) {
            reach = eyePos.distanceTo(blockHit.getPos());
        }

        Box searchBox = new Box(eyePos, eyePos.add(lookVec.multiply(reach))).expand(1.0);
        EntityHitResult hitResult = null;
        double closestDist = Double.MAX_VALUE;

        for (Entity entity : mc.world.getOtherEntities(camera, searchBox, e -> e instanceof LivingEntity && !e.isSpectator() && e.isAlive())) {
            Box entityBox = entity.getBoundingBox().expand(entity.getTargetingMargin());
            Optional<Vec3d> hitVec = entityBox.raycast(eyePos, endPos);
            
            if (hitVec.isPresent()) {
                double dist = eyePos.distanceTo(hitVec.get());
                if (dist < closestDist) {
                    closestDist = dist;
                    hitResult = new EntityHitResult(entity, hitVec.get());
                }
            }
        }

        if (hitResult != null && hitResult.getEntity() instanceof LivingEntity le) {
            return le;
        }
        return null;
    }

    private boolean hasLineOfSight(MinecraftClient mc, LivingEntity target) {
        Vec3d eye = mc.player.getEyePos();
        Vec3d targetCenter = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
        double dist = eye.distanceTo(targetCenter);
        Vec3d dir = targetCenter.subtract(eye).normalize();

        BlockHitResult blockHit = mc.world.raycast(new RaycastContext(
                eye, eye.add(dir.multiply(dist)),
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                mc.player
        ));

        return blockHit.getType() == HitResult.Type.MISS
                || eye.distanceTo(blockHit.getPos()) >= dist - 0.2;
    }

    private boolean isInCritWindow(MinecraftClient mc) {
        return mc.player.fallDistance > 0.0f
                && !mc.player.isOnGround()
                && !mc.player.isClimbing()
                && !mc.player.isTouchingWater()
                && !mc.player.isInLava()
                && !mc.player.hasVehicle()
                && !mc.player.hasStatusEffect(StatusEffects.BLINDNESS)
                && !mc.player.isSleeping()
                && !mc.player.isSwimming();
    }

    private boolean isCooldownReady(MinecraftClient mc) {
        ItemStack stack = mc.player.getMainHandStack();
        Item item = stack.getItem();
        
        if (isWeapon(item)) {
            float progress = mc.player.getAttackCooldownProgress(0.5f);
            return progress >= targetCooldownThreshold;
        }
        return swordCooldownTicks >= (SWORD_COOLDOWN_TICKS + random.nextInt(3)); 
    }

    private boolean isWeapon(Item item) {
        return item instanceof SwordItem
                || item instanceof AxeItem
                || item instanceof PickaxeItem
                || item instanceof ShovelItem
                || item instanceof HoeItem;
    }

    private void attack(MinecraftClient mc, LivingEntity target) {
        if (mc.interactionManager == null) return;
        
        mc.interactionManager.attackEntity(mc.player, target);
        mc.player.swingHand(Hand.MAIN_HAND);

        swordCooldownTicks = 0;
        targetAcquiredTime = 0;
        targetCooldownThreshold = 0.80f + (random.nextFloat() * 0.10f);
    }
}
