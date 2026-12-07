package com.wywf.verify;

import com.wywf.map.MapViewport;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class EndReturnGateways {
    public static final String ID = "wywf:end_return_gateway";
    private static final int INNER_LIMIT = 256;
    private static final int OUTER_LIMIT = 512;
    private static final int DRAGON_RING_RADIUS = 96;
    private static final int DRAGON_RING_Y = 75;

    public static final int MAX_SCANNED_PAGES = 1536;

    private EndReturnGateways() {}

    public static SurfaceWindow scanWindow(MapViewport view) {
        return SurfaceWindow.around(view, MAX_SCANNED_PAGES * 16);
    }

    public static double pageDistance(MapViewport view, int x, int z) {
        double pageX = x + 32.0, pageZ = z + 32.0;
        double distance = Math.hypot(pageX - view.x(), pageZ - view.z());
        // prioritize the outer islands when the map is centered on the main island
        double radius = Math.hypot(pageX, pageZ);
        if (!nearDragonRing(radius, 46) && Math.hypot(view.x(), view.z()) < OUTER_LIMIT)
            distance += 2 * Math.max(0, 1024 - radius);
        return distance;
    }

    public static boolean mayContain(int chunkX, int chunkZ) {
        double radius = Math.hypot((chunkX << 4) + 8, (chunkZ << 4) + 8);
        return radius > OUTER_LIMIT - 12 || nearDragonRing(radius, 14);
    }

    public static boolean mayContainPage(int x, int z) {
        for (int dz = 0; dz < 4; dz++) for (int dx = 0; dx < 4; dx++)
            if (mayContain((x >> 4) + dx, (z >> 4) + dz)) return true;
        return false;
    }

    public static List<MapFeature> inChunk(LevelChunk chunk) {
        if (!mayContain(chunk.getPos().x, chunk.getPos().z)) return List.of();
        var found = new ArrayList<MapFeature>();
        for (var position : chunk.getBlockEntitiesPos()) {
            if (chunk.getBlockEntity(position) instanceof TheEndGatewayBlockEntity gateway) {
                fromGateway(position, gateway.saveWithoutMetadata()).ifPresent(found::add);
            }
        }
        return List.copyOf(found);
    }

    public static Optional<MapFeature> fromGateway(BlockPos position, CompoundTag data) {
        Optional<BlockPos> exit = data.contains("ExitPortal", net.minecraft.nbt.Tag.TAG_COMPOUND)
                ? Optional.of(net.minecraft.nbt.NbtUtils.readBlockPos(data.getCompound("ExitPortal")))
                : Optional.empty();
        int x = position.getX(), y = position.getY(), z = position.getZ();
        boolean outerReturn = !within(x, z, OUTER_LIMIT)
                && exit.filter(target -> within(target.getX(), target.getZ(), INNER_LIMIT)).isPresent();
        boolean dragonGateway = y == DRAGON_RING_Y && nearDragonRing(Math.hypot(x, z), 2)
                && exit.filter(target -> within(target.getX(), target.getZ(), OUTER_LIMIT)).isEmpty();
        return outerReturn || dragonGateway ? Optional.of(new MapFeature(ID, x, y, z)) : Optional.empty();
    }

    private static boolean nearDragonRing(double radius, int tolerance) {
        return Math.abs(radius - DRAGON_RING_RADIUS) <= tolerance;
    }

    private static boolean within(int x, int z, int radius) {
        return (long) x * x + (long) z * z <= (long) radius * radius;
    }
}
