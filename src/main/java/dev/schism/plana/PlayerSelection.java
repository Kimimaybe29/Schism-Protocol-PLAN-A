package dev.schism.plana;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

final class PlayerSelection extends Screen {
    private final Minecraft host;
    private final boolean manage;
    PlayerSelection(Minecraft host, boolean manage) {
        super(Component.literal(manage ? "Schism Protocol: Local Players" : "Schism Protocol: Select Player"));
        this.host = host;
        this.manage = manage;
    }

    private void select(boolean guest) {
        onClose();
        PlanA.choose(host, guest);
    }

    @Override protected void init() {
        int x = width / 2 - 90;
        int y = height / 2 - 30;
        if (manage) {
            addRenderableWidget(Button.builder(Component.literal(PlanA.present() ? "Disconnect SchismGuest" : "Add SchismGuest"),
                b -> { onClose(); PlanA.manage(host); }).bounds(x, y, 180, 20).build());
        } else {
            addRenderableWidget(Button.builder(Component.literal("Host (1)"),
                b -> select(false)).bounds(x, y, 180, 20).build());
            addRenderableWidget(Button.builder(Component.literal("SchismGuest (2)"),
                b -> select(true)).bounds(x, y + 24, 180, 20).build());
        }
    }

    @Override public boolean keyPressed(KeyEvent key) {
        if (key.key() == InputConstants.KEY_F6 && !manage) {
            select(!PlanA.guestSelected(host));
            return true;
        }
        if (!manage && key.key() == InputConstants.KEY_1) { select(false); return true; }
        if (!manage && key.key() == InputConstants.KEY_2) { select(true); return true; }
        if (manage && key.key() == InputConstants.KEY_RETURN) {
            onClose();
            PlanA.manage(host);
            return true;
        }
        return super.keyPressed(key);
    }

    @Override public boolean isPauseScreen() { return false; }
}
