package dev.schism.plana;

import net.minecraft.client.Minecraft;

/** A static game lookup during a client-thread task resolves to that task's owning game. */
public final class Scope {
    private static final ThreadLocal<Minecraft> CURRENT = new ThreadLocal<>();
    public static Minecraft current() { return CURRENT.get(); }
    static void run(Minecraft owner, Runnable task) {
        if (!owner.isSameThread()) throw new IllegalStateException("Expected the client thread");
        var previous = CURRENT.get();
        CURRENT.set(owner);
        try { task.run(); }
        finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }
}
