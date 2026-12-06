package com.zen.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.*;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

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
    private float targetCooldownThreshold = 0.95f;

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
            currentReactionDelay = 120 + random.nextInt(161); 
            targetCooldownThreshold = 0.85f + (random.nextFloat() * 0.13f);
        }

        if (lockedTarget == null) return;

        if (mc.player.distanceTo(lockedTarget) > MAX_REACH) return;
        if (!hasLineOfSight(mc, lockedTarget)) return;

        if (System.currentTimeMillis() - targetAcquiredTime < currentReactionDelay) {
            return;
        }

        if (!isCooldownReady(mc)) return;

        boolean targetBlocking = lockedTarget.isBlocking();
        boolean critWindow = isInCritWindow(mc);
        boolean hasAxe = mc.player.getMainHandStack().getItem() instanceof AxeItem;
        boolean inShieldDropWindow = (System.currentTimeMillis() - shieldDropWindowStart) < (1500 + random.nextInt(1001));

        if (targetBlocking) {
            if (inShieldDropWindow) {
                attack(mc, lockedTarget);
                return;
            }
            if (hasAxe && critWindow) {
                attack(mc, lockedTarget);
            }
            return;
        }

        attack(mc, lockedTarget);
    }

    public static void onAttackPacket(PlayerEntity player, Entity target) {
        if (MinecraftClient.getInstance().player == null) return;
        
        Vec3d eye = player.getEyePos();
        Vec3d targetVec = target.getPos().add(0, target.getHeight() * 0.8, 0);
        Vec3d dir = targetVec.subtract(eye).normalize();
        
        float exactYaw = (float) (Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90.0F);
        float exactPitch = (float) -Math.toDegrees(Math.asin(dir.y));
        
        float currentYaw = player.getYaw();
        float currentPitch = player.getPitch();
        
        float deltaYaw = MathHelper.wrapDegrees(exactYaw - currentYaw);
        float deltaPitch = exactPitch - currentPitch;
        
        float spoofYaw = currentYaw + MathHelper.clamp(deltaYaw, -20.0f, 20.0f);
        float spoofPitch = currentPitch + MathHelper.clamp(deltaPitch, -15.0f, 15.0f);

        if (MinecraftClient.getInstance().getNetworkHandler() != null) {
            MinecraftClient.getInstance().getNetworkHandler().sendPacket(
                new PlayerMoveC2SPacket.LookAndOnGround(spoofYaw, spoofPitch, player.isOnGround(), player.isHorizontalCollision())
            );
        }
    }

    private LivingEntity getCrosshairTarget(MinecraftClient mc) {
        double reach = MAX_REACH;
        Vec3d eye = mc.player.getEyePos();
        Vec3d look = mc.player.getRotationVec(1.0f);

        BlockHitResult blockHit = mc.world.raycast(new RaycastContext(
                eye, eye.add(look.multiply(reach)),
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                mc.player
        ));

        double maxDist = reach;
        if (blockHit.getType() != HitResult.Type.MISS) {
            maxDist = Math.min(maxDist, eye.distanceTo(blockHit.getPos()));
        }

        EntityHitResult entityHit = ProjectileUtil.raycast(
                mc.player,
                eye,
                eye.add(look.multiply(maxDist)),
                mc.player.getBoundingBox().expand(maxDist),
                e -> e instanceof LivingEntity
                        && e != mc.player
                        && !e.isSpectator()
                        && e.isAlive(),
                maxDist * maxDist
        );

        if (entityHit != null && entityHit.getEntity() instanceof LivingEntity le) {
            if (le instanceof PlayerEntity || le instanceof MobEntity) {
                return le;
            }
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
                && !mc.player.hasStatusEffect(StatusEffects.BLINDNESS);
    }

    private boolean isCooldownReady(MinecraftClient mc) {
        ItemStack stack = mc.player.getMainHandStack();
        Item item = stack.getItem();
        if (isWeapon(item)) {
            return mc.player.getAttackCooldownProgress(0.5f) >= targetCooldownThreshold;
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
        targetCooldownThreshold = 0.85f + (random.nextFloat() * 0.13f);
    }
}
