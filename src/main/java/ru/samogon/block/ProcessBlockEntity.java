package ru.samogon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import ru.samogon.config.SamogonConfig;
import ru.samogon.effect.Intoxication;
import ru.samogon.item.BatchData;
import ru.samogon.item.BatchItem;
import ru.samogon.menu.ProcessMenu;
import ru.samogon.process.BatchNbt;
import ru.samogon.process.BeerStyle;
import ru.samogon.process.BlendCatalog;
import ru.samogon.process.Brewing;
import ru.samogon.process.Environment;
import ru.samogon.process.GrapeVariety;
import ru.samogon.process.Heat;
import ru.samogon.process.HeatWatch;
import ru.samogon.process.MachineData;
import ru.samogon.process.Quality;
import ru.samogon.process.Simulation;
import ru.samogon.process.Simulation.Batch;
import ru.samogon.process.Simulation.Fraction;
import ru.samogon.process.SpiritType;
import ru.samogon.process.StillNbt;
import ru.samogon.process.StillRun;
import ru.samogon.process.Wine;
import ru.samogon.process.WineStyle;
import ru.samogon.registry.ModBlocks;
import ru.samogon.registry.ModItems;
import ru.samogon.registry.ModSounds;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Shared block entity for every processing machine. The state machine is
 * deliberately small; the interesting physics lives in Simulation and StillRun.
 *
 * Stage conventions:
 * 0 = empty, 1 = loaded, 2 = waiting for an ingredient, 3 = processing,
 * 4 = finished product ready to be bottled.
 */
public final class ProcessBlockEntity extends BlockEntity {
    private static final int MASH_TICKS = 400;
    private static final int FERMENT_TICKS = 6000;
    private static final int RECTIFY_TICKS = 1200;
    private static final int FILTER_TICKS = 600;
    private static final int BLEND_TICKS = 200;
    private static final int DILUTION_TICKS = 200;
    private static final int AGE_TICKS = 6000;
    private static final int INFUSE_TICKS = 3000;
    public static final int COOLANT_PER_BUCKET = 6000;
    public static final int MAX_COOLANT = 18000;
    private static final int BOTTLE = StillRun.BOTTLE_VOLUME;
    private static final int JAR = 1000;
    /** One wooden mug of beer, matching the beer item's own volume. */
    private static final int MUG = 500;
    /** Hop boil to bottling time for the standalone beer barrel. */
    private static final int BEER_FERMENT_TICKS = 4000;
    /** Crushing one charge of grapes. */
    private static final int PRESS_TICKS = 200;
    /** Tirage, second fermentation, lees ageing, riddling, disgorging and dosage. */
    private static final int SPARKLING_TICKS = 6000;

    /** Scales a base machine duration by the configured global speed multiplier. */
    private static int ticks(int baseTicks) {
        return SamogonConfig.machineTicks(baseTicks);
    }

    public static final int SLOT_INPUT = 0;
    public static final int SLOT_ADDITIVE = 1;
    public static final int SLOT_ADDITIVE_COUNT = BlendCatalog.MAX_ADDITIVES;
    public static final int SLOT_ADDITIVE_LAST = SLOT_ADDITIVE + SLOT_ADDITIVE_COUNT - 1;
    public static final int SLOT_OUTPUT = SLOT_ADDITIVE_LAST + 1;
    public static final int SLOT_COUNT = SLOT_OUTPUT + 1;

    /** Old machines used input / additive / output at slots 0 / 1 / 2. */
    private static final int INVENTORY_LAYOUT = 2;

    /**
     * The first five slots after the batch/raw input are ingredients for the
     * blending table. Every other machine only uses the first additive slot.
     * The bottle/container result lives after all five additive slots. Keeping
     * the inventory in the block entity means the menu can use ordinary slot
     * syncing and the contents survive a world reload.
     */
    private final SimpleContainer inventory = new SimpleContainer(SLOT_COUNT) {
        @Override
        public void setChanged() {
            super.setChanged();
            ProcessBlockEntity.this.setChanged();
        }
    };

    private final ContainerData machineData = new ContainerData() {
        @Override
        public int get(int index) {
            Batch b = kind() == ProcessBlock.Kind.TASTING ? tastingBatch : batch;
            StillRun s = still;
            return switch (index) {
                case MachineData.STAGE -> stage;
                case MachineData.PROGRESS -> progressPercent();
                case MachineData.DURATION -> duration;
                case MachineData.ACTIVE -> active ? 1 : 0;
                case MachineData.READY -> isReady() ? 1 : 0;
                case MachineData.TEMPERATURE -> (int) Math.round(temperature * 10.0);
                case MachineData.AMBIENT -> (int) Math.round(ambient * 10.0);
                case MachineData.HEAT -> (int) Math.round(Environment.machineHeat(level, worldPosition) * 100);
                case MachineData.COOLANT_MINUTES -> (int) Math.round(coolant / 360.0);
                case MachineData.BATCH_VOLUME -> b == null ? 0 : (int) Math.round(b.volume());
                case MachineData.BATCH_ABV -> b == null ? 0 : (int) Math.round(b.abv() * 10.0);
                case MachineData.BATCH_QUALITY -> b == null ? 0 : b.quality();
                case MachineData.BATCH_IMPURITIES -> b == null ? 0 : b.impurities();
                case MachineData.BATCH_AGE -> b == null ? 0 : b.age();
                case MachineData.BATCH_FILTERED -> b != null && b.filtered() ? 1 : 0;
                case MachineData.STILL_PRESENT -> s == null ? 0 : 1;
                case MachineData.STILL_TEMPERATURE -> s == null ? 0 : (int) Math.round(s.temperature() * 10.0);
                case MachineData.STILL_ABV -> s == null ? 0 : (int) Math.round(s.abv() * 10.0);
                case MachineData.STILL_PRESSURE -> s == null ? 0 : (int) Math.round(s.pressure() * 100.0);
                case MachineData.HEADS_VOLUME -> s == null ? 0 : (int) Math.round(s.cutVolume(Fraction.HEADS));
                case MachineData.HEARTS_VOLUME -> s == null ? 0 : (int) Math.round(s.cutVolume(Fraction.HEARTS));
                case MachineData.TAILS_VOLUME -> s == null ? 0 : (int) Math.round(s.cutVolume(Fraction.TAILS));
                case MachineData.STILL_FINISHED -> s != null && s.finished() ? 1 : 0;
                case MachineData.RECEIVER -> receiver.ordinal();
                case MachineData.SIEVE -> sieve ? 1 : 0;
                case MachineData.AGING_KIND -> agingKindId();
                case MachineData.STILL_CLEARABLE ->
                        s != null && s.finished() && totalCuts() <= 0.0001 ? 1 : 0;
                case MachineData.BLEND_ADDITIVES -> additiveCount();
                case MachineData.STILL_FRACTIONAL ->
                        (s != null ? s.fractional() : fractional) ? 1 : 0;
                case MachineData.RECTIFY_RUNS -> columnRunsTarget;
                case MachineData.RECTIFY_RUN -> b == null ? 0 : b.columnRuns();
                case MachineData.TASTING_VALID -> tastingValid ? 1 : 0;
                case MachineData.TASTING_TYPE -> tastingType;
                case MachineData.TASTING_INTOX -> tastingIntox;
                case MachineData.TASTING_DURATION -> tastingDuration;
                case MachineData.TASTING_AURA -> tastingAura;
                case MachineData.TASTING_AURA_LEVEL -> tastingAuraLevel;
                case MachineData.TASTING_AURA_COUNT -> tastingAuraCount;
                case MachineData.TASTING_TECHNICAL -> tastingTechnical;
                case MachineData.TASTING_DRINKABLE -> tastingDrinkable;
                case MachineData.PRESS_SKIN_CONTACT -> skinContact ? 1 : 0;
                case MachineData.SPARKLING_DOSAGE -> dosage;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            // The client only mirrors these values; all mutations go through
            // the machine's server-side methods.
        }

        @Override
        public int getCount() {
            return MachineData.COUNT;
        }
    };

    private int stage;
    private int progress;
    private int duration;
    private boolean active;
    private int coolant;
    private int tickCounter;
    private int settle;
    private double temperature = 20;
    private double ambient = 20;
    private double deviationSum;
    private int deviationSamples;
    private double ambientSum;
    private int ambientSamples;
    private boolean sieve;
    private boolean announcedDone;
    private Batch batch;
    /** Follows the fire under the mash tun so a scorched mash costs quality. */
    private final HeatWatch mashHeat = new HeatWatch();
    /** Spirit bottle loaded into the blending table for fortification. */
    private Batch fortifyBatch;
    /** Item of that spirit bottle, so it can be handed back if the block breaks. */
    private Item fortifyItem;
    private StillRun still;
    private String agingKind = "";
    private String blendComposition = "";
    /** Flavouring pulled from the input slot for a beer fermentation. */
    private String fermentAdditive = Brewing.NO_ADDITIVE;
    private Fraction receiver = Fraction.HEARTS;
    /** Pot-still mode chosen before charging: separate fractions or run whole. */
    private boolean fractional = true;
    /** Column passes requested in the GUI (1..6). */
    private int columnRunsTarget = 1;
    /** Passes still to perform for the currently loaded rectifier charge. */
    private int columnRunsLeft;
    /** Wine press: keep the skins in contact (red) or press straight off (rosé). */
    private boolean skinContact = true;
    /** Bottle rack: selected dosage, as the ordinal of {@code Wine.Dosage}. */
    private int dosage = Wine.Dosage.BRUT.ordinal();
    /**
     * The tasting table never runs a process: it only reads a bottle with a
     * hydrometer. Its batch is kept apart from the process batch so breaking
     * the table cannot bottle a phantom duplicate of the sample.
     */
    private Batch tastingBatch;
    private boolean tastingValid;
    private int tastingType;
    private int tastingIntox;
    private int tastingDuration;
    private int tastingAura;
    private int tastingAuraLevel;
    private int tastingAuraCount;
    private int tastingTechnical;
    private int tastingDrinkable;
    private Map<String, Integer> tastingAuras = Map.of();

    public ProcessBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.PROCESS_BLOCK_ENTITY.get(), pos, state);
    }

    public ProcessBlock.Kind kind() {
        return ((ProcessMachine) getBlockState().getBlock()).kind();
    }

    public Container inventory() {
        return inventory;
    }

    public ContainerData data() {
        return machineData;
    }

    public Fraction receiver() {
        return receiver;
    }

    public void openMachine(Player player) {
        if (!(player instanceof ServerPlayer server)) return;
        server.openMenu(new SimpleMenuProvider(
                        (id, playerInventory, ignored) -> ProcessMenu.server(id, playerInventory, this),
                        getBlockState().getBlock().getName()),
                buffer -> {
                    buffer.writeBlockPos(worldPosition);
                    buffer.writeByte(kind().ordinal());
                });
    }

    /** Called when the block is broken so GUI contents are not silently lost. */
    public void dropContents() {
        if (level == null) return;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                Block.popResource(level, worldPosition, stack.copy());
                inventory.setItem(i, ItemStack.EMPTY);
            }
        }
        dropProcess();
    }

    /**
     * Bottles the liquid still inside the machine before it is removed, so
     * breaking a machine mid-process does not silently destroy a wash, a still
     * charge or a batch that was waiting to be bottled.
     */
    private void dropProcess() {
        if (still != null) {
            for (Fraction fraction : Fraction.values()) {
                for (int guard = 0; guard < 64 && still.cutVolume(fraction) > 0.0001; guard++) {
                    double available = still.cutVolume(fraction);
                    int amount = (int) Math.min(BOTTLE, Math.ceil(available));
                    Batch portion = still.drain(fraction, amount);
                    if (portion == null) break;
                    Block.popResource(level, worldPosition, BatchData.create(cutItem(fraction), portion));
                }
            }
            still = null;
        }
        if (batch != null) {
            Item output = inProcessItem();
            double portionSize = output instanceof BatchItem item && item.defaultVolume() > 0
                    ? item.defaultVolume() : BOTTLE;
            int guard = 0;
            while (batch != null && guard++ < 64) {
                Batch portion = takePortion(portionSize);
                Block.popResource(level, worldPosition, BatchData.create(output, portion));
            }
        }
        if (fortifyBatch != null) {
            // A fortification blend consumes the spirit from the additive slot
            // and keeps only its batch. Breaking the table must hand that bottle
            // back instead of destroying it.
            Block.popResource(level, worldPosition, BatchData.create(
                    fortifyItem != null ? fortifyItem : ModItems.NEUTRAL_SPIRIT.get(), fortifyBatch));
            fortifyBatch = null;
            fortifyItem = null;
        }
        stage = 0;
        progress = 0;
        duration = 0;
        active = false;
        sieve = false;
        agingKind = "";
        blendComposition = "";
        fermentAdditive = Brewing.NO_ADDITIVE;
    }

    /** Bottle item that best matches the batch currently inside this machine. */
    private Item inProcessItem() {
        return switch (kind()) {
            case MASHING -> ModItems.SWEET_WORT.get();
            case FERMENTATION -> {
                // The barrel is shared: a must still waiting for yeast leaves as
                // grape must, a finished wine as a wine bottle, and only a plain
                // wash keeps the old wort/mash bottle.
                if (Wine.isMust(batch)) yield ModItems.GRAPE_MUST.get();
                if (Wine.isWine(batch)) yield ModItems.WINE.get();
                yield stage <= 1 ? ModItems.SWEET_WORT.get() : ModItems.FERMENTED_MASH.get();
            }
            case DISTILLER -> ModItems.HEARTS_FRACTION.get();
            case RECTIFIER -> batch != null && batch.abv() >= 99
                    ? ModItems.ANHYDROUS_SPIRIT.get() : ModItems.NEUTRAL_SPIRIT.get();
            case FILTER -> ModItems.FILTERED_SPIRIT.get();
            case BLENDING -> Wine.isWine(batch) ? ModItems.WINE.get()
                    : Wine.isSparkling(batch) ? ModItems.SPARKLING_WINE.get()
                    : isBeerBatch() ? ModItems.BEER.get()
                    : isKvassBatch() ? ModItems.KVASS.get() : ModItems.SAMOGON.get();
            case DILUTION -> ModItems.DILUTED_SPIRIT.get();
            case AGING -> Wine.isWine(batch) ? ModItems.WINE.get() : ModItems.OAK_AGED_SPIRIT.get();
            case BEER_FERMENTATION -> isKvassWort() ? ModItems.KVASS_WORT.get()
                    : isKvassBatch() ? ModItems.KVASS.get() : ModItems.BEER.get();
            case PRESSING -> ModItems.GRAPE_MUST.get();
            case SPARKLING -> ModItems.SPARKLING_WINE.get();
            // The tasting table never bottles anything: the sample stays on it.
            case TASTING -> null;
        };
    }

    public boolean cycleReceiver() {
        if (kind() != ProcessBlock.Kind.DISTILLER) return false;
        // A whole run collects everything in one receiver, so cycling is meaningless.
        if (still != null && !still.fractional()) return false;
        receiver = receiver == Fraction.HEADS ? Fraction.HEARTS
                : receiver == Fraction.HEARTS ? Fraction.TAILS : Fraction.HEADS;
        setChanged();
        return true;
    }

    /**
     * Switches the pot still between a fractional run (heads / hearts / tails)
     * and a single whole run. The choice is locked while a charge is loaded.
     */
    public boolean toggleFractional() {
        if (kind() != ProcessBlock.Kind.DISTILLER || still != null) return false;
        fractional = !fractional;
        if (!fractional) receiver = Fraction.HEARTS;
        setChanged();
        return true;
    }

    public boolean isFractional() {
        return still != null ? still.fractional() : fractional;
    }

    /**
     * Wine press: switches between a red maceration (skins stay in contact)
     * and a straight pressing that gives rosé. Locked once the press runs.
     */
    public boolean cycleSkinContact() {
        if (kind() != ProcessBlock.Kind.PRESSING || stage == 3) return false;
        skinContact = !skinContact;
        setChanged();
        return true;
    }

    public boolean skinContact() {
        return skinContact;
    }

    /** Bottle rack: cycles the dosage, from brut nature to doux. */
    public boolean cycleDosage() {
        if (kind() != ProcessBlock.Kind.SPARKLING || stage == 3) return false;
        dosage = (dosage + 1) % Wine.Dosage.values().length;
        setChanged();
        return true;
    }

    public int dosageIndex() {
        return dosage;
    }

    /** Cycles the desired number of passes through the rectification column. */
    public boolean cycleColumnRuns() {
        if (kind() != ProcessBlock.Kind.RECTIFIER || stage == 3) return false;
        int next = columnRunsTarget >= 6 ? 1 : columnRunsTarget + 1;
        // Shortening the run can leave an already loaded sieve with no usable
        // pass. Hand it back rather than destroying it at the end of the run.
        if (sieve && batch != null && batch.columnRuns() + next < 4) {
            sieve = false;
            if (level != null && !level.isClientSide) {
                Block.popResource(level, worldPosition, new ItemStack(ModItems.MOLECULAR_SIEVE.get()));
            }
        }
        columnRunsTarget = next;
        setChanged();
        return true;
    }

    /** True when the requested passes will actually reach the sieve's 4th run. */
    private boolean canUseSieve() {
        return batch != null && batch.columnRuns() + columnRunsTarget >= 4;
    }

    public int columnRunsTarget() {
        return columnRunsTarget;
    }

    /** The receiver that actually collects product for the current mode. */
    private Fraction effectiveReceiver() {
        if (still != null && !still.fractional()) return Fraction.HEARTS;
        return receiver;
    }

    public boolean clearStill() {
        if (kind() != ProcessBlock.Kind.DISTILLER || still == null
                || !still.finished() || totalCuts() > 0.0001) {
            return false;
        }
        still = null;
        stage = 0;
        active = false;
        progress = 0;
        duration = 0;
        coolant = 0;
        announcedDone = false;
        setChanged();
        return true;
    }

    private int agingKindId() {
        return switch (agingKind) {
            case "dilute" -> 1;
            case "berry" -> 2;
            case "honey" -> 3;
            case "botanical" -> 4;
            case "blend" -> 5;
            default -> 0;
        };
    }

    /** Number of occupied ingredient slots in the five-slot blending tray. */
    public int additiveCount() {
        int count = 0;
        for (int i = SLOT_ADDITIVE; i <= SLOT_ADDITIVE_LAST; i++) {
            if (!inventory.getItem(i).isEmpty()) count++;
        }
        return count;
    }

    private int firstEmptyAdditiveSlot() {
        for (int i = SLOT_ADDITIVE; i <= SLOT_ADDITIVE_LAST; i++) {
            if (inventory.getItem(i).isEmpty()) return i;
        }
        return -1;
    }

    private static boolean isBlendAdditive(ItemStack stack) {
        return stack.is(Items.WATER_BUCKET) || BlendCatalog.find(stack) != null
                || isFortifyingSpirit(stack) || isCuveePartner(stack);
    }

    /**
     * A bottle of plain still wine can marry the wine already in the table into
     * a cuvée. Port, sherry and aromatized wines are finished and rejected, as
     * are sparkling wines: only a still wine is a blending partner.
     */
    private static boolean isCuveePartner(ItemStack stack) {
        if (!(stack.getItem() instanceof BatchItem)) return false;
        try {
            Batch batch = BatchData.read(stack);
            return batch != null && batch.volume() >= 100 && Wine.canFortify(batch);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * A bottle of strong spirit can fortify a still wine at the blending table.
     * Anything already distilled counts: neutral spirit, whiskey, rum, chacha
     * and the grape brandy the winemaker's guide recommends. An undistilled
     * wine, must, brew or wash is not a spirit and stays out.
     */
    private static boolean isFortifyingSpirit(ItemStack stack) {
        if (!(stack.getItem() instanceof BatchItem)) return false;
        try {
            Batch batch = BatchData.read(stack);
            return batch != null && batch.abv() >= 30 && batch.volume() >= 100
                    && batch.passes() >= 1;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Starts a blend from the GUI button or from Shift+right-click with an
     * empty hand. Water alone keeps the old dilution-in-the-blending-table
     * behaviour; water mixed with aromatic ingredients is rejected so the
     * five-slot recipe cannot be accidentally diluted.
     */
    public boolean startBlending(Player player) {
        if (kind() != ProcessBlock.Kind.BLENDING || stage != 1 || batch == null) {
            return false;
        }

        boolean hasWater = false;
        int waterSlots = 0;
        Batch fortifier = null;
        int fortifierSlot = -1;
        Item fortifierItem = null;
        Batch cuveePartner = null;
        int cuveeSlot = -1;
        List<BlendCatalog.Additive> additives = new ArrayList<>();
        List<Integer> filledSlots = new ArrayList<>();
        for (int i = SLOT_ADDITIVE; i <= SLOT_ADDITIVE_LAST; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            filledSlots.add(i);
            if (stack.is(Items.WATER_BUCKET)) {
                hasWater = true;
                waterSlots++;
                continue;
            }
            if (isFortifyingSpirit(stack)) {
                if (fortifier != null) return false;
                fortifier = BatchData.read(stack);
                fortifierSlot = i;
                fortifierItem = stack.getItem();
                continue;
            }
            if (isCuveePartner(stack)) {
                if (cuveePartner != null) return false;
                cuveePartner = BatchData.read(stack);
                cuveeSlot = i;
                continue;
            }
            BlendCatalog.Additive additive = BlendCatalog.find(stack);
            if (additive == null) {
                return false;
            }
            additives.add(additive);
        }

        if (hasWater && (additives.size() > 0 || waterSlots > 1 || fortifier != null
                || cuveePartner != null)) {
            return false;
        }
        if (additives.isEmpty() && !hasWater && fortifier == null && cuveePartner == null) {
            return false;
        }

        if (cuveePartner != null) {
            // A cuvée is the wine already in the table plus one bottle of
            // another still wine. It is married immediately: the base is
            // loaded, so there is no work left for a timer to represent.
            if (hasWater || !additives.isEmpty() || fortifier != null
                    || filledSlots.size() != 1) {
                return false;
            }
            if (!Wine.canFortify(batch)) {
                refuse(player, "message.samogon.blend.cuvee.base");
                return false;
            }
            Batch married;
            try {
                married = Wine.cuvee(batch, cuveePartner);
            } catch (IllegalArgumentException exception) {
                refuse(player, "message.samogon.blend.cuvee.base");
                return false;
            }
            consumeSlot(cuveeSlot);
            returnContainer(Items.GLASS_BOTTLE);
            batch = married;
            agingKind = "";
            blendComposition = "";
            fortifyBatch = null;
            fortifyItem = null;
            stage = 4;
            progress = 0;
            duration = 0;
            active = false;
            burst(ParticleTypes.SPLASH, 18, 0.3, 0.03);
            if (level != null) {
                level.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY,
                        SoundSource.BLOCKS, 0.5f, 1.1f);
            }
            setChanged();
            return true;
        }

        // Aromatizing is for a plain still wine. A port or sherry is finished:
        // berries would replace its style instead of making a sangria, so the
        // table refuses before anything is consumed.
        if (fortifier == null && !hasWater && Wine.isWine(batch) && !Wine.canAromatize(batch)) {
            refuse(player, "message.samogon.blend.fortified");
            return false;
        }

        if (fortifier != null) {
            // Fortification is one bottle of spirit and one still wine; mixing
            // it with aromatics would lose either the port or the vermouth.
            if (hasWater || !additives.isEmpty() || filledSlots.size() != 1) {
                return false;
            }
            if (!Wine.canFortify(batch)) {
                refuse(player, "message.samogon.blend.finished");
                return false;
            }
            consumeSlot(fortifierSlot);
            returnContainer(Items.GLASS_BOTTLE);
            fortifyBatch = fortifier;
            fortifyItem = fortifierItem;
            blendComposition = "";
            agingKind = "fortify";
            stage = 3;
            progress = 0;
            duration = ticks(BLEND_TICKS);
            setChanged();
            return true;
        }

        if (hasWater) {
            // A single bucket is the old dilution operation. It is deliberately
            // not part of a five-ingredient maceration.
            if (batch.abv() <= 40) {
                return false;
            }
            if (!fitsDilutionBasin(batch)) {
                return false;
            }
            for (int slot : filledSlots) {
                consumeSlot(slot);
                returnContainer(Items.BUCKET);
            }
            agingKind = "dilute";
            blendComposition = "";
            stage = 3;
            progress = 0;
            duration = ticks(BLEND_TICKS);
            setChanged();
            return true;
        }

        blendComposition = BlendCatalog.encode(additives);
        for (int slot : filledSlots) {
            ItemStack stack = inventory.getItem(slot);
            Item container = stack.is(Items.HONEY_BOTTLE) ? Items.GLASS_BOTTLE
                    : stack.is(Items.WATER_BUCKET) ? Items.BUCKET : null;
            consumeSlot(slot);
            returnContainer(container);
        }
        agingKind = "blend";
        stage = 3;
        progress = 0;
        duration = ticks(INFUSE_TICKS);
        setChanged();
        return true;
    }

    /** Short action-bar note when the blending table refuses a finished wine. */
    private static void refuse(Player player, String key) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key), true);
        }
    }

    /** Adds one manually held additive to the first free tray slot. */
    private boolean addBlendAdditive(Player player, ItemStack stack) {
        if (!isBlendAdditive(stack)) return false;
        int slot = firstEmptyAdditiveSlot();
        if (slot < 0) {
            return true;
        }
        inventory.setItem(slot, stack.copyWithCount(1));
        // Keep the container tied to the stored tray item. startBlending
        // returns the bottle/bucket when it consumes the tray, so returning it
        // here as well would duplicate it.
        consume(player, stack, null);

        setChanged();
        return true;
    }

    public void tick() {
        if (level == null || level.isClientSide) return;
        tickCounter++;
        if (tickCounter % 20 == 0) ambient = Environment.temperature(level, worldPosition);
        processAutomation();
        switch (kind()) {
            case MASHING -> tickMashing();
            case FERMENTATION, BEER_FERMENTATION -> tickFermentation();
            case DISTILLER -> tickDistiller();
            case RECTIFIER -> tickRectifier();
            case FILTER -> tickFilter();
            case BLENDING -> tickBlending();
            case DILUTION -> tickDilution();
            case AGING -> tickAging();
            case PRESSING -> tickPressing();
            case SPARKLING -> tickSparkling();
            case TASTING -> refreshTasting();
        }
        updateTemperature();
        updateVisualState();
        emitEffects();
        if (tickCounter % 100 == 0) setChanged();
    }

    // === CONTAINER AUTOMATION ===

    /**
     * The GUI is deliberately just another way to use the machine. Every
     * operation which used to require a right-click is performed from the
     * machine slots here, on the server, without consuming the player's held
     * item. Hand interactions remain available for players who prefer them.
     */
    private void processAutomation() {
        // The tasting table only reads the sample. Its input must stay in place,
        // so the shared load/consume automation has nothing to do here.
        if (kind() == ProcessBlock.Kind.TASTING) return;
        if (kind() == ProcessBlock.Kind.DISTILLER) {
            fillCoolantFromSlot();
            if (coolant <= 0) pullCoolantFromCondensers(COOLANT_PER_BUCKET);
        }
        if (stage == 0) {
            ItemStack input = inventory.getItem(SLOT_INPUT);
            if (!input.isEmpty() && loadInput(input)) {
                Item container = inputContainer(input);
                consumeSlot(SLOT_INPUT);
                returnContainer(container);
            }
        }
        if (stage == 1) tryAdditive();
        if (isReady()) bottleResult();
    }

    private void fillCoolantFromSlot() {
        ItemStack additive = inventory.getItem(SLOT_ADDITIVE);
        if (!additive.is(Items.WATER_BUCKET) || coolant >= MAX_COOLANT) return;
        // Leave the bucket in the slot until the whole charge fits: accepting
        // a partial amount and still consuming the bucket destroyed water.
        if (MAX_COOLANT - coolant < COOLANT_PER_BUCKET) return;
        consumeSlot(SLOT_ADDITIVE);
        coolant += COOLANT_PER_BUCKET;
        returnContainer(Items.BUCKET);
    }

    /**
     * Draws coolant from any condenser block touching this still. Only as much
     * as asked for is taken so several stills can share one reservoir. Returns
     * true when at least some water was moved.
     */
    private boolean pullCoolantFromCondensers(int maxAmount) {
        if (level == null || coolant >= MAX_COOLANT) return false;
        int want = Math.min(maxAmount, MAX_COOLANT - coolant);
        boolean pulled = false;
        for (Direction side : Direction.values()) {
            if (want <= 0) break;
            if (level.getBlockEntity(worldPosition.relative(side)) instanceof CondenserBlockEntity condenser) {
                int drawn = condenser.drain(want);
                if (drawn > 0) {
                    coolant += drawn;
                    want -= drawn;
                    pulled = true;
                }
            }
        }
        return pulled;
    }

    private boolean loadInput(ItemStack stack) {
        switch (kind()) {
            case MASHING -> {
                String origin = null;
                int bonus = 0;
                if (stack.is(ModItems.MALT.get())) {
                    origin = "grain";
                    bonus = 4;
                } else if (stack.is(Items.WHEAT)) {
                    origin = "grain";
                } else if (stack.is(Items.SUGAR)) {
                    origin = "sugar";
                    bonus = -4;
                } else if (stack.is(Items.SWEET_BERRIES)) {
                    origin = "berry";
                    bonus = 2;
                } else if (stack.is(Items.HONEY_BOTTLE)) {
                    origin = "honey";
                    bonus = 6;
                } else if (stack.is(Items.POTATO)) {
                    origin = "potato";
                    bonus = -2;
                } else if (stack.is(Items.BEETROOT)) {
                    origin = "beetroot";
                    bonus = 0;
                } else if (stack.is(Items.SUGAR_CANE)) {
                    origin = "cane";
                    bonus = 1;
                } else if (stack.is(Items.APPLE)) {
                    origin = "apple";
                    bonus = 3;
                } else if (stack.is(Items.COCOA_BEANS)) {
                    origin = "cocoa";
                    bonus = 0;
                } else if (stack.is(Items.MELON_SLICE)) {
                    origin = "melon";
                    bonus = 1;
                } else if (stack.is(Items.CARROT)) {
                    origin = "carrot";
                    bonus = 2;
                } else if (stack.is(Items.CACTUS)) {
                    origin = "cactus";
                    bonus = 1;
                }
                if (origin == null) return false;
                batch = Simulation.mash(origin, bonus);
                stage = 3;
                progress = 0;
                duration = ticks(MASH_TICKS);
                settle = 0;
                active = false;
                mashHeat.reset();
                return true;
            }
            case FERMENTATION -> {
                Batch wort = readBatch(stack);
                // Brewing belongs to the brewery multiblock; the barrel must
                // never swallow a brewer's wort or a hopped wort.
                if (wort == null || wort.abv() > 0.5 || Brewing.isBrew(wort)) return false;
                batch = wort;
                stage = 1;
                progress = 0;
                duration = 0;
                settle = 0;
                sieve = false;
                agingKind = "";
                active = false;
                return true;
            }
            case BEER_FERMENTATION -> {
                // Hop-boiled brewer's wort or kvass wort is charged here; the
                // barrel is the last brewery step, so sweet wort and finished
                // drinks bounce.
                Batch hopped = readBatch(stack);
                if (hopped == null) return false;
                int step = Brewing.stageOf(hopped);
                if (step != Brewing.STAGE_HOPPED && step != Brewing.STAGE_KVASS_WORT) return false;
                batch = hopped;
                stage = 1;
                progress = 0;
                duration = 0;
                settle = 0;
                fermentAdditive = Brewing.NO_ADDITIVE;
                active = false;
                return true;
            }
            case DISTILLER -> {
                Batch wash = readBatch(stack);
                if (still != null || wash == null || wash.abv() < 1 || wash.volume() < 100) return false;
                batch = null;
                stage = 3;
                progress = 0;
                duration = 0;
                settle = 0;
                announcedDone = false;
                receiver = Fraction.HEARTS;
                still = new StillRun(wash, fractional);
                active = false;
                return true;
            }
            case RECTIFIER -> {
                Batch feed = readBatch(stack);
                if (feed == null || feed.abv() < 1 || feed.volume() < 10) return false;
                batch = feed;
                stage = 1;
                progress = 0;
                duration = 0;
                settle = 0;
                columnRunsLeft = 0;
                sieve = false;
                active = false;
                return true;
            }
            case FILTER -> {
                Batch feed = readBatch(stack);
                if (feed == null || feed.abv() < 1) return false;
                batch = feed;
                stage = 1;
                progress = 0;
                duration = 0;
                active = false;
                return true;
            }
            case BLENDING -> {
                Batch feed = readBatch(stack);
                if (feed == null) return false;
                batch = feed;
                stage = 1;
                progress = 0;
                duration = 0;
                agingKind = "";
                blendComposition = "";
                active = false;
                return true;
            }
            case DILUTION -> {
                Batch feed = readBatch(stack);
                if (feed == null || feed.abv() <= 40 || !fitsDilutionBasin(feed)) return false;
                batch = feed;
                stage = 1;
                progress = 0;
                duration = 0;
                agingKind = "";
                active = false;
                return true;
            }
            case AGING -> {
                Batch feed = readBatch(stack);
                if (feed == null || !Simulation.canAge(feed.abv())) return false;
                batch = feed;
                stage = 1;
                progress = 0;
                duration = 0;
                agingKind = "";
                fortifyBatch = null;
                fortifyItem = null;
                active = false;
                return true;
            }
            case PRESSING -> {
                // Only whole grapes are charged. White grapes always make white
                // must; red grapes make red with skin contact and rosé without.
                // The variety travels into the must and names the wine later.
                GrapeVariety variety = ModItems.varietyOf(stack);
                if (variety == null) return false;
                batch = Wine.must(mustColor(variety, skinContact), variety);
                stage = 3;
                progress = 0;
                duration = ticks(PRESS_TICKS);
                settle = 0;
                active = false;
                return true;
            }
            case SPARKLING -> {
                // The rack is charged with a dry still wine; the sugar for the
                // tirage and the dosage goes into the additive slot afterwards.
                Batch wine = readBatch(stack);
                if (!Wine.isStillWine(wine)) return false;
                batch = wine;
                stage = 1;
                progress = 0;
                duration = 0;
                settle = 0;
                active = false;
                return true;
            }
            // The tasting table keeps its sample in the slot; it is never
            // consumed into the process batch.
            case TASTING -> {
            }
        }
        return false;
    }

    private void tryAdditive() {
        ItemStack additive = inventory.getItem(SLOT_ADDITIVE);
        if (additive.isEmpty()) return;
        Item container = null;
        switch (kind()) {
            case FERMENTATION -> {
                if (batch == null || !additive.is(ModItems.YEAST.get())) return;
                consumeSlot(SLOT_ADDITIVE);
                stage = 2;
                progress = 0;
                duration = ticks(FERMENT_TICKS);
                deviationSum = 0;
                deviationSamples = 0;
                ambientSum = 0;
                ambientSamples = 0;
            }
            case BEER_FERMENTATION -> {
                // Yeast is required; the optional flavouring sits in the input
                // slot, exactly like the brewery's fermentation step.
                if (batch == null || !additive.is(ModItems.YEAST.get())) return;
                ItemStack flavour = inventory.getItem(SLOT_INPUT);
                String flavouring = flavorOf(flavour);
                if (!Brewing.NO_ADDITIVE.equals(flavouring)) {
                    consumeSlot(SLOT_INPUT);
                    if (flavour.is(Items.HONEY_BOTTLE)) container = Items.GLASS_BOTTLE;
                }
                consumeSlot(SLOT_ADDITIVE);
                fermentAdditive = flavouring;
                stage = 2;
                progress = 0;
                duration = ticks(BEER_FERMENT_TICKS);
                deviationSum = 0;
                deviationSamples = 0;
                ambientSum = 0;
                ambientSamples = 0;
            }
            case RECTIFIER -> {
                // One sieve is enough. Without the sieve guard a stack left in
                // the additive slot was eaten one item per tick while the
                // column was heating up.
                if (sieve || batch == null || !additive.is(ModItems.MOLECULAR_SIEVE.get())) return;
                // The sieve only fires on the 4th run. Consuming it for a
                // shorter run wasted the item, so leave it in the slot until
                // the player asks for enough passes.
                if (!canUseSieve()) return;
                consumeSlot(SLOT_ADDITIVE);
                sieve = true;
            }
            case FILTER -> {
                if (batch == null || !additive.is(ModItems.ACTIVATED_CHARCOAL.get())) return;
                consumeSlot(SLOT_ADDITIVE);
                stage = 3;
                progress = 0;
                duration = ticks(FILTER_TICKS);
            }
            case BLENDING -> {
                // The five-slot tray is filled deliberately. Automation must
                // never start after the first ingredient, or the remaining
                // slots could not be used. Starting is handled by the GUI
                // button, Shift+empty-hand, or ProcessBlockEntity#startBlending.
                return;
            }
            case DILUTION -> {
                if (batch == null || !additive.is(Items.WATER_BUCKET)) return;
                consumeSlot(SLOT_ADDITIVE);
                container = Items.BUCKET;
                stage = 3;
                progress = 0;
                duration = ticks(DILUTION_TICKS);
            }
            case AGING -> {
                if (batch == null) return;
                if (Wine.isWine(batch) && additive.is(Items.SUGAR)) {
                    // The cask sweetens wine after fermentation: the number of
                    // sugar items chooses the sweetness band. Consume the whole
                    // charge so no leftovers trigger a second cycle later.
                    int count = additive.getCount();
                    for (int i = 0; i < count; i++) {
                        consumeSlot(SLOT_ADDITIVE);
                    }
                    agingKind = "wine_sugar:" + count;
                } else if (additive.is(ModItems.OAK_CHIPS.get())) {
                    consumeSlot(SLOT_ADDITIVE);
                    agingKind = Wine.isWine(batch) ? "oak" : "";
                } else {
                    return;
                }
                stage = 3;
                progress = 0;
                duration = ticks(AGE_TICKS);
            }
            case SPARKLING -> {
                // Sugar is the tirage charge and the dosage together; how many
                // items it costs depends on the selected sweetness.
                if (batch == null || !additive.is(Items.SUGAR)) return;
                int cost = Wine.Dosage.byIndex(dosage).sugarItems();
                if (additive.getCount() < cost) return;
                for (int i = 0; i < cost; i++) {
                    consumeSlot(SLOT_ADDITIVE);
                }
                stage = 3;
                progress = 0;
                duration = ticks(SPARKLING_TICKS);
                deviationSum = 0;
                deviationSamples = 0;
                ambientSum = 0;
                ambientSamples = 0;
            }
            case MASHING, DISTILLER, PRESSING, TASTING -> {
                return;
            }
        }
        returnContainer(container);
    }

    private static Item inputContainer(ItemStack stack) {
        // A filled vessel leaves behind its own empty: a glass bottle for a
        // spirit or a honey bottle, a wooden mug for a mug of beer.
        if (stack.getItem() instanceof ru.samogon.item.BatchItem batch) return batch.container();
        return stack.is(Items.HONEY_BOTTLE) ? Items.GLASS_BOTTLE : null;
    }

    private static Batch readBatch(ItemStack stack) {
        if (!(stack.getItem() instanceof BatchItem)) return null;
        try {
            return BatchData.read(stack);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private void consumeSlot(int slot) {
        ItemStack stack = inventory.getItem(slot);
        if (stack.isEmpty()) return;
        stack.shrink(1);
        inventory.setItem(slot, stack.isEmpty() ? ItemStack.EMPTY : stack);
    }

    /**
     * Empty buckets and bottles are useful byproducts. If the output slot is
     * already occupied (usually by the bottle that is waiting to be filled),
     * the container is dropped at the machine instead of vanishing.
     */
    private void returnContainer(Item container) {
        if (container == null) return;
        ItemStack returned = new ItemStack(container);
        // The output slot doubles as the machine's empty-vessel feeder, so a
        // container only belongs there when it is the vessel this machine fills.
        // Everything else (a bucket, or the glass bottle a beer barrel would
        // never fill) is dropped at the machine instead.
        if (container == outputContainer() && inventory.getItem(SLOT_OUTPUT).isEmpty()) {
            inventory.setItem(SLOT_OUTPUT, returned);
        } else if (level != null) {
            Block.popResource(level, worldPosition, returned);
        }
    }

    private void bottleResult() {
        // Beer is only ever served in a wooden mug, spirits only in a glass
        // bottle: the empties the output slot may hold depend on the batch.
        Item container = outputContainer();
        if (container == null) return;
        ItemStack output = inventory.getItem(SLOT_OUTPUT);
        if (!output.is(container) || output.getCount() != 1) return;

        if (kind() == ProcessBlock.Kind.DISTILLER) {
            if (still == null || !still.finished()) return;
            Fraction chosen = effectiveReceiver();
            double available = still.cutVolume(chosen);
            if (available <= 0.0001) return;
            int amount = (int) Math.min(BOTTLE, Math.ceil(available));
            Batch portion = still.drain(chosen, amount);
            if (portion == null) return;
            inventory.setItem(SLOT_OUTPUT, BatchData.create(cutItem(chosen), portion));
            playBottleSound();
            return;
        }

        if (!canBottleBatch()) return;
        Item item = outputItem();
        if (item == null) return;
        Batch portion = takePortion(outputVolume());
        inventory.setItem(SLOT_OUTPUT, BatchData.create(item, portion));
        playBottleSound();
    }

    /** The empty vessel the output slot must hold for the current batch. */
    private Item outputContainer() {
        return switch (kind()) {
            case TASTING -> null;
            case BEER_FERMENTATION -> ModItems.WOODEN_MUG.get();
            case BLENDING -> isMugBatch() ? ModItems.WOODEN_MUG.get() : Items.GLASS_BOTTLE;
            default -> Items.GLASS_BOTTLE;
        };
    }

    /** Volume drawn from the batch by one bottle or mug of the current kind. */
    private double outputVolume() {
        return switch (kind()) {
            case MASHING -> JAR;
            case FERMENTATION -> Wine.isWine(batch) ? Wine.BOTTLE_VOLUME : JAR;
            case PRESSING -> Wine.MUST_VOLUME;
            case SPARKLING -> Wine.BOTTLE_VOLUME;
            case AGING -> Wine.isWine(batch) ? Wine.BOTTLE_VOLUME : BOTTLE;
            case BEER_FERMENTATION -> MUG;
            // Wine keeps its own bottle size at the blending table: a cuvée of
            // two bottles must not turn into a tray of tiny spirit samples.
            case BLENDING -> isMugBatch() ? MUG
                    : Wine.isWine(batch) ? Wine.BOTTLE_VOLUME : BOTTLE;
            default -> BOTTLE;
        };
    }

    /** True when the loaded batch is a finished beer rather than a spirit. */
    private boolean isBeerBatch() {
        return Brewing.isFinishedBeer(batch);
    }

    /** True when the loaded batch is finished bread kvass. */
    private boolean isKvassBatch() {
        return Brewing.isFinishedKvass(batch);
    }

    /** True when the batch is served in a wooden mug: beer or bread kvass. */
    private boolean isMugBatch() {
        return isBeerBatch() || isKvassBatch();
    }

    /** True while the barrel holds unfermented kvass wort. */
    private boolean isKvassWort() {
        return batch != null && Brewing.stageOf(batch) == Brewing.STAGE_KVASS_WORT;
    }

    private boolean canBottleBatch() {
        return batch != null && (stage == 4
                || ((kind() == ProcessBlock.Kind.FERMENTATION
                        || kind() == ProcessBlock.Kind.BEER_FERMENTATION) && stage == 3));
    }

    private Item outputItem() {
        return switch (kind()) {
            case MASHING -> ModItems.SWEET_WORT.get();
            case FERMENTATION -> Wine.isWine(batch) ? ModItems.WINE.get() : ModItems.FERMENTED_MASH.get();
            case RECTIFIER -> batch != null && batch.abv() >= 99
                    ? ModItems.ANHYDROUS_SPIRIT.get() : ModItems.NEUTRAL_SPIRIT.get();
            case FILTER -> ModItems.FILTERED_SPIRIT.get();
            case BLENDING -> blendOutput();
            case DILUTION -> ModItems.DILUTED_SPIRIT.get();
            case AGING -> Wine.isWine(batch) ? ModItems.WINE.get() : ModItems.OAK_AGED_SPIRIT.get();
            case BEER_FERMENTATION -> {
                if (isKvassWort()) yield ModItems.KVASS_WORT.get();
                if (isKvassBatch()) yield ModItems.KVASS.get();
                yield ModItems.BEER.get();
            }
            case PRESSING -> ModItems.GRAPE_MUST.get();
            case SPARKLING -> ModItems.SPARKLING_WINE.get();
            case DISTILLER, TASTING -> null;
        };
    }

    /**
     * A single traditional ingredient keeps its familiar tincture bottle.
     * Every new or multi-ingredient composition becomes one artisan samogon
     * whose dynamic name, composition and aroma live in the batch data.
     */
    private Item blendOutput() {
        // Wine stays wine: the blending table aromatizes or fortifies it, it
        // never turns a bottle of wine into an artisan tincture.
        if (batch != null && Wine.isWine(batch)) return ModItems.WINE.get();
        if (batch != null && Wine.isSparkling(batch)) return ModItems.SPARKLING_WINE.get();
        // A blended brew stays beer and is served in a mug; only spirits are
        // bottled in glass. Kvass is a brew too and keeps its own mug item.
        if (isBeerBatch()) return ModItems.BEER.get();
        if (isKvassBatch()) return ModItems.KVASS.get();
        if ("dilute".equals(agingKind)) return ModItems.DILUTED_SPIRIT.get();
        if (batch != null) {
            // Gin, absinthe and liqueur are one artisan bottle whose dynamic
            // name, composition and colour come from the batch. Only the
            // classic single-ingredient tinctures keep their dedicated item.
            SpiritType type = SpiritType.of(batch);
            if (type == SpiritType.GIN || type == SpiritType.ABSINTHE
                    || type == SpiritType.LIQUEUR) {
                return ModItems.SAMOGON.get();
            }
            if (!batch.composition().isBlank()) {
                List<BlendCatalog.Additive> additives = BlendCatalog.decode(batch.composition());
                if (additives.size() == 1) {
                    return switch (additives.get(0).id()) {
                        case "sweet_berries" -> ModItems.BERRY_TINCTURE.get();
                        case "honey_bottle" -> ModItems.HONEY_TINCTURE.get();
                        case "botanical_bundle" -> ModItems.BOTANICAL_TINCTURE.get();
                        case "cocoa_beans", "nether_wart" -> ModItems.SPICED_TINCTURE.get();
                        case "apple" -> ModItems.FRUIT_TINCTURE.get();
                        case "kelp", "dried_kelp" -> ModItems.MARINE_TINCTURE.get();
                        default -> ModItems.SAMOGON.get();
                    };
                }
                return ModItems.SAMOGON.get();
            }
        }
        return switch (agingKind) {
            case "berry" -> ModItems.BERRY_TINCTURE.get();
            case "honey" -> ModItems.HONEY_TINCTURE.get();
            case "botanical" -> ModItems.BOTANICAL_TINCTURE.get();
            default -> ModItems.DILUTED_SPIRIT.get();
        };
    }

    private void playBottleSound() {
        if (level == null) return;
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.7f, 0.95f);
    }

    // === TICKS ===

    private void tickMashing() {
        if (stage != 3) return;
        double heat = Environment.machineHeat(level, worldPosition);
        if (!Heat.working(heat)) {
            active = false;
            return;
        }
        active = true;
        mashHeat.sample(heat);
        if (Heat.scorching(heat) && level.random.nextInt(12) == 0) {
            burst(ParticleTypes.ASH, 2, 0.25, 0.01);
            if (level.random.nextInt(5) == 0) {
                level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH,
                        SoundSource.BLOCKS, 0.25f, 0.6f);
            }
        }
        progress++;
        if (progress >= duration) {
            progress = duration;
            stage = 4;
            active = false;
            applyMashHeat();
            setChanged();
            level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5f, 1.2f);
        }
    }

    /**
     * The mash is off the fire: the time spent in the careful window or above
     * the scorch line now decides a small part of the wort's quality.
     */
    private void applyMashHeat() {
        if (batch == null || mashHeat.empty()) {
            mashHeat.reset();
            return;
        }
        int score = mashHeat.score();
        batch = batch.withQualityDelta(score);
        if (score < 0) {
            burst(ParticleTypes.ASH, 10, 0.3, 0.02);
            level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH,
                    SoundSource.BLOCKS, 0.6f, 0.7f);
        }
        mashHeat.reset();
    }

    private void tickFermentation() {
        if (stage != 2) return;
        double temp = ambient;
        double speed = 1.0 - Math.abs(temp - 20.0) / 30.0;
        speed = Simulation.clamp(speed, 0.1, 1.5);
        if (temp < 8 || temp > 38) speed = 0;
        if (speed <= 0) {
            // Keep the block visibly idle while the temperature is outside the
            // working range, not only on the one tick out of a hundred when
            // progress is sampled.
            active = false;
            return;
        }
        active = true;
        if (tickCounter % 100 != 0) return;
        progress += (int) Math.round(speed * 100);
        deviationSum += Math.abs(temp - 20.0) * 100;
        deviationSamples += 100;
        ambientSum += temp * 100;
        ambientSamples += 100;
        if (progress >= duration) finishFermentation();
    }

    private void finishFermentation() {
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            return;
        }
        double averageDeviation = deviationSamples == 0 ? 0 : deviationSum / deviationSamples;
        double averageTemperature = ambientSamples == 0 ? 20 : ambientSum / ambientSamples;
        // The standalone beer barrel runs the brewery's own top fermentation,
        // so the finished mug keeps its grain and flavouring in the origin.
        // Grape must ferments in the same barrel, but along the winery chain.
        if (kind() == ProcessBlock.Kind.BEER_FERMENTATION) {
            batch = Brewing.stageOf(batch) == Brewing.STAGE_KVASS_WORT
                    ? Brewing.fermentKvass(batch, averageDeviation, averageTemperature)
                    : Brewing.ferment(batch, averageDeviation, averageTemperature, fermentAdditive);
        } else if (Wine.isMust(batch)) {
            batch = Wine.ferment(batch, averageTemperature);
        } else {
            batch = Simulation.ferment(batch, averageDeviation, averageTemperature);
        }
        stage = 3;
        active = false;
        progress = duration;
        setChanged();
        burst(ParticleTypes.BUBBLE_POP, 20, 0.35, 0.02);
        level.playSound(null, worldPosition, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.6f, 1.1f);
    }

    private void tickDistiller() {
        if (still == null) {
            active = false;
            return;
        }
        if (tickCounter % 20 != 0) return;
        double heat = Environment.machineHeat(level, worldPosition);
        boolean heated = Heat.working(heat);
        boolean cooled = coolant > 0;
        temperature = still.temperature();
        if (!still.finished()) {
            still.tick(ambient, heat, heated, cooled, 0, level.random::nextDouble);
            temperature = still.temperature();
            if (heated && cooled) {
                coolant = Math.max(0, coolant - 6);
                if (coolant == 0) {
                    pullCoolantFromCondensers(COOLANT_PER_BUCKET);
                }
            }
            if (still.consumePukeFlag()) {
                burst(ParticleTypes.LARGE_SMOKE, 16, 0.4, 0.03);
                level.playSound(null, worldPosition, SoundEvents.LAVA_EXTINGUISH,
                        SoundSource.BLOCKS, 0.9f, 0.7f);
            }
            if (still.finished() && !announcedDone) {
                announcedDone = true;
                burst(ParticleTypes.DRIPPING_HONEY, 16, 0.25, 0.02);
                level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL,
                        SoundSource.BLOCKS, 0.7f, 0.9f);
            }
            setChanged();
        }
        active = !still.finished() && heated && cooled;

        // A slow simmer every few seconds instead of an endless loop.
        if (active && tickCounter % 100 == 0) {
            level.playSound(
                    null,
                    worldPosition,
                    ModSounds.STILL_BUBBLE.get(),
                    SoundSource.BLOCKS,
                    0.55f,
                    0.9f + level.random.nextFloat() * 0.2f);
        }
    }

    private void tickRectifier() {
        if (stage == 1) {
            if (batch == null) {
                stage = 0;
                active = false;
                progress = 0;
                duration = 0;
                settle = 0;
                sieve = false;
                return;
            }
            settle++;
            if (Heat.working(Environment.machineHeat(level, worldPosition)) && settle > 60) {
                stage = 3;
                progress = 0;
                // This was missing: a freshly loaded rectifier had duration 0
                // and finished on the first tick instead of running for a minute.
                duration = ticks(RECTIFY_TICKS);
                settle = 0;
                columnRunsLeft = Math.max(1, columnRunsTarget);
            }
            active = false;
            return;
        }
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            duration = 0;
            sieve = false;
            return;
        }
        // Old saves could contain a stage-3 rectifier with duration 0. Give
        // that run a full duration instead of completing it instantly.
        if (duration <= 0) duration = ticks(RECTIFY_TICKS);
        if (!Heat.working(Environment.machineHeat(level, worldPosition))) {
            active = false;
            return;
        }
        active = true;
        progress++;
        if (progress >= duration) {
            int nextRun = batch.columnRuns() + 1;
            boolean lastRun = columnRunsLeft <= 1;
            // The molecular sieve only helps once the column has already been
            // run four times; before that the spirit is still too wet.
            boolean useSieve = sieve && lastRun && nextRun >= 4;
            batch = Simulation.rectify(batch, useSieve);
            columnRunsLeft--;
            if (columnRunsLeft > 0) {
                progress = 0;
                duration = ticks(RECTIFY_TICKS);
                setChanged();
                burst(ParticleTypes.SMOKE, 8, 0.2, 0.01);
                return;
            }
            sieve = false;
            stage = 4;
            active = false;
            progress = duration;
            setChanged();
            burst(ParticleTypes.SMOKE, 16, 0.25, 0.02);
            level.playSound(null, worldPosition, SoundEvents.BREWING_STAND_BREW,
                    SoundSource.BLOCKS, 0.55f, 1.25f);
        }
    }

    private void tickFilter() {
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            return;
        }
        if (duration <= 0) duration = ticks(FILTER_TICKS);
        active = true;
        progress++;
        if (progress >= duration) {
            batch = Simulation.filter(batch);
            stage = 4;
            active = false;
            progress = duration;
            setChanged();
            burst(ParticleTypes.DRIPPING_WATER, 14, 0.25, 0.02);
            level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL,
                    SoundSource.BLOCKS, 0.55f, 1.15f);
        }
    }

    private void tickBlending() {
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            blendComposition = "";
            return;
        }
        if (duration <= 0) duration = ticks(BLEND_TICKS);
        active = true;
        progress++;
        if (progress < duration) return;
        if (agingKind.isEmpty()) {
            stage = 1;
            active = false;
            progress = 0;
            return;
        }
        try {
            batch = switch (agingKind) {
                case "dilute" -> Simulation.dilute(batch, 40);
                case "berry" -> Simulation.infuse(batch, "berry");
                case "honey" -> Simulation.infuse(batch, "honey");
                case "botanical" -> Simulation.infuse(batch, "botanical");
                case "blend" -> {
                    Batch blended = BlendCatalog.blend(batch,
                            BlendCatalog.decode(blendComposition));
                    if (Wine.isWine(batch)) {
                        WineStyle aroma = BlendCatalog.wineAroma(blendComposition);
                        yield aroma == null ? blended : Wine.aromatize(blended, aroma);
                    }
                    yield blended;
                }
                case "fortify" -> Wine.fortify(batch, fortifyBatch);
                default -> throw new IllegalArgumentException("Unknown blend");
            };
            stage = 4;
            active = false;
            progress = duration;
            fortifyBatch = null;
            fortifyItem = null;
            burst(ParticleTypes.SPLASH, 18, 0.3, 0.03);
            level.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY,
                    SoundSource.BLOCKS, 0.5f, 1.1f);
        } catch (IllegalArgumentException exception) {
            stage = 1;
            active = false;
            progress = 0;
            agingKind = "";
            blendComposition = "";
            fortifyBatch = null;
            fortifyItem = null;
        }
        setChanged();
    }

    private void tickDilution() {
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            return;
        }
        if (duration <= 0) duration = ticks(DILUTION_TICKS);
        active = true;
        progress++;
        if (progress < duration) return;
        try {
            batch = Simulation.dilute(batch, 40);
            stage = 4;
            active = false;
            progress = duration;
            burst(ParticleTypes.SPLASH, 24, 0.35, 0.03);
            level.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY,
                    SoundSource.BLOCKS, 0.6f, 1.2f);
        } catch (IllegalArgumentException exception) {
            stage = 1;
            active = false;
            progress = 0;
        }
        setChanged();
    }

    private void tickAging() {
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            return;
        }
        if (duration <= 0) duration = ticks(AGE_TICKS);
        active = true;
        progress++;
        if (progress < duration) return;
        try {
            if (Wine.isWine(batch)) {
                // Still wine in the cask: oak chips make a barrel-aged wine,
                // sugar chooses a sweetness band, and a bare cycle just settles.
                if (agingKind.startsWith("wine_sugar:")) {
                    int count = sugarCharge(agingKind);
                    batch = Wine.sweeten(batch, count);
                } else if ("oak".equals(agingKind)) {
                    batch = Wine.oak(batch);
                } else {
                    batch = Wine.age(batch);
                }
            } else {
                batch = Simulation.mature(batch, true);
            }
            agingKind = "";
            stage = 4;
            active = false;
            progress = duration;
            level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.BLOCKS, 0.45f, 1.4f);
        } catch (IllegalArgumentException exception) {
            stage = 1;
            active = false;
            progress = 0;
            agingKind = "";
        }
        setChanged();
    }

    /** Reads the sugar charge from the cask's aging kind, defaulting to one. */
    private static int sugarCharge(String kind) {
        int separator = kind.indexOf(':');
        if (separator < 0) return 1;
        try {
            return Math.max(1, Integer.parseInt(kind.substring(separator + 1)));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    /**
     * Crushing and pressing grapes into must. The press needs no heat: the
     * batch was already formed by {@code loadInput} when the grapes were
     * charged, and the timer only paces the crush.
     */
    private void tickPressing() {
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            return;
        }
        if (duration <= 0) duration = ticks(PRESS_TICKS);
        active = true;
        progress++;
        if (progress < duration) return;
        stage = 4;
        active = false;
        progress = duration;
        setChanged();
        burst(ParticleTypes.SPLASH, 18, 0.32, 0.03);
        level.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY,
                SoundSource.BLOCKS, 0.55f, 1.15f);
    }

    /**
     * The traditional method in one long run: tirage, second fermentation in
     * the bottle, lees ageing, riddling, disgorging and the dosage. The chosen
     * dosage is read at the end, so it can still be changed while it runs.
     */
    private void tickSparkling() {
        if (stage != 3) return;
        if (batch == null) {
            stage = 0;
            active = false;
            progress = 0;
            return;
        }
        if (duration <= 0) duration = ticks(SPARKLING_TICKS);
        active = true;
        progress++;
        if (progress < duration) return;
        batch = Wine.tirage(batch, Wine.Dosage.byIndex(dosage));
        stage = 4;
        active = false;
        progress = duration;
        setChanged();
        burst(ParticleTypes.BUBBLE_POP, 22, 0.3, 0.02);
        level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.BLOCKS, 0.5f, 1.7f);
    }

    private void updateTemperature() {
        if (kind() == ProcessBlock.Kind.DISTILLER && still != null) return;
        double heat = Environment.machineHeat(level, worldPosition);
        double target;
        double rate;
        if (heat > 0) {
            // A vessel on a heat source warms up even before a batch is loaded.
            // Once a process is active, its working temperature is much higher.
            target = active ? 60 + heat * 30 : Math.min(60, ambient + heat * 25);
            rate = active ? 0.02 : 0.01;
        } else {
            target = ambient;
            rate = 0.01;
        }
        temperature += (target - temperature) * rate;
    }

    private void updateVisualState() {
        if (level == null) return;
        int heat = Mth.clamp((int) Math.round((temperature - 20.0) / 20.0), 0, 4);
        boolean ready = isReady();
        int band;
        if (ready) {
            band = 4;
        } else if (stage == 3) {
            if (kind() == ProcessBlock.Kind.DISTILLER && still != null) {
                // The client uses the progress band as a fraction hint: smoke
                // for heads, gold for hearts, water-blue for tails.
                band = switch (still.currentFraction()) {
                    case HEADS -> 1;
                    case HEARTS -> still.progress() < 0.5 ? 2 : 3;
                    case TAILS -> 4;
                };
            } else if (duration > 0) {
                band = 1 + (int) Math.min(3, progress * 4L / duration);
            } else {
                band = 1;
            }
        } else {
            band = stage > 0 ? 1 : 0;
        }
        BlockState state = getBlockState();
        if (state.getValue(ProcessBlock.HEAT) != heat
                || state.getValue(ProcessBlock.ACTIVE) != active
                || state.getValue(ProcessBlock.PROGRESS) != band
                || state.getValue(ProcessBlock.READY) != ready) {
            level.setBlock(worldPosition, state.setValue(ProcessBlock.HEAT, heat)
                    .setValue(ProcessBlock.ACTIVE, active)
                    .setValue(ProcessBlock.PROGRESS, band)
                    .setValue(ProcessBlock.READY, ready), Block.UPDATE_CLIENTS);
        }
    }

    private boolean isReady() {
        return stage == 4
                || ((kind() == ProcessBlock.Kind.FERMENTATION
                        || kind() == ProcessBlock.Kind.BEER_FERMENTATION) && stage == 3)
                || (kind() == ProcessBlock.Kind.DISTILLER && still != null && still.finished());
    }

    /** The basin accepts only a batch that will fit after reaching 40% ABV. */
    private static boolean fitsDilutionBasin(Batch batch) {
        return batch.alcohol() * 100 / 40.0 <= 4000.0 + 1.0E-9;
    }

    /** Server-side landmarks: coloured drips and working steam only. */
    private void emitEffects() {
        if (!(level instanceof ServerLevel server)) return;
        double x = worldPosition.getX() + 0.5;
        double y = worldPosition.getY() + 0.5;
        double z = worldPosition.getZ() + 0.5;

        if (!active || tickCounter % 8 != 0) return;

        switch (kind()) {
            case MASHING -> {
                // The mashing tun stays quiet in the air; the fire underneath
                // is the heat cue.
            }
            case FERMENTATION, BEER_FERMENTATION -> {
                server.sendParticles(ParticleTypes.BUBBLE_POP, x, y + 0.9, z,
                        1, 0.3, 0.05, 0.3, 0.005);
                if (progress > duration / 2) {
                    server.sendParticles(ParticleTypes.BUBBLE, x, y + 0.55, z,
                            1, 0.2, 0.05, 0.2, 0.01);
                }
            }
            case DISTILLER -> {
                if (still != null && !still.finished()) {
                    ParticleOptions drip = switch (still.currentFraction()) {
                        case HEADS -> ParticleTypes.SMOKE;
                        case HEARTS -> ParticleTypes.DRIPPING_HONEY;
                        case TAILS -> ParticleTypes.DRIPPING_WATER;
                    };
                    server.sendParticles(drip, x + 0.3, y + 0.25, z + 0.3,
                            1, 0.02, 0.01, 0.02, 0.0);
                }
            }
            case RECTIFIER -> server.sendParticles(ParticleTypes.SMOKE, x, y + 0.85, z,
                    1, 0.15, 0.05, 0.15, 0.005);
            case FILTER -> server.sendParticles(ParticleTypes.DRIPPING_WATER, x, y + 0.15, z,
                    1, 0.15, 0.02, 0.15, 0.0);
            case BLENDING -> server.sendParticles(ParticleTypes.SPLASH, x, y + 0.65, z,
                    1, 0.25, 0.05, 0.25, 0.01);
            case DILUTION -> server.sendParticles(ParticleTypes.SPLASH, x, y + 0.55, z,
                    1, 0.3, 0.05, 0.3, 0.015);
            case AGING -> server.sendParticles(ParticleTypes.FALLING_HONEY, x, y + 0.9, z,
                    1, 0.2, 0.02, 0.2, 0.0);
            case PRESSING -> server.sendParticles(ParticleTypes.DRIPPING_HONEY, x, y + 0.7, z,
                    1, 0.2, 0.05, 0.2, 0.01);
            case SPARKLING -> {
                server.sendParticles(ParticleTypes.BUBBLE_POP, x, y + 0.9, z,
                        1, 0.3, 0.05, 0.3, 0.005);
                if (progress > duration / 2) {
                    server.sendParticles(ParticleTypes.BUBBLE, x, y + 0.6, z,
                            1, 0.2, 0.05, 0.2, 0.01);
                }
            }
            case TASTING -> {
            }
        }
    }

    private void burst(ParticleOptions particle, int count, double spread, double speed) {
        if (!(level instanceof ServerLevel server)) return;
        server.sendParticles(particle, worldPosition.getX() + 0.5, worldPosition.getY() + 0.9,
                worldPosition.getZ() + 0.5, count, spread, 0.18, spread, speed);
    }

    // === INTERACTIONS ===

    public InteractionResult interact(Player player, InteractionHand hand, ItemStack stack) {
        if (level == null || level.isClientSide) return InteractionResult.SUCCESS;
        // On the tasting table the hydrometer is a sample, not a gauge pointed at
        // a running process, so this branch comes before the generic tool checks.
        if (kind() == ProcessBlock.Kind.TASTING) {
            setChanged();
            return useTasting(player, hand, stack);
        }
        if (stack.is(ModItems.THERMOMETER.get())) {
            reportTemperature(player);
            return InteractionResult.SUCCESS;
        }
        if (stack.is(ModItems.HYDROMETER.get())) {
            reportStrength(player);
            return InteractionResult.SUCCESS;
        }
        if (stack.is(ModItems.GUIDE.get())) {
            // The client opens the illustrated book; the server only acknowledges use.
            return InteractionResult.SUCCESS;
        }
        InteractionResult result = switch (kind()) {
            case MASHING -> useMashing(player, hand, stack);
            case FERMENTATION -> useFermentation(player, hand, stack);
            case BEER_FERMENTATION -> useBeerFermentation(player, hand, stack);
            case DISTILLER -> useDistiller(player, hand, stack);
            case RECTIFIER -> useRectifier(player, hand, stack);
            case FILTER -> useFilter(player, hand, stack);
            case BLENDING -> useBlending(player, hand, stack);
            case DILUTION -> useDilution(player, hand, stack);
            case AGING -> useAging(player, hand, stack);
            case PRESSING -> usePressing(player, hand, stack);
            case SPARKLING -> useSparkling(player, hand, stack);
            case TASTING -> useTasting(player, hand, stack);
        };
        setChanged();
        return result;
    }

    private InteractionResult useMashing(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0 || stage == 1) {
            String origin = null;
            int bonus = 0;
            Item container = null;
            if (stack.is(ModItems.MALT.get())) {
                origin = "grain";
                bonus = 4;
            } else if (stack.is(Items.WHEAT)) {
                origin = "grain";
            } else if (stack.is(Items.SUGAR)) {
                origin = "sugar";
                bonus = -4;
            } else if (stack.is(Items.SWEET_BERRIES)) {
                origin = "berry";
                bonus = 2;
            } else if (stack.is(Items.HONEY_BOTTLE)) {
                origin = "honey";
                bonus = 6;
                container = Items.GLASS_BOTTLE;
            } else if (stack.is(Items.POTATO)) {
                origin = "potato";
                bonus = -2;
            } else if (stack.is(Items.BEETROOT)) {
                origin = "beetroot";
                bonus = 0;
            } else if (stack.is(Items.SUGAR_CANE)) {
                origin = "cane";
                bonus = 1;
            } else if (stack.is(Items.APPLE)) {
                origin = "apple";
                bonus = 3;
            } else if (stack.is(Items.COCOA_BEANS)) {
                origin = "cocoa";
                bonus = 0;
            } else if (stack.is(Items.MELON_SLICE)) {
                origin = "melon";
                bonus = 1;
            } else if (stack.is(Items.CARROT)) {
                origin = "carrot";
                bonus = 2;
            } else if (stack.is(Items.CACTUS)) {
                origin = "cactus";
                bonus = 1;
            }
            if (origin != null) {
                consume(player, stack, container);
                batch = Simulation.mash(origin, bonus);
                stage = 3;
                progress = 0;
                duration = ticks(MASH_TICKS);
                settle = 0;
                mashHeat.reset();
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return bottleJar(player, stack, ModItems.SWEET_WORT.get());
    }

    private InteractionResult useFermentation(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch wort = BatchData.read(stack);
                if (wort.abv() > 0.5 || Brewing.isBrew(wort)) {
                    return InteractionResult.SUCCESS;
                }
                batch = wort;
                stage = 1;
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            if (stack.is(ModItems.YEAST.get())) {
                consume(player, stack, null);
                stage = 2;
                progress = 0;
                duration = ticks(FERMENT_TICKS);
                deviationSum = 0;
                deviationSamples = 0;
                ambientSum = 0;
                ambientSamples = 0;
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 2) {
            return InteractionResult.SUCCESS;
        }
        // Stage 3 is a finished barrel: grape must has become wine and has to
        // leave in a wine bottle, not under the mash item.
        return bottleJar(player, stack, outputItem());
    }

    /**
     * The one-block beer barrel. It takes hop-boiled brewer's wort and yeast
     * and hands back finished beer in a wooden mug. A flavouring left in the
     * input slot at the moment the yeast is added is folded into the brew,
     * exactly like the brewery's fermentation step.
     */
    private InteractionResult useBeerFermentation(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch hopped = BatchData.read(stack);
                int step = hopped == null ? Brewing.STAGE_EMPTY : Brewing.stageOf(hopped);
                if (step != Brewing.STAGE_HOPPED && step != Brewing.STAGE_KVASS_WORT) {
                    return InteractionResult.SUCCESS;
                }
                batch = hopped;
                stage = 1;
                progress = 0;
                duration = 0;
                settle = 0;
                fermentAdditive = Brewing.NO_ADDITIVE;
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            if (stack.is(ModItems.YEAST.get())) {
                // Kvass has no flavouring step: the bread does the talking.
                String flavouring = isKvassWort() ? Brewing.NO_ADDITIVE : flavorOf(inventory.getItem(SLOT_INPUT));
                if (!Brewing.NO_ADDITIVE.equals(flavouring)) {
                    if (inventory.getItem(SLOT_INPUT).is(Items.HONEY_BOTTLE)) {
                        returnContainer(Items.GLASS_BOTTLE);
                    }
                    consumeSlot(SLOT_INPUT);
                }
                consume(player, stack, null);
                fermentAdditive = flavouring;
                stage = 2;
                progress = 0;
                duration = ticks(BEER_FERMENT_TICKS);
                deviationSum = 0;
                deviationSamples = 0;
                ambientSum = 0;
                ambientSamples = 0;
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 2) {
            return InteractionResult.SUCCESS;
        }
        // Both beer and bread kvass are served in a wooden mug, so a right click
        // with an empty mug draws one serving of whichever finished batch is in
        // the barrel.
        return bottleMug(player, stack, isKvassBatch() ? ModItems.KVASS.get() : ModItems.BEER.get());
    }

    /** Draws one wooden mug of the finished drink, leaving the rest for later. */
    private InteractionResult bottleMug(Player player, ItemStack stack, Item drink) {
        if (!stack.is(ModItems.WOODEN_MUG.get()) || batch == null) {
            return InteractionResult.SUCCESS;
        }
        Batch portion = takePortion(MUG);
        consume(player, stack, null);
        giveOrDrop(player, BatchData.create(drink, portion));
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.7f, 0.95f);
        return InteractionResult.SUCCESS;
    }

    /** Flavouring encoded by an input stack, or {@link Brewing#NO_ADDITIVE}. */
    private static String flavorOf(ItemStack stack) {
        if (stack.is(Items.HONEY_BOTTLE)) return BeerStyle.Additive.HONEY.id();
        if (stack.is(Items.SWEET_BERRIES)) return BeerStyle.Additive.BERRY.id();
        if (stack.is(Items.APPLE)) return BeerStyle.Additive.APPLE.id();
        if (stack.is(ModItems.HOPS.get())) return BeerStyle.Additive.HOP.id();
        if (stack.is(Items.COCOA_BEANS)) return BeerStyle.Additive.COCOA.id();
        return Brewing.NO_ADDITIVE;
    }

    private InteractionResult useDistiller(Player player, InteractionHand hand, ItemStack stack) {
        // Allow filling the condenser before loading a wash; the coolant is kept
        // when the pot is charged.
        if (stack.is(Items.WATER_BUCKET)) {
            // As with the standalone condenser, refuse a bucket that only
            // partly fits instead of consuming it and losing the remainder.
            if (MAX_COOLANT - coolant < COOLANT_PER_BUCKET) {
                return InteractionResult.SUCCESS;
            }
            coolant += COOLANT_PER_BUCKET;
            consume(player, stack, Items.BUCKET);
            return InteractionResult.SUCCESS;
        }
        if (still == null) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch wash = BatchData.read(stack);
                if (wash.abv() < 1 || wash.volume() < 100) {
                    return InteractionResult.SUCCESS;
                }
                consume(player, stack, inputContainer(stack));
                batch = null;
                stage = 3;
                progress = 0;
                duration = 0;
                announcedDone = false;
                receiver = Fraction.HEARTS;
                still = new StillRun(wash, fractional);
                setChanged();
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stack.is(Items.GLASS_BOTTLE)) {
            Fraction chosen = effectiveReceiver();
            double available = still.cutVolume(chosen);
            if (available <= 0.0001) {
                return InteractionResult.SUCCESS;
            }
            int amount = (int) Math.min(BOTTLE, Math.ceil(available));
            Batch portion = still.drain(chosen, amount);
            if (portion == null) {
                return InteractionResult.SUCCESS;
            }
            setChanged();
            consume(player, stack, null);
            giveOrDrop(player, BatchData.create(cutItem(chosen), portion));
            level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.6f, 1.0f);
            return InteractionResult.SUCCESS;
        }
        if (stack.isEmpty() && player.isShiftKeyDown()) {
            // A finished pot can only be cleared after every cut has been bottled.
            // Otherwise sneak-right-click must still cycle the receiver, or the
            // cuts that are not selected would become unreachable.
            if (still.finished() && totalCuts() <= 0.0001) {
                still = null;
                stage = 0;
                coolant = 0;
                setChanged();
                return InteractionResult.SUCCESS;
            }
            if (!still.fractional()) {
                return InteractionResult.SUCCESS;
            }
            receiver = receiver == Fraction.HEADS ? Fraction.HEARTS
                    : receiver == Fraction.HEARTS ? Fraction.TAILS : Fraction.HEADS;
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.SUCCESS;
    }

    private InteractionResult useRectifier(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch feed = BatchData.read(stack);
                if (feed.abv() < 1 || feed.volume() < 10) {
                    return InteractionResult.SUCCESS;
                }
                consume(player, stack, inputContainer(stack));
                batch = feed;
                stage = 1;
                settle = 0;
                columnRunsLeft = 0;
                sieve = false;
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1 && !sieve && stack.is(ModItems.MOLECULAR_SIEVE.get())) {
            if (batch == null) {
                stage = 0;
                settle = 0;
                return InteractionResult.SUCCESS;
            }
            if (!canUseSieve()) {
                return InteractionResult.SUCCESS;
            }
            consume(player, stack, null);
            sieve = true;
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        if (stage == 4) {
            if (batch == null) {
                return InteractionResult.SUCCESS;
            }
            Item output = batch.abv() >= 99 ? ModItems.ANHYDROUS_SPIRIT.get() : ModItems.NEUTRAL_SPIRIT.get();
            return bottleSmall(player, stack, output);
        }
        return InteractionResult.SUCCESS;
    }

    private InteractionResult useFilter(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch feed = BatchData.read(stack);
                if (feed.abv() < 1) {
                    return InteractionResult.SUCCESS;
                }
                batch = feed;
                stage = 1;
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1 && stack.is(ModItems.ACTIVATED_CHARCOAL.get())) {
            if (batch == null) {
                stage = 0;
                return InteractionResult.SUCCESS;
            }
            consume(player, stack, null);
            stage = 3;
            progress = 0;
            duration = ticks(FILTER_TICKS);
            return InteractionResult.SUCCESS;
        }
        if (stage == 2 || stage == 1) {
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return bottleSmall(player, stack, ModItems.FILTERED_SPIRIT.get());
    }

    private InteractionResult useBlending(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch feed = BatchData.read(stack);
                if (feed.abv() < 1) {
                    return InteractionResult.SUCCESS;
                }
                batch = feed;
                stage = 1;
                blendComposition = "";
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            if (batch == null) {
                stage = 0;
                progress = 0;
                return InteractionResult.SUCCESS;
            }
            if (stack.isEmpty()) {
                if (player.isShiftKeyDown()) {
                    startBlending(player);
                }
                return InteractionResult.SUCCESS;
            }
            if (addBlendAdditive(player, stack)) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return bottleBlend(player, stack);
    }

    /**
     * Draws a finished blend by hand. A blended brew is served in a wooden mug
     * and a blended spirit in a glass bottle, so the held vessel must match the
     * drink: beer, kvass and samogon never swap containers.
     */
    private InteractionResult bottleBlend(Player player, ItemStack stack) {
        if (batch == null) {
            return InteractionResult.SUCCESS;
        }
        Item item = blendOutput();
        if (item == null) {
            return InteractionResult.SUCCESS;
        }
        boolean mug = isMugBatch();
        if (!stack.is(mug ? ModItems.WOODEN_MUG.get() : Items.GLASS_BOTTLE)) {
            return InteractionResult.SUCCESS;
        }
        Batch portion = takePortion(mug ? MUG
                : Wine.isWine(batch) ? Wine.BOTTLE_VOLUME : BOTTLE);
        consume(player, stack, null);
        giveOrDrop(player, BatchData.create(item, portion));
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.7f, 1.0f);
        return InteractionResult.SUCCESS;
    }

    private InteractionResult useDilution(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch feed = BatchData.read(stack);
                if (feed.abv() <= 40) {
                    return InteractionResult.SUCCESS;
                }
                if (!fitsDilutionBasin(feed)) {
                    return InteractionResult.SUCCESS;
                }
                batch = feed;
                stage = 1;
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            if (stack.is(Items.WATER_BUCKET)) {
                if (batch == null) {
                    stage = 0;
                    return InteractionResult.SUCCESS;
                }
                consume(player, stack, Items.BUCKET);
                stage = 3;
                progress = 0;
                duration = ticks(DILUTION_TICKS);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return bottleSmall(player, stack, ModItems.DILUTED_SPIRIT.get());
    }

    private InteractionResult useAging(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch feed = BatchData.read(stack);
                if (!Simulation.canAge(feed.abv())) {
                    return InteractionResult.SUCCESS;
                }
                batch = feed;
                stage = 1;
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            if (batch == null) {
                stage = 0;
                progress = 0;
                return InteractionResult.SUCCESS;
            }
            if (stack.is(ModItems.OAK_CHIPS.get())) {
                consume(player, stack, null);
                stage = 3;
                progress = 0;
                duration = ticks(AGE_TICKS);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return Wine.isWine(batch)
                ? bottleWine(player, stack, ModItems.WINE.get())
                : bottleSmall(player, stack, ModItems.OAK_AGED_SPIRIT.get());
    }

    /**
     * Must colour of a charged grape: a white grape always gives white must, a
     * red grape gives red while the skins stay in contact and rosé without.
     */
    private static Wine.Color mustColor(GrapeVariety variety, boolean skinContact) {
        if (variety.color() != Wine.Color.RED) return Wine.Color.WHITE;
        return skinContact ? Wine.Color.RED : Wine.Color.ROSE;
    }

    /**
     * The wine press. Grapes are charged by hand; the skins stay in contact for
     * a red maceration and are pressed straight off for rosé. Finished must is
     * drawn off into a glass bottle like the sweet wort of the mash tun.
     */
    private InteractionResult usePressing(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            GrapeVariety variety = ModItems.varietyOf(stack);
            if (variety == null) {
                return InteractionResult.SUCCESS;
            }
            consume(player, stack, null);
            batch = Wine.must(mustColor(variety, skinContact), variety);
            stage = 3;
            progress = 0;
            duration = ticks(PRESS_TICKS);
            settle = 0;
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return bottleJar(player, stack, ModItems.GRAPE_MUST.get());
    }

    /**
     * The riddling rack. A dry still wine is charged into the input, sugar for
     * the tirage and the dosage goes into the additive slot, and the rack hands
     * back a sparkling wine after the second fermentation in the bottle.
     */
    private InteractionResult useSparkling(Player player, InteractionHand hand, ItemStack stack) {
        if (stage == 0) {
            if (stack.getItem() instanceof ru.samogon.item.BatchItem) {
                Batch wine = BatchData.read(stack);
                if (!Wine.isStillWine(wine)) {
                    return InteractionResult.SUCCESS;
                }
                batch = wine;
                stage = 1;
                progress = 0;
                duration = 0;
                settle = 0;
                consume(player, stack, inputContainer(stack));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 1) {
            if (batch == null) {
                stage = 0;
                progress = 0;
                return InteractionResult.SUCCESS;
            }
            if (stack.is(Items.SUGAR)) {
                int cost = Wine.Dosage.byIndex(dosage).sugarItems();
                if (stack.getCount() < cost && !player.getAbilities().instabuild) {
                    player.displayClientMessage(
                            Component.translatable("message.samogon.sparkling.sugar", cost), true);
                    return InteractionResult.SUCCESS;
                }
                for (int i = 0; i < cost; i++) {
                    consume(player, stack, null);
                }
                stage = 3;
                progress = 0;
                duration = ticks(SPARKLING_TICKS);
                deviationSum = 0;
                deviationSamples = 0;
                ambientSum = 0;
                ambientSamples = 0;
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.SUCCESS;
        }
        if (stage == 3) {
            return InteractionResult.SUCCESS;
        }
        return bottleWine(player, stack, ModItems.SPARKLING_WINE.get());
    }

    /** Fills one wine bottle (750 units) of the current batch by hand. */
    private InteractionResult bottleWine(Player player, ItemStack stack, Item item) {
        if (!stack.is(Items.GLASS_BOTTLE) || batch == null) {
            return InteractionResult.SUCCESS;
        }
        Batch portion = takePortion(Wine.BOTTLE_VOLUME);
        consume(player, stack, null);
        giveOrDrop(player, BatchData.create(item, portion));
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.7f, 1.0f);
        return InteractionResult.SUCCESS;
    }

    /**
     * The tasting table reads a bottle with a hydrometer. The drink is copied
     * into a dedicated slot instead of being poured into the machine, so the
     * sample is never consumed, never bottled, and can be taken back at any
     * time without losing a drop.
     */
    private InteractionResult useTasting(Player player, InteractionHand hand, ItemStack stack) {
        if (stack.getItem() instanceof BatchItem) {
            if (!inventory.getItem(SLOT_INPUT).isEmpty()) {
                player.displayClientMessage(Component.translatable("message.samogon.tasting.occupied"), true);
                return InteractionResult.SUCCESS;
            }
            inventory.setItem(SLOT_INPUT, stack.copyWithCount(1));
            consume(player, stack, null);
            refreshTasting();
            player.displayClientMessage(Component.translatable("message.samogon.tasting.drink_added"), true);
            return InteractionResult.SUCCESS;
        }
        if (stack.is(ModItems.HYDROMETER.get())) {
            if (!inventory.getItem(SLOT_ADDITIVE).isEmpty()) {
                player.displayClientMessage(Component.translatable("message.samogon.tasting.gauge_present"), true);
                return InteractionResult.SUCCESS;
            }
            inventory.setItem(SLOT_ADDITIVE, stack.copyWithCount(1));
            consume(player, stack, null);
            refreshTasting();
            player.displayClientMessage(Component.translatable("message.samogon.tasting.gauge_added"), true);
            return InteractionResult.SUCCESS;
        }
        showTastingStatus(player);
        return InteractionResult.SUCCESS;
    }

    /**
     * Recomputes the tasting readout from the two loaded items. The result is
     * derived fresh every tick (and on load) instead of being stored in NBT:
     * the bottle already carries the whole production history, so persisting a
     * second copy could only drift or duplicate the sample.
     */
    private void refreshTasting() {
        ItemStack drink = inventory.getItem(SLOT_INPUT);
        ItemStack gauge = inventory.getItem(SLOT_ADDITIVE);
        Batch sample = drink.getItem() instanceof BatchItem && gauge.is(ModItems.HYDROMETER.get())
                ? readBatch(drink) : null;
        if (sample == null) {
            tastingBatch = null;
            tastingValid = false;
            tastingType = 0;
            tastingIntox = 0;
            tastingDuration = 0;
            tastingAura = 0;
            tastingAuraLevel = 0;
            tastingAuraCount = 0;
            tastingTechnical = 0;
            tastingDrinkable = 0;
            tastingAuras = Map.of();
            return;
        }
        BatchItem item = (BatchItem) drink.getItem();
        SpiritType type = item.typeOf(sample);
        BatchItem.Tincture tincture = item.effectiveTincture(sample);
        Map<String, Integer> auras = Intoxication.aurasFor(sample, tincture);
        String dominant = Intoxication.dominantAura(auras);
        int aura = Intoxication.auraIndex(dominant);
        tastingBatch = sample;
        tastingValid = true;
        tastingType = type.ordinal();
        tastingIntox = Intoxication.baseLevel(sample);
        tastingDuration = Math.round(Intoxication.durationTicks(sample) / 20.0F);
        tastingAura = aura + 1;
        tastingAuraLevel = dominant == null ? 0 : auras.getOrDefault(dominant, 0);
        tastingAuraCount = auras.size();
        tastingAuras = auras;
        tastingTechnical = item.technical() && sample.abv() > 0.1 ? 1 : 0;
        tastingDrinkable = item.canDrink(sample) ? 1 : 0;
    }

    private void showTastingStatus(Player player) {
        player.displayClientMessage(Component.translatable("message.samogon.status.header",
                getBlockState().getBlock().getName()), false);
        if (!tastingValid || tastingBatch == null) {
            player.displayClientMessage(Component.translatable("message.samogon.tasting.incomplete"), false);
            return;
        }
        SpiritType type = SpiritType.values()[Math.floorMod(tastingType, SpiritType.values().length)];
        player.displayClientMessage(Component.translatable("message.samogon.tasting.result",
                Component.translatable(type.translationKey()), f(tastingBatch.abv()),
                Quality.label(tastingBatch.quality()), tastingBatch.impurities()), false);
        player.displayClientMessage(Component.translatable("message.samogon.tasting.effects",
                roman(tastingIntox), tastingDuration,
                tastingAuraCount > 0
                        ? Intoxication.auraSummary(tastingAuras)
                        : Component.translatable("message.samogon.none")), false);
        if (tastingTechnical == 1) {
            player.displayClientMessage(Component.translatable("message.samogon.tasting.technical"), false);
        }
        if (tastingDrinkable == 0) {
            player.displayClientMessage(Component.translatable("message.samogon.tasting.not_ready"), false);
        }
    }

    private static String roman(int level) {
        return switch (Math.max(0, Math.min(5, level))) {
            case 0 -> "-";
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            default -> "V";
        };
    }

    private InteractionResult bottleJar(Player player, ItemStack stack, Item item) {
        if (!stack.is(Items.GLASS_BOTTLE)) {
            return InteractionResult.SUCCESS;
        }
        if (batch == null) {
            return InteractionResult.SUCCESS;
        }
        // Draw the same volume the machine's own output slot would, so a
        // hand-bottled wine is a 750 ml bottle rather than a litre of mash.
        Batch portion = takePortion(outputVolume());
        consume(player, stack, null);
        giveOrDrop(player, BatchData.create(item, portion));
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.7f, 0.9f);
        return InteractionResult.SUCCESS;
    }

    private InteractionResult bottleSmall(Player player, ItemStack stack, Item item) {
        if (!stack.is(Items.GLASS_BOTTLE)) {
            return InteractionResult.SUCCESS;
        }
        if (batch == null) {
            return InteractionResult.SUCCESS;
        }
        Batch portion = takePortion(BOTTLE);
        consume(player, stack, null);
        giveOrDrop(player, BatchData.create(item, portion));
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.7f, 1.0f);
        return InteractionResult.SUCCESS;
    }

    private Batch takePortion(double amount) {
        double volume = Math.min(amount, batch.volume());
        Batch portion = new Batch(volume, batch.abv(), batch.quality(), batch.impurities(), batch.passes(),
                batch.filtered(), batch.origin(), batch.age(), batch.composition(),
                batch.rectified(), batch.oak(), batch.cut(), batch.columnRuns());
        double remaining = batch.volume() - volume;
        // Batch requires a strictly positive volume. Calling withVolume(0) on
        // the last bottle crashed the interaction instead of emptying the
        // machine. Any positive remainder stays in the machine and can still
        // be bottled, including the final few drops.
        if (remaining <= 1.0E-9) {
            batch = null;
            stage = 0;
            progress = 0;
            duration = 0;
            active = false;
            sieve = false;
            agingKind = "";
            blendComposition = "";
        } else {
            batch = batch.withVolume(remaining);
        }
        // Hand-bottling and the output slot both go through here; the machine
        // state changed outside the once-a-second tick mark, so save it now.
        setChanged();
        return portion;
    }

    // === HELPERS ===

    private void reportTemperature(Player player) {
        double heat = Environment.machineHeat(level, worldPosition);
        player.displayClientMessage(Component.translatable("message.samogon.thermometer",
                f(temperature), f(ambient), f(heat * 100)), false);
        if (still != null) {
            player.displayClientMessage(Component.translatable("message.samogon.still_temperature",
                    f(still.temperature()), f(Simulation.boilingPoint(still.abv()))), false);
        }
    }

    private void reportStrength(Player player) {
        if (still != null) {
            player.displayClientMessage(Component.translatable("message.samogon.hydrometer.still",
                    f(still.abv()), f(still.lastVapourAbv()), progressPercent()), false);
            player.displayClientMessage(Component.translatable("message.samogon.hydrometer.cuts",
                    f(still.cutAbv(Fraction.HEADS)), f(still.cutAbv(Fraction.HEARTS)),
                    f(still.cutAbv(Fraction.TAILS))), false);
            return;
        }
        if (batch == null) {
            player.displayClientMessage(Component.translatable("message.samogon.hydrometer.empty"), false);
            return;
        }
        player.displayClientMessage(Component.translatable("message.samogon.hydrometer.batch",
                f(batch.abv()), f(batch.volume()), Quality.label(batch.quality()), batch.impurities()), false);
    }

    private int progressPercent() {
        if (kind() == ProcessBlock.Kind.DISTILLER && still != null) {
            return (int) Math.round(still.progress() * 100.0);
        }
        return duration <= 0 ? 0 : (int) Math.min(100, progress * 100L / duration);
    }

    private double totalCuts() {
        if (still == null) return 0;
        return still.cutVolume(Fraction.HEADS) + still.cutVolume(Fraction.HEARTS) + still.cutVolume(Fraction.TAILS);
    }

    private static Item cutItem(Fraction fraction) {
        return switch (fraction) {
            case HEADS -> ModItems.HEADS_FRACTION.get();
            case HEARTS -> ModItems.HEARTS_FRACTION.get();
            case TAILS -> ModItems.TAILS_FRACTION.get();
        };
    }

    private void consume(Player player, ItemStack stack, Item container) {
        if (player.getAbilities().instabuild) return;
        stack.shrink(1);
        if (container != null) giveOrDrop(player, new ItemStack(container));
    }

    private void giveOrDrop(Player player, ItemStack stack) {
        if (!player.addItem(stack)) player.drop(stack, false);
    }

    private static String f(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    // === NBT ===

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Stage", stage);
        tag.putInt("Progress", progress);
        tag.putInt("Duration", duration);
        tag.putBoolean("Active", active);
        tag.putInt("Coolant", coolant);
        tag.putInt("Settle", settle);
        tag.putDouble("Temperature", temperature);
        tag.putDouble("Ambient", ambient);
        tag.putDouble("DeviationSum", deviationSum);
        tag.putInt("DeviationSamples", deviationSamples);
        tag.putDouble("AmbientSum", ambientSum);
        tag.putInt("AmbientSamples", ambientSamples);
        tag.putBoolean("Sieve", sieve);
        tag.putBoolean("AnnouncedDone", announcedDone);
        tag.putString("AgingKind", agingKind);
        tag.putString("BlendComposition", blendComposition);
        tag.putString("FermentAdditive", fermentAdditive);
        tag.putString("Receiver", receiver.id());
        tag.putIntArray("MashHeat", mashHeat.save());
        tag.putBoolean("Fractional", fractional);
        tag.putInt("ColumnRunsTarget", columnRunsTarget);
        tag.putInt("ColumnRunsLeft", columnRunsLeft);
        tag.putBoolean("PressSkinContact", skinContact);
        tag.putInt("SparklingDosage", dosage);
        tag.putInt("InventoryLayout", INVENTORY_LAYOUT);
        ContainerHelper.saveAllItems(tag, inventory.getItems(), registries);
        if (batch != null) tag.put("Batch", BatchNbt.save(batch));
        if (fortifyBatch != null) tag.put("Fortify", BatchNbt.save(fortifyBatch));
        if (fortifyItem != null) {
            tag.putString("FortifyItem", BuiltInRegistries.ITEM.getKey(fortifyItem).toString());
        }
        if (still != null) {
            CompoundTag stillTag = new CompoundTag();
            StillNbt.save(still, stillTag);
            tag.put("Still", stillTag);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        stage = tag.getInt("Stage");
        progress = tag.getInt("Progress");
        duration = tag.getInt("Duration");
        active = tag.getBoolean("Active");
        coolant = tag.getInt("Coolant");
        settle = tag.getInt("Settle");
        temperature = tag.contains("Temperature") ? tag.getDouble("Temperature") : 20;
        ambient = tag.contains("Ambient") ? tag.getDouble("Ambient") : 20;
        deviationSum = tag.getDouble("DeviationSum");
        deviationSamples = tag.getInt("DeviationSamples");
        ambientSum = tag.getDouble("AmbientSum");
        ambientSamples = tag.getInt("AmbientSamples");
        sieve = tag.getBoolean("Sieve");
        announcedDone = tag.getBoolean("AnnouncedDone");
        agingKind = tag.getString("AgingKind");
        blendComposition = tag.getString("BlendComposition");
        fermentAdditive = tag.contains("FermentAdditive")
                ? tag.getString("FermentAdditive") : Brewing.NO_ADDITIVE;
        fractional = !tag.contains("Fractional") || tag.getBoolean("Fractional");
        int[] mash = tag.getIntArray("MashHeat");
        if (mash.length == 3) {
            mashHeat.load(mash[0], mash[1], mash[2]);
        }
        columnRunsTarget = tag.contains("ColumnRunsTarget") ? tag.getInt("ColumnRunsTarget") : 1;
        columnRunsLeft = tag.getInt("ColumnRunsLeft");
        skinContact = tag.getBoolean("PressSkinContact");
        dosage = tag.contains("SparklingDosage")
                ? Math.floorMod(tag.getInt("SparklingDosage"), Wine.Dosage.values().length)
                : Wine.Dosage.BRUT.ordinal();
        boolean legacyInventory = tag.getInt("InventoryLayout") < INVENTORY_LAYOUT;
        ContainerHelper.loadAllItems(tag, inventory.getItems(), registries);
        if (legacyInventory) {
            // The output used to be slot 2. Move a machine product or bottle
            // from there so old worlds keep the contents of their machines.
            ItemStack legacyOutput = inventory.getItem(2);
            if (!legacyOutput.isEmpty() && inventory.getItem(SLOT_OUTPUT).isEmpty()) {
                inventory.setItem(2, ItemStack.EMPTY);
                inventory.setItem(SLOT_OUTPUT, legacyOutput);
            }
        }
        batch = tag.contains("Batch") ? BatchNbt.load(tag.getCompound("Batch")) : null;
        fortifyBatch = tag.contains("Fortify") ? BatchNbt.load(tag.getCompound("Fortify")) : null;
        fortifyItem = null;
        if (tag.contains("FortifyItem")) {
            ResourceLocation fortifyId = ResourceLocation.tryParse(tag.getString("FortifyItem"));
            if (fortifyId != null) {
                Item resolved = BuiltInRegistries.ITEM.get(fortifyId);
                if (resolved != Items.AIR) fortifyItem = resolved;
            }
        }
        still = tag.contains("Still") ? StillNbt.load(tag.getCompound("Still")) : null;
        try {
            receiver = Fraction.valueOf(tag.getString("Receiver").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            receiver = Fraction.HEARTS;
        }
        // Tasting values are derived, never stored; rebuild them from the two
        // slots so a reloaded world shows the same report.
        refreshTasting();
    }
}
