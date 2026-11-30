package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.common.ForgeHooks;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import ru.samogon.config.SamogonConfig;
import ru.samogon.menu.FireboxMenu;
import ru.samogon.process.Heat;
import ru.samogon.process.HeatNetwork;
import ru.samogon.registry.ModBlocks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The firebox: the mod's controllable heat source.
 *
 * <p>A damper with five positions sets how hot the fire runs. The heat itself is
 * a continuous value that eases towards the damper setting and cools down slowly
 * once the fuel is spent, so a machine next to it warms up and cools down with
 * some inertia instead of snapping between states. Fuel is anything a furnace
 * burns, plus the mod's own strong spirits.</p>
 *
 * <p>Standing alone the firebox is the small furnace. Built into a 2x2x2 shell
 * of {@link FireboxBlock#FORMED fireboxes} it becomes the large one: hotter, more
 * efficient and able to feed a longer pipe run. The block only exposes the small
 * behaviour until that shell exists.</p>
 */
public final class FireboxBlockEntity extends BlockEntity {
    public static final int SLOT_FUEL = 0;
    /**
     * One fuel slot, for the small furnace and the large one alike. Eight
     * fireboxes share a single fire, so a four-slot tray only ever meant three
     * slots the fire could not reach.
     */
    public static final int SLOT_COUNT = 1;

    public static final int DATA_BURN = 0;
    public static final int DATA_BURN_TOTAL = 1;
    public static final int DATA_DAMPER = 2;
    public static final int DATA_HEAT = 3;
    public static final int DATA_FORMED = 4;
    public static final int DATA_COUNT = 5;

    /** How fast the heat eases towards the damper setting, per tick. */
    private static final double HEAT_EASE = 0.1;

    /** How long one puff of the bellows lasts: about ten seconds. */
    public static final int BOOST_TICKS = 200;
    /** Extra heat the bellows add while they blow. */
    public static final double BOOST_HEAT = 0.3;

    private final SimpleContainer inventory = new SimpleContainer(SLOT_COUNT) {
        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot == SLOT_FUEL && isFuel(stack);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            FireboxBlockEntity.this.setChanged();
        }
    };

    private final ContainerData machineData = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_BURN -> burnTime;
                case DATA_BURN_TOTAL -> burnTotal;
                case DATA_DAMPER -> damper;
                case DATA_HEAT -> (int) Math.round(heat * 100.0);
                case DATA_FORMED -> formed() ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            if (index == DATA_DAMPER) setDamper(value);
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    private int burnTime;
    private int burnTotal;
    /** Fractional fuel ticks, so a low damper setting really does burn less fuel. */
    private double fuelFraction;
    private int damper = 2;
    private double heat;
    /** Ticks left of the bellows boost; zero when the draught is not being fanned. */
    private int boostTicks;
    /** Counts down to the next network scan (once a second). */
    private int networkTimer;
    /** Pipes this firebox currently feeds, so it can release them when they leave the run. */
    private final List<BlockPos> ownedPipes = new ArrayList<>();

    public FireboxBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.FIREBOX_ENTITY.get(), pos, state);
    }

    /**
     * The block that owns the fire. A formed 2x2x2 furnace is eight fireboxes, and
     * exactly one of them - the lowest one whose door already looks out of the
     * cube - runs the fire, holds the fuel and holds the pipe run. Every other
     * block of the cube forwards to it, so a player may open, fuel or fan the
     * furnace from any face of the shell.
     */
    public FireboxBlockEntity master() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return this;
        }
        BlockPos origin = FireboxBlock.canonicalOrigin(server, worldPosition);
        if (origin == null) {
            return this;
        }
        BlockPos master = FireboxBlock.masterOf(server, origin);
        if (master.equals(worldPosition)) {
            return this;
        }
        return server.getBlockEntity(master) instanceof FireboxBlockEntity other ? other : this;
    }

    /** True when this block is the one the fire actually burns in. */
    public boolean isMaster() {
        return master() == this;
    }

    /** The fuel slots, wherever in the shell they really live. */
    public SimpleContainer inventory() {
        FireboxBlockEntity master = master();
        return master == this ? inventory : master.inventory;
    }

    public ContainerData data() {
        FireboxBlockEntity master = master();
        return master == this ? machineData : master.machineData;
    }

    /** The items in this very block's slots, ignoring the shell redirection. */
    public List<ItemStack> ownContents() {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : inventory.getItems()) {
            if (!stack.isEmpty()) {
                out.add(stack.copy());
            }
        }
        return out;
    }

    /**
     * Takes over the fire of a block that just stopped being the master.
     *
     * <p>The master of a formed cube is chosen by geometry, not by who was
     * placed first, so putting up the last wall can move the fire to another
     * block. Fuel, the burn in progress, the damper the player set and the heat
     * itself all live in the master's block entity; without this the furnace
     * would simply go out the moment it is assembled, with its coal left in a
     * block that no longer ticks.</p>
     */
    public void absorb(FireboxBlockEntity other) {
        if (other == this) {
            return;
        }
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ItemStack moving = other.inventory.getItem(slot);
            if (moving.isEmpty()) {
                continue;
            }
            ItemStack here = inventory.getItem(slot);
            if (here.isEmpty()) {
                inventory.setItem(slot, moving);
                other.inventory.setItem(slot, ItemStack.EMPTY);
                continue;
            }
            if (ItemStack.isSameItemSameComponents(here, moving)) {
                int limit = Math.min(here.getMaxStackSize(), moving.getMaxStackSize());
                int room = limit - here.getCount();
                int moved = Math.min(room, moving.getCount());
                if (moved > 0) {
                    here.grow(moved);
                    moving.shrink(moved);
                    inventory.setChanged();
                }
            }
        }
        burnTime += other.burnTime;
        burnTotal = Math.max(burnTotal, other.burnTotal);
        fuelFraction = Math.max(fuelFraction, other.fuelFraction);
        heat = Math.max(heat, other.heat);
        boostTicks = Math.max(boostTicks, other.boostTicks);
        damper = other.damper;
        other.burnTime = 0;
        other.burnTotal = 0;
        other.fuelFraction = 0.0;
        other.heat = 0.0;
        other.boostTicks = 0;
        other.setChanged();
        setChanged();
    }

    /**
     * Opens the furnace panel. The menu type is an {@code IMenuTypeExtension}
     * whose client factory reads the position first, so the opening data must
     * always be written; a menu opened without it leaves the client reading an
     * empty buffer and the connection drops with a network protocol error.
     */
    public void openMenu(Player player) {
        FireboxBlockEntity master = master();
        if (master != this) {
            master.openMenu(player);
            return;
        }
        if (!(player instanceof ServerPlayer server)) return;
        server.openMenu(new SimpleMenuProvider(
                (id, playerInventory, ignored) -> FireboxMenu.server(id, playerInventory, this),
                getBlockState().getBlock().getName()),
                buffer -> buffer.writeBlockPos(worldPosition));
    }

    /** Current heat at the furnace mouth, on the 0..1.4 scale the machines speak. */
    public double heat() {
        FireboxBlockEntity master = master();
        return master == this ? heat : master.heat;
    }

    public int damper() {
        FireboxBlockEntity master = master();
        return master == this ? damper : master.damper;
    }

    /**
     * Whether this block is part of a complete 2x2x2 furnace. Read straight from
     * the level: the block entity's own cached state is not refreshed when the
     * shell property flips on a block that already exists.
     */
    public boolean formed() {
        BlockState state = level != null ? level.getBlockState(worldPosition) : getBlockState();
        return state.hasProperty(FireboxBlock.FORMED) && state.getValue(FireboxBlock.FORMED);
    }

    public void setDamper(int value) {
        FireboxBlockEntity master = master();
        if (master != this) {
            master.setDamper(value);
            return;
        }
        int clamped = Math.max(0, Math.min(Heat.DAMPER_LEVELS - 1, value));
        if (clamped != damper) {
            damper = clamped;
            setChanged();
        }
    }

    /** Steps the damper to the next position and returns the new value. */
    public int cycleDamper() {
        FireboxBlockEntity master = master();
        if (master != this) {
            return master.cycleDamper();
        }
        setDamper((damper + 1) % Heat.DAMPER_LEVELS);
        return damper;
    }

    /** Ticks left of the current bellows boost. */
    public int boostTicks() {
        FireboxBlockEntity master = master();
        return master == this ? boostTicks : master.boostTicks;
    }

    /** Whether the fire is hot enough to fan: there is fuel to burn. */
    public boolean hasFire() {
        FireboxBlockEntity master = master();
        return master == this ? burnTime > 0 : master.burnTime > 0;
    }

    /**
     * Fans the fire with the bellows: heat rises by {@link #BOOST_HEAT} for the
     * next {@link #BOOST_TICKS} ticks and then eases back to the damper setting.
     * Returns false when there is no fire to fan, so the caller can say so.
     */
    public boolean boost() {
        FireboxBlockEntity master = master();
        if (master != this) {
            return master.boost();
        }
        if (burnTime <= 0) {
            return false;
        }
        boostTicks = BOOST_TICKS;
        setChanged();
        return true;
    }

    /** True when the stack can be burned in the firebox. */
    public static boolean isFuel(ItemStack stack) {
        return fuelTicks(stack) > 0;
    }

    /** Burn time in ticks, or zero for a non-fuel item. */
    public static int fuelTicks(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        // Forge reports -1 from ItemStack#getBurnTime for unknown items, so go
        // through ForgeHooks, which answers exactly like a vanilla furnace.
        return Math.max(0, ForgeHooks.getBurnTime(stack, RecipeType.SMELTING));
    }

    public void tick() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return;
        }
        // Only the master of a formed furnace burns; the other seven blocks of the
        // shell are casing and do nothing but glow.
        if (!isMaster()) {
            return;
        }
        if (damper > 0 && burnTime <= 0) {
            ignite();
        }
        if (burnTime > 0) {
            fuelFraction += fuelledBurn();
            int consume = (int) fuelFraction;
            if (consume > 0) {
                fuelFraction -= consume;
                burnTime = Math.max(0, burnTime - consume);
            }
        }

        double target = burnTime > 0
                ? Heat.sourceTemp(formed(), damper) * SamogonConfig.fireHeatMultiplier()
                : 0.0;
        if (boostTicks > 0) {
            boostTicks--;
            target += BOOST_HEAT;
        }
        heat += (target - heat) * HEAT_EASE;
        if (heat < 0.001) heat = 0.0;

        boolean nowLit = burnTime > 0;
        boolean litChanged = false;
        if (server.getBlockState(worldPosition).hasProperty(FireboxBlock.LIT)) {
            // The whole 2x2x2 shell glows once the fire is lit, so the furnace
            // reads as one block and not as a lit corner.
            for (BlockPos body : shellPositions(server)) {
                BlockState at = server.getBlockState(body);
                if (at.is(ModBlocks.FIREBOX.get()) && at.getValue(FireboxBlock.LIT) != nowLit) {
                    server.setBlock(body, at.setValue(FireboxBlock.LIT, nowLit), Block.UPDATE_CLIENTS);
                    litChanged = true;
                }
            }
        }
        // The heat changes every tick, so mark the chunk occasionally or the
        // fire is forgotten when the chunk unloads. The moment the fire dies out
        // is marked at once: a crash in the following five seconds must not
        // resurrect a fire that had already burnt its last coal.
        if (litChanged || server.getGameTime() % 100 == 0) {
            setChanged();
        }

        if (networkTimer <= 0) {
            networkTimer = 20;
            scanNetwork(server);
        } else {
            networkTimer--;
        }
    }

    /**
     * Walks the pipe run fed by this firebox once a second and writes the heat
     * every pipe should carry. Machines on the run pull the furnace temperature
     * down ({@link Heat#effectiveSource}), valves throttle the branch behind
     * them, and each pipe then eases towards the value written here, so warmth
     * travels with some inertia.
     */
    private void scanNetwork(net.minecraft.server.level.ServerLevel server) {
        List<BlockPos> entries = entryPipes(server);
        Set<BlockPos> reachable = reachable(server, entries);
        int consumers = countConsumers(server, reachable);
        double sourceEff = Heat.effectiveSource(heat, formed(), consumers,
                SamogonConfig.fireLoadFactor());

        Map<BlockPos, Double> result = sourceEff > 0
                ? HeatNetwork.distribute(worldPosition, graph(server, entries), sourceEff,
                SamogonConfig.firePipeLoss(), SamogonConfig.fireMaxPipes())
                : Map.of();

        // Anything we used to feed but no longer reach goes cold.
        for (BlockPos old : ownedPipes) {
            if (!result.containsKey(old)
                    && server.getBlockEntity(old) instanceof HeatPipeBlockEntity pipe
                    && worldPosition.equals(pipe.owner())) {
                pipe.clearOwner();
            }
        }
        ownedPipes.clear();
        for (Map.Entry<BlockPos, Double> entry : result.entrySet()) {
            if (entry.getKey().equals(worldPosition)) continue;
            if (server.getBlockEntity(entry.getKey()) instanceof HeatPipeBlockEntity pipe) {
                pipe.setTarget(worldPosition, entry.getValue());
                ownedPipes.add(entry.getKey().immutable());
            }
        }
    }

    /** Pipes and valves touching the firebox, or any face of its 2x2x2 shell. */
    private List<BlockPos> entryPipes(net.minecraft.server.level.ServerLevel server) {
        List<BlockPos> out = new ArrayList<>(12);
        for (BlockPos body : shellPositions(server)) {
            for (Direction side : Direction.values()) {
                BlockPos next = body.relative(side);
                if (isClaimable(server, next) && !out.contains(next)) {
                    out.add(next);
                }
            }
        }
        return out;
    }

    /** The eight blocks of the large furnace shell, or just this block when small. */
    private List<BlockPos> shellPositions(net.minecraft.server.level.ServerLevel server) {
        BlockPos corner = FireboxBlock.canonicalOrigin(server, worldPosition);
        if (corner == null) {
            return List.of(worldPosition);
        }
        List<BlockPos> out = new ArrayList<>(8);
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) {
                    out.add(corner.offset(x, y, z));
                }
            }
        }
        return out;
    }

    /** The graph this firebox sees: its entries, then every pipe it is allowed to own. */
    private HeatNetwork.Graph<BlockPos> graph(net.minecraft.server.level.ServerLevel server,
                                              List<BlockPos> entries) {
        return new HeatNetwork.Graph<>() {
            @Override
            public Iterable<BlockPos> neighbours(BlockPos node) {
                if (node.equals(worldPosition)) {
                    return entries;
                }
                List<BlockPos> out = new ArrayList<>(6);
                for (Direction side : Direction.values()) {
                    BlockPos next = node.relative(side);
                    if (isClaimable(server, next) && transfer(node, next) > 0) {
                        out.add(next);
                    }
                }
                return out;
            }

            @Override
            public double transfer(BlockPos from, BlockPos to) {
                // A valve throttles the section behind it: the valve itself still
                // holds the incoming heat, but the edge leaving it is scaled.
                BlockState fromState = server.getBlockState(from);
                if (fromState.getBlock() instanceof HeatValveBlock) {
                    return HeatValveBlock.transferOf(fromState);
                }
                return 1.0;
            }
        };
    }

    /** True when {@code pos} holds a pipe or valve no other firebox has claimed. */
    private boolean isClaimable(net.minecraft.server.level.ServerLevel server, BlockPos pos) {
        if (!(server.getBlockEntity(pos) instanceof HeatPipeBlockEntity pipe)) {
            return false;
        }
        return pipe.owner() == null || worldPosition.equals(pipe.owner());
    }

    /** Set of pipes this firebox can reach, honouring ownership and closed valves. */
    private Set<BlockPos> reachable(net.minecraft.server.level.ServerLevel server,
                                    List<BlockPos> entries) {
        Set<BlockPos> seen = new LinkedHashSet<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>(entries);
        while (!queue.isEmpty() && seen.size() < SamogonConfig.fireMaxPipes()) {
            BlockPos node = queue.poll();
            if (!seen.add(node)) continue;
            for (Direction side : Direction.values()) {
                BlockPos next = node.relative(side);
                BlockState fromState = server.getBlockState(node);
                if (fromState.getBlock() instanceof HeatValveBlock
                        && HeatValveBlock.transferOf(fromState) <= 0) {
                    continue;
                }
                if (isClaimable(server, next) && seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return seen;
    }

    /** Distinct heat-hungry machines touching the run. */
    private int countConsumers(net.minecraft.server.level.ServerLevel server, Set<BlockPos> pipes) {
        Set<BlockPos> machines = new LinkedHashSet<>();
        for (BlockPos pipe : pipes) {
            for (Direction side : Direction.values()) {
                BlockPos pos = pipe.relative(side);
                if (isConsumer(server, pos)) {
                    machines.add(pos);
                }
            }
        }
        return machines.size();
    }

    private static boolean isConsumer(net.minecraft.server.level.ServerLevel server, BlockPos pos) {
        BlockEntity be = server.getBlockEntity(pos);
        if (be instanceof ProcessBlockEntity process) {
            return switch (process.kind()) {
                case MASHING, DISTILLER, RECTIFIER -> true;
                default -> false;
            };
        }
        return be instanceof BreweryBlockEntity;
    }

    /** Burns a fractional amount of fuel and carries the remainder to the next tick. */
    private double fuelledBurn() {
        // The large furnace is more efficient: its firebrick shell keeps the heat
        // in, so it eats fuel at 70% of the small one's rate.
        return Heat.fuelBurn(damper) * (formed() ? 0.7 : 1.0);
    }

    /** Pulls the fuel out of the slot and lights it. */
    private void ignite() {
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ItemStack fuel = inventory.getItem(slot);
            int ticks = fuelTicks(fuel);
            if (ticks <= 0) {
                continue;
            }
            ItemStack remainder = fuel.getCraftingRemainingItem();
            fuel.shrink(1);
            if (!remainder.isEmpty() && level != null) {
                // Never stall the only fuel slot with a non-fuel remainder (an
                // empty spirit bottle): a remainder that is itself fuel may stay,
                // anything else is handed back beside the firebox.
                if (fuel.isEmpty() && fuelTicks(remainder) > 0) {
                    inventory.setItem(slot, remainder);
                } else {
                    Block.popResource(level, worldPosition.above(), remainder);
                }
            }
            burnTotal = ticks;
            burnTime = ticks;
            fuelFraction = 0.0;
            inventory.setChanged();
            return;
        }
    }

    public void dropContents() {
        if (level == null) {
            return;
        }
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ItemStack fuel = inventory.removeItemNoUpdate(slot);
            if (!fuel.isEmpty()) {
                Block.popResource(level, worldPosition, fuel);
            }
        }
    }

    @Override
    public void setRemoved() {
        // Hand the pipe run back so the machines behind it cool down instead of
        // keeping the last heat forever once the fire is taken away.
        if (level != null && !level.isClientSide) {
            for (BlockPos pos : ownedPipes) {
                if (level.getBlockEntity(pos) instanceof HeatPipeBlockEntity pipe
                        && worldPosition.equals(pipe.owner())) {
                    pipe.clearOwner();
                }
            }
            ownedPipes.clear();
        }
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, inventory.getItems(), registries);
        tag.putInt("BurnTime", burnTime);
        tag.putInt("BurnTotal", burnTotal);
        tag.putInt("Damper", damper);
        tag.putDouble("Heat", heat);
        tag.putInt("BoostTicks", boostTicks);
        tag.putDouble("FuelFraction", fuelFraction);
        if (!ownedPipes.isEmpty()) {
            tag.putLongArray("OwnedPipes", ownedPipes.stream().mapToLong(BlockPos::asLong).toArray());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        NonNullList<ItemStack> items = inventory.getItems();
        for (int slot = 0; slot < items.size(); slot++) {
            items.set(slot, ItemStack.EMPTY);
        }
        ContainerHelper.loadAllItems(tag, items, registries);
        burnTime = Math.max(0, tag.getInt("BurnTime"));
        burnTotal = Math.max(0, tag.getInt("BurnTotal"));
        damper = tag.contains("Damper")
                ? Math.max(0, Math.min(Heat.DAMPER_LEVELS - 1, tag.getInt("Damper")))
                : 2;
        heat = Math.max(0.0, tag.getDouble("Heat"));
        boostTicks = Math.max(0, tag.getInt("BoostTicks"));
        fuelFraction = Math.max(0.0, Math.min(4.0, tag.getDouble("FuelFraction")));
        ownedPipes.clear();
        for (long packed : tag.getLongArray("OwnedPipes")) {
            ownedPipes.add(BlockPos.of(packed));
        }
    }
}
