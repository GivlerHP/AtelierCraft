package ru.givler.ateliercraft.editor.client;

import ru.givler.ateliercraft.editor.config.CreativeItemState;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import java.util.List;

/**
 * A quarantine/trash creative tab containing only stacks hidden by the user.
 * Hidden stacks are filtered out of every other catalogue tab by GuiEditableCreative.
 */
public final class HiddenCreativeTab {
    public static CreativeTabs TAB;

    private HiddenCreativeTab() {}

    public static void init() {
        if (TAB != null) return;

        TAB = new CreativeTabs("ateliercraft_hidden") {
            @Override
            @SideOnly(Side.CLIENT)
            public Item getTabIconItem() {
                // A vanilla empty bucket reads well as a small trash-bin icon and
                // avoids introducing a custom item solely for a creative-tab icon.
                return Items.bucket;
            }

            @Override
            @SideOnly(Side.CLIENT)
            public void displayAllReleventItems(List output) {
                output.addAll(CreativeItemState.getHiddenItems());
            }
        };
    }
}
