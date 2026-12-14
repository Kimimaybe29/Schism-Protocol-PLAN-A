package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class HudHooks {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "extractPlayerHealth", at = @At("HEAD"))
    private void plana$health(CallbackInfo ci) { PlanA.updateHudProof(minecraft, (Hud) (Object) this); }
}
