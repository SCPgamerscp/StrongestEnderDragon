package com.strongest.enderdragon.client;

import com.strongest.enderdragon.StrongestEnderDragon;
import com.strongest.enderdragon.effect.DragonDebuff;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = StrongestEnderDragon.MODID, value = Dist.CLIENT)
public final class DragonStunClient {
    private DragonStunClient() {}

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!DragonDebuff.DRAGON_STUN.isActive(event.getEntity())) return;
        Input input = event.getInput();
        input.leftImpulse = 0;
        input.forwardImpulse = 0;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (isLocalPlayerStunned()) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (isLocalPlayerStunned()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isLocalPlayerStunned()) return;
        Minecraft minecraft = Minecraft.getInstance();
        Options options = minecraft.options;
        clearKey(options.keyInventory);
        clearKey(options.keySwapOffhand);
        clearKey(options.keyDrop);
        for (KeyMapping key : options.keyHotbarSlots) clearKey(key);
        if (minecraft.screen instanceof AbstractContainerScreen<?>) {
            minecraft.player.closeContainer();
        }
    }

    private static void clearKey(KeyMapping key) {
        key.setDown(false);
        while (key.consumeClick()) {
            // Drain clicks queued before the client tick.
        }
    }

    private static boolean isLocalPlayerStunned() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && DragonDebuff.DRAGON_STUN.isActive(player);
    }
}
