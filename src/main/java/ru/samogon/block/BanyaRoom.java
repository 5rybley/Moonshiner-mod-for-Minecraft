package ru.samogon.block;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The air volume a banya stove heats.
 *
 * <p>The banya is any closed box of blocks, whatever those blocks are: stone,
 * planks, glass, doors, even leaves. The scan floods the air cells reachable
 * from the cell above the stove and stops at every non-air block, so the stove
 * only needs to sit anywhere on the floor of the box. A box that is not closed
 * (a hole, an open doorway, a broken roof) floods out of the room and is
 * rejected, and so is a box larger than the scan limit.</p>
 *
 * <p>The volume is the number of air cells inside; the stove uses it as the
 * room's heat capacity, so a small washroom warms up quickly and a big steam
 * room takes its time.</p>
 *
 * <p>The cells themselves are kept, not just their bounding box: an L-shaped or
 * double-pocket washroom has a box that reaches through its walls, and a player
 * standing in the neighbouring closet must not be steamed, cured or counted as
 * soaking just because the stove is nearby.</p>
 */
public record BanyaRoom(boolean valid, int volume, BlockPos min, BlockPos max, LongSet cells) {
    public static final BanyaRoom NONE =
            new BanyaRoom(false, 0, BlockPos.ZERO, BlockPos.ZERO, new LongOpenHashSet());
    /** Largest room that is still treated as a banya, in air cells. */
    public static final int DEFAULT_LIMIT = 8192;
    /** No banya may reach further than this from its stove along any axis. */
    private static final int MAX_REACH = 64;

    /** True when the block sits inside the enclosed air of the room. */
    public boolean contains(BlockPos pos) {
        return valid && cells.contains(pos.asLong());
    }

    /** Floods the air above the stove; {@link #NONE} when the box is open or too big. */
    public static BanyaRoom scan(Level level, BlockPos stove, int limit) {
        BlockPos seed = stove.above();
        if (!isAir(level, seed)) {
            return NONE;
        }
        LongSet seen = new LongOpenHashSet();
        Deque<BlockPos> queue = new ArrayDeque<>();
        seen.add(seed.asLong());
        queue.add(seed);

        int minX = seed.getX();
        int minY = seed.getY();
        int minZ = seed.getZ();
        int maxX = minX;
        int maxY = minY;
        int maxZ = minZ;

        while (!queue.isEmpty()) {
            BlockPos cell = queue.poll();
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());

            for (Direction direction : Direction.values()) {
                BlockPos next = cell.relative(direction);
                if (!insideReach(next, stove) || next.getY() < level.getMinBuildHeight()
                        || next.getY() >= level.getMaxBuildHeight() || !level.isLoaded(next)) {
                    return NONE;
                }
                if (seen.contains(next.asLong()) || !isAir(level, next)) {
                    continue;
                }
                seen.add(next.asLong());
                if (seen.size() > limit) {
                    return NONE;
                }
                queue.add(next);
            }
        }

        if (seen.size() < 4) {
            return NONE;
        }
        return new BanyaRoom(true, seen.size(), new BlockPos(minX, minY, minZ),
                new BlockPos(maxX, maxY, maxZ), seen);
    }

    private static boolean insideReach(BlockPos pos, BlockPos stove) {
        return Math.abs(pos.getX() - stove.getX()) <= MAX_REACH
                && Math.abs(pos.getY() - stove.getY()) <= MAX_REACH
                && Math.abs(pos.getZ() - stove.getZ()) <= MAX_REACH;
    }

    private static boolean isAir(Level level, BlockPos pos) {
        return level.getBlockState(pos).isAir();
    }
}