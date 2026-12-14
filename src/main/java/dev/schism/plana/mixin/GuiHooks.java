package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import dev.schism.plana.Scope;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GuiHooks {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void plana$backgroundScreen(Screen target, CallbackInfo ci) {
        Gui self = (Gui) (Object) this;
        if (target == null && PlanA.closeGuestInventory(self)) ci.cancel();
        else if (Scope.current() != null && Scope.current().gui == self) ci.cancel();
    }

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/Hud;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V"))
    private void plana$presentHud(Hud original, GuiGraphicsExtractor graphics, DeltaTracker time) {
        PlanA.drawHud((Gui) (Object) this, original, graphics, time);
    }
}
