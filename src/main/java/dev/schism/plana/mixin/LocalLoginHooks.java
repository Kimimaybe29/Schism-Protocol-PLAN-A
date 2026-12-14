package dev.schism.plana.mixin;

import dev.schism.plana.Loopback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundHelloPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientHandshakePacketListenerImpl.class)
abstract class LocalLoginHooks {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private Connection connection;

    // The authorized test uses normal offline login. Never use or seek a session token.
    @Inject(method = "handleHello", at = @At("HEAD"), cancellable = true)
    private void plana$noAuthenticatedSession(ClientboundHelloPacket hello, CallbackInfo ci) {
        if (Loopback.restricted(minecraft, connection)) {
            connection.disconnect(Component.literal("PLAN A: endpoint requested authenticated login; stopped"));
            ci.cancel();
        }
    }
}
