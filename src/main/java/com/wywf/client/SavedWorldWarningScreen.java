package com.wywf.client;

import dev.diylib.client.ui.DiyVanillaButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

final class SavedWorldWarningScreen extends Screen {
    private final Screen parent;
    private final Component body;
    private final Runnable proceed;
    private final Runnable cancel;
    private MenuModal modal;

    SavedWorldWarningScreen(Screen parent, Component body, Runnable proceed, Runnable cancel) {
        this(parent, MapTexts.label("saved_version_warning"), body, proceed, cancel);
    }

    SavedWorldWarningScreen(Screen parent, Component title, Component body, Runnable back) {
        this(parent, title, body, null, back);
    }

    private SavedWorldWarningScreen(Screen parent, Component title, Component body, Runnable proceed, Runnable cancel) {
        super(title);
        this.parent = parent;
        this.body = body;
        this.proceed = proceed;
        this.cancel = cancel;
    }

    @Override protected void init() {
        if (proceed == null) {
            modal = new MenuModal(font, getTitle(), body, () -> true, cancel,
                    DiyVanillaButton.builder(ResultTexts.label("back"), button -> cancel.run()).build());
        } else {
            modal = new MenuModal(font, getTitle(), body, () -> true, cancel,
                    DiyVanillaButton.builder(MapTexts.label("saved_version_copy"), button -> proceed.run()).build(),
                    DiyVanillaButton.builder(CommonComponents.GUI_CANCEL, button -> cancel.run()).build());
        }
        modal.bounds(width, height);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        parent.extractRenderState(graphics);
        modal.draw(graphics, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return modal.click(event, doubleClick);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        return modal.key(event);
    }

    @Override public void onClose() {
        cancel.run();
    }
}
