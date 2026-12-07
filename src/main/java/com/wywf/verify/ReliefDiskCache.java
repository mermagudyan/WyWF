package com.wywf.verify;

import com.wywf.core.DimensionSpace;
import com.wywf.core.MapBackground;
import com.wywf.core.WyWFDebug;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.phys.AABB;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

final class ReliefDiskCache {
    private static final int COLUMNS = 256, MAX_DEPTH = 1024, MAX_SHAPES = 4096;
    private static final int PAGE_CHUNKS = ReliefBlocks.SIZE / 16 * (ReliefBlocks.SIZE / 16);
    private static final long DISK_BUDGET = 128L * 1024 * 1024;
    private static final Path ROOT = FabricLoader.getInstance().getGameDir().resolve("wywf_cache/relief-v1");
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(ReliefDiskCache.class);

    private final String settings;
    private final Path packs;
    private CompletableFuture<String> world;

    ReliefDiskCache(String settings, Path packs) {
        this.settings = settings;
        this.packs = packs;
    }

    CompletableFuture<List<ReliefTile>> page(ReliefRequest request, Set<Long> known,
                                             Supplier<CompletableFuture<List<ReliefTile>>> generate) {
        if (WyWFDebug.ENABLED || Boolean.getBoolean("wywf.relief.noCache")) return generate.get();
        var result = new CompletableFuture<List<ReliefTile>>();
        worldKey().thenCompose(key -> key == null ? CompletableFuture.completedFuture(null) : MapBackground.io(() -> {
            var file = path(key, request);
            var found = read(file, request);
            return new Lookup(file, found);
        })).whenComplete((cached, error) -> {
            if (result.isDone()) return;
            if (error == null && cached != null && cached.tiles() != null) {
                result.complete(cached.tiles().stream().filter(tile -> !known.contains(SurfaceCache.key(tile.x(), tile.z()))).toList());
                return;
            }
            var generated = generate.get();
            result.whenComplete((tiles, failure) -> { if (result.isCancelled()) generated.cancel(false); });
            generated.whenComplete((tiles, failure) -> {
                if (failure != null) result.completeExceptionally(failure);
                else if (result.complete(tiles) && cached != null && tiles.size() == PAGE_CHUNKS)
                    MapBackground.io(() -> { write(cached.file(), tiles); return null; });
            });
        }).exceptionally(error -> { result.completeExceptionally(error); return null; });
        return result;
    }

    private record Lookup(Path file, List<ReliefTile> tiles) {}

    private synchronized CompletableFuture<String> worldKey() {
        if (world == null) world = MapBackground.io(() -> {
            try {
                var digest = MessageDigest.getInstance("SHA-256");
                digest.update((byte) 2); // surface roof sampling changed; regenerate older pages
                digest.update(settings.getBytes(StandardCharsets.UTF_8));
                var loader = FabricLoader.getInstance();
                loader.getAllMods().stream().map(mod -> mod.getMetadata().getId() + "="
                                + mod.getMetadata().getVersion().getFriendlyString()).sorted()
                        .forEach(id -> digest.update(("\n" + id).getBytes(StandardCharsets.UTF_8)));
                if (Files.isDirectory(packs)) {
                    try (var files = Files.walk(packs)) {
                        for (var file : files.filter(Files::isRegularFile).sorted().toList()) {
                            digest.update(packs.relativize(file).toString().getBytes(StandardCharsets.UTF_8));
                            try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
                                input.transferTo(OutputStream.nullOutputStream());
                            }
                        }
                    }
                }
                return HexFormat.of().formatHex(digest.digest());
            } catch (IOException | NoSuchAlgorithmException error) {
                LOGGER.debug("Could not identify relief cache settings", error);
                return null;
            }
        });
        return world;
    }

    private static Path path(String world, ReliefRequest request) {
        String fogFocus = "";
        if (request.dimension() == DimensionSpace.NETHER && request.focus().getX() >= request.x()
                && request.focus().getZ() >= request.z() && request.focus().getX() < request.x() + ReliefBlocks.SIZE
                && request.focus().getZ() < request.z() + ReliefBlocks.SIZE) {
            fogFocus = "_" + request.focus().getX() + "_" + request.focus().getY() + "_" + request.focus().getZ();
        }
        String endRevision = request.dimension() == DimensionSpace.END ? "_2" : "";
        return ROOT.resolve(world + "_" + request.dimension().name() + "_" + request.x() + "_" + request.z()
                + "_" + request.cut() + fogFocus + endRevision + ".gz");
    }

    private static List<ReliefTile> read(Path file, ReliefRequest request) {
        if (!Files.isRegularFile(file)) return null;
        try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            int[] shapes = readShapes(in);
            var coordinates = new java.util.HashSet<Long>();
            var tiles = new ArrayList<ReliefTile>(PAGE_CHUNKS);
            for (int i = 0; i < PAGE_CHUNKS; i++) {
                int x = in.readInt(), z = in.readInt(), fog = in.readInt(), depth = in.readInt();
                if (x < request.x() || z < request.z() || x >= request.x() + ReliefBlocks.SIZE
                        || z >= request.z() + ReliefBlocks.SIZE || ((x - request.x()) & 15) != 0
                        || ((z - request.z()) & 15) != 0 || !coordinates.add(SurfaceCache.key(x, z))
                        || depth < 0 || depth > MAX_DEPTH) throw new IOException("Invalid relief tile");
                int[] colors = remap(readInts(in, COLUMNS), shapes), heights = readInts(in, COLUMNS);
                if (colors == null || colors.length != COLUMNS || heights == null || heights.length != COLUMNS)
                    throw new IOException("Invalid relief columns");
                int[] voxels = remap(readInts(in, COLUMNS * MAX_DEPTH), shapes), ground = readOptionalColumns(in);
                if (voxels != null && voxels.length != COLUMNS * Math.max(depth, ReliefTile.DEPTH))
                    throw new IOException("Invalid relief depth");
                long[] air = in.readBoolean() ? new long[COLUMNS] : null;
                if (air != null) for (int j = 0; j < air.length; j++) air[j] = in.readLong();
                int[] solid = readOptionalColumns(in), covered = readOptionalColumns(in);
                ReliefColumns columns = null;
                if (in.readBoolean()) {
                    int[] starts = readInts(in, COLUMNS + 1), ends = readInts(in, COLUMNS * MAX_DEPTH);
                    int[] values = remap(readInts(in, COLUMNS * MAX_DEPTH), shapes);
                    if (starts == null || starts.length != COLUMNS + 1 || starts[0] != 0 || ends == null
                            || values == null || ends.length != values.length || starts[COLUMNS] != ends.length)
                        throw new IOException("Invalid relief runs");
                    for (int column = 0; column < COLUMNS; column++) {
                        if (starts[column + 1] < starts[column] || starts[column + 1] > ends.length)
                            throw new IOException("Invalid relief run bounds");
                        int previous = 0;
                        for (int run = starts[column]; run < starts[column + 1]; run++) {
                            if (ends[run] <= previous || ends[run] > MAX_DEPTH) throw new IOException("Invalid relief run depth");
                            previous = ends[run];
                        }
                    }
                    columns = new ReliefColumns(starts, ends, values, null);
                }
                if (voxels == null && columns == null) throw new IOException("Missing relief samples");
                tiles.add(new ReliefTile(x, z, colors, heights, voxels, fog, ground, depth, null, null, columns, air, solid, covered));
            }
            if (in.read() != -1) throw new IOException("Unexpected relief cache data");
            try { Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())); }
            catch (IOException error) { LOGGER.debug("Could not refresh relief cache timestamp", error); }
            return List.copyOf(tiles);
        } catch (IOException error) {
            LOGGER.debug("Could not read relief cache {}", file, error);
            return null;
        }
    }

    private static void write(Path file, List<ReliefTile> tiles) {
        Path temporary = null;
        try {
            var shapes = new HashMap<Integer, Integer>();
            for (var tile : tiles) {
                collect(tile.colors(), shapes);
                collect(tile.voxels(), shapes);
                if (tile.columns() != null) collect(tile.columns().colors(), shapes);
            }
            if (shapes.size() > MAX_SHAPES) return;
            Files.createDirectories(ROOT);
            temporary = Files.createTempFile(ROOT, "page-", ".tmp");
            try (var out = new DataOutputStream(new BufferedOutputStream(new FastGzip(Files.newOutputStream(temporary))))) {
                out.writeInt(shapes.size());
                var ordered = new ReliefShapes.Geometry[shapes.size()];
                shapes.forEach((value, index) -> ordered[index] = ReliefShapes.get(value));
                for (var geometry : ordered) {
                    out.writeInt(geometry.color());
                    out.writeInt(geometry.boxes().size());
                    for (var box : geometry.boxes()) {
                        out.writeDouble(box.minX); out.writeDouble(box.minY); out.writeDouble(box.minZ);
                        out.writeDouble(box.maxX); out.writeDouble(box.maxY); out.writeDouble(box.maxZ);
                    }
                }
                for (var tile : tiles) {
                    out.writeInt(tile.x()); out.writeInt(tile.z()); out.writeInt(tile.fog()); out.writeInt(tile.caveDepth());
                    writeInts(out, tile.colors(), shapes); writeInts(out, tile.heights(), null);
                    writeInts(out, tile.voxels(), shapes); writeInts(out, tile.ground(), null);
                    out.writeBoolean(tile.sampledAir() != null);
                    if (tile.sampledAir() != null) for (long bits : tile.sampledAir()) out.writeLong(bits);
                    writeInts(out, tile.solidUpTo(), null); writeInts(out, tile.coveredWaterOffsets(), null);
                    var columns = tile.columns();
                    out.writeBoolean(columns != null);
                    if (columns != null) {
                        writeInts(out, columns.starts(), null); writeInts(out, columns.ends(), null);
                        writeInts(out, columns.colors(), shapes);
                    }
                }
            }
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException error) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
            prune();
        } catch (IOException error) {
            LOGGER.debug("Could not write relief cache {}", file, error);
        } finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); }
            catch (IOException error) { LOGGER.debug("Could not delete partial relief cache {}", temporary, error); }
        }
    }

    private static synchronized void prune() throws IOException {
        record Entry(Path file, long modified, long bytes) {}
        var entries = new ArrayList<Entry>();
        long bytes = 0;
        try (var files = Files.newDirectoryStream(ROOT, "*.gz")) {
            for (var file : files) {
                var info = Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!info.isRegularFile()) continue;
                entries.add(new Entry(file, info.lastModifiedTime().toMillis(), info.size()));
                bytes += info.size();
            }
        }
        if (bytes <= DISK_BUDGET) return;
        entries.sort(Comparator.comparingLong(Entry::modified));
        for (var entry : entries) {
            if (bytes <= DISK_BUDGET) break;
            if (Files.deleteIfExists(entry.file())) bytes -= entry.bytes();
        }
    }

    private static boolean shaped(int color) {
        int type = color & ReliefTile.FACE_TYPE;
        return type == ReliefTile.SHAPED_BLOCK || type == ReliefTile.END_PORTAL_EYE;
    }

    private static void collect(int[] values, HashMap<Integer, Integer> shapes) {
        if (values == null) return;
        for (int value : values) if (shaped(value)) shapes.computeIfAbsent(value, key -> shapes.size());
    }

    private static int[] readShapes(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_SHAPES) throw new IOException("Invalid relief shape table");
        var shapes = new int[length];
        for (int i = 0; i < length; i++) {
            int color = in.readInt(), count = in.readInt();
            if (count < 1 || count > 256) throw new IOException("Invalid relief shape count");
            var boxes = new ArrayList<AABB>(count);
            for (int j = 0; j < count; j++) {
                var box = new AABB(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
                if (!(box.minX >= 0 && box.minY >= 0 && box.minZ >= 0 && box.maxX <= 1 && box.maxY <= 1 && box.maxZ <= 1))
                    throw new IOException("Invalid relief shape bounds");
                boxes.add(box);
            }
            shapes[i] = ReliefShapes.restore(new ReliefShapes.Geometry(color, List.copyOf(boxes)));
        }
        return shapes;
    }

    private static int[] remap(int[] values, int[] shapes) throws IOException {
        if (values == null) return null;
        for (int i = 0; i < values.length; i++) {
            int color = values[i];
            if (!shaped(color)) continue;
            int index = color & 0xFFFFFF;
            if (index >= shapes.length) throw new IOException("Unknown relief shape");
            values[i] = color & ReliefTile.FACE_TYPE | shapes[index];
        }
        return values;
    }

    private static int[] readOptionalColumns(DataInputStream in) throws IOException {
        var value = readInts(in, COLUMNS);
        if (value != null && value.length != COLUMNS) throw new IOException("Invalid relief column array");
        return value;
    }

    private static int[] readInts(DataInputStream in, int limit) throws IOException {
        int length = in.readInt();
        if (length == -1) return null;
        if (length < 0 || length > limit) throw new IOException("Invalid relief array length");
        var values = new int[length];
        for (int i = 0; i < length; i++) values[i] = in.readInt();
        return values;
    }

    private static void writeInts(DataOutputStream out, int[] values, HashMap<Integer, Integer> shapes) throws IOException {
        out.writeInt(values == null ? -1 : values.length);
        if (values != null) for (int value : values) {
            if (shapes != null && shaped(value)) value = value & ReliefTile.FACE_TYPE | shapes.get(value);
            out.writeInt(value);
        }
    }

    private static final class FastGzip extends GZIPOutputStream {
        FastGzip(OutputStream output) throws IOException {
            super(output);
            def.setLevel(Deflater.BEST_SPEED);
        }
    }
}
