package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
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
import ru.samogon.registry.ModItems;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The firebox block. A damper on the top, a fuel door at the front and a glow
 * that follows the fire. Standing alone it is the small furnace; eight fireboxes
 * stacked 2x2x2 fuse into the large one, and the lowest block whose door already
 * looks out of the cube becomes the one the fire burns in. The block forwards
 * everything to {@link FireboxBlockEntity}.
 */
public final class FireboxBlock extends Block implements EntityBlock {
    /** Direction the fuel door faces. */
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** True while fuel is actually burning; drives the glow. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** True once this block is part of a complete 2x2x2 furnace. */
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    /** True for the one block of a formed furnace that owns the fire and the fuel. */
    public static final BooleanProperty MASTER = BooleanProperty.create("master");

    /**
     * Which piece of the large furnace's masonry body a block draws. Standing
     * alone the block ignores it; once the 2x2x2 shell is complete, the eight
     * blocks split into one arched hearth, three casings and four hood quarters.
     *
     * <p>The hood quarters are named after the corner of the block their flue
     * quadrant sits in, which is always the corner nearest the middle of the
     * cube. The four quadrants therefore meet over the centre and read as one
     * chimney, and the blockstate turns each quarter by the matching y rotation.
     * </p>
     */
    public enum ShellPart implements StringRepresentable {
        /** Casing of the lower storey. */
        BASE("base"),
        /** The arched firebox face, on the block that owns the fire. */
        HEARTH("hearth"),
        HOOD_NW("hood_nw"),
        HOOD_NE("hood_ne"),
        HOOD_SE("hood_se"),
        HOOD_SW("hood_sw");

        private final String name;

        ShellPart(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public static final EnumProperty<ShellPart> PART = EnumProperty.create("part", ShellPart.class);

    /**
     * Guards {@link #refresh} against re-entering itself: writing {@link #FORMED}
     * with {@code setBlock} runs {@code onPlace}, which would call refresh again
     * and recurse until the stack blows.
     */
    private static final ThreadLocal<Boolean> REFRESHING = ThreadLocal.withInitial(() -> false);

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
                .setValue(FORMED, false)
                .setValue(MASTER, false)
                .setValue(PART, ShellPart.BASE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, FORMED, MASTER, PART);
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
        refresh(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!state.is(newState.getBlock())) {
            refresh(level, pos);
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.LivingEntity placer,
                            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        refresh(level, pos);
        if (level.isClientSide || !level.getBlockState(pos).getValue(FORMED)) {
            return;
        }
        if (placer instanceof net.minecraft.server.level.ServerPlayer player) {
            awardShell(player);
        }
    }

    /** Hands out the "large furnace" badge; the block state already says it formed. */
    private static void awardShell(net.minecraft.server.level.ServerPlayer player) {
        var server = player.getServer();
        if (server == null) {
            return;
        }
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("samogon", "dress_the_shell");
        var advancement = server.getAdvancements().get(id);
        if (advancement != null) {
            player.getAdvancements().award(advancement, "formed");
        }
    }

    /**
     * Re-checks every firebox that could share a 2x2x2 cube with {@code pos}.
     * The last block of the cube is usually a far corner, so a block cannot find
     * the furnace by looking only at its own neighbours.
     */
    public static void refresh(Level level, BlockPos pos) {
        if (level.isClientSide || REFRESHING.get()) {
            return;
        }
        REFRESHING.set(true);
        try {
            // A block may sit in several candidate cubes at once, complete and
            // incomplete. Decide each firebox once, from whether it belongs to
            // any complete cube, so the last write never undoes an earlier one.
            Set<BlockPos> touched = new LinkedHashSet<>(64);
            for (int dx = -1; dx <= 0; dx++) {
                for (int dy = -1; dy <= 0; dy++) {
                    for (int dz = -1; dz <= 0; dz++) {
                        BlockPos corner = pos.offset(dx, dy, dz);
                        for (int x = 0; x <= 1; x++) {
                            for (int y = 0; y <= 1; y++) {
                                for (int z = 0; z <= 1; z++) {
                                    touched.add(corner.offset(x, y, z));
                                }
                            }
                        }
                    }
                }
            }
            for (BlockPos at : touched) {
                applyShell(level, at);
            }
        } finally {
            REFRESHING.set(false);
        }
    }

    /**
     * Writes {@link #FORMED}, {@link #MASTER} and {@link #PART} on one firebox to
     * match its cube, and settles which way the hearth faces.
     *
     * <p>The master is the lowest block whose door already looks out of the
     * cube, so the arch never ends up buried against another block of the same
     * furnace. When no bottom block was placed looking outwards the corner block
     * is turned around instead, which is the only way the shell could show a
     * door at all.</p>
     */
    private static void applyShell(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof FireboxBlock)) {
            return;
        }
        BlockPos origin = canonicalOrigin(level, pos);
        boolean formed = origin != null;
        BlockPos master = formed ? masterOf(level, origin) : pos;
        boolean isMaster = formed && pos.equals(master);
        ShellPart part = formed ? partOf(pos, origin, master) : ShellPart.BASE;
        Direction facing = state.getValue(FACING);
        if (isMaster && !facesOut(pos, origin, facing)) {
            facing = facing.getOpposite();
        }
        BlockState next = state.setValue(FORMED, formed).setValue(MASTER, isMaster)
                .setValue(PART, part).setValue(FACING, facing);
        if (next != state) {
            boolean wasMaster = state.hasProperty(MASTER) && state.getValue(MASTER);
            level.setBlock(pos, next, Block.UPDATE_CLIENTS);
            // The fire lives in the master's block entity. When the cube forms
            // and the geometry picks somebody else, hand the fuel and the burn
            // over instead of letting the furnace die on assembly.
            if (wasMaster && !isMaster
                    && level.getBlockEntity(pos) instanceof FireboxBlockEntity oldFire
                    && level.getBlockEntity(master) instanceof FireboxBlockEntity heir
                    && heir != oldFire) {
                heir.absorb(oldFire);
            }
        }
    }

    /**
     * The block that owns the fire in the cube starting at {@code origin}: the
     * lowest block whose facing already points out of the shell. The smallest x
     * and then the smallest z win, so every block of the cube picks the same
     * one.
     */
    public static BlockPos masterOf(net.minecraft.world.level.BlockGetter level, BlockPos origin) {
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                BlockPos at = origin.offset(dx, 0, dz);
                BlockState state = level.getBlockState(at);
                if (state.getBlock() instanceof FireboxBlock
                        && facesOut(at, origin, state.getValue(FACING))) {
                    return at;
                }
            }
        }
        return origin;
    }

    /** Which eighth of the shell a formed block draws. */
    private static ShellPart partOf(BlockPos pos, BlockPos origin, BlockPos master) {
        if (pos.getY() == origin.getY()) {
            return pos.equals(master) ? ShellPart.HEARTH : ShellPart.BASE;
        }
        int dx = pos.getX() - origin.getX();
        int dz = pos.getZ() - origin.getZ();
        return switch ((dx << 1) | dz) {
            case 0 -> ShellPart.HOOD_SE;
            case 1 -> ShellPart.HOOD_NE;
            case 2 -> ShellPart.HOOD_SW;
            default -> ShellPart.HOOD_NW;
        };
    }

    /** True when {@code facing} points out of the 2x2x2 cube at {@code origin}. */
    private static boolean facesOut(BlockPos pos, BlockPos origin, Direction facing) {
        return !insideCube(pos.relative(facing), origin);
    }

    private static boolean insideCube(BlockPos pos, BlockPos origin) {
        return pos.getX() >= origin.getX() && pos.getX() <= origin.getX() + 1
                && pos.getY() >= origin.getY() && pos.getY() <= origin.getY() + 1
                && pos.getZ() >= origin.getZ() && pos.getZ() <= origin.getZ() + 1;
    }

    /**
     * The min corner of the complete 2x2x2 cube {@code pos} belongs to, or null
     * when the firebox stands alone. Overlapping cubes resolve to the smallest
     * corner, so every block of one furnace agrees on the same cube. Which of
     * the eight blocks owns the fire is decided separately by
     * {@link #masterOf(net.minecraft.world.level.BlockGetter, BlockPos)}.
     */
    public static BlockPos canonicalOrigin(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        BlockPos best = null;
        for (int dx = -1; dx <= 0; dx++) {
            for (int dy = -1; dy <= 0; dy++) {
                for (int dz = -1; dz <= 0; dz++) {
                    BlockPos corner = pos.offset(dx, dy, dz);
                    if (!cubeComplete(level, corner)) {
                        continue;
                    }
                    if (best == null || corner.compareTo(best) < 0) {
                        best = corner;
                    }
                }
            }
        }
        return best;
    }

    private static boolean cubeComplete(net.minecraft.world.level.BlockGetter level, BlockPos corner) {
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) {
                    if (!level.getBlockState(corner.offset(x, y, z)).is(ModBlocks.FIREBOX.get())) {
                        return false;
                    }
                }
            }
        }
        return true;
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
        firebox.openMenu(player);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) {
            return;
        }
        boolean formed = state.getValue(FORMED);
        // Only the block that owns the fire shows it. All eight blocks of a
        // large furnace are lit, so without this every one of them would puff
        // smoke from inside the hood and the chimney would never read as one.
        if (formed && !state.getValue(MASTER)) {
            return;
        }
        Direction facing = state.getValue(FACING);
        double x = pos.getX() + 0.5 + facing.getStepX() * 0.55;
        double z = pos.getZ() + 0.5 + facing.getStepZ() * 0.55;
        if (random.nextDouble() < 0.35) {
            level.addParticle(ParticleTypes.FLAME, x, pos.getY() + 0.45, z, 0, 0.004, 0);
        }
        // The plume leaves the mouth of the flue, the way a campfire's smoke
        // leaves the fire: thick, slow and visible from a distance. The mouth is
        // above this block, and on a large furnace it is over the middle of the
        // cube where the four hood quarters close, not over the master corner.
        double mouthX;
        double mouthZ;
        double mouthY;
        if (formed) {
            BlockPos origin = canonicalOrigin(level, pos);
            if (origin == null) {
                origin = pos;
            }
            mouthX = origin.getX() + 1.0;
            mouthZ = origin.getZ() + 1.0;
            mouthY = origin.getY() + 2.875;
        } else {
            mouthX = pos.getX() + 0.5;
            mouthZ = pos.getZ() + 0.5;
            mouthY = pos.getY() + 1.75;
        }
        if (random.nextFloat() < 0.18F) {
            int puffs = 1 + random.nextInt(2);
            for (int i = 0; i < puffs; i++) {
                level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true,
                        mouthX + (random.nextDouble() - 0.5) * 0.24,
                        mouthY + random.nextDouble() * 0.08,
                        mouthZ + (random.nextDouble() - 0.5) * 0.24,
                        0.0, 0.07, 0.0);
            }
        }
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, builder));
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof FireboxBlockEntity firebox) {
            drops.addAll(firebox.ownContents());
        }
        return drops;
    }
}
