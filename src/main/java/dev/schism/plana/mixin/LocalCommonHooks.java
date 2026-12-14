package dev.schism.plana.mixin;

import dev.schism.plana.Loopback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class LocalCommonHooks {
    @Shadow @Final protected Minecraft minecraft;
    @Shadow @Final protected Connection connection;

    @Inject(method = "handleTransfer", at = @At("HEAD"), cancellable = true)
    private void plana$noTransfer(ClientboundTransferPacket transfer, CallbackInfo ci) {
        if (Loopback.restricted(minecraft, connection)) {
            ci.cancel(); // Never follow a server transfer. The LOCAL connection remains controlled by the user.
            connection.disconnect(Component.literal("PLAN A: server transfer refused"));
        }
    }

    @Inject(method = "handleResourcePackPush", at = @At("HEAD"), cancellable = true)
    private void plana$noDownload(ClientboundResourcePackPushPacket pack, CallbackInfo ci) {
        if (Loopback.restricted(minecraft, connection)) {
            ci.cancel();
            connection.send(new ServerboundResourcePackPacket(pack.id(), ServerboundResourcePackPacket.Action.DECLINED));
            if (pack.required()) connection.disconnect(Component.literal("PLAN A: external resource pack refused"));
        }
    }
}
