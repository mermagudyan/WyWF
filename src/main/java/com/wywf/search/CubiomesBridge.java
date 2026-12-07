package com.wywf.search;

import com.sun.jna.*;
import com.wywf.core.WyWFDebug;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;

public final class CubiomesBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("wywf-search");
    private static boolean available = false;
    private static NativeLib lib;
    private static volatile com.wywf.core.SearchConfig.NativeMode nativeMode = com.wywf.core.SearchConfig.NativeMode.AUTO;
    private static final ThreadLocal<com.wywf.core.SearchConfig.NativeMode> threadMode = new ThreadLocal<>();

    // MC slot follows the running game, slot values follow biomes.h in the bundled cubiomes fork
    private static final int MC_1_20 = 25;
    private static final int MC_1_21_1 = 26;
    private static final int MC_1_21_3 = 27;
    private static final int MC_1_21_4 = 28;
    private static final int MC_1_21_5 = 29;
    private static final int MC_1_21_6 = 30;
    private static final int MC_1_21_9 = 31;
    private static final int MC_1_21_11 = 32;
    private static final int MC_26_1 = 33;
    private static final int MC_26_2 = 34;
    private static final int MC_26_3 = 35;
    private static final int MC_26_4 = 36;
    private static volatile int resolvedSlot = -1;

    public static int mcSlot() {
        int s = resolvedSlot;
        if (s >= 0) return s;
        s = resolveSlot(runningGameVersion());
        resolvedSlot = s;
        return s;
    }

    static String runningGameVersion() {
        try {
            var c = net.fabricmc.loader.api.FabricLoader.getInstance()
                    .getModContainer("minecraft").orElse(null);
            if (c != null) return c.getMetadata().getVersion().getFriendlyString();
        } catch (Throwable ignored) {
        }
        return "";
    }

    static int resolveSlot(String version) {
        String[] parts = version.split("[.\\-+]");
        try {
            if (parts.length >= 2 && parts[0].equals("1") && parts[1].equals("20")) return MC_1_20;
            if (parts.length >= 2 && parts[0].equals("1") && parts[1].equals("21")) {
                int patch = parts.length >= 3 ? Integer.parseInt(parts[2]) : 0;
                if (patch <= 1) return MC_1_21_1;
                if (patch <= 3) return MC_1_21_3;
                if (patch == 4) return MC_1_21_4;
                if (patch == 5) return MC_1_21_5;
                if (patch <= 8) return MC_1_21_6;
                if (patch <= 10) return MC_1_21_9;
                return MC_1_21_11;
            }
            if (parts.length >= 2 && parts[0].equals("26")) {
                int minor = Integer.parseInt(parts[1]);
                if (minor <= 1) return MC_26_1;
                if (minor == 2) return MC_26_2;
                return minor == 3 ? MC_26_3 : MC_26_4;
            }
        } catch (NumberFormatException ignored) {
            // use the compiled game version when no Fabric game container is present
        }
        LOGGER.warn("[CubiomesBridge] unknown game version '{}', using slot {}", version, MC_1_21_11);
        return MC_1_21_11;
    }
    public static final int DIM_OVERWORLD = 0;
    public static final int DIM_NETHER = -1;

    // No mapApproxHeight binding by design, nether has no single surface

    public interface NativeLib extends Library {
        Pointer wywf_createGenerator(int mc, int flags);
        void wywf_destroyGenerator(Pointer g);
        void wywf_applySeed(Pointer g, int dim, long seed);
        int wywf_getBiomeAt(Pointer g, int scale, int x, int y, int z);
        int wywf_getStructurePos(int structType, int mc, long seed, int regX, int regZ, int[] outX, int[] outZ);
        int wywf_isViableStructurePos(int structType, Pointer g, int x, int z, int flags);
        int wywf_getStructureConfig(int structType, int mc, int[] salt, int[] regionSize, int[] chunkRange, int[] structTypeOut, int[] dim, float[] rarity);
        int wywf_getSpawn(Pointer g, int[] outX, int[] outZ);
        int wywf_estimateSpawn(Pointer g, int[] outX, int[] outZ);
        int wywf_biomeExists(Pointer g, int biomeId, int y, int ccx, int ccz, int rChunks, int step, int centerX, int centerZ, int rBlocks);
        int wywf_biomeNearest(Pointer g, int biomeId, int y, int ccx, int ccz, int rChunks, int step, int centerX, int centerZ);
        int wywf_sampleBiomeGrid(Pointer g, int y, int ccx, int ccz, int rChunks, int step, int[] out, int maxOut);
        int wywf_isViableMany(Pointer g, int structType, int[] xs, int[] zs, int n, int flags, byte[] out);
    }

    static {
        try {
            Path tempLib = loadNativeLibrary();
            String nativePath = tempLib.toAbsolutePath().toString();
            var library = NativeLibrary.getInstance(nativePath);
            try {
                for (var method : NativeLib.class.getDeclaredMethods()) library.getFunction(method.getName());
                lib = Native.load(nativePath, NativeLib.class);
            } catch (RuntimeException | LinkageError incompatible) {
                library.close();
                throw incompatible;
            }
            available = true;
            if (WyWFDebug.ENABLED) LOGGER.debug("[CubiomesBridge] Native library loaded from {}", tempLib);
        } catch (Throwable t) {
            LOGGER.debug("[CubiomesBridge] Not available: {}: {}", t.getClass().getSimpleName(), t.getMessage());
            available = false;
        }
    }

    private static Path loadNativeLibrary() throws IOException {
        String os = System.getProperty("os.name").toLowerCase();
        String libName = os.contains("win") ? "wywf_native.dll" : "libwywf_native.so";
        byte[] bytes = readNativeResource(libName);
        String hash = hashNativeLibrary(bytes);
        int extension = libName.lastIndexOf('.');
        String fileName = libName.substring(0, extension) + "-" + hash + libName.substring(extension);
        Path cacheDir = gameDir().resolve("wywf_cache");
        Files.createDirectories(cacheDir);
        Path target = cacheDir.resolve(fileName);
        if (sameBytes(target, bytes)) return target;

        Path temp = Files.createTempFile(cacheDir, "cubiomes-", ".tmp");
        try {
            Files.write(temp, bytes);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException raced) {
                if (!sameBytes(target, bytes)) throw raced;
            }
            return target;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean sameBytes(Path path, byte[] bytes) throws IOException {
        return Files.isRegularFile(path) && Files.size(path) == bytes.length
                && java.util.Arrays.equals(Files.readAllBytes(path), bytes);
    }

    private static String hashNativeLibrary(byte[] bytes) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    // Game dir via Fabric, else process CWD
    private static Path gameDir() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
        } catch (Throwable t) {
            return Paths.get("").toAbsolutePath();
        }
    }

    private static byte[] readNativeResource(String libName) throws IOException {
        String bundled = "natives/" + libName;
        var mod = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("wywf");
        var owned = mod.flatMap(container -> container.findPath(bundled));
        if (owned.isPresent()) return Files.readAllBytes(owned.get());
        try (InputStream resource = CubiomesBridge.class.getResourceAsStream("/" + bundled)) {
            if (resource != null) return resource.readAllBytes();
        }
        throw new FileNotFoundException("Missing WyWF resource " + bundled);
    }

    public static boolean isAvailable() { return available; }

    // Pin the native mode for the search session
    public static void setMode(com.wywf.core.SearchConfig.NativeMode mode) {
        com.wywf.core.SearchConfig.NativeMode m = (mode != null) ? mode : com.wywf.core.SearchConfig.NativeMode.AUTO;
        nativeMode = m;
        threadMode.set(m);
    }

    public static void setThreadMode(com.wywf.core.SearchConfig.NativeMode mode) {
        if (mode == null) threadMode.remove();
        else threadMode.set(mode);
    }

    public static void clearThreadMode() { threadMode.remove(); }

    // AUTO = use if loaded; NATIVE = require or throw; CLASSIC = never
    public static boolean isActive() {
        com.wywf.core.SearchConfig.NativeMode effective = threadMode.get();
        if (effective == null) effective = nativeMode;
        return switch (effective) {
            case AUTO    -> available;
            case NATIVE  -> {
                if (!available) {
                    throw new IllegalStateException("Native mode requires cubiomes DLL but it is not available");
                }
                yield true;
            }
            case CLASSIC -> false;
        };
    }

    private static final ThreadLocal<Pointer> GENERATOR = ThreadLocal.withInitial(() -> {
        if (lib == null) return null;
        Pointer g = lib.wywf_createGenerator(mcSlot(), 0);
        if (WyWFDebug.ENABLED) LOGGER.debug("[CubiomesBridge] Created generator mc={} at {}", mcSlot(), g);
        return g;
    });

    // Own nether-dimension generator for fortress/bastion viability
    private static final ThreadLocal<Pointer> GENERATOR_NETHER = ThreadLocal.withInitial(() -> {
        if (lib == null) return null;
        return lib.wywf_createGenerator(mcSlot(), 0);
    });

    private static final ThreadLocal<long[]> NETHER_SEED = ThreadLocal.withInitial(() -> new long[]{Long.MIN_VALUE});

    // Scratch out-params, JNA fills them synchronously inside one call
    private static final ThreadLocal<int[]> SCRATCH_X = ThreadLocal.withInitial(() -> new int[1]);
    private static final ThreadLocal<int[]> SCRATCH_Z = ThreadLocal.withInitial(() -> new int[1]);
    private static final ThreadLocal<byte[]> SCRATCH_RAW = ThreadLocal.withInitial(() -> new byte[64]);

    // Sulfur-surface veto for xpple/cubiomes#19, underground and nether exempt
    private static final java.util.Set<Integer> SULFUR_VETO_STRUCTS =
            java.util.Set.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 14, 24, 26);
    private static final int SULFUR_CAVES_ID = 187;
    private static final int SURFACE_Y = 64;

    private static boolean sulfurVeto(int structType, int dim, Pointer g, int x, int z) {
        if (dim != DIM_OVERWORLD || !SULFUR_VETO_STRUCTS.contains(structType)) return false;
        try {
            return lib.wywf_getBiomeAt(g, 1, x, SURFACE_Y, z) == SULFUR_CAVES_ID;
        } catch (Throwable t) {
            return false;
        }
    }

    private static byte[] rawBuffer(int n) {
        byte[] b = SCRATCH_RAW.get();
        if (b.length < n) {
            b = new byte[n];
            SCRATCH_RAW.set(b);
        }
        return b;
    }

    // Threads that used a generator (skip lazy-create on foreign threads)
    private static final java.util.Set<Long> USED_THREADS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static void markUsed() {
        USED_THREADS.add(Thread.currentThread().getId());
    }

    // Destroys this thread's generators. No-op if it never used the bridge
    public static void destroyCurrentGenerator() {
        if (lib == null) return;
        if (!USED_THREADS.remove(Thread.currentThread().getId())) return;
        Pointer g = GENERATOR.get();
        if (g != null) {
            try {
                lib.wywf_destroyGenerator(g);
            } catch (Throwable t) {
                LOGGER.warn("[CubiomesBridge] destroyGenerator failed: {}", t.getMessage());
            }
            GENERATOR.remove();
        }
        Pointer n = GENERATOR_NETHER.get();
        if (n != null) {
            try {
                lib.wywf_destroyGenerator(n);
            } catch (Throwable t) {
                LOGGER.warn("[CubiomesBridge] destroyNetherGenerator failed: {}", t.getMessage());
            }
            GENERATOR_NETHER.remove();
        }
        NETHER_SEED.remove();
    }

    public static void applySeed(long seed) {
        if (lib == null) return;
        try {
            markUsed();
            lib.wywf_applySeed(GENERATOR.get(), DIM_OVERWORLD, seed);
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] applySeed failed for seed {}: {}", seed, t.getMessage());
        }
    }

    public static int getBiomeAt(int x, int y, int z) {
        if (lib == null) return -1;
        try {
            markUsed();
            return lib.wywf_getBiomeAt(GENERATOR.get(), 1, x, y, z);
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] getBiomeAt at ({},{},{}) failed: {}", x, y, z, t.getMessage());
            return -1;
        }
    }

    public static boolean getStructurePos(int structType, int mc, long seed, int regX, int regZ, int[] outPos) {
        if (lib == null) return false;
        try {
            int[] ox = new int[1], oz = new int[1];
            int found = lib.wywf_getStructurePos(structType, mc, seed, regX, regZ, ox, oz);
            if (found != 0) {
                outPos[0] = ox[0];
                outPos[1] = oz[0];
                return true;
            }
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] getStructurePos(type={}, seed={}, region={},{}) failed: {}",
                    structType, seed, regX, regZ, t.getMessage());
        }
        return false;
    }

    private static Pointer viabilityGenerator(int dimension, long seed) {
        boolean nether = dimension == DIM_NETHER;
        Pointer generator = (nether ? GENERATOR_NETHER : GENERATOR).get();
        markUsed();
        if (nether) {
            long[] cell = NETHER_SEED.get();
            if (cell[0] != seed) {
                lib.wywf_applySeed(generator, DIM_NETHER, seed);
                cell[0] = seed;
            }
        }
        return generator;
    }

    public static boolean isViableStructurePos(int structType, int x, int z) {
        return isViableStructurePos(structType, DIM_OVERWORLD, 0, x, z, 0);
    }

    // Nether passes DIM_NETHER + seed (own lazily-seeded generator), overworld uses applySeed() first
    public static boolean isViableStructurePos(int structType, int dim, long seed, int x, int z) {
        return isViableStructurePos(structType, dim, seed, x, z, 0);
    }

    // variantFlags: village-variant id, 0 means all variants
    public static boolean isViableStructurePos(int structType, int dim, long seed, int x, int z, int variantFlags) {
        if (lib == null) return false;
        try {
            Pointer g = viabilityGenerator(dim, seed);
            boolean ok = lib.wywf_isViableStructurePos(structType, g, x, z, variantFlags) != 0;
            if (ok && sulfurVeto(structType, dim, g, x, z)) return false;
            return ok;
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] isViableStructurePos(type={}, pos={},{}) failed: {}",
                    structType, x, z, t.getMessage());
            return false;
        }
    }

    public static boolean getStructureConfig(int structType, int mc, int[] outConf) {
        if (lib == null) return false;
        try {
            int[] salt = new int[1], rs = new int[1], cr = new int[1], st = new int[1], dim = new int[1];
            float[] rarity = new float[1];
            int found = lib.wywf_getStructureConfig(structType, mc, salt, rs, cr, st, dim, rarity);
            if (found != 0) {
                outConf[0] = salt[0];
                outConf[1] = rs[0];
                outConf[2] = cr[0];
                outConf[3] = st[0];
                outConf[4] = dim[0];
                outConf[5] = Float.floatToIntBits(rarity[0]);
                return true;
            }
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] getStructureConfig(type={}, mc={}) failed: {}", structType, mc, t.getMessage());
        }
        return false;
    }

    public static int[] getSpawn() {
        if (lib == null) return null;
        try {
            markUsed();
            int[] ox = SCRATCH_X.get(), oz = SCRATCH_Z.get();
            int rc = lib.wywf_getSpawn(GENERATOR.get(), ox, oz);
            if (rc != 0) return null;
            return new int[]{ox[0], oz[0]};
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] getSpawn failed: {}", t.getMessage());
            return null;
        }
    }

    // Cheap spawn estimate for bulk, exact getSpawn stays for finalists
    public static int[] estimateSpawn() {
        if (lib == null) return null;
        try {
            markUsed();
            int[] ox = SCRATCH_X.get(), oz = SCRATCH_Z.get();
            int rc = lib.wywf_estimateSpawn(GENERATOR.get(), ox, oz);
            if (rc != 0) return null;
            return new int[]{ox[0], oz[0]};
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] estimateSpawn failed: {}", t.getMessage());
            return null;
        }
    }

    // Bulk biome scan: 1 roundtrip instead of one getBiomeAt per grid point, 1/0 or -1 on error
    public static int biomeExists(int biomeId, int y, int ccx, int ccz,
                                  int rChunks, int step, int centerX, int centerZ, int rBlocks) {
        if (lib == null) return -1;
        try {
            markUsed();
            return lib.wywf_biomeExists(GENERATOR.get(), biomeId, y, ccx, ccz, rChunks, step, centerX, centerZ, rBlocks);
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] biomeExists failed: {}", t.getMessage());
            return -1;
        }
    }

    // Bulk nearest distance, or -1 when absent (also -1 on error: caller retries per-point)
    public static int biomeNearest(int biomeId, int y, int ccx, int ccz,
                                   int rChunks, int step, int centerX, int centerZ) {
        if (lib == null) return -1;
        try {
            markUsed();
            return lib.wywf_biomeNearest(GENERATOR.get(), biomeId, y, ccx, ccz, rChunks, step, centerX, centerZ);
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] biomeNearest failed: {}", t.getMessage());
            return -1;
        }
    }

    // Fills out[] row-major with raw biome ids, returns count or -1 on error
    public static int sampleBiomeGrid(int y, int ccx, int ccz, int rChunks, int step, int[] out) {
        if (lib == null) return -1;
        try {
            markUsed();
            return lib.wywf_sampleBiomeGrid(GENERATOR.get(), y, ccx, ccz, rChunks, step, out, out.length);
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] sampleBiomeGrid failed: {}", t.getMessage());
            return -1;
        }
    }

    // Batch viability for already-placed candidates, same verdicts in one roundtrip (null = per-point fallback)
    public static boolean[] viableMany(int structType, int dim, long seed, int[] xs, int[] zs) {
        return viableMany(structType, dim, seed, xs, zs, 0);
    }

    // variantFlags: see isViableStructurePos, 0 means all variants
    public static boolean[] viableMany(int structType, int dim, long seed, int[] xs, int[] zs, int variantFlags) {
        return viableMany(structType, dim, seed, xs, zs, xs.length, variantFlags);
    }

    // First-n variant for reused oversized buffers, same verdicts
    public static boolean[] viableMany(int structType, int dim, long seed, int[] xs, int[] zs, int n, int variantFlags) {
        if (lib == null || n <= 0) return null;
        try {
            Pointer g = viabilityGenerator(dim, seed);
            byte[] out = rawBuffer(n);
            lib.wywf_isViableMany(g, structType, xs, zs, n, variantFlags, out);
            boolean[] res = new boolean[n];
            for (int i = 0; i < n; i++) {
                res[i] = out[i] != 0;
                if (res[i] && sulfurVeto(structType, dim, g, xs[i], zs[i])) res[i] = false;
            }
            return res;
        } catch (Throwable t) {
            LOGGER.error("[CubiomesBridge] isViableMany(type={}) failed: {}", structType, t.getMessage());
            return null;
        }
    }
}
