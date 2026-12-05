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

    private final Map<ServerPlayer, PlungingLeap> leaps = new WeakHashMap<>();

    @SubscribeEvent
    public void onBreathEffectAdded(MobEffectEvent.Added event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !DragonDebuff.DRAGON_BREATH_ILLNESS.matches(event.getEffectInstance())) return;

        Entity source = event.getEffectSource();
        UUID owner = findDragonOwner(source);
        if (owner != null) {
            player.getPersistentData().putUUID(BREATH_OWNER, owner);
        } else if (event.getOldEffectInstance() == null) {
            player.getPersistentData().remove(BREATH_OWNER);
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
        if (!player.isAlive() || player.isSpectator()) {
            clearLeap(player);
            return;
        }

        if (DragonDebuff.STALACTITE_CURSE.isActive(player)) dropStalactite(player);
        if (DragonDebuff.DRAGON_BREATH_ILLNESS.isActive(player)) {
            emitBreath(player);
        } else {
            player.getPersistentData().remove(BREATH_OWNER);
        }
        if (DragonDebuff.PLUNGING_LEAP.isActive(player)) {
            leaps.computeIfAbsent(player, ignored -> new PlungingLeap()).tick(player);
        } else {
            clearLeap(player);
        }
    }

    @SubscribeEvent
    public void onLeapFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        PlungingLeap leap = leaps.get(player);
        if (leap != null && leap.isDiving() && DragonDebuff.PLUNGING_LEAP.isActive(player)) {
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

    private void clearLeap(ServerPlayer player) {
        if (leaps.remove(player) != null) PlungingLeap.removeDiveGravity(player);
    }

    @SubscribeEvent
    public void onStalactiteLoaded(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof FallingBlockEntity block
                && block.getTags().contains(FALLING_STALACTITE_TAG)) {
            block.disableDrop();
        }
    }

    private static void dropStalactite(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        FallingBlockEntity block;
        try {
            // Create the falling entity directly without replacing a block at its spawn point.
            block = FALLING_BLOCK_CONSTRUCTOR.newInstance(level,
                    player.getX(), player.getY() + STALACTITE_HEIGHT, player.getZ(), FALLING_STALACTITE);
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

    private static void emitBreath(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        CompoundTag data = player.getPersistentData();
        EnderDragon dragon = null;
        if (data.hasUUID(BREATH_OWNER)) {
            if (!(level.getEntity(data.getUUID(BREATH_OWNER)) instanceof EnderDragon source)
                    || !source.isAlive() || source.getHealth() <= 0) return;
            dragon = source;
        }

        Vec3 direction = player.getLookAngle();
        Vec3 mouth = player.getEyePosition().add(0, -0.22, 0);
        if (player.tickCount % 2 == 0) showBreathCone(player, mouth, direction);
        DamageSource breath = level.damageSources().dragonBreath();
        DamageSource damage = dragon == null ? breath : new DamageSource(breath.typeHolder(), dragon);
        hurtInCone(player, dragon, mouth, direction, damage);

        if (direction.y >= 0 || player.tickCount % 10 != 0) return;
        BlockHitResult surface = trace(player, mouth, mouth.add(direction.scale(BREATH_RANGE)));
        if (surface.getType() == HitResult.Type.BLOCK && surface.getDirection() == Direction.UP) {
            addBreathCloud(level, dragon, surface.getLocation());
        }
    }

    private static void showBreathCone(ServerPlayer player, Vec3 mouth, Vec3 direction) {
        Vec3 side = Vec3.directionFromRotation(0, player.getYRot() + 90);
        Vec3 up = direction.cross(side);
        double rotation = player.tickCount * 0.6;
        for (double depth = 0.5; depth <= BREATH_RANGE; depth += 1.5) {
            Vec3 center = mouth.add(direction.scale(depth));
            double radius = depth * BREATH_SPREAD;
            for (int i = 0; i < 3; i++) {
                double angle = rotation + depth + i * Math.PI * 2 / 3;
                double sampleRadius = (i == 0 ? 0.30 : 0.92) * radius;
                Vec3 point = center.add(side.scale(Math.cos(angle) * sampleRadius))
                        .add(up.scale(Math.sin(angle) * sampleRadius));
                if (trace(player, mouth, point).getType() == HitResult.Type.MISS) {
                    player.serverLevel().sendParticles(ParticleTypes.DRAGON_BREATH,
                            point.x, point.y, point.z, 1, 0, 0, 0, 0.02);
                }
            }
        }
    }

    private static void hurtInCone(ServerPlayer player, EnderDragon dragon, Vec3 mouth, Vec3 direction,
                                   DamageSource damage) {
        for (LivingEntity target : player.serverLevel().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(BREATH_RANGE / Math.cos(BREATH_HALF_ANGLE)),
                entity -> entity != player && entity != dragon && entity.isAlive() && !entity.isSpectator())) {
            AABB box = target.getBoundingBox();
            double closestDepth = Mth.clamp(box.getCenter().subtract(mouth).dot(direction), 0, BREATH_RANGE);
            Vec3 axisPoint = mouth.add(direction.scale(closestDepth));
            Vec3 closest = new Vec3(Mth.clamp(axisPoint.x, box.minX, box.maxX),
                    Mth.clamp(axisPoint.y, box.minY, box.maxY), Mth.clamp(axisPoint.z, box.minZ, box.maxZ));
            Vec3 offset = closest.subtract(mouth);
            double depth = offset.dot(direction);
            double radius = depth * BREATH_SPREAD;
            if (depth < 0 || depth > BREATH_RANGE || offset.lengthSqr() - depth * depth > radius * radius
                    || trace(player, mouth, closest).getType() != HitResult.Type.MISS) continue;
            target.hurt(damage, 4.0F);
        }
    }

    private static BlockHitResult trace(ServerPlayer player, Vec3 from, Vec3 to) {
        return player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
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
