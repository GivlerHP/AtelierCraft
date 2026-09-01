package ru.givler.ateliercraft.editor.rip.client;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.MovingObjectPosition;
import org.lwjgl.input.Keyboard;

/** Opens the entity tool menu for the entity currently under the crosshair. */
public final class EntityRipController {
    private final KeyBinding key = new KeyBinding(
            "ateliercraft.key.entity_menu", Keyboard.KEY_Y, "AtelierCraft");

    public EntityRipController() { ClientRegistry.registerKeyBinding(key); }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        if (!key.isPressed()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.objectMouseOver == null) return;
        boolean alt = Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU);
        if (alt && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            mc.displayGuiScreen(new GuiBlockRipMenu(mc.objectMouseOver.blockX,
                    mc.objectMouseOver.blockY, mc.objectMouseOver.blockZ));
            return;
        }
        if (mc.objectMouseOver.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY
                || mc.objectMouseOver.entityHit == null) {
            RipFeedback.show(I18n.format("ateliercraft.entity.no_target"));
            return;
        }
        mc.displayGuiScreen(new GuiEntityRipMenu(mc.objectMouseOver.entityHit));
    }
}
