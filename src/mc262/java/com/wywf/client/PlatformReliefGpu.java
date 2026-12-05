package com.wywf.client;

import com.wywf.core.DimensionSpace;
import net.minecraft.SharedConstants;

final class PlatformReliefGpu {
    private static boolean legacy() { return SharedConstants.getCurrentVersion().id().startsWith("26.1"); }

    static void register() {
        if (!legacy()) ReliefGpu262.register();
    }

    static boolean available() { return true; }

    static ReliefGpu create(DimensionSpace dimension) {
        if (!legacy()) return ReliefGpu262.create(dimension);
        try {
            var type = Class.forName("com.wywf.client.ReliefGpu261");
            return (ReliefGpu) type.getDeclaredMethod("create", DimensionSpace.class).invoke(null, dimension);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            throw new IllegalStateException("Minecraft 26.1 relief renderer unavailable", unavailable);
        }
    }
}
