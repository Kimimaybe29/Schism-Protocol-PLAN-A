package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MouseHandler.class)
abstract class MouseHooks {
    @Redirect(method = "turnPlayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void plana$turn(LocalPlayer player, double dx, double dy) {
        PlanA.turn(player, dx, dy);
    }
}
