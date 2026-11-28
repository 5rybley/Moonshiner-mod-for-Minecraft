package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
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
import ru.samogon.menu.FireboxMenu;
import ru.samogon.process.Heat;
import ru.samogon.registry.ModBlocks;
import ru.samogon.registry.ModItems;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide) {
            updateFormed(level, pos, state);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide) {
            updateFormed(level, pos, state);
        }
    }

    /** Re-checks the 2x2x2 shell and flips {@link #FORMED} to match. */
    private void updateFormed(Level level, BlockPos pos, BlockState state) {
        boolean formed = shellOrigin(level, pos) != null;
        if (state.getValue(FORMED) != formed) {
            level.setBlock(pos, state.setValue(FORMED, formed), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Re-checks every firebox that could share a 2x2x2 cube with {@code pos}.
     * A firebrick calls this when it is placed or broken, because the last brick
     * of the shell is normally a corner the firebox does not touch directly.
     */
    public static void refreshAround(Level level, BlockPos pos) {
        if (level.isClientSide) {
            return;
        }
        for (int dx = -1; dx <= 0; dx++) {
            for (int dy = -1; dy <= 0; dy++) {
                for (int dz = -1; dz <= 0; dz++) {
                    BlockPos at = pos.offset(dx, dy, dz);
                    BlockState state = level.getBlockState(at);
                    if (state.getBlock() instanceof FireboxBlock firebox) {
                        firebox.updateFormed(level, at, state);
                    }
                }
            }
        }
    }

    /**
     * The min corner of a complete shell around {@code pos}, or null when the
     * firebox stands alone. The firebox may sit at any of the eight corners.
     */
    public static BlockPos shellOrigin(Level level, BlockPos pos) {
        for (int dx = -1; dx <= 0; dx++) {
            for (int dy = -1; dy <= 0; dy++) {
                for (int dz = -1; dz <= 0; dz++) {
                    BlockPos corner = pos.offset(dx, dy, dz);
                    if (shellComplete(level, corner, pos)) {
                        return corner;
                    }
                }
            }
        }
        return null;
    }

    private static boolean shellComplete(Level level, BlockPos corner, BlockPos fireboxPos) {
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) {
                    BlockPos p = corner.offset(x, y, z);
                    if (p.equals(fireboxPos)) continue;
                    if (!level.getBlockState(p).is(ModBlocks.FIREBOX_BRICK.get())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Fills the empty slots of the best-fitting 2x2x2 shell with firebricks. */
    private ItemInteractionResult buildShell(Level level, BlockPos pos, Player player, ItemStack stack) {
        BlockPos best = null;
        int bestBricks = -1;
        for (int dx = -1; dx <= 0; dx++) {
            for (int dy = -1; dy <= 0; dy++) {
                for (int dz = -1; dz <= 0; dz++) {
                    BlockPos corner = pos.offset(dx, dy, dz);
                    int bricks = 0;
                    boolean fits = true;
                    for (int x = 0; x <= 1 && fits; x++) {
                        for (int y = 0; y <= 1 && fits; y++) {
                            for (int z = 0; z <= 1 && fits; z++) {
                                BlockPos p = corner.offset(x, y, z);
                                if (p.equals(pos)) continue;
                                BlockState at = level.getBlockState(p);
                                if (at.is(ModBlocks.FIREBOX_BRICK.get())) {
                                    bricks++;
                                } else if (!at.canBeReplaced()) {
                                    fits = false;
                                }
                            }
                        }
                    }
                    if (fits && bricks > bestBricks) {
                        bestBricks = bricks;
                        best = corner;
                    }
                }
            }
        }
        if (best == null) {
            player.displayClientMessage(Component.translatable("message.samogon.firebox.no_shell"), true);
            return ItemInteractionResult.SUCCESS;
        }
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) {
                    BlockPos p = best.offset(x, y, z);
                    if (p.equals(pos) || level.getBlockState(p).is(ModBlocks.FIREBOX_BRICK.get())) continue;
                    if (stack.isEmpty() && !player.getAbilities().instabuild) {
                        return ItemInteractionResult.SUCCESS;
                    }
                    if (!player.getAbilities().instabuild) stack.shrink(1);
                    level.setBlock(p, ModBlocks.FIREBOX_BRICK.get().defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        level.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.6f, 1.0f);
        return ItemInteractionResult.SUCCESS;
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
        if (stack.is(ModItems.THERMOMETER.get())) {
            player.displayClientMessage(Component.translatable("message.samogon.firebox.heat",
                    String.format(Locale.ROOT, "%.0f", firebox.heat() * 100.0)), false);
            return ItemInteractionResult.sidedSuccess(false);
        }
        if (stack.is(ModItems.BELLOWS.get())) {
            return blowBellows(level, pos, player, firebox);
        }
        if (stack.is(ModBlocks.FIREBOX_BRICK_ITEM.get())) {
            return buildShell(level, pos, player, stack);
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

    /** Fans an existing fire: a brief rise in heat, then back to the damper. */
    private ItemInteractionResult blowBellows(Level level, BlockPos pos, Player player,
                                              FireboxBlockEntity firebox) {
        if (!firebox.boost()) {
            player.displayClientMessage(Component.translatable("message.samogon.firebox.no_fire"), true);
            return ItemInteractionResult.SUCCESS;
        }
        if (!player.getAbilities().instabuild) {
            // The bellows are never used up, but they need a moment to refill
            // with air between two puffs.
            player.getCooldowns().addCooldown(ModItems.BELLOWS.get(), FireboxBlockEntity.BOOST_TICKS);
        }
        level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.5f, 1.1f);
        player.displayClientMessage(Component.translatable("message.samogon.firebox.bellows"), true);
        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof FireboxBlockEntity firebox)) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player.isSecondaryUseActive()) {
            int damper = firebox.cycleDamper();
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f,
                    0.9f + damper * 0.05f);
            player.displayClientMessage(Component.translatable("message.samogon.firebox.damper",
                    Component.translatable("heat.samogon.damper." + damper)), true);
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.openMenu(new SimpleMenuProvider(
                    (id, inventory, p) -> FireboxMenu.server(id, inventory, firebox),
                    Component.translatable("block.samogon.firebox")));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        double x = pos.getX() + 0.5 + facing.getStepX() * 0.55;
        double z = pos.getZ() + 0.5 + facing.getStepZ() * 0.55;
        if (random.nextDouble() < 0.35) {
            level.addParticle(ParticleTypes.FLAME, x, pos.getY() + 0.45, z, 0, 0.004, 0);
        }
        // The large furnace has a tall shell, so its smoke climbs from the top.
        if (random.nextDouble() < 0.45) {
            level.addParticle(ParticleTypes.SMOKE,
                    pos.getX() + 0.3 + random.nextDouble() * 0.4,
                    pos.getY() + (state.getValue(FORMED) ? 2.05 : 1.05),
                    pos.getZ() + 0.3 + random.nextDouble() * 0.4,
                    0, 0.02, 0);
        }
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, builder));
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof FireboxBlockEntity firebox) {
            for (ItemStack fuel : firebox.inventory().getItems()) {
                if (!fuel.isEmpty()) {
                    drops.add(fuel.copy());
                }
            }
        }
        return drops;
    }
}
