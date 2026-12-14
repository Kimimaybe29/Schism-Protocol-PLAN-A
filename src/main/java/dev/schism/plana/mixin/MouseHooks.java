package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MouseHandler.class)
abstract class MouseHooks {
    @Shadow @Final private Minecraft minecraft;
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void plana$guestScroll(long window, double x, double y, CallbackInfo ci) {
        if (minecraft.gui.screen() == null && PlanA.followsGuest(minecraft.player)
                && window == minecraft.getWindow().handle()) {
            PlanA.scroll(minecraft, y);
            ci.cancel();
        }
    }

    @Redirect(method = "turnPlayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void plana$turn(LocalPlayer player, double dx, double dy) {
        PlanA.turn(player, dx, dy);
    }
}
