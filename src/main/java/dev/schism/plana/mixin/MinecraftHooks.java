package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import dev.schism.plana.Scope;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class MinecraftHooks {
    @Inject(method = "getInstance", at = @At("HEAD"), cancellable = true)
    private static void plana$scoped(CallbackInfoReturnable<Minecraft> reply) {
        if (Scope.current() != null) reply.setReturnValue(Scope.current());
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void plana$step(CallbackInfo ci) {
        if (Scope.current() == null) PlanA.step((Minecraft) (Object) this);
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
    private void plana$avoidHostActions(CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (PlanA.followsGuest(self.player)) {
            // Do not let drop/use/attack/inventory apply to the host, or replay after switching.
            for (var binding : self.options.keyMappings) while (binding.consumeClick()) {}
            ci.cancel();
        }
    }

    @Inject(method = "setLevel", at = @At("HEAD"), cancellable = true)
    private void plana$privateLevel(ClientLevel level, CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (self == Scope.current()) {
            self.level = level;
            self.levelExtractor.setLevel(level);
            ci.cancel();
        }
    }

    @Inject(method = "getCameraEntity", at = @At("HEAD"), cancellable = true)
    private void plana$logicalCamera(CallbackInfoReturnable<Entity> reply) {
        Minecraft self = (Minecraft) (Object) this;
        if (self == Scope.current()) reply.setReturnValue(self.player);
    }

    @Inject(method = {"setCameraEntity", "setScreenAndShow", "updateTitle", "clearDownloadedResourcePacks"},
            at = @At("HEAD"), cancellable = true)
    private void plana$noDisplayEffects(CallbackInfo ci) {
        if ((Object) this == Scope.current()) ci.cancel();
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"), cancellable = true)
    private void plana$disconnect(CallbackInfo ci) {
        if ((Object) this == Scope.current()) ci.cancel();
        else PlanA.stop();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void plana$shutdown(CallbackInfo ci) { PlanA.stop(); }
}
