package dev.schism.plana.mixin;

import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameRenderState.class)
public interface RenderStateAccess {
    @Mutable @Accessor("levelRenderState")
    void schism$level(LevelRenderState next);
}
