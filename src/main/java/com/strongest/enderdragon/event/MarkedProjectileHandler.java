package com.strongest.enderdragon.event;

import com.strongest.enderdragon.effect.DragonDebuff;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

public final class MarkedProjectileHandler {
    private static final String MARKED_HIT_TICK = "StrongestEnderDragonMarkedHitTick";
    // These SRG members let us invoke the projectile's own impact, even for its shooter.
    private static final Method ON_HIT =
            ObfuscationReflectionHelper.findMethod(Projectile.class, "m_6532_", HitResult.class);
    private static final Field ARROW_IN_GROUND =
            ObfuscationReflectionHelper.findField(AbstractArrow.class, "f_36703_");

    private final Set<LivingEntity> markedEntities = Collections.newSetFromMap(new WeakHashMap<>());

    @SubscribeEvent
    public void onMarkAdded(MobEffectEvent.Added event) {
        LivingEntity entity = event.getEntity();
        if (entity.level() instanceof ServerLevel && canBeMarked(entity)
                && DragonDebuff.PROJECTILE_MARK.matches(event.getEffectInstance())) {
            markedEntities.add(entity);
        }
    }

    @SubscribeEvent
    public void onMarkedEntityLoaded(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof LivingEntity entity
                && canBeMarked(entity) && DragonDebuff.PROJECTILE_MARK.isActive(entity)) {
            markedEntities.add(entity);
        }
    }

    @SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        markedEntities.removeIf(entity -> !hasActiveMark(entity));
        List<LivingEntity> targets = markedTargets(level);
        if (targets.isEmpty()) return;

        List<Projectile> projectiles = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Projectile projectile && canRedirect(projectile)) {
                projectiles.add(projectile);
            }
        }
        // Resolve impacts outside the entity iteration because hits may spawn or discard entities.
        for (Projectile projectile : projectiles) {
            LivingEntity target = findTarget(projectile, targets);
            if (target != null && canRedirect(projectile)) impact(projectile, target);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onProjectileImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level) || !canRedirect(projectile)) return;

        LivingEntity target = findTarget(projectile, markedTargets(level));
        if (target == null) return;
        if (event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() == target) {
            recordImpactTick(projectile);
            return;
        }
        event.setCanceled(true);
        impact(projectile, target);
    }

    private List<LivingEntity> markedTargets(ServerLevel level) {
        return markedEntities.stream()
                .filter(entity -> entity.level() == level && !entity.isSpectator() && hasActiveMark(entity))
                .toList();
    }

    private static boolean canBeMarked(LivingEntity entity) {
        return entity instanceof ServerPlayer || entity instanceof Mob;
    }

    private static boolean hasActiveMark(LivingEntity entity) {
        return entity.isAlive() && !entity.isRemoved() && DragonDebuff.PROJECTILE_MARK.isActive(entity);
    }

    private static LivingEntity findTarget(Projectile projectile, List<LivingEntity> targets) {
        Entity shooter = projectile.getOwner();
        LivingEntity closest = null;
        double closestDistance = Double.POSITIVE_INFINITY;
        for (LivingEntity target : targets) {
            if (target.level() != projectile.level() || target.isSpectator() || !hasActiveMark(target)) continue;
            if (target == shooter) return target;
            double distance = projectile.distanceToSqr(target);
            if (distance < closestDistance) {
                closest = target;
                closestDistance = distance;
            }
        }
        return closest;
    }

    private static boolean canRedirect(Projectile projectile) {
        CompoundTag data = projectile.getPersistentData();
        if (projectile.isRemoved() || (data.contains(MARKED_HIT_TICK, Tag.TAG_LONG)
                && data.getLong(MARKED_HIT_TICK) == projectile.level().getGameTime())) return false;
        if (!(projectile instanceof AbstractArrow arrow)) return true;
        try {
            return !arrow.isNoPhysics() && !ARROW_IN_GROUND.getBoolean(arrow);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read whether an arrow is in flight", e);
        }
    }

    private static void recordImpactTick(Projectile projectile) {
        // Avoid recursion and duplicate impacts in the same tick. A projectile still in flight
        // after bouncing or piercing can be redirected again during the next tick.
        projectile.getPersistentData().putLong(MARKED_HIT_TICK, projectile.level().getGameTime());
    }

    private static void impact(Projectile projectile, LivingEntity target) {
        recordImpactTick(projectile);
        Vec3 from = projectile.position();
        Vec3 velocity = projectile.getDeltaMovement();
        Vec3 center = target.getBoundingBox().getCenter();
        Vec3 incoming = center.subtract(from).normalize();
        if (incoming.lengthSqr() == 0) incoming = velocity.normalize();
        Vec3 impactPosition = center.subtract(incoming.scale(0.35));
        projectile.setPos(impactPosition.x, impactPosition.y, impactPosition.z);
        projectile.setDeltaMovement(incoming.scale(velocity.length()));

        EntityHitResult hit = new EntityHitResult(target, center);
        ProjectileImpactEvent.ImpactResult result = ForgeEventFactory.onProjectileImpactResult(projectile, hit);
        if (projectile.isRemoved()) return;
        if (result == ProjectileImpactEvent.ImpactResult.SKIP_ENTITY) {
            projectile.setPos(from.x, from.y, from.z);
            projectile.setDeltaMovement(velocity);
            return;
        }
        if (result == ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE) {
            projectile.discard();
            return;
        }
        if (result == ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT && projectile instanceof AbstractArrow arrow) {
            arrow.setPierceLevel((byte) 0);
        }

        try {
            ON_HIT.invoke(projectile, hit);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot resolve the marked projectile impact", e);
        }
    }
}
