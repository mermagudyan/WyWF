package com.wywf.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.Screen;

public final class ClientPlatform {
    private ClientPlatform() {}

    public static Screen screen(Minecraft client) { return client.gui.screen(); }

    static float panoramaBearing(Minecraft client) {
        var state = client.gameRenderer.gameRenderState().guiRenderState.panoramaRenderState;
        return state == null ? 0 : state.spin();
    }

    static <T extends Tab> TabNavigationBar navigation(TabManager manager, int width, T[] tabs,
                                                        java.util.function.Function<T, net.minecraft.network.chat.Component> title) {
        var builder = MenuTabBar.builder(manager, width);
        for (T tab : tabs) builder.addTab(title.apply(tab), tab);
        var bar = builder.build();
        bar.arrangeElements(width);
        return bar;
    }
}
