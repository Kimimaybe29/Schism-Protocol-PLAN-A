package dev.schism.plana;

import com.mojang.authlib.services.ProfileResult;
import dev.schism.plana.mixin.RenderStateAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ResourceLoadStateTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.gizmos.SimpleGizmoCollector;
import net.minecraft.network.PacketProcessor;

/** Public factory methods targeted by the generated Minecraft constructor. */
public final class WorkerResources {
    private WorkerResources() {}
    public static PacketProcessor packetProcessor() { return new PacketProcessor(Thread.currentThread()); }
    public static SimpleGizmoCollector perTickGizmos() { return new SimpleGizmoCollector(); }
    public static List<?> drainedLatestTickGizmos() { return new ArrayList<>(); }
    public static ResourceLoadStateTracker reloadStateTracker() { return new ResourceLoadStateTracker(); }
    public static ProfileKeyPairManager profileKeyPairManager() { return ProfileKeyPairManager.EMPTY_KEY_MANAGER; }
    public static CompletableFuture<ProfileResult> profileFuture() { return CompletableFuture.completedFuture(null); }
    public static Gui gui(Minecraft worker) { return new Gui(worker, new Hud(worker), new GuiRenderState()); }

    // A dedicated extractor prevents the secondary world from retargeting the visible chunk graph.
    // The rendering device is shared; only the display client ever calls renderFrame().
    private static final ThreadLocal<LevelRenderState> NEW_STATE = new ThreadLocal<>();
    public static LevelRenderer levelRenderer(Minecraft worker) {
        var game = worker.gameRenderer.gameRenderState();
        var swap = (RenderStateAccess) game;
        var previous = game.levelRenderState;
        var secondary = new LevelRenderState();
        swap.schism$level(secondary);
        try {
            var renderer = new LevelRenderer(worker.getEntityRenderDispatcher(), worker.getBlockEntityRenderDispatcher(),
                worker.getModelManager(), worker.getTextureManager(), worker.getAtlasManager(), worker.getShaderManager(),
                worker.gameRenderer, worker.getWindow().getWidth(), worker.getWindow().getHeight());
            NEW_STATE.set(secondary);
            return renderer;
        } finally { swap.schism$level(previous); }
    }
    public static LevelExtractor levelExtractor(Minecraft worker) {
        try { return new LevelExtractor(worker, NEW_STATE.get(), worker.levelRenderer); }
        catch (RuntimeException | Error e) { worker.levelRenderer.close(); throw e; }
        finally { NEW_STATE.remove(); }
    }
}
