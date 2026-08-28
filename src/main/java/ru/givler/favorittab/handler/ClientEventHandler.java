package ru.givler.favorittab.handler;

import cpw.mods.fml.common.ObfuscationReflectionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.item.ItemStack;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import ru.givler.favorittab.config.FavoritesStorage;

@SideOnly(Side.CLIENT)
public class ClientEventHandler {

    private boolean keyWasDown = false;
    private boolean removeKeyWasDown = false;

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        Minecraft mc = Minecraft.getMinecraft();

        if (!(mc.currentScreen instanceof GuiContainerCreative)) {
            keyWasDown = false;
            removeKeyWasDown = false;
            return;
        }

        GuiContainerCreative gui = (GuiContainerCreative) mc.currentScreen;

        net.minecraft.inventory.Slot slot = null;
        try {
            slot = ObfuscationReflectionHelper.getPrivateValue(
                    net.minecraft.client.gui.inventory.GuiContainer.class,
                    gui,
                    "theSlot",
                    "field_147006_u"
            );
        } catch (Exception e) {
            e.printStackTrace();
        }

        boolean keyDown = Keyboard.isKeyDown(KeyBindings.addToFavorites.getKeyCode());
        boolean removeKeyDown = Keyboard.isKeyDown(KeyBindings.removeFromFavorites.getKeyCode());

        if (keyDown && !keyWasDown) {
            if (slot != null && slot.getHasStack()) {
                FavoritesStorage.addItem(slot.getStack());
            }
        }

        if (removeKeyDown && !removeKeyWasDown) {
            if (slot != null && slot.getHasStack()) {
                FavoritesStorage.removeItem(slot.getStack());
            }
        }

        keyWasDown = keyDown;
        removeKeyWasDown = removeKeyDown;
    }
}