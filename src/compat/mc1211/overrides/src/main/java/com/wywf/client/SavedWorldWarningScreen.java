package com.wywf.client;

import dev.diylib.client.ui.DiyVanillaButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import dev.diylib.client.input.KeyEvent;
import dev.diylib.client.input.MouseButtonEvent;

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

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        parent.render(graphics, -10000, -10000, delta);
        modal.draw(graphics, mouseX, mouseY, delta);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return modal.click(new MouseButtonEvent(x, y, button), false);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        return modal.key(new KeyEvent(key, scanCode, modifiers));
    }

    @Override public void onClose() {
        cancel.run();
    }
}
