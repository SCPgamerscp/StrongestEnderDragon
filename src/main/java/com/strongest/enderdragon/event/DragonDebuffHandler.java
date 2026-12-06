package com.strongest.enderdragon.event;

import com.strongest.enderdragon.effect.DragonDebuff;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Squid;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class DragonDebuffHandler {
    private static final float REDUCED_MULTIPLIER = 0.2F;
    private static final int REPULSION_INTERVAL = 100;
    private static final String REPULSION_TICKS = "StrongestEnderDragonRepulsionTicks";
    private static final String STUN_PAUSED_AI = "StrongestEnderDragonStunPausedAi";

    @SubscribeEvent
    public void onHeal(LivingHealEvent event) {
        if (!event.getEntity().level().isClientSide() && DragonDebuff.LIFE_EATER.isActive(event.getEntity())) {
            event.setAmount(event.getAmount() * REDUCED_MULTIPLIER);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void onHurt(LivingHurtEvent event) {
        DamageSource source = event.getSource();
        if (event.getEntity().level().isClientSide() || !(source.getEntity() instanceof LivingEntity attacker)
                || !DragonDebuff.REVERSE_SCALE_CURSE.isActive(attacker)) return;
        // Vanilla melee already reads ATTACK_DAMAGE. Scale attributed projectiles and spell damage here.
        if (source.getDirectEntity() == attacker && (source.is(DamageTypes.PLAYER_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO))) return;

        event.setAmount(event.getAmount() * REDUCED_MULTIPLIER);
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (DragonDebuff.DRAGON_STUN.isActive(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public void onInteract(PlayerInteractEvent event) {
        if (event.isCancelable() && DragonDebuff.DRAGON_STUN.isActive(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBreakBlock(BlockEvent.BreakEvent event) {
        if (DragonDebuff.DRAGON_STUN.isActive(event.getPlayer())) event.setCanceled(true);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !(event.player instanceof ServerPlayer player)
                || !player.isAlive()) return;

        if (DragonDebuff.DRAGON_STUN.isActive(player)) {
            if (player.isUsingItem()) player.stopUsingItem();
            if (player.isSprinting()) player.setSprinting(false);
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        }
        tickCommonDebuffs(player, player.serverLevel());
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void onMobTick(LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.isAlive()) return;
        tickMobStun(mob);
        tickCommonDebuffs(mob, level);
        tickStunnedMobMotion(mob);
    }

    private static void tickMobStun(Mob mob) {
        CompoundTag data = mob.getPersistentData();
        if (DragonDebuff.DRAGON_STUN.isActive(mob)) {
            if (mob.isUsingItem()) mob.stopUsingItem();
            if (!mob.isNoAi()) {
                mob.getNavigation().stop();
                mob.setNoAi(true);
                data.putBoolean(STUN_PAUSED_AI, true);
            }
        } else if (data.getBoolean(STUN_PAUSED_AI)) {
            // Restore only AI that this effect paused, including after a save and reload.
            mob.setNoAi(false);
            data.remove(STUN_PAUSED_AI);
        }
    }

    private static void tickStunnedMobMotion(Mob mob) {
        if (!mob.getPersistentData().getBoolean(STUN_PAUSED_AI) || mob.isPassenger()
                || mob instanceof Squid || mob.isControlledByLocalInstance()
                || (mob.onGround() && mob.getDeltaMovement().lengthSqr() == 0)) return;
        // NoAI gates normal ground-mob travel as well as decisions. Run only travel with
        // zero input so gravity and forced motion still work while the AI remains paused.
        mob.setNoAi(false);
        try {
            mob.travel(Vec3.ZERO);
        } finally {
            mob.setNoAi(true);
        }
    }

    private static void tickCommonDebuffs(LivingEntity entity, ServerLevel level) {
        if (DragonDebuff.LIFE_SEAL.isActive(entity) && entity.getHealth() > entity.getMaxHealth()) {
            entity.setHealth(entity.getMaxHealth());
        }
        if (DragonDebuff.THUNDER_PRISON.isActive(entity)) spawnLightning(entity, level);
        tickVoidRepulsion(entity);
    }

    private static void spawnLightning(LivingEntity entity, ServerLevel level) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.setPos(entity.getX(), entity.getY(), entity.getZ());
            level.addFreshEntity(bolt);
        }
    }

    private static void tickVoidRepulsion(LivingEntity entity) {
        if (entity.level().dimension() != Level.END || !DragonDebuff.VOID_REPULSION.isActive(entity)) {
            entity.getPersistentData().remove(REPULSION_TICKS);
            return;
        }

        CompoundTag data = entity.getPersistentData();
        int ticks = data.getInt(REPULSION_TICKS) + 1;
        if (ticks < REPULSION_INTERVAL) {
            data.putInt(REPULSION_TICKS, ticks);
            return;
        }
        data.putInt(REPULSION_TICKS, 0);

        // The vanilla exit portal is centered on x=0, z=0.
        Vec3 away = new Vec3(entity.getX() - 0.5, 0, entity.getZ() - 0.5).normalize();
        if (away.lengthSqr() == 0) away = new Vec3(1, 0, 0);
        entity.push(away.x * 2.5, 0.45, away.z * 2.5);
        entity.hurtMarked = true;
    }
}
