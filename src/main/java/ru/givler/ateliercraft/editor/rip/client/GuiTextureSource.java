package ru.givler.ateliercraft.editor.rip.client;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import ru.givler.ateliercraft.editor.util.TextureSource;

public final class GuiTextureSource extends GuiScreen {
    private final GuiScreen parent;
    private final TextureSource source;
    private String status;

    public GuiTextureSource(GuiScreen parent, TextureSource source) {
        this.parent = parent;
        this.source = source;
    }

    @Override public void initGui() {
        int left = width / 2 - 100;
        buttonList.add(new GuiButton(1, left, height / 2 + 24, 98, 20,
                I18n.format("ateliercraft.texture_source.open")));
        buttonList.add(new GuiButton(2, left + 102, height / 2 + 24, 98, 20,
                I18n.format("ateliercraft.texture_source.copy_path")));
        buttonList.add(new GuiButton(0, left, height / 2 + 48, 200, 20,
                I18n.format("gui.done")));
    }

    @Override protected void actionPerformed(GuiButton button) {
        if (button.id == 0) { mc.displayGuiScreen(parent); return; }
        try {
            if (button.id == 1) {
                status = I18n.format(source.open()
                        ? "ateliercraft.texture_source.extracted" : "ateliercraft.texture_source.opened");
            } else if (button.id == 2) {
                source.copyPath();
                status = I18n.format("ateliercraft.texture_source.copied");
            }
        } catch (Exception error) {
            status = I18n.format("ateliercraft.texture_source.no_file");
        }
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        int middle = width / 2;
        drawCenteredString(fontRendererObj, I18n.format("ateliercraft.texture_source.title"), middle,
                height / 2 - 74, 0xFFFFFF);
        drawCenteredString(fontRendererObj, source.packName, middle, height / 2 - 57, 0xFFFFAA);
        drawCenteredString(fontRendererObj, fontRendererObj.trimStringToWidth(source.insidePath, width - 20),
                middle, height / 2 - 41, 0xFFFFFF);
        if (source.packFile != null) drawCenteredString(fontRendererObj,
                fontRendererObj.trimStringToWidth(source.packFile.getAbsolutePath(), width - 20),
                middle, height / 2 - 25, 0xAAAAAA);
        if (status != null) drawCenteredString(fontRendererObj, status, middle, height / 2 + 75, 0xAADDFF);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
