package com.strongest.enderdragon.event;

import com.strongest.enderdragon.effect.DragonDebuff;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

public final class DragonAilmentHandler {
    private static final String BREATH_OWNER = "StrongestEnderDragonBreathIllnessOwner";
    private static final String FALLING_STALACTITE_TAG = "StrongestEnderDragonFallingStalactite";
    private static final double BREATH_RANGE = 5.5;
    private static final double BREATH_HALF_ANGLE = Math.toRadians(24);
    private static final double BREATH_SPREAD = Math.tan(BREATH_HALF_ANGLE);
    private static final int BREATH_CLOUD_DURATION = 60;
    private static final int STALACTITE_HEIGHT = 8;
    private static final BlockState FALLING_STALACTITE = Blocks.POINTED_DRIPSTONE.defaultBlockState()
            .setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN);
    private static final Constructor<FallingBlockEntity> FALLING_BLOCK_CONSTRUCTOR =
            ObfuscationReflectionHelper.findConstructor(FallingBlockEntity.class,
                    Level.class, double.class, double.class, double.class, BlockState.class);

    private final Map<LivingEntity, PlungingLeap> leaps = new WeakHashMap<>();

    @SubscribeEvent
    public void onBreathEffectAdded(MobEffectEvent.Added event) {
        LivingEntity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel) || !(entity instanceof ServerPlayer || entity instanceof Mob)
                || !DragonDebuff.DRAGON_BREATH_ILLNESS.matches(event.getEffectInstance())) return;

        Entity source = event.getEffectSource();
        UUID owner = findDragonOwner(source);
        if (owner != null) {
            entity.getPersistentData().putUUID(BREATH_OWNER, owner);
        } else if (event.getOldEffectInstance() == null) {
            entity.getPersistentData().remove(BREATH_OWNER);
        }
    }

    private static UUID findDragonOwner(Entity source) {
        if (source instanceof EnderDragon dragon) return dragon.getUUID();
        if (source instanceof Projectile projectile && projectile.getOwner() instanceof EnderDragon dragon) {
            return dragon.getUUID();
        }
        return source == null ? null : DragonAttackHandler.cloudOwner(source);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !(event.player instanceof ServerPlayer player)) return;
        tickAilments(player, player.serverLevel());
    }

    @SubscribeEvent
    public void onMobTick(LivingTickEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level) {
            tickAilments(mob, level);
        }
    }

    private void tickAilments(LivingEntity entity, ServerLevel level) {
        if (!entity.isAlive() || entity.isSpectator()) {
            clearLeap(entity);
            return;
        }

        if (DragonDebuff.STALACTITE_CURSE.isActive(entity)) dropStalactite(entity, level);
        if (DragonDebuff.DRAGON_BREATH_ILLNESS.isActive(entity)) {
            emitBreath(entity, level);
        } else {
            entity.getPersistentData().remove(BREATH_OWNER);
        }
        if (DragonDebuff.PLUNGING_LEAP.isActive(entity)) {
            leaps.computeIfAbsent(entity, ignored -> new PlungingLeap()).tick(entity, level);
        } else {
            clearLeap(entity);
        }
    }

    @SubscribeEvent
    public void onLeapFall(LivingFallEvent event) {
        LivingEntity entity = event.getEntity();
        PlungingLeap leap = leaps.get(entity);
        if (leap != null && leap.isDiving() && DragonDebuff.PLUNGING_LEAP.isActive(entity)) {
            event.setDamageMultiplier(event.getDamageMultiplier() * PlungingLeap.FALL_DAMAGE_MULTIPLIER);
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clearLeap(player);
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clearLeap(player);
    }

    private void clearLeap(LivingEntity entity) {
        if (leaps.remove(entity) != null) PlungingLeap.removeDiveGravity(entity);
    }

    @SubscribeEvent
    public void onStalactiteLoaded(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof FallingBlockEntity block
                && block.getTags().contains(FALLING_STALACTITE_TAG)) {
            block.disableDrop();
        }
    }

    private static void dropStalactite(LivingEntity entity, ServerLevel level) {
        FallingBlockEntity block;
        try {
            // Create the falling entity directly without replacing a block at its spawn point.
            block = FALLING_BLOCK_CONSTRUCTOR.newInstance(level,
                    entity.getX(), entity.getY() + STALACTITE_HEIGHT, entity.getZ(), FALLING_STALACTITE);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot spawn the falling stalactite", e);
        }
        block.addTag(FALLING_STALACTITE_TAG);
        block.disableDrop();
        block.dropItem = false;
        // Match a vanilla stalactite consisting of a single pointed dripstone.
        block.setHurtsEntities(6.0F, 40);
        level.addFreshEntity(block);
    }

    private static void emitBreath(LivingEntity entity, ServerLevel level) {
        CompoundTag data = entity.getPersistentData();
        EnderDragon dragon = null;
        if (data.hasUUID(BREATH_OWNER)) {
            if (!(level.getEntity(data.getUUID(BREATH_OWNER)) instanceof EnderDragon source)
                    || !source.isAlive() || source.getHealth() <= 0) return;
            dragon = source;
        }

        float yaw = entity instanceof Mob ? entity.getYHeadRot() : entity.getYRot();
        Vec3 direction = Vec3.directionFromRotation(entity.getXRot(), yaw);
        Vec3 mouth = entity.getEyePosition().add(0, -0.22, 0);
        if (entity.tickCount % 2 == 0) showBreathCone(entity, level, mouth, direction, yaw);
        DamageSource breath = level.damageSources().dragonBreath();
        DamageSource damage = dragon == null ? breath : new DamageSource(breath.typeHolder(), dragon);
        hurtInCone(entity, level, dragon, mouth, direction, damage);

        if (direction.y >= 0 || entity.tickCount % 10 != 0) return;
        BlockHitResult surface = trace(entity, mouth, mouth.add(direction.scale(BREATH_RANGE)));
        if (surface.getType() == HitResult.Type.BLOCK && surface.getDirection() == Direction.UP) {
            addBreathCloud(level, dragon, surface.getLocation());
        }
    }

    private static void showBreathCone(LivingEntity entity, ServerLevel level, Vec3 mouth, Vec3 direction, float yaw) {
        Vec3 side = Vec3.directionFromRotation(0, yaw + 90);
        Vec3 up = direction.cross(side);
        double rotation = entity.tickCount * 0.6;
        for (double depth = 0.5; depth <= BREATH_RANGE; depth += 1.5) {
            Vec3 center = mouth.add(direction.scale(depth));
            double radius = depth * BREATH_SPREAD;
            for (int i = 0; i < 3; i++) {
                double angle = rotation + depth + i * Math.PI * 2 / 3;
                double sampleRadius = (i == 0 ? 0.30 : 0.92) * radius;
                Vec3 point = center.add(side.scale(Math.cos(angle) * sampleRadius))
                        .add(up.scale(Math.sin(angle) * sampleRadius));
                if (trace(entity, mouth, point).getType() == HitResult.Type.MISS) {
                    level.sendParticles(ParticleTypes.DRAGON_BREATH,
                            point.x, point.y, point.z, 1, 0, 0, 0, 0.02);
                }
            }
        }
    }

    private static void hurtInCone(LivingEntity entity, ServerLevel level, EnderDragon dragon,
                                   Vec3 mouth, Vec3 direction, DamageSource damage) {
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
                entity.getBoundingBox().inflate(BREATH_RANGE / Math.cos(BREATH_HALF_ANGLE)),
                target -> target != entity && target != dragon && target.isAlive() && !target.isSpectator())) {
            AABB box = target.getBoundingBox();
            double closestDepth = Mth.clamp(box.getCenter().subtract(mouth).dot(direction), 0, BREATH_RANGE);
            Vec3 axisPoint = mouth.add(direction.scale(closestDepth));
            Vec3 closest = new Vec3(Mth.clamp(axisPoint.x, box.minX, box.maxX),
                    Mth.clamp(axisPoint.y, box.minY, box.maxY), Mth.clamp(axisPoint.z, box.minZ, box.maxZ));
            Vec3 offset = closest.subtract(mouth);
            double depth = offset.dot(direction);
            double radius = depth * BREATH_SPREAD;
            if (depth < 0 || depth > BREATH_RANGE || offset.lengthSqr() - depth * depth > radius * radius
                    || trace(entity, mouth, closest).getType() != HitResult.Type.MISS) continue;
            target.hurt(damage, 4.0F);
        }
    }

    private static BlockHitResult trace(LivingEntity entity, Vec3 from, Vec3 to) {
        return entity.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
    }

    private static void addBreathCloud(ServerLevel level, EnderDragon dragon, Vec3 location) {
        AreaEffectCloud cloud = new AreaEffectCloud(level, location.x, location.y + 0.02, location.z);
        cloud.addTag(DragonAttackHandler.BREATH_ILLNESS_CLOUD_TAG);
        if (dragon != null) cloud.setOwner(dragon);
        cloud.setParticle(ParticleTypes.DRAGON_BREATH);
        cloud.setWaitTime(0);
        cloud.setRadius(1.5F);
        cloud.setDuration(BREATH_CLOUD_DURATION);
        cloud.addEffect(new MobEffectInstance(MobEffects.HARM, 1));
        level.addFreshEntity(cloud);
    }
}
