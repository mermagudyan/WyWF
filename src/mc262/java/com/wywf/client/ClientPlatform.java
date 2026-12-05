package com.wywf.client;

import dev.diylib.client.DiyClientPlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.Screen;

public final class ClientPlatform {
    private ClientPlatform() {}

    public static Screen screen(Minecraft client) { return DiyClientPlatform.screen(client); }

    static float panoramaBearing(Minecraft client) { return DiyClientPlatform.panoramaBearing(client); }

    static TabNavigationBar navigation(TabManager manager, int width, Tab[] tabs) {
        return DiyClientPlatform.navigation(manager, width, tabs);
    }
}
