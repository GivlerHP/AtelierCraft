package ru.givler.ateliercraft.editor.client.gui;

import ru.givler.ateliercraft.tab.FavoritesCreativeTab;
import ru.givler.ateliercraft.editor.client.HiddenCreativeTab;
import ru.givler.ateliercraft.editor.config.CreativeItemState;
import ru.givler.ateliercraft.editor.util.ItemKey;
import ru.givler.ateliercraft.editor.util.TextureClipboard;
import ru.givler.ateliercraft.editor.util.TextureSource;
import ru.givler.ateliercraft.editor.rip.client.GuiTextureSource;
import ru.givler.ateliercraft.editor.rip.RipEngine;
import ru.givler.ateliercraft.editor.rip.RipResult;
import ru.givler.ateliercraft.editor.rip.export.RipArchive;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.resources.I18n;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.input.Mouse;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class GuiEditableCreative extends GuiContainerCreative {
    private static final ResourceLocation FAVORITE_TAB_ICON =
            new ResourceLocation("ateliercraft", "textures/favorites.png");
    private static final int BUTTON_EDIT = 0xCE01;
    private static final int BUTTON_RESET_ORDER = 0xCE02;
    private static final int PRESS_NONE = 0;
    private static final int PRESS_HIDE = 1;
    private static final int PRESS_FAVORITE = 2;
    private static final int DRAG_THRESHOLD_SQ = 9;

    // Static on purpose: reopening creative keeps the mode.
    private static boolean editMode = false;

    private Field itemListField;
    private Field currentScrollField;
    private Method scrollToMethod;

    private GuiButton editButton;
    private GuiButton resetOrderButton;

    private String draggingItemKey;
    private ItemStack pressedStack;
    private int pressedAction = PRESS_NONE;
    private int pressMouseX;
    private int pressMouseY;
    private boolean dragInProgress;

    private ItemStack contextStack;
    private int contextX;
    private int contextY;

    private String statusMessage;
    private long statusUntil;

    private ItemStack ripSelectedStack;

    public GuiEditableCreative(EntityPlayer player) {
        super(player);
    }

    /** Draws the Favorites icon directly, without creating or registering an Item. */
    @Override
    protected void func_147051_a(CreativeTabs tab) {
        if (tab != FavoritesCreativeTab.INSTANCE) {
            super.func_147051_a(tab);
            return;
        }

        boolean selected = tab.getTabIndex() == this.func_147056_g();
        boolean firstRow = tab.isTabInFirstRow();
        int column = tab.getTabColumn();
        int textureX = column * 28;
        int textureY = selected ? 32 : 0;
        int x = this.guiLeft + column * 28;
        int y = this.guiTop;

        if (column == 5) {
            x = this.guiLeft + this.xSize - 28;
        } else if (column > 0) {
            x += column;
        }

        if (firstRow) {
            y -= 28;
        } else {
            textureY += 64;
            y += this.ySize - 4;
        }

        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        this.drawTexturedModalRect(x, y, textureX, textureY, 28, 32);

        x += 6;
        y += 8 + (firstRow ? 1 : -1);
        this.mc.getTextureManager().bindTexture(FAVORITE_TAB_ICON);
        drawFavoriteIcon(x, y);
    }

    private void drawFavoriteIcon(int x, int y) {
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV(x, y + 16, 100.0D, 0.0D, 1.0D);
        tessellator.addVertexWithUV(x + 16, y + 16, 100.0D, 1.0D, 1.0D);
        tessellator.addVertexWithUV(x + 16, y, 100.0D, 1.0D, 0.0D);
        tessellator.addVertexWithUV(x, y, 100.0D, 0.0D, 0.0D);
        tessellator.draw();
    }

    @Override
    public void initGui() {
        super.initGui();

        resetOrderButton = new GuiButton(
                BUTTON_RESET_ORDER,
                this.width - 143,
                this.height - 22,
                70,
                18,
                I18n.format("ateliercraft.button.reset_order")
        );
        this.buttonList.add(resetOrderButton);

        editButton = new GuiButton(
                BUTTON_EDIT,
                this.width - 69,
                this.height - 22,
                65,
                18,
                I18n.format(editMode ? "ateliercraft.button.done" : "ateliercraft.button.edit")
        );
        this.buttonList.add(editButton);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == BUTTON_EDIT) {
            editMode = !editMode;
            clearPointerState();
            closeContextMenu();
            if (editButton != null) {
                editButton.displayString = I18n.format(editMode
                        ? "ateliercraft.button.done"
                        : "ateliercraft.button.edit");
            }
            return;
        }

        if (button.id == BUTTON_RESET_ORDER) {
            String tabKey = getCurrentTabKey();
            if (tabKey != null && isSortableCurrentTab()) {
                CreativeItemState.resetTabOrder(tabKey);
                clearPointerState();
                repopulateCurrentTabPreservingScroll(false);
                showStatus(I18n.format("ateliercraft.status.order_reset"));
            }
            return;
        }

        super.actionPerformed(button);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (resetOrderButton != null) {
            boolean sortable = editMode && isSortableCurrentTab();
            resetOrderButton.visible = sortable;
            String tabKey = sortable ? getCurrentTabKey() : null;
            resetOrderButton.enabled = tabKey != null && CreativeItemState.hasTabOrder(tabKey);
        }

        if (editButton != null) {
            editButton.displayString = I18n.format(editMode
                    ? "ateliercraft.button.done"
                    : "ateliercraft.button.edit");
        }

        boolean changed = applyHiddenFilterIfNeeded();
        changed |= applyCustomOrderIfNeeded();
        if (changed) {
            refreshCreativeGridAtCurrentScroll();
        }

        // Some 1.7.10 GUI paths do not call mouseClickMove reliably. Detect the
        // physical drag here as well so reordering works with vanilla and mouse mods.
        if (editMode && draggingItemKey != null && Mouse.isButtonDown(0)) {
            int dx = mouseX - pressMouseX, dy = mouseY - pressMouseY;
            if (!dragInProgress && dx * dx + dy * dy >= DRAG_THRESHOLD_SQ) {
                dragInProgress = true;
                pressedAction = PRESS_NONE;
            }
        }

        super.drawScreen(mouseX, mouseY, partialTicks);

        if (editMode) {
            drawEditorOverlays(mouseX, mouseY);
            drawRipPanel(mouseX, mouseY);
        }
        drawContextMenu(mouseX, mouseY);
        drawStatusMessage();
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (contextStack != null) {
            if (mouseButton == 0) {
                int action = contextActionAt(mouseX, mouseY);
                if (action == 1) { copyContextTexture(); closeContextMenu(); return; }
                if (action == 2) { ripContextStack(); closeContextMenu(); return; }
                if (action == 3) { openRipFolder(); closeContextMenu(); return; }
                if (action == 4) { showContextTextureSource(); closeContextMenu(); return; }
            }
            closeContextMenu();
        }

        if (editMode && mouseButton == 0 && isRipButton(mouseX, mouseY)) {
            ripSelected();
            return;
        }
        if (editMode && mouseButton == 0 && isRipFolderButton(mouseX, mouseY)) {
            openRipFolder();
            return;
        }
        if (editMode && mouseButton == 0 && isRipPackButton(mouseX, mouseY)) {
            showTextureSource(ripSelectedStack);
            return;
        }

        if (editMode) {
            Slot slot = getCreativeGridSlotAt(mouseX, mouseY);

            if (mouseButton == 1 && slot != null && slot.getHasStack()) {
                contextStack = slot.getStack();
                contextX = Math.max(4, Math.min(mouseX, this.width - 160));
                contextY = Math.max(4, Math.min(mouseY, this.height - 84));
                clearPointerState();
                return;
            }

            if (mouseButton == 0 && slot != null && slot.getHasStack()) {
                ItemStack stack = slot.getStack();
                int x = this.guiLeft + slot.xDisplayPosition;
                int y = this.guiTop + slot.yDisplayPosition;

                pressedStack = stack;
                draggingItemKey = ItemKey.of(stack);
                pressMouseX = mouseX;
                pressMouseY = mouseY;
                dragInProgress = false;
                pressedAction = PRESS_NONE;

                // Actions are deferred until mouse-up. If the user starts moving,
                // the same pixels become a drag handle instead of firing × / ☆.
                if (mouseY >= y && mouseY < y + 8) {
                    if (mouseX >= x && mouseX < x + 8) {
                        pressedAction = PRESS_HIDE;
                    } else if (mouseX >= x + 8 && mouseX < x + 16) {
                        pressedAction = PRESS_FAVORITE;
                    }
                }
                return;
            }

            // Edit mode never gives a creative catalogue item.
            if (mouseButton == 0 && getCreativeGridSlotAt(mouseX, mouseY) != null) {
                return;
            }
        }

        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (editMode && clickedMouseButton == 0 && draggingItemKey != null) {
            int dx = mouseX - pressMouseX;
            int dy = mouseY - pressMouseY;
            if (!dragInProgress && dx * dx + dy * dy >= DRAG_THRESHOLD_SQ) {
                dragInProgress = true;
                pressedAction = PRESS_NONE;
            }
            return;
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int mouseButton) {
        if (editMode && mouseButton == 0 && draggingItemKey != null) {
            int dx = mouseX - pressMouseX, dy = mouseY - pressMouseY;
            if (!dragInProgress && dx * dx + dy * dy >= DRAG_THRESHOLD_SQ) {
                dragInProgress = true;
                pressedAction = PRESS_NONE;
            }
            if (dragInProgress) {
                Slot targetSlot = getCreativeGridSlotAt(mouseX, mouseY);
                ItemStack targetStack = targetSlot != null && targetSlot.getHasStack()
                        ? targetSlot.getStack() : null;
                if (targetSlot != null && isSortableCurrentTab()) moveDraggedItemBefore(targetStack);
            } else if (pressedStack != null) {
                if (pressedAction == PRESS_HIDE) {
                    ScrollAnchor anchor = captureScrollAnchor();
                    CreativeItemState.toggleHidden(pressedStack);
                    removeStackFromCurrentList(pressedStack);
                    restoreScrollAnchor(anchor);
                } else if (pressedAction == PRESS_FAVORITE) {
                    boolean nowFavorite = CreativeItemState.toggleFavorite(pressedStack);
                    if (!nowFavorite && isFavoritesTabSelected()) {
                        ScrollAnchor anchor = captureScrollAnchor();
                        removeStackFromCurrentList(pressedStack);
                        restoreScrollAnchor(anchor);
                    }
                } else {
                    // Plain click in Edit Mode selects the target for the side RIP panel.
                    ripSelectedStack = pressedStack.copy();
                    showStatus(I18n.format("ateliercraft.rip.status.selected"));
                }
            }
            clearPointerState();
            return;
        }

        super.mouseMovedOrUp(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void handleMouseClick(Slot slot, int slotId, int clickedButton, int clickType) {
        if (isCreativeCatalogueSlot(slot) && editMode) {
            return;
        }
        super.handleMouseClick(slot, slotId, clickedButton, clickType);
    }

    private void drawEditorOverlays(int mouseX, int mouseY) {
        if (this.func_147056_g() == CreativeTabs.tabInventory.getTabIndex()) return;

        GL11.glDisable(0x0B50);
        GL11.glDisable(0x0B71);

        int count = Math.min(45, this.inventorySlots.inventorySlots.size());
        for (int i = 0; i < count; i++) {
            Slot slot = (Slot) this.inventorySlots.inventorySlots.get(i);
            if (slot == null || !slot.getHasStack()) continue;

            ItemStack stack = slot.getStack();
            int x = this.guiLeft + slot.xDisplayPosition;
            int y = this.guiTop + slot.yDisplayPosition;

            if (CreativeItemState.isHidden(stack)) {
                drawRect(x, y, x + 16, y + 16, 0x88000000);
            }

            drawRect(x, y, x + 8, y + 8, 0x88000000);
            drawRect(x + 8, y, x + 16, y + 8, 0x88000000);

            this.fontRendererObj.drawString("\u00d7", x + 1, y - 1,
                    CreativeItemState.isHidden(stack) ? 0xFFFF6666 : 0xFFFFFFFF);
            this.fontRendererObj.drawString(CreativeItemState.isFavorite(stack) ? "\u2605" : "\u2606",
                    x + 8, y - 1,
                    CreativeItemState.isFavorite(stack) ? 0xFFFFD85A : 0xFFFFFFFF);

            if (draggingItemKey != null && draggingItemKey.equals(ItemKey.of(stack))) {
                drawOutline(x - 1, y - 1, x + 17, y + 17, 0xFFFFFF55);
            }
        }

        if (dragInProgress && draggingItemKey != null && isSortableCurrentTab()) {
            Slot target = getCreativeGridSlotAt(mouseX, mouseY);
            if (target != null) {
                int x = this.guiLeft + target.xDisplayPosition;
                int y = this.guiTop + target.yDisplayPosition;
                drawOutline(x - 2, y - 2, x + 18, y + 18, 0xFF55FFFF);
            }
        }

        GL11.glEnable(0x0B71);
    }

    private void drawContextMenu(int mouseX, int mouseY) {
        if (contextStack == null) return;
        int w = 156, row = 20, h = row * 4;

        // GuiContainer item icons write to the depth buffer. Drawing later is not
        // enough by itself: on some 1.7.10/OptiFine paths a z=0 rectangle can still
        // end up visually behind a slot/item. Put the popup into its own front layer.
        boolean depth = GL11.glIsEnabled(0x0B71);    // GL_DEPTH_TEST
        boolean lighting = GL11.glIsEnabled(0x0B50); // GL_LIGHTING
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0F, 0.0F, 400.0F);
        GL11.glDisable(0x0B71);
        GL11.glDisable(0x0B50);
        try {
            drawRect(contextX - 1, contextY - 1, contextX + w + 1, contextY + h + 1, 0xFF202020);
            drawRect(contextX, contextY, contextX + w, contextY + h, 0xFF404040);
            int action = contextActionAt(mouseX, mouseY);
            if (action > 0) drawRect(contextX, contextY + (action - 1) * row, contextX + w, contextY + action * row, 0xFF606060);
            this.fontRendererObj.drawString(I18n.format("ateliercraft.context.copy_texture"), contextX + 6, contextY + 6, 0xFFFFFFFF);
            this.fontRendererObj.drawString(I18n.format("ateliercraft.context.rip"), contextX + 6, contextY + 26, 0xFFFFFFFF);
            this.fontRendererObj.drawString(I18n.format("ateliercraft.context.open_rips"), contextX + 6, contextY + 46, 0xFFFFFFFF);
            this.fontRendererObj.drawString(I18n.format("ateliercraft.context.find_texture"), contextX + 6, contextY + 66, 0xFFFFFFFF);
        } finally {
            if (lighting) GL11.glEnable(0x0B50); else GL11.glDisable(0x0B50);
            if (depth) GL11.glEnable(0x0B71); else GL11.glDisable(0x0B71);
            GL11.glPopMatrix();
        }
    }

    private int contextActionAt(int mouseX, int mouseY) {
        if (contextStack == null || mouseX < contextX || mouseX >= contextX + 156 || mouseY < contextY || mouseY >= contextY + 80) return 0;
        if (mouseY < contextY + 20) return 1;
        if (mouseY < contextY + 40) return 2;
        if (mouseY < contextY + 60) return 3;
        return 4;
    }

    private void showContextTextureSource() {
        showTextureSource(contextStack);
    }

    private void showTextureSource(ItemStack stack) {
        if (stack == null) return;
        try {
            TextureSource source = TextureSource.find(TextureClipboard.readTexture(stack).location);
            this.mc.displayGuiScreen(new GuiTextureSource(this, source));
        } catch (Exception error) {
            showStatus(I18n.format("ateliercraft.status.texture_failed"));
            error.printStackTrace();
        }
    }

    private void copyContextTexture() {
        if (contextStack == null) return;
        try {
            String copied = TextureClipboard.copyTexture(contextStack);
            showStatus(I18n.format("ateliercraft.status.texture_copied", copied));
        } catch (Throwable error) {
            showStatus(I18n.format("ateliercraft.status.texture_failed"));
            error.printStackTrace();
        }
    }

    private void ripContextStack() {
        if (contextStack == null) return;
        try {
            RipResult result = RipEngine.ripItem(contextStack.copy(), "creative");
            showStatus(I18n.format("ateliercraft.rip.status.done", result.zipFile.getName(), result.vertices, result.textures));
        } catch (Throwable error) {
            showStatus(I18n.format("ateliercraft.rip.status.failed"));
            error.printStackTrace();
        }
    }

    private void ripSelected() {
        if (ripSelectedStack == null) return;
        try {
            RipResult result = RipEngine.ripItem(ripSelectedStack.copy(), "creative");
            showStatus(I18n.format("ateliercraft.rip.status.done", result.zipFile.getName(), result.vertices, result.textures));
        } catch (Throwable error) {
            showStatus(I18n.format("ateliercraft.rip.status.failed"));
            error.printStackTrace();
        }
    }

    private int ripPanelX() {
        int right = this.guiLeft + this.xSize + 6;
        if (right + 46 <= this.width - 2) return right;
        return Math.max(2, this.guiLeft - 52);
    }

    private int ripPanelY() { return this.guiTop + 18; }

    private boolean isRipButton(int mx, int my) {
        if (ripSelectedStack == null) return false;
        int x = ripPanelX(), y = ripPanelY();
        return mx >= x + 4 && mx < x + 44 && my >= y + 39 && my < y + 55;
    }

    private boolean isRipFolderButton(int mx, int my) {
        int x = ripPanelX(), y = ripPanelY();
        return mx >= x + 4 && mx < x + 44 && my >= y + 58 && my < y + 74;
    }

    private boolean isRipPackButton(int mx, int my) {
        if (ripSelectedStack == null) return false;
        int x = ripPanelX(), y = ripPanelY();
        return mx >= x + 4 && mx < x + 44 && my >= y + 77 && my < y + 93;
    }

    private void drawRipPanel(int mouseX, int mouseY) {
        int x = ripPanelX(), y = ripPanelY();
        drawRect(x, y, x + 48, y + 96, 0xD0202020);
        drawRect(x, y, x + 48, y + 1, 0xFF777777);
        String title = "RIP";
        this.fontRendererObj.drawString(title, x + (48 - this.fontRendererObj.getStringWidth(title)) / 2, y + 3, 0xFFFFFFFF);
        if (ripSelectedStack != null) {
            drawRipIconSafe(ripSelectedStack, x + 16, y + 14);
            int color = isRipButton(mouseX, mouseY) ? 0xFF4D7A80 : 0xFF3A3A3A;
            drawRect(x + 4, y + 39, x + 44, y + 55, color);
            this.fontRendererObj.drawString("RIP", x + 15, y + 43, 0xFFFFFFFF);
        } else {
            this.fontRendererObj.drawString("...", x + 17, y + 20, 0xFFAAAAAA);
        }
        int folderColor = isRipFolderButton(mouseX, mouseY) ? 0xFF665A3A : 0xFF3A3A3A;
        drawRect(x + 4, y + 58, x + 44, y + 74, folderColor);
        String dir = I18n.format("ateliercraft.rip.folder_button");
        this.fontRendererObj.drawString(dir, x + (48 - this.fontRendererObj.getStringWidth(dir)) / 2, y + 62, 0xFFFFFFFF);
        int packColor = ripSelectedStack == null ? 0xFF303030 : isRipPackButton(mouseX, mouseY) ? 0xFF665A3A : 0xFF3A3A3A;
        drawRect(x + 4, y + 77, x + 44, y + 93, packColor);
        String pack = I18n.format("ateliercraft.rip.pack_button");
        this.fontRendererObj.drawString(pack, x + (48 - this.fontRendererObj.getStringWidth(pack)) / 2, y + 81,
                ripSelectedStack == null ? 0xFF888888 : 0xFFFFFFFF);
    }

    private void drawRipIconSafe(ItemStack stack, int x, int y) {
        if (stack == null || stack.getItem() == null) return;
        try {
            IIcon icon = stack.getIconIndex();
            if (icon == null) return;
            Block block = Block.getBlockFromItem(stack.getItem());
            this.mc.getTextureManager().bindTexture(
                    block != null && block != net.minecraft.init.Blocks.air
                            ? TextureMap.locationBlocksTexture
                            : TextureMap.locationItemsTexture);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            if (!blend) GL11.glEnable(GL11.GL_BLEND);
            GL11.glColor4f(1F, 1F, 1F, 1F);
            this.drawTexturedModelRectFromIcon(x, y, icon, 16, 16);
            if (!blend) GL11.glDisable(GL11.GL_BLEND);
        } catch (Throwable ignored) {
            // Preview must never be able to break the creative GUI.
        }
    }

    private void openRipFolder() {
        try {
            File folder = new File(this.mc.mcDataDir, "ateliercraft/rips");
            if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
                throw new java.io.IOException("Could not create RIP folder: " + folder);
            }
            RipArchive.openFolder(folder);
            showStatus(I18n.format("ateliercraft.rip.status.folder_opened"));
        } catch (Throwable error) {
            showStatus(I18n.format("ateliercraft.rip.status.folder_failed"));
            error.printStackTrace();
        }
    }

    private void closeContextMenu() {
        contextStack = null;
    }

    private void showStatus(String text) {
        statusMessage = text;
        statusUntil = System.currentTimeMillis() + 2500L;
    }

    private void drawStatusMessage() {
        if (statusMessage == null) return;
        if (System.currentTimeMillis() > statusUntil) {
            statusMessage = null;
            return;
        }
        int x = (this.width - this.fontRendererObj.getStringWidth(statusMessage)) / 2;
        drawRect(x - 4, 5, x + this.fontRendererObj.getStringWidth(statusMessage) + 4, 18, 0xB0000000);
        this.fontRendererObj.drawString(statusMessage, x, 8, 0xFFFFFFFF);
    }

    private void clearPointerState() {
        draggingItemKey = null;
        pressedStack = null;
        pressedAction = PRESS_NONE;
        dragInProgress = false;
    }

    private void drawOutline(int x1, int y1, int x2, int y2, int color) {
        drawRect(x1, y1, x2, y1 + 1, color);
        drawRect(x1, y2 - 1, x2, y2, color);
        drawRect(x1, y1, x1 + 1, y2, color);
        drawRect(x2 - 1, y1, x2, y2, color);
    }

    private void moveDraggedItemBefore(ItemStack targetStack) {
        if (!isSortableCurrentTab() || draggingItemKey == null) return;

        CreativeTabs tab = getCurrentTab();
        String tabKey = getCurrentTabKey();
        if (tab == null || tabKey == null) return;

        if (targetStack != null && draggingItemKey.equals(ItemKey.of(targetStack))) {
            return;
        }

        List fullTab = new ArrayList();
        tab.displayAllReleventItems(fullTab);
        applyOrderToList(fullTab, CreativeItemState.getTabOrder(tabKey));

        int sourceIndex = findItemIndex(fullTab, draggingItemKey);
        if (sourceIndex < 0) return;

        Object source = fullTab.remove(sourceIndex);
        String targetKey = targetStack == null ? null : ItemKey.of(targetStack);

        int targetIndex = targetKey == null ? -1 : findItemIndex(fullTab, targetKey);
        if (targetIndex < 0) {
            fullTab.add(source);
        } else {
            fullTab.add(targetIndex, source);
        }

        List<String> newOrder = new ArrayList<String>();
        for (Object obj : fullTab) {
            if (obj instanceof ItemStack) {
                newOrder.add(ItemKey.of((ItemStack) obj));
            }
        }
        CreativeItemState.setTabOrder(tabKey, newOrder);

        ScrollAnchor anchor = captureScrollAnchor();
        List current = getCreativeItemList();
        if (current != null && applyOrderToList(current, newOrder)) restoreScrollAnchor(anchor);
    }

    private int findItemIndex(List list, String key) {
        if (list == null || key == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            Object obj = list.get(i);
            if (obj instanceof ItemStack && key.equals(ItemKey.of((ItemStack) obj))) {
                return i;
            }
        }
        return -1;
    }

    private boolean applyCustomOrderIfNeeded() {
        if (!isSortableCurrentTab()) return false;

        String tabKey = getCurrentTabKey();
        if (tabKey == null) return false;

        List<String> order = CreativeItemState.getTabOrder(tabKey);
        if (order.isEmpty()) return false;

        List itemList = getCreativeItemList();
        return itemList != null && applyOrderToList(itemList, order);
    }

    private boolean applyOrderToList(List list, List<String> order) {
        if (list == null || list.size() < 2 || order == null || order.isEmpty()) return false;

        final Map<String, Integer> rank = new HashMap<String, Integer>();
        for (int i = 0; i < order.size(); i++) {
            if (!rank.containsKey(order.get(i))) {
                rank.put(order.get(i), Integer.valueOf(i));
            }
        }

        List before = new ArrayList(list);
        Collections.sort(list, new Comparator() {
            @Override
            public int compare(Object left, Object right) {
                Integer a = left instanceof ItemStack ? rank.get(ItemKey.of((ItemStack) left)) : null;
                Integer b = right instanceof ItemStack ? rank.get(ItemKey.of((ItemStack) right)) : null;

                if (a == null && b == null) return 0;
                if (a == null) return 1;
                if (b == null) return -1;
                return a.intValue() - b.intValue();
            }
        });

        return !before.equals(list);
    }

    private Slot getCreativeGridSlotAt(int mouseX, int mouseY) {
        if (this.func_147056_g() == CreativeTabs.tabInventory.getTabIndex()) return null;

        int count = Math.min(45, this.inventorySlots.inventorySlots.size());
        for (int i = 0; i < count; i++) {
            Slot slot = (Slot) this.inventorySlots.inventorySlots.get(i);
            if (slot == null) continue;

            int x = this.guiLeft + slot.xDisplayPosition;
            int y = this.guiTop + slot.yDisplayPosition;
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
                return slot;
            }
        }
        return null;
    }

    private boolean isCreativeCatalogueSlot(Slot slot) {
        if (slot == null || this.func_147056_g() == CreativeTabs.tabInventory.getTabIndex()) return false;
        int count = Math.min(45, this.inventorySlots.inventorySlots.size());
        for (int i = 0; i < count; i++) {
            if (this.inventorySlots.inventorySlots.get(i) == slot) return true;
        }
        return false;
    }

    private CreativeTabs getCurrentTab() {
        int index = this.func_147056_g();
        CreativeTabs[] tabs = CreativeTabs.creativeTabArray;
        return tabs != null && index >= 0 && index < tabs.length ? tabs[index] : null;
    }

    private String getCurrentTabKey() {
        CreativeTabs tab = getCurrentTab();
        if (tab == null) return null;
        return tab.getClass().getName() + "|" + tab.getTabLabel();
    }

    private boolean isSortableCurrentTab() {
        CreativeTabs tab = getCurrentTab();
        return tab != null
                && tab != CreativeTabs.tabInventory
                && tab != CreativeTabs.tabAllSearch
                && tab != FavoritesCreativeTab.INSTANCE
                && tab != HiddenCreativeTab.TAB;
    }

    private boolean isHiddenTabSelected() {
        return HiddenCreativeTab.TAB != null
                && this.func_147056_g() == HiddenCreativeTab.TAB.getTabIndex();
    }

    private boolean isFavoritesTabSelected() {
        return this.func_147056_g() == FavoritesCreativeTab.INSTANCE.getTabIndex();
    }

    private boolean applyHiddenFilterIfNeeded() {
        if (!CreativeItemState.hasHiddenItems()) return false;
        if (this.func_147056_g() == CreativeTabs.tabInventory.getTabIndex()) return false;
        if (isHiddenTabSelected()) return false;

        List itemList = getCreativeItemList();
        if (itemList == null) return false;

        boolean changed = false;
        Iterator it = itemList.iterator();
        while (it.hasNext()) {
            Object obj = it.next();
            if (obj instanceof ItemStack && CreativeItemState.isHidden((ItemStack) obj)) {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    private void removeStackFromCurrentList(ItemStack stack) {
        if (stack == null) return;
        String key = ItemKey.of(stack);
        List itemList = getCreativeItemList();
        if (itemList == null) return;

        Iterator it = itemList.iterator();
        while (it.hasNext()) {
            Object obj = it.next();
            if (obj instanceof ItemStack && key.equals(ItemKey.of((ItemStack) obj))) {
                it.remove();
            }
        }
    }

    private void repopulateCurrentTabPreservingScroll(boolean applySavedOrder) {
        CreativeTabs tab = getCurrentTab();
        List itemList = getCreativeItemList();
        if (tab == null || itemList == null) return;

        ScrollAnchor anchor = captureScrollAnchor();
        itemList.clear();
        tab.displayAllReleventItems(itemList);
        applyHiddenFilterIfNeeded();
        if (applySavedOrder) applyCustomOrderIfNeeded();
        restoreScrollAnchor(anchor);
    }

    private static final class ScrollAnchor {
        int fallbackRow;
        final List<String> keys = new ArrayList<String>();
        final List<Integer> columns = new ArrayList<Integer>();
    }

    private ScrollAnchor captureScrollAnchor() {
        ScrollAnchor a = new ScrollAnchor();
        List list = getCreativeItemList();
        if (list == null) return a;
        a.fallbackRow = getScrollRow(list.size(), getCurrentScroll());
        int base = a.fallbackRow * 9;
        for (int col = 0; col < 9; col++) {
            int index = base + col;
            if (index >= 0 && index < list.size() && list.get(index) instanceof ItemStack) {
                a.keys.add(ItemKey.of((ItemStack) list.get(index)));
                a.columns.add(Integer.valueOf(col));
            }
        }
        return a;
    }

    private void restoreScrollAnchor(ScrollAnchor a) {
        List list = getCreativeItemList();
        if (list == null) return;
        int row = a == null ? 0 : a.fallbackRow;
        if (a != null) {
            for (int i = 0; i < a.keys.size(); i++) {
                int index = findItemIndex(list, a.keys.get(i));
                if (index >= 0) {
                    int base = Math.max(0, index - a.columns.get(i).intValue());
                    row = base / 9;
                    break;
                }
            }
        }
        setCurrentScroll(scrollForRow(list.size(), row));
        refreshCreativeGridAtCurrentScroll();
    }

    private List getCreativeItemList() {
        try {
            if (itemListField == null) {
                itemListField = ReflectionHelper.findField(
                        this.inventorySlots.getClass(),
                        "itemList",
                        "field_148330_a"
                );
                itemListField.setAccessible(true);
            }
            Object value = itemListField.get(this.inventorySlots);
            return value instanceof List ? (List) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int getCreativeListSize() {
        List list = getCreativeItemList();
        return list == null ? 0 : list.size();
    }

    private float getCurrentScroll() {
        try {
            ensureScrollReflection();
            return currentScrollField.getFloat(this);
        } catch (Throwable ignored) {
            return 0.0F;
        }
    }

    private void setCurrentScroll(float value) {
        try {
            ensureScrollReflection();
            currentScrollField.setFloat(this, value);
        } catch (Throwable ignored) {
        }
    }

    private void ensureScrollReflection() throws Exception {
        if (currentScrollField == null) {
            currentScrollField = ReflectionHelper.findField(
                    GuiContainerCreative.class,
                    "currentScroll",
                    "field_147067_x"
            );
            currentScrollField.setAccessible(true);
        }

        if (scrollToMethod == null) {
            Class cls = this.inventorySlots.getClass();
            try {
                scrollToMethod = cls.getDeclaredMethod("scrollTo", Float.TYPE);
            } catch (NoSuchMethodException ignored) {
                scrollToMethod = cls.getDeclaredMethod("func_148329_a", Float.TYPE);
            }
            scrollToMethod.setAccessible(true);
        }
    }

    private int getScrollRow(int listSize, float scroll) {
        int maxRows = Math.max(0, (listSize + 8) / 9 - 5);
        if (maxRows <= 0) return 0;
        int row = (int) (scroll * maxRows + 0.5F);
        if (row < 0) row = 0;
        if (row > maxRows) row = maxRows;
        return row;
    }

    private float scrollForRow(int listSize, int row) {
        int maxRows = Math.max(0, (listSize + 8) / 9 - 5);
        if (maxRows <= 0) return 0.0F;
        if (row > maxRows) row = maxRows;
        if (row < 0) row = 0;
        return (float) row / (float) maxRows;
    }

    private void refreshCreativeGridPreservingRow(int oldListSize) {
        List itemList = getCreativeItemList();
        if (itemList == null) return;
        int row = getScrollRow(oldListSize, getCurrentScroll());
        float newScroll = scrollForRow(itemList.size(), row);
        setCurrentScroll(newScroll);
        refreshCreativeGridAtCurrentScroll();
    }

    private void refreshCreativeGridAtCurrentScroll() {
        try {
            ensureScrollReflection();
            float currentScroll = currentScrollField.getFloat(this);
            scrollToMethod.invoke(this.inventorySlots, Float.valueOf(currentScroll));
            return;
        } catch (Throwable ignored) {
            // Last-resort fallback for an unusual ContainerCreative replacement.
        }

        List itemList = getCreativeItemList();
        if (itemList != null) {
            refreshVisibleCreativeGrid(itemList);
        }
    }

    private void refreshVisibleCreativeGrid(List itemList) {
        int count = Math.min(45, this.inventorySlots.inventorySlots.size());
        for (int i = 0; i < count; i++) {
            Slot slot = (Slot) this.inventorySlots.inventorySlots.get(i);
            ItemStack stack = i < itemList.size() && itemList.get(i) instanceof ItemStack
                    ? (ItemStack) itemList.get(i)
                    : null;
            slot.putStack(stack);
        }
    }
}
