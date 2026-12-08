package com.wywf.client;

import com.wywf.core.WyWFDebug;
import com.wywf.verify.*;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.level.storage.LevelSummary;
import java.nio.file.*;
import java.util.concurrent.*;

public final class SavedWorldMapButton extends ConstructorCompassButton implements AutoCloseable {
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "WyWF-Saved-Map");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            }, new ThreadPoolExecutor.DiscardOldestPolicy());
    private final Screen owner;
    private Future<?> pending;
    private String selected;
    private long revision;
    private SavedWorldMaps.Opened data;
    private boolean mapVisible;

    public boolean mapVisible() { return mapVisible; }
    public void returned() { mapVisible = false; }

    public SavedWorldMapButton(Screen owner) {
        super(MapTexts.label("saved_open"), b -> ((SavedWorldMapButton) b).open());
        this.owner = owner;
        active = false;
        setTooltip(Tooltip.create(MapTexts.label("saved_unavailable")));
    }

    public void select(LevelSummary summary) {
        String id = summary == null ? null : summary.getLevelId();
        if (java.util.Objects.equals(selected, id)) return;
        selected = id;
        load();
    }

    private void open() {
        if (!active || data == null || directory == null) return;
        mapVisible = true;
        var client = Minecraft.getInstance();
        var opened = data;
        var world = directory;
        if (opened.versionMatches()) {
            client.setScreenAndShow(new SurfaceMapScreen(owner, opened, world, world));
            return;
        }
        String savedVersion = opened.savedVersion().isBlank() ? MapTexts.text("saved_version_unknown") : opened.savedVersion();
        String currentVersion = SharedConstants.getCurrentVersion().id();
        if (opened.newerData()) {
            client.setScreenAndShow(new SavedWorldWarningScreen(owner,
                    MapTexts.label("saved_version_newer"),
                    MapTexts.label("saved_version_newer_help", savedVersion, currentVersion),
                    () -> client.setScreenAndShow(owner)));
            return;
        }
        client.setScreenAndShow(new SavedWorldWarningScreen(owner,
                MapTexts.label("saved_version_copy_help", savedVersion, currentVersion),
                () -> copyAndOpen(client, opened, world), () -> client.setScreenAndShow(owner)));
    }

    private void copyAndOpen(Minecraft client, SavedWorldMaps.Opened opened, Path world) {
        var cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable cancel = () -> {
            cancelled.set(true);
            client.setScreenAndShow(owner);
        };
        var progress = new net.minecraft.client.gui.screens.AlertScreen(cancel,
                MapTexts.label("saved_version_copy"), MapTexts.label("saved_version_copy_wait"),
                net.minecraft.network.chat.CommonComponents.GUI_CANCEL, true);
        client.setScreenAndShow(progress);
        Path previews = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("wywf/map-previews");
        com.wywf.core.MapBackground.io(() -> {
            try { return PreviewDirectory.copyMap(previews, world, cancelled::get); }
            catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        }).whenCompleteAsync((copy, error) -> {
            if (cancelled.get() || ClientPlatform.screen(client) != progress) {
                if (copy != null) SavedMapPreview.discardCopy(copy);
                return;
            }
            if (error != null) {
                com.wywf.WYWFClient.LOGGER.warn("Could not copy saved world for map preview", error);
                client.setScreenAndShow(new net.minecraft.client.gui.screens.AlertScreen(() -> client.setScreenAndShow(owner),
                        MapTexts.label("saved_version_copy"), MapTexts.label("saved_version_copy_failed")));
                return;
            }
            var map = new SurfaceMapScreen(owner, opened, world, copy);
            client.setScreenAndShow(map);
        }, client);
    }

    private Path directory;
    private void load() {
        long version = ++revision;
        if (pending != null) pending.cancel(true);
        IO.purge();
        active = false;
        data = null;
        directory = null;
        if (selected == null) {
            setTooltip(Tooltip.create(MapTexts.label("saved_unavailable")));
            return;
        }
        Minecraft client = Minecraft.getInstance();
        Path root = client.getLevelSource().getBaseDir().toAbsolutePath().normalize();
        Path directory = root.resolve(selected).normalize();
        if (!root.equals(directory.getParent())) return;
        setTooltip(Tooltip.create(MapTexts.label("saved_loading")));
        String gameVersion = SharedConstants.getCurrentVersion().id();
        var parser = com.wywf.WYWFClient.parser();
        pending = IO.submit(() -> {
            SavedWorldMaps.Opened restored = null;
            try {
                if (java.nio.file.Files.isDirectory(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        && directory.toRealPath().getParent().equals(root.toRealPath())) {
                    restored = SavedWorldMaps.open(directory, parser, gameVersion).orElse(null);
                }
            }
            catch (Exception error) {
                if (WyWFDebug.ENABLED) com.wywf.WYWFClient.LOGGER.warn("Saved map could not be read: {}", directory, error);
            }
            SavedWorldMaps.Opened loaded = restored;
            client.execute(() -> {
                if (version != revision || ClientPlatform.screen(client) != owner || !owner.children().contains(this)) return;
                data = loaded;
                active = data != null;
                this.directory = active ? directory : null;
                setTooltip(Tooltip.create(MapTexts.label(active ? "saved_compatibility_" + data.compatibility().name().toLowerCase(java.util.Locale.ROOT) : "saved_unavailable")));
            });
        });
    }

    @Override public void close() {
        revision++;
        data = null;
        selected = null;
        directory = null;
        active = false;
        if (pending != null) pending.cancel(true);
        IO.purge();
    }
}