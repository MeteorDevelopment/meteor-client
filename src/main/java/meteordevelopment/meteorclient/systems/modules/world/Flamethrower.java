/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.world;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

public class Flamethrower extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> distance = sgGeneral.add(new DoubleSetting.Builder()
        .name("distance")
        .description("The maximum distance the entity can be to be roasted.")
        .defaultValue(4)
        .range(0, 6)
        .build()
    );

    private final Setting<Boolean> antiBreak = sgGeneral.add(new BoolSetting.Builder()
        .name("anti-break")
        .description("Prevents flint and steel from being broken.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> putOutFire = sgGeneral.add(new BoolSetting.Builder()
        .name("put-out-fire")
        .description("Tries to put out the fire when an entity is low health, so the items don't burn.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> targetBabies = sgGeneral.add(new BoolSetting.Builder()
        .name("target-babies")
        .description("If checked babies will also be killed.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> igniteDelay = sgGeneral.add(new IntSetting.Builder()
        .name("ignite-delay")
        .description("The delay in ticks between setting entities on fire.")
        .defaultValue(5)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotates server-side towards the fire being started.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Entities to cook.")
        .defaultValue(
            EntityTypes.PIG,
            EntityTypes.COW,
            EntityTypes.SHEEP,
            EntityTypes.CHICKEN,
            EntityTypes.RABBIT
        )
        .build()
    );

    private int ticks = 0;

    public Flamethrower() {
        super(Categories.World, "flamethrower", "Ignites every alive piece of food.");
    }

    @Override
    public void onDeactivate() {
        ticks = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!isValidTarget(entity)) continue;

            if (doAction(entity)) return;
        }
    }

    private boolean doAction(Entity entity) {
        BlockPos feetPos = entity.blockPosition();
        BlockPos groundPos = feetPos.below();
        BlockState feetState = mc.level.getBlockState(feetPos);

        // Put out nearby fire if the entity gets low enough on health
        if (putOutFire.get() && entity instanceof LivingEntity animal && animal.getHealth() < 2) {
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 0; y++) {
                    for (int z = -1; z <= 1; z++) {
                        BlockPos relativePos = feetPos.offset(x, y, z);
                        if (mc.level.getBlockState(relativePos).getBlock() instanceof BaseFireBlock) {
                            breakBlock(relativePos);
                            return true;
                        }
                    }
                }
            }
        }

        if (!entity.isOnFire() && getFireItem().found()) {
            // Remove grass/flowers in the way
            if (ticks >= igniteDelay.get() - 1 && !(feetState.getBlock() instanceof BaseFireBlock)) {
                if (BlockUtils.canBreak(feetPos, feetState) && BlockUtils.canInstaBreak(feetPos)) {
                    breakBlock(feetPos);
                    return true;
                }
            }

            // Ignite!
            if (ticks++ >= igniteDelay.get() && BaseFireBlock.canBePlacedAt(mc.level, feetPos, Direction.DOWN)) {
                placeFire(feetPos, groundPos);
                ticks = 0;
                return true;
            }
        }
        return false;
    }
    
    private void breakBlock(BlockPos blockPos) {
        if (rotate.get()) {
            Rotations.rotate(Rotations.getYaw(blockPos), Rotations.getPitch(blockPos), -100, () -> BlockUtils.breakBlock(blockPos, true));
        } else {
            BlockUtils.breakBlock(blockPos, true);
        }
    }
    
    private void placeFire(BlockPos feetPos, BlockPos groundPos) {
        Vec3 point = Vec3.atBottomCenterOf(feetPos);
        if (rotate.get()) {
            Rotations.rotate(Rotations.getYaw(point), Rotations.getPitch(point), -100, () -> interact(point, groundPos));
        } else {
            interact(point, groundPos);
        }
    }
    
    private void interact(Vec3 point, BlockPos blockPos) {
        FindItemResult tool = getFireItem();
        if (!tool.found()) return;

        InvUtils.swap(tool.slot(), true);

        BlockUtils.interact(new BlockHitResult(point, Direction.UP, blockPos, false), tool.getHand(), false);

        InvUtils.swapBack();
    }
    
    private FindItemResult getFireItem() {
        return InvUtils.findInHotbar(stack -> {
            if (stack.is(Items.FLINT_AND_STEEL)) {
                return !antiBreak.get() || stack.getDamageValue() < stack.getMaxDamage() - 1;
            }
            return stack.is(Items.FIRE_CHARGE);
        });
    }

    private boolean isValidTarget(Entity entity) {
        if (!PlayerUtils.isWithin(entity, distance.get())) return false;
        if (entity.equals(mc.player) || entity.equals(mc.getCameraEntity())) return false;
        if (!(entity instanceof LivingEntity livingEntity)) return false;
        if (livingEntity.isDeadOrDying() || !entity.isAlive()) return false;
        if (!entities.get().contains(entity.getType())) return false;
        if (entity.isInPowderSnow || entity.isInWaterOrRain() || entity.fireImmune()) return false;
        return targetBabies.get() || !livingEntity.isBaby();
    }
}
