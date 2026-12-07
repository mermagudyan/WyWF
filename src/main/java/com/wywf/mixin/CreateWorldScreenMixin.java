package com.wywf.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wywf.WYWFClient;
import com.wywf.client.DidYouMeanScreen;
import com.wywf.client.SearchScreen;
import com.wywf.client.SearchAdviceScreen;
import com.wywf.core.QueryAdvisor;
import com.wywf.core.ParsedQuery;
import com.wywf.core.KeywordDictionary;
import com.wywf.core.QueryParser;
import com.wywf.core.SearchConfig;
import com.wywf.world.WorldCreator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldScreenMixin {

    @ModifyExpressionValue(method = "onCreate", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/worldselection/WorldCreationUiState;getSettings()Lnet/minecraft/client/gui/screens/worldselection/WorldCreationContext;"))
    private WorldCreationContext wywf_candidateSettings(WorldCreationContext settings) {
        return WorldCreator.withCandidateSeed((CreateWorldScreen) (Object) this, settings);
    }

    // 1.21.1 reads the options again after confirmation. Later releases already captured them in onCreate.
    @ModifyExpressionValue(method = "createNewWorld", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/worldselection/WorldCreationUiState;getSettings()Lnet/minecraft/client/gui/screens/worldselection/WorldCreationContext;"),
            require = 0)
    private WorldCreationContext wywf_confirmedCandidateSettings(WorldCreationContext settings) {
        return wywf_candidateSettings(settings);
    }

    @ModifyArg(method = "onCreate", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/worldselection/WorldOpenFlows;confirmWorldCreation(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/worldselection/CreateWorldScreen;Lcom/mojang/serialization/Lifecycle;Ljava/lang/Runnable;Z)V"),
            index = 3)
    private Runnable wywf_bindCandidateConfirmation(Runnable action) {
        return WorldCreator.bindCandidateConfirmation((CreateWorldScreen) (Object) this, action);
    }

    @Inject(method = "onCreate", at = @At("HEAD"), cancellable = true)
    private void wywf_interceptCreate(CallbackInfo ci) {

        CreateWorldScreen self = (CreateWorldScreen) (Object) this;
        if (WorldCreator.isCreatingCandidate(self)) return;

        String seedText;
        try {
            seedText = self.getUiState().getSeed();
        } catch (Throwable t) {
            WYWFClient.LOGGER.warn("Failed to read seed text", t);
            return;
        }
        if (seedText == null || seedText.isBlank()) return;

        SearchConfig config = WorldCreator.searchConfig(self, seedText);
        KeywordDictionary dictionary = new KeywordDictionary(config.queryLanguage());
        ParsedQuery query = new QueryParser(dictionary).parse(seedText);
        if (query.error() != null) {
            ci.cancel();
            Minecraft.getInstance().setScreen(new com.wywf.client.QuerySyntaxScreen(self, query, config));
            return;
        }
        if (query.isEmpty()) {
            if (query.ignoredWords().isEmpty()) return;
            Map<String, String> corrections = DidYouMeanScreen.findCorrections(query.ignoredWords(), dictionary);
            if (!corrections.isEmpty()) {
                ci.cancel();
                DidYouMeanScreen screen = new DidYouMeanScreen(
                        self, seedText, corrections, query, config);
                Minecraft.getInstance().setScreen(screen);
            }
            return;
        }

        ci.cancel();

        if (!query.ignoredWords().isEmpty()) {
            Map<String, String> corrections = DidYouMeanScreen.findCorrections(query.ignoredWords(), dictionary);
            if (!corrections.isEmpty()) {
                DidYouMeanScreen screen = new DidYouMeanScreen(
                        self, seedText, corrections, query, config);
                Minecraft.getInstance().setScreen(screen);
                return;
            }
        }

        if (QueryAdvisor.inspect(query, config).reviewBeforeSearch()) {
            Minecraft.getInstance().setScreen(new SearchAdviceScreen(self, seedText, query, config));
            return;
        }
        SearchScreen screen = new SearchScreen(self, seedText, query, config);
        screen.open();
    }
}
