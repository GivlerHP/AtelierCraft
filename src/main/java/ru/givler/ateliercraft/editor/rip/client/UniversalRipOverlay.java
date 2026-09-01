package ru.givler.ateliercraft.editor.rip.client;

import ru.givler.ateliercraft.editor.client.gui.GuiEditableCreative;
import ru.givler.ateliercraft.editor.rip.RipEngine;
import ru.givler.ateliercraft.editor.rip.RipResult;
import ru.givler.ateliercraft.editor.rip.util.Reflect;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.GuiScreenEvent;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Global RIP overlay for every GuiContainer, including modded containers.
 *
 * Forge 1.7.10 has DrawScreenEvent but DOES NOT have the later
 * GuiScreenEvent.MouseInputEvent.Pre/Post classes.  Mouse presses are therefore
 * edge-polled while DrawScreenEvent.Post is fired.  The overlay buttons use LMB;
 * a selected RIP/TEX mode acts on the hovered slot with MMB so the underlying
 * container is not normally modified by the capture click.
 */
public final class UniversalRipOverlay {
    private static final int MODE_NONE = 0;
    private static final int MODE_RIP = 1;
    private static final int MODE_TEXTURE = 2;

    private int mode;
    private boolean leftWasDown;
    private boolean middleWasDown;

    @SubscribeEvent
    public void onDraw(GuiScreenEvent.DrawScreenEvent.Post event) {
        if (!(event.gui instanceof GuiContainer) || event.gui instanceof GuiEditableCreative) {
            leftWasDown = Mouse.isButtonDown(0);
            middleWasDown = Mouse.isButtonDown(2);
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        GuiContainer gui = (GuiContainer) event.gui;
        int x = event.gui.width - 78;
        int y = 4;

        drawButton(mc, x, y, 35, 16, "RIP", mode == MODE_RIP);
        drawButton(mc, x + 39, y, 35, 16, "TEX", mode == MODE_TEXTURE);

        boolean leftDown = Mouse.isButtonDown(0);
        boolean middleDown = Mouse.isButtonDown(2);
        boolean leftPressed = leftDown && !leftWasDown;
        boolean middlePressed = middleDown && !middleWasDown;

        if (leftPressed) {
            if (inside(event.mouseX, event.mouseY, x, y, 35, 16)) {
                mode = mode == MODE_RIP ? MODE_NONE : MODE_RIP;
            } else if (inside(event.mouseX, event.mouseY, x + 39, y, 35, 16)) {
                mode = mode == MODE_TEXTURE ? MODE_NONE : MODE_TEXTURE;
            }
        }

        Slot hovered = null;
        if (mode != MODE_NONE) {
            hovered = findSlot(gui, event.mouseX, event.mouseY);
            if (hovered != null && hovered.getHasStack()) {
                int left = guiOffset(gui, true);
                int top = guiOffset(gui, false);
                outline(left + hovered.xDisplayPosition - 1, top + hovered.yDisplayPosition - 1,
                        left + hovered.xDisplayPosition + 17, top + hovered.yDisplayPosition + 17, 0xFF55FFFF);
            }

            String hint = I18n.format(mode == MODE_RIP
                    ? "ateliercraft.rip.overlay.rip_hint"
                    : "ateliercraft.rip.overlay.tex_hint");
            int hx = Math.max(4, event.gui.width - mc.fontRenderer.getStringWidth(hint) - 5);
            Gui.drawRect(hx - 3, 23, event.gui.width - 2, 36, 0xB0000000);
            mc.fontRenderer.drawString(hint, hx, 26, 0xFFFFFFFF);

            if (middlePressed && hovered != null && hovered.getHasStack()) {
                captureHovered(hovered.getStack().copy());
            }
        }

        String feedback = RipFeedback.get();
        if (feedback != null) {
            int fx = (event.gui.width - mc.fontRenderer.getStringWidth(feedback)) / 2;
            Gui.drawRect(fx - 4, event.gui.height - 20,
                    fx + mc.fontRenderer.getStringWidth(feedback) + 4, event.gui.height - 6, 0xC0000000);
            mc.fontRenderer.drawString(feedback, fx, event.gui.height - 17, 0xFFFFFFFF);
        }

        leftWasDown = leftDown;
        middleWasDown = middleDown;
    }

    private void captureHovered(ItemStack stack) {
        try {
            if (mode == MODE_TEXTURE) {
                String name = RipEngine.copyItemTexture(stack);
                RipFeedback.show(I18n.format("ateliercraft.status.texture_copied", name));
            } else if (mode == MODE_RIP) {
                RipResult result = RipEngine.ripItem(stack, "inventory");
                RipFeedback.show(I18n.format("ateliercraft.rip.status.done",
                        result.zipFile.getName(), result.vertices, result.textures));
            }
        } catch (Throwable t) {
            RipFeedback.show(I18n.format("ateliercraft.rip.status.failed"));
            t.printStackTrace();
        }
    }

    private static void drawButton(Minecraft mc, int x, int y, int w, int h, String text, boolean active) {
        Gui.drawRect(x, y, x + w, y + h, active ? 0xDD356D7A : 0xCC303030);
        Gui.drawRect(x, y, x + w, y + 1, active ? 0xFF8CFFFF : 0xFF777777);
        int tx = x + (w - mc.fontRenderer.getStringWidth(text)) / 2;
        mc.fontRenderer.drawString(text, tx, y + 4, 0xFFFFFFFF);
    }

    private static Slot findSlot(GuiContainer gui, int mouseX, int mouseY) {
        int left = guiOffset(gui, true), top = guiOffset(gui, false);
        try {
            List slots = gui.inventorySlots.inventorySlots;
            for (Object o : slots) {
                if (!(o instanceof Slot)) continue;
                Slot s = (Slot) o;
                int x = left + s.xDisplayPosition, y = top + s.yDisplayPosition;
                if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) return s;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int guiOffset(GuiContainer gui, boolean left) {
        try {
            Field f = Reflect.field(GuiContainer.class, left
                    ? new String[] {"guiLeft", "field_147003_i"}
                    : new String[] {"guiTop", "field_147009_r"});
            return f.getInt(gui);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void outline(int x1, int y1, int x2, int y2, int color) {
        GL11.glDisable(0x0B50);
        GL11.glDisable(0x0B71);
        Gui.drawRect(x1, y1, x2, y1 + 1, color);
        Gui.drawRect(x1, y2 - 1, x2, y2, color);
        Gui.drawRect(x1, y1, x1 + 1, y2, color);
        Gui.drawRect(x2 - 1, y1, x2, y2, color);
        GL11.glEnable(0x0B71);
    }
}
