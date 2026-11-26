package ru.givler.ateliercraft.editor.rip.client;

import net.minecraft.block.Block;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import ru.givler.ateliercraft.editor.rip.RipEngine;
import ru.givler.ateliercraft.editor.rip.RipResult;
import ru.givler.ateliercraft.editor.rip.export.RipArchive;
import ru.givler.ateliercraft.editor.util.TextureClipboard;
import ru.givler.ateliercraft.editor.util.TextureSource;

import java.io.File;

public final class GuiBlockRipMenu extends GuiScreen {
    private final int x, y, z, side;

    public GuiBlockRipMenu(int x, int y, int z, int side) { this.x=x; this.y=y; this.z=z; this.side=side; }

    @Override public void initGui() {
        int left=width/2-100, top=height/2-62;
        buttonList.add(new GuiButton(1,left,top,200,20,I18n.format("ateliercraft.context.copy_texture")));
        buttonList.add(new GuiButton(4,left,top+24,200,20,I18n.format("ateliercraft.context.find_texture")));
        buttonList.add(new GuiButton(2,left,top+48,200,20,I18n.format("ateliercraft.context.rip")));
        buttonList.add(new GuiButton(3,left,top+72,200,20,I18n.format("ateliercraft.context.open_rips")));
        buttonList.add(new GuiButton(0,left,top+102,200,20,I18n.format("gui.cancel")));
    }

    @Override protected void actionPerformed(GuiButton button) {
        if(button.id==0){mc.displayGuiScreen(null);return;}
        try {
            if(button.id==1){
                String texture=TextureClipboard.copyTexture(focusedTexture());
                RipFeedback.show(I18n.format("ateliercraft.status.texture_copied",texture));
            } else if(button.id==4){
                mc.displayGuiScreen(new GuiTextureSource(this,
                        TextureSource.find(focusedTexture())));
                return;
            } else if(button.id==2){
                RipResult result=RipEngine.ripWorldBlock(mc.theWorld,x,y,z);
                RipFeedback.show(I18n.format("ateliercraft.rip.status.done",result.zipFile.getName(),result.vertices,result.textures));
            } else if(button.id==3){
                RipArchive.openFolder(new File(mc.mcDataDir,"ateliercraft/rips"));
                RipFeedback.show(I18n.format("ateliercraft.rip.status.folder_opened"));
            }
        }catch(Throwable error){
            RipFeedback.show(I18n.format(button.id==1||button.id==4?"ateliercraft.status.texture_failed":"ateliercraft.rip.status.failed"));
            error.printStackTrace();
        }
        mc.displayGuiScreen(null);
    }

    private ItemStack blockStack(){
        Block block=mc.theWorld==null?null:mc.theWorld.getBlock(x,y,z);
        Item item=block==null?null:Item.getItemFromBlock(block);
        return item==null?null:new ItemStack(item,1,mc.theWorld.getBlockMetadata(x,y,z));
    }

    private ResourceLocation focusedTexture() throws Exception {
        Block block=mc.theWorld==null?null:mc.theWorld.getBlock(x,y,z);
        if(block!=null){
            IIcon icon=block.getIcon(mc.theWorld,x,y,z,side);
            if(icon!=null && icon.getIconName()!=null){
                return TextureClipboard.iconTextureLocation(icon.getIconName(),true);
            }
        }
        ItemStack stack=blockStack();
        if(stack==null)throw new IllegalStateException("Block has no texture or item form");
        return TextureClipboard.readTexture(stack).location;
    }

    @Override public void drawScreen(int mouseX,int mouseY,float partialTicks){
        drawDefaultBackground();
        drawCenteredString(fontRendererObj,I18n.format("ateliercraft.block.menu_title"),width/2,height/2-72,0xFFFFFF);
        ItemStack stack=blockStack();
        drawCenteredString(fontRendererObj,stack==null?x+", "+y+", "+z:stack.getDisplayName(),width/2,height/2-60,0xAAAAAA);
        super.drawScreen(mouseX,mouseY,partialTicks);
    }
    @Override public boolean doesGuiPauseGame(){return false;}
}
