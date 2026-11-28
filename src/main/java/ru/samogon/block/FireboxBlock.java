package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;

import java.util.ArrayList;
import java.util.List;

/**
 * The firebox block. A damper on the top, a fuel door at the front and a glow
 * that follows the fire. Standing alone it is the small furnace; a 2x2x2 shell
 * of {@link #FORMED firebricks} turns it into the large one (built in a later
 * phase). The block forwards everything to {@link FireboxBlockEntity}.
 */
public final class FireboxBlock extends Block implements EntityBlock {
    /** Direction the fuel door faces. */
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** True while fuel is actually burning; drives the glow. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** True once the 2x2x2 firebrick shell around it exists. */
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");

    public FireboxBlock() {
        super(BlockBehaviour.Properties.ofFullCopy(Blocks.BRICKS)
                .strength(2.5f)
                .sound(SoundType.STONE)
                .lightLevel(state -> state.getValue(LIT)
                        ? (state.getValue(FORMED) ? 8 : 4) : 0)
                .noOcclusion());
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(LIT, false)
                .setValue(FORMED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, FORMED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FireboxBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (lvl, pos, st, be) -> {
            if (be instanceof FireboxBlockEntity firebox) firebox.tick();
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof FireboxBlockEntity firebox)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        if (FireboxBlockEntity.isFuel(stack)) {
            ItemStack slot = firebox.inventory().getItem(FireboxBlockEntity.SLOT_FUEL);
            boolean fits = slot.isEmpty()
                    || (ItemStack.isSameItemSameComponents(slot, stack)
                    && slot.getCount() < slot.getMaxStackSize());
            if (!fits) {
                player.displayClientMessage(Component.translatable("message.samogon.firebox.full"), true);
                return ItemInteractionResult.SUCCESS;
            }
            if (slot.isEmpty()) {
                firebox.inventory().setItem(FireboxBlockEntity.SLOT_FUEL, stack.copyWithCount(1));
            } else {
                slot.grow(1);
            }
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.3f, 1.2f);
            player.displayClientMessage(Component.translatable("message.samogon.firebox.fuelled"), true);
            return ItemInteractionResult.SUCCESS;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof FireboxBlockEntity firebox)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            int damper = player.isSecondaryUseActive()
                    ? firebox.damper() == 0 ? Heat.DAMPER_LEVELS - 1 : firebox.damper() - 1
                    : firebox.cycleDamper();
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f,
                    0.9f + damper * 0.05f);
            player.displayClientMessage(Component.translatable("message.samogon.firebox.damper",
                    Component.translatable("heat.samogon.damper." + damper)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, builder));
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof FireboxBlockEntity firebox) {
            ItemStack fuel = firebox.inventory().getItem(FireboxBlockEntity.SLOT_FUEL);
            if (!fuel.isEmpty()) {
                drops.add(fuel.copy());
            }
        }
        return drops;
    }
}
