package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerHooks {
    // The neutral host must continue reporting its own motion while its camera follows the guest.
    @Inject(method = "isControlledCamera", at = @At("HEAD"), cancellable = true)
    private void plana$hostPhysics(CallbackInfoReturnable<Boolean> callback) {
        if (PlanA.followsGuest((LocalPlayer) (Object) this)) callback.setReturnValue(true);
    }
}
