package ru.givler.ateliercraft.tab;

import java.util.List;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import ru.givler.ateliercraft.config.FavoritesStorage;
import ru.givler.ateliercraft.editor.client.HiddenCreativeTab;

public class FavoritesCreativeTab extends CreativeTabs {

    public static final FavoritesCreativeTab INSTANCE = new FavoritesCreativeTab();
    private FavoritesCreativeTab() {
        super("ateliercraft_favorites");
    }

    @Override
    public Item getTabIconItem() {
        // Fallback for third-party creative GUIs. AtelierCraft's own GUI draws
        // the custom icon directly without creating or registering an Item.
        return net.minecraft.init.Items.blaze_rod;
    }

    @Override
    public int getTabPage() {
        // Keep both AtelierCraft tabs together if their consecutive indices happen
        // to cross Forge's ten-tabs-per-page boundary.
        return HiddenCreativeTab.TAB == null
                ? super.getTabPage()
                : HiddenCreativeTab.TAB.getTabPage();
    }

    @Override
    public void displayAllReleventItems(List list) {
        list.addAll(FavoritesStorage.getItems());
    }

}
