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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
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

        if (DragonDebuff.LIFE_SEAL.isActive(player) && player.getHealth() > player.getMaxHealth()) {
            player.setHealth(player.getMaxHealth());
        }
        if (DragonDebuff.DRAGON_STUN.isActive(player)) {
            if (player.isUsingItem()) player.stopUsingItem();
            if (player.isSprinting()) player.setSprinting(false);
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        }
        if (DragonDebuff.THUNDER_PRISON.isActive(player)) spawnLightning(player);
        tickVoidRepulsion(player);
    }

    private static void spawnLightning(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.setPos(player.getX(), player.getY(), player.getZ());
            level.addFreshEntity(bolt);
        }
    }

    private static void tickVoidRepulsion(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (player.level().dimension() != Level.END || !DragonDebuff.VOID_REPULSION.isActive(player)) {
            data.remove(REPULSION_TICKS);
            return;
        }

        int ticks = data.getInt(REPULSION_TICKS) + 1;
        if (ticks < REPULSION_INTERVAL) {
            data.putInt(REPULSION_TICKS, ticks);
            return;
        }
        data.putInt(REPULSION_TICKS, 0);

        // The vanilla exit portal is centered on x=0, z=0.
        Vec3 away = new Vec3(player.getX() - 0.5, 0, player.getZ() - 0.5).normalize();
        if (away.lengthSqr() == 0) away = new Vec3(1, 0, 0);
        player.push(away.x * 2.5, 0.45, away.z * 2.5);
        player.hurtMarked = true;
    }
}
