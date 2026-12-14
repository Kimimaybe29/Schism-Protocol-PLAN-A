package dev.schism.plana;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

public final class PlanA implements ClientModInitializer {
    static final Logger LOG = LogUtils.getLogger();
    private static boolean enabled;
    private static boolean lastJoin, lastControl;
    private static LocalPeer peer;
    private static Smoke smoke;

    @Override public void onInitializeClient() {
        enabled = true;
        if (Boolean.getBoolean("schism.planA.smoke") && FabricLoader.getInstance().isDevelopmentEnvironment()
                && "run-smoke".equals(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().getFileName().toString()))
            smoke = new Smoke();
        LOG.info("[PLAN A] Fabric client loaded; F8 guest, F9 movement. Dev smoke={}", smoke != null);
    }

    private static void message(Minecraft host, String text) {
        host.gui.hud.setOverlayMessage(Component.literal("PLAN A: " + text), false);
        LOG.info("[PLAN A] {}", text);
    }

    static LocalPeer start(Minecraft host) throws ReflectiveOperationException {
        if (peer != null) throw new IllegalStateException("Peer already open");
        peer = new LocalPeer(host);
        message(host, "Second local Minecraft created. Connecting...");
        return peer;
    }

    public static void step(Minecraft host) {
        if (!enabled) return;
        try {
            if (smoke != null) smoke.advance(host, peer);
            else if (host.player != null && host.level != null) hotkeys(host);
            if (peer == null) return;
            if (!LocalPeer.supported(host) || !peer.connection.isConnected()) {
                stop();
                message(host, "Guest disconnected");
                return;
            }
            boolean ready = peer.ready();
            peer.tick();
            if (!ready && peer.ready()) message(host, "Guest connected. F9: transfer movement.");
        } catch (Exception | LinkageError e) {
            LOG.error("[PLAN A] Local guest failed", e);
            stop();
            if (smoke != null) smoke.fail(host, e.toString());
            else message(host, "Guest failed; see latest.log");
        }
    }

    private static void hotkeys(Minecraft host) throws ReflectiveOperationException {
        boolean join = InputConstants.isKeyDown(InputConstants.KEY_F8);
        boolean control = InputConstants.isKeyDown(InputConstants.KEY_F9);
        boolean allow = host.isWindowActive() && host.gui.screen() == null;
        boolean joinNow = join && !lastJoin && allow;
        boolean controlNow = control && !lastControl && allow;
        lastJoin = join;
        lastControl = control;
        if (joinNow) {
            if (peer != null) { stop(); message(host, "Guest removed"); }
            else if (LocalPeer.supported(host)) start(host);
            else message(host, "Open an unpublished singleplayer world first");
        } else if (controlNow && peer != null && peer.ready()) {
            peer.movement(!peer.controllingGuest());
            message(host, peer.controllingGuest() ? "Movement: guest. Camera: host." : "Movement: host");
        }
    }

    public static void stop() {
        var old = peer;
        peer = null;
        if (old != null) old.close();
    }
}
