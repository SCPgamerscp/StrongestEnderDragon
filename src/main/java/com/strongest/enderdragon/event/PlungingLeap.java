package com.strongest.enderdragon.event;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

final class PlungingLeap {
    private static final int INTERVAL_TICKS = 40;
    private static final double HEIGHT = 20.0;
    // Under vanilla air gravity and drag, a launch at 2 blocks/tick rises 20 blocks.
    private static final double LAUNCH_SPEED = 2.0;
    private static final int MAX_RISING_TICKS = 24;
    private static final double FALL_SPEED_MULTIPLIER = 10.0;
    private static final Set<RelativeMovement> KEEP_XZ_AND_VIEW =
            Set.of(RelativeMovement.X, RelativeMovement.Z, RelativeMovement.X_ROT, RelativeMovement.Y_ROT);

    private enum Phase { WAITING, RISING, DIVING }

    private ServerLevel level;
    private long nextLaunchTick;
    private Phase phase = Phase.WAITING;
    private double apexY;
    private double highestY;
    private double vanillaFallSpeed;
    private int risingTicks;

    void tick(ServerPlayer player) {
        ServerLevel currentLevel = player.serverLevel();
        long now = currentLevel.getGameTime();
        if (currentLevel != level || now >= nextLaunchTick) {
            level = currentLevel;
            nextLaunchTick = now + INTERVAL_TICKS;
            launch(player);
            return;
        }

        if (phase == Phase.RISING) {
            double y = player.getY();
            risingTicks++;
            if (y >= apexY - 0.04 || risingTicks >= MAX_RISING_TICKS || y < highestY - 0.05) {
                phase = Phase.DIVING;
                vanillaFallSpeed = 0;
            }
            highestY = Math.max(highestY, y);
        }
        if (phase == Phase.DIVING) dive(player);
    }

    private void launch(ServerPlayer player) {
        player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        highestY = player.getY();
        apexY = highestY + HEIGHT;
        risingTicks = 0;
        phase = Phase.RISING;
        player.resetFallDistance();
        Vec3 velocity = player.getDeltaMovement();
        player.setDeltaMovement(velocity.x, LAUNCH_SPEED, velocity.z);
        player.hurtMarked = true;
    }

    private void dive(ServerPlayer player) {
        if (player.isFallFlying()) player.stopFallFlying();
        vanillaFallSpeed = (vanillaFallSpeed + 0.08) * 0.98;
        double before = player.getY();
        // Sweep the full distance through block collisions even when the requested speed
        // exceeds what the vanilla motion packet can transmit.
        Vec3 velocity = player.getDeltaMovement();
        player.setDeltaMovement(velocity.x, 0, velocity.z);
        player.move(MoverType.SELF, new Vec3(0, -vanillaFallSpeed * FALL_SPEED_MULTIPLIER, 0));
        boolean landed = player.onGround();
        player.doCheckFallDamage(0, player.getY() - before, 0, landed);
        if (player.isAlive() && player.getY() != before) {
            player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                    player.getYRot(), player.getXRot(), KEEP_XZ_AND_VIEW);
        }
        if (landed) phase = Phase.WAITING;
    }
}
