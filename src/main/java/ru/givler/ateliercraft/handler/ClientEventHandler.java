package ru.givler.ateliercraft.handler;

import cpw.mods.fml.common.ObfuscationReflectionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import net.minecraft.client.gui.GuiControls;
import net.minecraft.client.resources.IReloadableResourceManager;
import ru.givler.ateliercraft.editor.rip.client.EntityRipController;
import ru.givler.ateliercraft.editor.rip.client.WorldRipController;
import ru.givler.ateliercraft.editor.livepaint.LivePaintController;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import ru.givler.ateliercraft.config.FavoritesStorage;

@SideOnly(Side.CLIENT)
public class ClientEventHandler {

    private boolean keyWasDown = false;
    private boolean removeKeyWasDown = false;
    private boolean grayscaleKeyWasDown = false;
    private boolean ripMenuWasDown, blockChordWasDown, ripWandWasDown, paintPickWasDown, paintRestoreWasDown;
    private final WorldRipController worldRip;
    private final LivePaintController livePaint = new LivePaintController();

    public ClientEventHandler(WorldRipController worldRip) {
        this.worldRip = worldRip;
        ((IReloadableResourceManager) Minecraft.getMinecraft().getResourceManager())
                .registerReloadListener(manager -> livePaint.clear());
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        Minecraft mc = Minecraft.getMinecraft();

        boolean altDown = KeyBindings.modifierDown();
        boolean grayscaleKeyDown = altDown && KeyBindings.down(KeyBindings.toggleGrayscale);

        if (grayscaleKeyDown && !grayscaleKeyWasDown && !(mc.currentScreen instanceof GuiControls)) {
            GrayscaleShaderController.toggle(mc);
        }
        grayscaleKeyWasDown = grayscaleKeyDown;

        GrayscaleShaderController.ensureEnabled(mc);

        livePaint.tick(mc);
        boolean ripMenuDown = KeyBindings.down(KeyBindings.ripMenu);
        boolean blockChordDown = altDown && ripMenuDown;
        boolean ripWandDown = KeyBindings.down(KeyBindings.ripWand);
        boolean paintPickDown = KeyBindings.down(KeyBindings.livePaintPick);
        boolean paintRestoreDown = KeyBindings.down(KeyBindings.livePaintRestore);
        boolean addDown = KeyBindings.down(KeyBindings.addToFavorites);
        boolean removeDown = KeyBindings.down(KeyBindings.removeFromFavorites);
        boolean addPressed = addDown && !keyWasDown;
        boolean removePressed = removeDown && !removeKeyWasDown;
        keyWasDown = addDown;
        removeKeyWasDown = removeDown;

        if (mc.currentScreen == null && mc.theWorld != null && mc.thePlayer != null) {
            if (blockChordDown && !blockChordWasDown) {
                EntityRipController.openMenu(mc, true);
            } else if (altDown && paintPickDown && !paintPickWasDown) {
                livePaint.pick(mc, true);
            } else if (!altDown) {
                if (ripMenuDown && !ripMenuWasDown) {
                    EntityRipController.openMenu(mc, false);
                } else {
                    if (ripWandDown && !ripWandWasDown) worldRip.toggle();
                    if (paintRestoreDown && !paintRestoreWasDown) livePaint.restore();
                    else if (paintPickDown && !paintPickWasDown) livePaint.pick(mc, false);
                }
            }
        }
        boolean pickSlot = paintPickDown && !paintPickWasDown && mc.currentScreen instanceof GuiContainer;
        ripMenuWasDown = ripMenuDown;
        blockChordWasDown = blockChordDown;
        ripWandWasDown = ripWandDown;
        paintPickWasDown = paintPickDown;
        paintRestoreWasDown = paintRestoreDown;

        boolean favorites = mc.currentScreen instanceof GuiContainerCreative && !altDown && (addPressed || removePressed);
        if (!pickSlot && !favorites) return;

        GuiContainer gui = (GuiContainer) mc.currentScreen;
        Slot slot = null;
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
        if (pickSlot && slot != null && slot.getHasStack()) livePaint.pickItem(mc, slot.getStack(), altDown);
        if (!favorites) return;

        if (addPressed) {
            if (slot != null && slot.getHasStack()) {
                FavoritesStorage.addItem(slot.getStack());
            }
        }

        if (removePressed) {
            if (slot != null && slot.getHasStack()) {
                ItemStack stack = slot.getStack();
                if (FavoritesStorage.contains(stack)) {
                    FavoritesStorage.removeItem(stack);
                } else if (!FavoritesStorage.isHidden(stack)) {
                    FavoritesStorage.toggleHidden(stack);
                }
            }
        }

    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            GrayscaleShaderController.renderFinalFrame(
                    Minecraft.getMinecraft(), event.renderTickTime);
        }
    }
}
