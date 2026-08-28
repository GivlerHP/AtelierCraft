package ru.givler.favorittab.tab;

import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

public class FavoritesCreativeTab extends CreativeTabs {

    public static final FavoritesCreativeTab INSTANCE = new FavoritesCreativeTab();
    public static List<ItemStack> savedItems = new ArrayList<ItemStack>();

    private FavoritesCreativeTab() {
        super("favoriteItems");
    }

    @Override
    public Item getTabIconItem() {
        return Items.nether_star;
    }

    @Override
    public void displayAllReleventItems(List list) {
        list.addAll(savedItems);
    }

}