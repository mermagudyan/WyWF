package com.wywf.verify;

import net.minecraft.CrashReport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.level.progress.ChunkProgressListenerFactory;
import net.minecraft.server.Services;
import net.minecraft.world.level.storage.LevelStorageSource;

final class QuietIntegratedServer extends IntegratedServer {
    private final PreviewWorld.Session owner;
    QuietIntegratedServer(Thread thread, Minecraft client, LevelStorageSource.LevelStorageAccess storage,
                          PackRepository packs, WorldStem stem, Services services,
                          ChunkProgressListenerFactory listener, PreviewWorld.Session owner) {
        super(thread, client, storage, packs, stem, services, listener);
        this.owner = owner;
    }
    private boolean starting;

    @Override public void tickServer(java.util.function.BooleanSupplier haveTime) {
        super.tickServer(haveTime);
        if (owner != null) owner.tickReliefUnloads(this);
    }

    @Override public boolean initServer() {
        starting = true;
        try {
            return super.initServer();
        } finally {
            starting = false;
        }
    }

    @Override public boolean saveEverything(boolean silent, boolean flush, boolean force) {
        // The throwaway server has no players yet. Parked worlds still use the normal save on shutdown.
        return !starting && super.saveEverything(silent, flush, force);
    }

    @Override public boolean saveAllChunks(boolean silent, boolean flush, boolean force) {
        // A cancelled preview is discarded after the server closes its storage.
        return (owner == null || !owner.cancelled() && !owner.discardReliefChunks())
                && super.saveAllChunks(silent, flush, force);
    }

    @Override public void onServerCrash(CrashReport report) {
        if (owner.joined()) super.onServerCrash(report);
        else owner.error("Local verifier crashed: " + report.getTitle());
    }
}
