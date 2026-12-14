package dev.schism.plana.mixin;

import dev.schism.plana.Scope;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GuiHooks {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void plana$backgroundScreen(CallbackInfo ci) {
        if (Scope.current() != null && Scope.current().gui == (Object) this) ci.cancel();
    }
}
