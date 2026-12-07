package com.wywf.verify;

import net.minecraft.CrashReport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.level.progress.LevelLoadListener;
import net.minecraft.server.Services;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelStorageSource;
import java.util.Optional;

final class QuietIntegratedServer extends IntegratedServer {
    private final PreviewWorld.Session owner;
    QuietIntegratedServer(Thread thread, Minecraft client, LevelStorageSource.LevelStorageAccess storage,
                          PackRepository packs, WorldStem stem, Optional<GameRules> rules, Services services,
                          LevelLoadListener listener, PreviewWorld.Session owner) {
        super(thread, client, storage, packs, stem, rules, services, listener);
        this.owner = owner;
    }
    private boolean starting;

    @Override public void tickServer(java.util.function.BooleanSupplier haveTime) {
        super.tickServer(haveTime);
        if (owner != null) owner.tickReliefUnloads(this);
    }

    @Override protected boolean initServer() {
        starting = true;
        try {
            return super.initServer();
        } finally {
            starting = false;
        }
    }

    @Override public boolean saveEverything(boolean silent, boolean flush, boolean force) {
        // the throwaway server has no players yet. Parked worlds still use the normal save on shutdown
        return !starting && super.saveEverything(silent, flush, force);
    }

    @Override public boolean saveAllChunks(boolean silent, boolean flush, boolean force) {
        // a cancelled preview is discarded after the server closes its storage
        return (owner == null || !owner.cancelled() && !owner.discardReliefChunks())
                && super.saveAllChunks(silent, flush, force);
    }

    @Override protected void onServerCrash(CrashReport report) {
        if (owner.joined()) super.onServerCrash(report);
        else owner.error("Local verifier crashed: " + report.getTitle());
    }
}
