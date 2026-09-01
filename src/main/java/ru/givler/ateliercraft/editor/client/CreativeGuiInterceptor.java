package ru.givler.ateliercraft.editor.client;

import ru.givler.ateliercraft.editor.client.gui.GuiEditableCreative;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraftforge.client.event.GuiOpenEvent;

public class CreativeGuiInterceptor {
    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent event) {
        if (event.gui == null) return;

        // Replace only the exact vanilla class. If another mod owns a custom
        // GuiContainerCreative subclass, leave it alone instead of destroying its behavior.
        if (event.gui.getClass() == GuiContainerCreative.class) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer != null) {
                event.gui = new GuiEditableCreative(mc.thePlayer);
            }
        }
    }
}
