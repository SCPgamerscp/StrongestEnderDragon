package com.strongest.enderdragon.event;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;

import java.util.UUID;

final class PlungingLeap {
    private static final int INTERVAL_TICKS = 40;
    private static final double HEIGHT = 20.0;
    // Under vanilla air gravity and drag, a launch at 2 blocks/tick rises 20 blocks.
    private static final double LAUNCH_SPEED = 2.0;
    private static final int MAX_RISING_TICKS = 24;
    private static final double GRAVITY_MULTIPLIER = 10.0;
    static final float FALL_DAMAGE_MULTIPLIER = 10.0F;
    private static final AttributeModifier DIVE_GRAVITY = new AttributeModifier(
            UUID.fromString("9e0a045a-55fd-41ba-932d-f77b29735c00"), "Plunging Leap gravity",
            GRAVITY_MULTIPLIER - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL);

    private enum Phase { WAITING, RISING, DIVING }

    private ServerLevel level;
    private long nextLaunchTick;
    private Phase phase = Phase.WAITING;
    private double apexY;
    private double highestY;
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
                // Forge synchronizes this attribute so the client and server use the same gravity.
                AttributeInstance gravity = player.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
                if (gravity != null) gravity.addTransientModifier(DIVE_GRAVITY);
            }
            highestY = Math.max(highestY, y);
        }
        if (phase == Phase.DIVING) {
            if (player.onGround()) {
                removeDiveGravity(player);
                phase = Phase.WAITING;
            } else if (player.isFallFlying()) {
                player.stopFallFlying();
            }
        }
    }

    boolean isDiving() {
        return phase == Phase.DIVING;
    }

    static void removeDiveGravity(ServerPlayer player) {
        AttributeInstance gravity = player.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (gravity != null) gravity.removeModifier(DIVE_GRAVITY);
    }

    private void launch(ServerPlayer player) {
        removeDiveGravity(player);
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
}
