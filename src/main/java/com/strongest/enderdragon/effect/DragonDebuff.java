package com.strongest.enderdragon.effect;

import com.strongest.enderdragon.StrongestEnderDragon;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class DragonDebuff {
    private static final int POTION_EFFECT_TICKS = 200;
    private static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, StrongestEnderDragon.MODID);

    public static final DragonDebuff LIFE_EATER = new DragonDebuff("life_eater", 0xBD2456, 100);
    public static final DragonDebuff DRAGON_CORROSION = new DragonDebuff("dragon_corrosion", 0x73BC36, 100);
    public static final DragonDebuff REVERSE_SCALE_CURSE = new DragonDebuff("reverse_scale_curse", 0xD45B30, 100);
    public static final DragonDebuff LIFE_SEAL = new DragonDebuff("life_seal", 0x88299E, 100);
    public static final DragonDebuff PROJECTILE_MARK = new DragonDebuff("projectile_mark", 0xE6BA31, 40);
    public static final DragonDebuff DRAGON_STUN = new DragonDebuff("dragon_stun", 0xDEE2EF, 16);
    public static final DragonDebuff VOID_REPULSION = new DragonDebuff("void_repulsion", 0x422B9C, 120);
    public static final DragonDebuff THUNDER_PRISON = new DragonDebuff("thunder_prison", 0x51CFFC, 100);
    public static final DragonDebuff DRAGON_BREATH_ILLNESS = new DragonDebuff("dragon_breath_illness", 0xE355B1, 100);
    public static final DragonDebuff STALACTITE_CURSE = new DragonDebuff("stalactite_curse", 0xB88363, 100);
    public static final DragonDebuff PLUNGING_LEAP = new DragonDebuff("plunging_leap", 0x46D9A4, 100);

    private static final DragonDebuff[] BARRAGE_EFFECTS = {
            LIFE_EATER, DRAGON_CORROSION, REVERSE_SCALE_CURSE, LIFE_SEAL,
            PROJECTILE_MARK, DRAGON_STUN, VOID_REPULSION, THUNDER_PRISON,
            DRAGON_BREATH_ILLNESS, STALACTITE_CURSE, PLUNGING_LEAP
    };
    private static final MobEffect[] VANILLA_BARRAGE_EFFECTS = {
            MobEffects.POISON, MobEffects.WEAKNESS, MobEffects.MOVEMENT_SLOWDOWN,
            MobEffects.WITHER, MobEffects.DIG_SLOWDOWN
    };

    private final RegistryObject<MobEffect> effect;
    private final int arrowTicks;

    private DragonDebuff(String id, int color, int arrowTicks) {
        this.effect = EFFECTS.register(id, () -> createEffect(id, color));
        this.arrowTicks = arrowTicks;
    }

    private static MobEffect createEffect(String id, int color) {
        MobEffect effect = new HarmfulEffect(color);
        switch (id) {
            case "dragon_corrosion" -> effect.addAttributeModifier(Attributes.ARMOR,
                    "55c1296b-480c-4f82-bf8f-86e3d5be8bc1", -0.8, AttributeModifier.Operation.MULTIPLY_TOTAL);
            case "reverse_scale_curse" -> effect.addAttributeModifier(Attributes.ATTACK_DAMAGE,
                    "0fe4459a-dd46-4a2d-94ad-178dfb4b2192", -0.8, AttributeModifier.Operation.MULTIPLY_TOTAL);
            case "life_seal" -> effect.addAttributeModifier(Attributes.MAX_HEALTH,
                    "6bc1b3ad-e1e2-4fcd-b057-e4abf65ae8c8", -0.5, AttributeModifier.Operation.MULTIPLY_TOTAL);
            case "dragon_stun" -> effect.addAttributeModifier(Attributes.MOVEMENT_SPEED,
                    "0bed2264-fe2b-4ec6-a879-c920cc96e1a7", -1.0, AttributeModifier.Operation.MULTIPLY_TOTAL);
        }
        return effect;
    }

    public static void register(IEventBus bus) {
        EFFECTS.register(bus);
    }

    public static MobEffectInstance randomForArrow(RandomSource random) {
        return randomBarrageEffect(random, false);
    }

    public static MobEffectInstance randomForPotion(RandomSource random) {
        return randomBarrageEffect(random, true);
    }

    private static MobEffectInstance randomBarrageEffect(RandomSource random, boolean lingeringPotion) {
        int choice = random.nextInt(BARRAGE_EFFECTS.length + VANILLA_BARRAGE_EFFECTS.length);
        if (choice < BARRAGE_EFFECTS.length) {
            DragonDebuff debuff = BARRAGE_EFFECTS[choice];
            return new MobEffectInstance(debuff.effect.get(), lingeringPotion ? POTION_EFFECT_TICKS : debuff.arrowTicks);
        }
        MobEffect vanilla = VANILLA_BARRAGE_EFFECTS[choice - BARRAGE_EFFECTS.length];
        return new MobEffectInstance(vanilla, POTION_EFFECT_TICKS, 1);
    }

    public boolean isActive(LivingEntity entity) {
        return entity.hasEffect(effect.get());
    }

    public boolean matches(MobEffectInstance instance) {
        return instance.getEffect() == effect.get();
    }

    private static final class HarmfulEffect extends MobEffect {
        private HarmfulEffect(int color) {
            super(MobEffectCategory.HARMFUL, color);
        }
    }
}
