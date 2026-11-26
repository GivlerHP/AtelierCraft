package ru.givler.ateliercraft.editor.rip.client;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import ru.givler.ateliercraft.editor.rip.RipEngine;
import ru.givler.ateliercraft.editor.rip.RipResult;
import ru.givler.ateliercraft.editor.rip.export.RipArchive;
import ru.givler.ateliercraft.editor.util.TextureClipboard;
import ru.givler.ateliercraft.editor.util.TextureSource;

import java.io.File;

public final class GuiEntityRipMenu extends GuiScreen {
    private final Entity entity;

    public GuiEntityRipMenu(Entity entity) { this.entity = entity; }

    @Override
    public void initGui() {
        int x = width / 2 - 100, y = height / 2 - 62;
        buttonList.add(new GuiButton(1, x, y, 200, 20, I18n.format("ateliercraft.context.copy_texture")));
        buttonList.add(new GuiButton(4, x, y + 24, 200, 20, I18n.format("ateliercraft.context.find_texture")));
        buttonList.add(new GuiButton(2, x, y + 48, 200, 20, I18n.format("ateliercraft.context.rip")));
        buttonList.add(new GuiButton(3, x, y + 72, 200, 20, I18n.format("ateliercraft.context.open_rips")));
        buttonList.add(new GuiButton(0, x, y + 102, 200, 20, I18n.format("gui.cancel")));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) { mc.displayGuiScreen(null); return; }
        try {
            if (button.id == 1) {
                String texture = isDroppedItem()
                        ? RipEngine.copyItemTexture(droppedStack())
                        : RipEngine.copyEntityTexture(entity);
                RipFeedback.show(I18n.format("ateliercraft.status.texture_copied", texture));
            } else if (button.id == 4) {
                TextureSource source = TextureSource.find(isDroppedItem()
                        ? TextureClipboard.readTexture(droppedStack()).location
                        : RipEngine.entityTexture(entity));
                mc.displayGuiScreen(new GuiTextureSource(this, source));
                return;
            } else if (button.id == 2) {
                RipResult result = isDroppedItem()
                        ? RipEngine.ripItem(droppedStack(), "dropped_item")
                        : RipEngine.ripEntity(entity);
                RipFeedback.show(I18n.format("ateliercraft.rip.status.done",
                        result.zipFile.getName(), result.vertices, result.textures));
            } else if (button.id == 3) {
                RipArchive.openFolder(new File(mc.mcDataDir, "ateliercraft/rips"));
                RipFeedback.show(I18n.format("ateliercraft.rip.status.folder_opened"));
            }
        } catch (Throwable error) {
            RipFeedback.show(I18n.format(button.id == 1 || button.id == 4
                    ? "ateliercraft.status.texture_failed" : "ateliercraft.rip.status.failed"));
            error.printStackTrace();
        }
        mc.displayGuiScreen(null);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, I18n.format(isDroppedItem()
                ? "ateliercraft.entity.item_menu_title" : "ateliercraft.entity.menu_title"), width / 2, height / 2 - 72, 0xFFFFFF);
        drawCenteredString(fontRendererObj, isDroppedItem() && droppedStack() != null
                ? droppedStack().getDisplayName() : entity.getCommandSenderName(), width / 2, height / 2 - 60, 0xAAAAAA);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private boolean isDroppedItem() { return entity instanceof EntityItem && droppedStack() != null; }
    private ItemStack droppedStack() { return entity instanceof EntityItem ? ((EntityItem) entity).getEntityItem() : null; }

    @Override public boolean doesGuiPauseGame() { return false; }
}
