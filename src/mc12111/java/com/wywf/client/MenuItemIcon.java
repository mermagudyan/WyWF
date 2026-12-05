package com.wywf.client;

import dev.diylib.client.ui.DiyItemIcon;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.Item;

final class MenuItemIcon {
    private MenuItemIcon() {}

    static void draw(GuiGraphics graphics, Item item, int x, int y) {
        DiyItemIcon.draw(graphics, item, x, y);
    }
}
