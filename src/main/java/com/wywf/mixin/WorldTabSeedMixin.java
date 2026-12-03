package com.wywf.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wywf.client.SearchConstructorScreen;
import com.wywf.core.SearchDraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.LayoutSettings;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.client.gui.screens.worldselection.CreateWorldScreen$WorldTab")
public abstract class WorldTabSeedMixin {
    @Shadow @Final private EditBox seedEdit;
    @Unique private CreateWorldScreen wywf$creator;
    @Unique private final SearchDraft wywf$draft = new SearchDraft();
    @Unique private SearchConstructorScreen wywf$constructor;

    @org.spongepowered.asm.mixin.injection.Inject(method="<init>", at=@At("TAIL"))
    private void wywf$syncSeed(CreateWorldScreen creator, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        wywf$creator = creator;
        creator.getUiState().addListener(state -> {
            if(!seedEdit.getValue().equals(state.getSeed())) seedEdit.setValue(state.getSeed());
        });
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/layouts/GridLayout$RowHelper;addChild(Lnet/minecraft/client/gui/layouts/LayoutElement;Lnet/minecraft/client/gui/layouts/LayoutSettings;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
    private LayoutElement wywf$seedControls(GridLayout.RowHelper parent, LayoutElement original,
                                              LayoutSettings settings, Operation<LayoutElement> addChild) {
        var edit = (EditBox) original;
        edit.setMaxLength(20000);
        var row = new GridLayout().columnSpacing(4);
        Button open = new com.wywf.client.ConstructorCompassButton(b -> {
            wywf$constructor = SearchConstructorScreen.forCreator(wywf$creator, seedEdit::setValue, wywf$draft);
            Minecraft.getInstance().setScreen(wywf$constructor);
        });
        open.setTooltip(Tooltip.create(SearchConstructorScreen.label("open")));
        edit.setWidth(edit.getWidth() - open.getWidth() - 4);
        row.addChild(edit, 0, 0);
        row.addChild(open, 0, 1);
        addChild.call(parent, row, settings);
        return edit;
    }
}
