package ru.givler.ateliercraft.editor.rip.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.MovingObjectPosition;

/** Opens the entity tool menu for the entity currently under the crosshair. */
public final class EntityRipController {
    private EntityRipController() {}

    public static void openMenu(Minecraft mc, boolean blockMode) {
        MovingObjectPosition hit = mc.objectMouseOver;
        if (blockMode) {
            if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
                mc.displayGuiScreen(new GuiBlockRipMenu(hit.blockX, hit.blockY, hit.blockZ, hit.sideHit));
            } else {
                RipFeedback.show(I18n.format("ateliercraft.block.no_target"));
            }
            return;
        }
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.ENTITY
                || hit.entityHit == null) {
            RipFeedback.show(I18n.format("ateliercraft.entity.no_target"));
            return;
        }
        mc.displayGuiScreen(new GuiEntityRipMenu(hit.entityHit));
    }
}
