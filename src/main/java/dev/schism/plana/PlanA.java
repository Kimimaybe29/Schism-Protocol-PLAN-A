package dev.schism.plana;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

public final class PlanA implements ClientModInitializer {
    static final Logger LOG = LogUtils.getLogger();
    private static boolean enabled, debugDown, debugSwitch;
    private static LocalPeer peer;
    private static Smoke smoke;
    private static LoopbackSoak loopback;

    @Override public void onInitializeClient() {
        enabled = true;
        if (Boolean.getBoolean("schism.planA.smoke") && FabricLoader.getInstance().isDevelopmentEnvironment()
                && "run-smoke".equals(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().getFileName().toString())) {
            smoke = new Smoke();
            smoke.register();
        }
        if (Loopback.test()) loopback = new LoopbackSoak();
        LOG.info("[PLAN A] Fabric loaded. Ctrl+F6 manage, F6 select, Z cycle; smoke={}, loopback soak={}",
            smoke != null, loopback != null);
    }

    static void message(Minecraft host, String text) {
        var ui = (peer != null && peer.controllingGuest()) ? peer.game.gui : host.gui;
        ui.hud.setOverlayMessage(Component.literal("PLAN A: " + text), false);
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
            if (loopback != null) loopback.advance(host, peer);
            if (peer == null) return;
            if (!LocalPeer.supported(host) || !peer.stillAttached() || !peer.connection.isConnected()) {
                var details = peer.connection.getDisconnectionDetails();
                stop();
                message(host, "Guest disconnected: " + (details == null ? "connection closed" : details.reason().getString()));
                return;
            }
            boolean ready = peer.ready();
            peer.tick();
            if (!ready && peer.ready()) message(host, "Guest connected. Z cycles players.");
        } catch (Exception | LinkageError e) {
            LOG.error("[PLAN A] Local guest failed", e);
            stop();
            if (smoke != null) smoke.fail(host, e.toString());
            else if (loopback != null) loopback.fail(host, e.toString());
            else message(host, "Guest failed; see latest.log");
        }
    }

    public static boolean key(Minecraft host, int action, KeyEvent event) {
        if (!enabled || host.player == null || Scope.current() != null) return false;
        int k = event.key();
        if (k == InputConstants.KEY_F3) {
            if (action == 1) debugDown = true;
            if (action == 0) {
                debugDown = false;
                if (debugSwitch) {
                    debugSwitch = false;
                    choose(host, !guestSelected(host));
                    return true;
                }
            }
        }
        if (action != 1) return false;
        if (k == InputConstants.KEY_F6 && host.gui.screen() == null) {
            if (debugDown && peer != null && peer.ready()) {
                debugSwitch = true;
                return true;
            }
            boolean manager = event.hasControlDown();
            if (manager || (peer != null && peer.ready())) host.gui.setScreen(new PlayerSelection(host, manager));
            else message(host, "No guest. Ctrl+F6 opens the manager.");
            return true;
        }
        if (k == InputConstants.KEY_Z && host.gui.screen() == null) {
            choose(host, !guestSelected(host));
            return true;
        }
        return false;
    }

    static boolean present() { return peer != null; }
    static boolean guestSelected(Minecraft host) { return peer != null && host == peer.host && peer.controllingGuest(); }

    static void manage(Minecraft host) {
        if (peer != null) {
            stop();
            message(host, "Guest removed.");
        } else if (!LocalPeer.supported(host)) message(host, "Open an unpublished singleplayer world or authorized loopback session first.");
        else {
            try { start(host); }
            catch (Exception | LinkageError e) {
                LOG.error("[PLAN A] Could not start guest", e);
                message(host, "Could not start guest; see latest.log");
            }
        }
    }

    static void choose(Minecraft host, boolean guest) {
        if (peer == null || !peer.ready()) return;
        if (guest && peer.observer() == null) {
            message(host, "Guest not visible; get closer in the same dimension.");
            return;
        }
        boolean before = peer.controllingGuest();
        peer.movement(guest);
        if (before != peer.controllingGuest()) message(host, guest ? "Controlling guest" : "Controlling host");
    }

    public static boolean followsGuest(LocalPlayer player) {
        return player != null && peer != null && peer.controllingGuest() && player == peer.host.player;
    }

    public static void guestActions(Minecraft host) {
        if (!guestSelected(host) || !peer.ready()) return;
        var player = peer.game.player;
        if (host.options.keyInventory.consumeClick()) openGuestInventory(host);
        for (int i = 0; i < host.options.keyHotbarSlots.length; i++) {
            if (host.options.keyHotbarSlots[i].consumeClick() && host.gui.screen() == null)
                player.getInventory().setSelectedSlot(i);
        }
        // Guest owns selected controls. Do not leak any other actions to the unattended host.
        for (var binding : host.options.keyMappings) while (binding.consumeClick()) {}
    }

    static void openGuestInventory(Minecraft host) {
        if (!guestSelected(host) || host.gui.screen() != null) return;
        var active = peer;
        // Construct under the correct Minecraft singleton so the real Screen stores the guest, not host.
        var screen = new InventoryScreen[1];
        Scope.run(active.game, () -> screen[0] = new InventoryScreen(active.game.player));
        active.inventory = screen[0];
        host.gui.setScreen(screen[0]);
    }

    public static boolean closeGuestInventory(Gui gui) {
        var p = peer;
        if (p == null || p.game.gui != gui || p.inventory == null || p.host.gui.screen() != p.inventory) return false;
        p.inventory = null;
        p.host.gui.setScreen(null);
        return true;
    }

    public static void drawHud(Gui gui, Hud original, GuiGraphicsExtractor graphics, DeltaTracker time) {
        var p = peer;
        if (p == null || p.host.gui != gui || !p.controllingGuest() || !p.ready()) {
            original.extractRenderState(graphics, time);
            return;
        }
        // Extract the guest's own HUD into the one host window's normal render queue.
        Scope.run(p.game, () -> p.game.gui.hud.extractRenderState(graphics, time));
    }

    public static void updateHudProof(Minecraft owner, Hud hud) {
        if (smoke != null && owner.player != null) smoke.drawn(owner, hud);
        if (loopback != null && owner.player != null) loopback.drawn(owner, hud);
    }

    public static void blockUpdate(Minecraft receiver, net.minecraft.core.BlockPos at, net.minecraft.world.level.block.state.BlockState state) {
        if (loopback != null) loopback.blockUpdate(receiver, at, state);
    }

    public static void turn(LocalPlayer hostPlayer, double dx, double dy) {
        if (!followsGuest(hostPlayer)) { hostPlayer.turn(dx, dy); return; }
        LocalPeer guest = peer;
        if (guest.ready()) Scope.run(guest.game, () -> guest.game.player.turn(dx, dy));
    }

    public static void scroll(Minecraft host, double y) {
        if (!guestSelected(host) || !peer.ready() || host.gui.screen() != null || y == 0.0) return;
        var inv = peer.game.player.getInventory();
        inv.setSelectedSlot(Math.floorMod(inv.getSelectedSlot() - (y > 0 ? 1 : -1), inv.getSelectionSize()));
    }

    public static void stop() {
        var old = peer;
        if (old != null) old.close();
        peer = null;
        debugDown = false;
        debugSwitch = false;
    }
}
