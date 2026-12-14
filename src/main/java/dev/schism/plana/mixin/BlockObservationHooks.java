package dev.schism.plana.mixin;

import dev.schism.plana.PlanA;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class BlockObservationHooks extends ClientCommonPacketListenerImpl {
    private BlockObservationHooks(Minecraft minecraft, Connection connection,
            net.minecraft.client.multiplayer.CommonListenerCookie cookie) {
        super(minecraft, connection, cookie);
    }

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void plana$observeBlock(ClientboundBlockUpdatePacket p, CallbackInfo ci) {
        PlanA.blockUpdate(minecraft, p.getPos(), p.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
    private void plana$observeSection(ClientboundSectionBlocksUpdatePacket p, CallbackInfo ci) {
        p.runUpdates((pos, changed) -> PlanA.blockUpdate(minecraft, pos, changed));
    }
}
