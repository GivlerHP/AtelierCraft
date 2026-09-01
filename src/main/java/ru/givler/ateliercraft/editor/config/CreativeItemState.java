package ru.givler.ateliercraft.editor.config;

import net.minecraft.item.ItemStack;
import ru.givler.ateliercraft.config.FavoritesStorage;
import ru.givler.ateliercraft.editor.util.ItemKey;
import java.io.File;
import java.util.List;
import java.util.Collections;

/** Compatibility facade; all state is persisted by ateliercraft.json. */
public final class CreativeItemState {
    private CreativeItemState() {}
    public static void init(File dir) { FavoritesStorage.init(dir); }
    public static boolean hasHiddenItems() { return FavoritesStorage.hasHiddenItems(); }
    public static boolean isHidden(ItemStack stack) { return FavoritesStorage.isHidden(stack); }
    public static List<ItemStack> getHiddenItems() { return FavoritesStorage.getHiddenItems(); }
    public static boolean isFavorite(ItemStack stack) { return FavoritesStorage.contains(stack); }
    public static boolean toggleHidden(ItemStack stack) { return FavoritesStorage.toggleHidden(stack); }
    public static boolean toggleFavorite(ItemStack stack) { return FavoritesStorage.toggle(stack); }
    public static List<String> getTabOrder(String key) { return FavoritesStorage.getTabOrder(orderKey(key)); }
    public static boolean hasTabOrder(String key) { return !getTabOrder(key).isEmpty(); }
    public static void setTabOrder(String key, List<String> order) { FavoritesStorage.setTabOrder(orderKey(key), order); }
    public static void resetTabOrder(String key) { FavoritesStorage.setTabOrder(orderKey(key), Collections.<String>emptyList()); }
    public static void save() { FavoritesStorage.save(); }
    private static String orderKey(String key) { return key == null ? null : ItemKey.hashText(key); }
}
