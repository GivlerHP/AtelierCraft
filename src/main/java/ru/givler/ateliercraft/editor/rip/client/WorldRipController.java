package ru.givler.ateliercraft.editor.rip.client;

import ru.givler.ateliercraft.editor.rip.RipEngine;
import ru.givler.ateliercraft.editor.rip.RipResult;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.lwjgl.input.Keyboard;

/** Client-only virtual RIP wand. It never requires a server-side item/mod. */
public final class WorldRipController {
    private final KeyBinding key = new KeyBinding("ateliercraft.key.rip_wand", Keyboard.KEY_R, "AtelierCraft");
    private boolean active;

    public WorldRipController() {
        ClientRegistry.registerKeyBinding(key);
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        if (!key.isPressed()) return;
        active = !active;
        RipFeedback.show(I18n.format(active ? "ateliercraft.rip.wand.on" : "ateliercraft.rip.wand.off"));
    }

    @SubscribeEvent
    public void onMouse(MouseEvent event) {
        if (!active || !event.buttonstate || event.button != 1) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.theWorld == null) return;
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;
        try {
            RipResult result = RipEngine.ripWorldBlock(mc.theWorld, hit.blockX, hit.blockY, hit.blockZ);
            RipFeedback.show(I18n.format("ateliercraft.rip.status.done", result.zipFile.getName(), result.vertices, result.textures));
        } catch (Throwable t) {
            RipFeedback.show(I18n.format("ateliercraft.rip.status.failed"));
            t.printStackTrace();
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Text event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (active) {
            String text = I18n.format("ateliercraft.rip.wand.overlay");
            mc.fontRenderer.drawStringWithShadow(text, 5, 5, 0x55FFFF);
        }
        String feedback = RipFeedback.get();
        if (feedback != null && mc.currentScreen == null) {
            ScaledResolution sr = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
            int x = (sr.getScaledWidth() - mc.fontRenderer.getStringWidth(feedback)) / 2;
            mc.fontRenderer.drawStringWithShadow(feedback, x, 18, 0xFFFFFF);
        }
    }
}
