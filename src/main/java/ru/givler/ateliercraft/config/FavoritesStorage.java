package ru.givler.ateliercraft.config;

import com.google.gson.*;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.registry.GameData;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTTagCompound;
import org.apache.logging.log4j.Level;

import java.io.*;
import java.util.*;

/** Single persistent store for all AtelierCraft creative-inventory data. */
public final class FavoritesStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<ItemStack> ITEMS = new ArrayList<ItemStack>();
    private static final List<ItemStack> HIDDEN = new ArrayList<ItemStack>();
    private static final Map<String, List<String>> TAB_ORDER = new LinkedHashMap<String, List<String>>();
    private static File saveFile;

    private FavoritesStorage() {}

    public static void init(File configDir) {
        saveFile = new File(configDir, "ateliercraft.json");
        if (saveFile.isFile()) loadUnified(saveFile);
        else save();
    }

    public static void addItem(ItemStack stack) {
        if (stack != null && !contains(stack)) { ITEMS.add(stack.copy()); save(); }
    }
    public static void removeItem(ItemStack stack) {
        boolean changed = false;
        if (stack != null) for (Iterator<ItemStack> it = ITEMS.iterator(); it.hasNext();)
            if (ItemStack.areItemStacksEqual(it.next(), stack)) { it.remove(); changed = true; }
        if (changed) save();
    }
    public static boolean contains(ItemStack stack) {
        if (stack != null) for (ItemStack saved : ITEMS) if (ItemStack.areItemStacksEqual(saved, stack)) return true;
        return false;
    }
    public static boolean toggle(ItemStack stack) {
        if (contains(stack)) { removeItem(stack); return false; }
        addItem(stack); return true;
    }
    public static List<ItemStack> getItems() {
        List<ItemStack> copy = new ArrayList<ItemStack>();
        for (ItemStack stack : ITEMS) copy.add(stack.copy());
        return Collections.unmodifiableList(copy);
    }
    public static boolean hasHiddenItems() { return !HIDDEN.isEmpty(); }
    public static boolean isHidden(ItemStack stack) { return contains(HIDDEN, stack); }
    public static boolean toggleHidden(ItemStack stack) {
        if (stack == null) return false;
        for (Iterator<ItemStack> it = HIDDEN.iterator(); it.hasNext();) {
            if (ItemStack.areItemStacksEqual(it.next(), stack)) {
                it.remove(); save(); return false;
            }
        }
        HIDDEN.add(stack.copy()); save(); return true;
    }
    public static List<ItemStack> getHiddenItems() {
        List<ItemStack> copy = new ArrayList<ItemStack>();
        for (ItemStack stack : HIDDEN) copy.add(stack.copy());
        return Collections.unmodifiableList(copy);
    }
    public static List<String> getTabOrder(String key) {
        List<String> order = TAB_ORDER.get(key);
        return order == null ? new ArrayList<String>() : new ArrayList<String>(order);
    }
    public static void setTabOrder(String key, List<String> order) {
        if (key == null || order == null) return;
        if (order.isEmpty()) TAB_ORDER.remove(key); else TAB_ORDER.put(key, new ArrayList<String>(order));
        save();
    }

    public static void save() {
        if (saveFile == null) return;
        JsonObject root = new JsonObject(); root.addProperty("version", 1);
        root.add("favorites", writeItems(ITEMS));
        root.add("hidden", writeItems(HIDDEN));
        JsonObject orders = new JsonObject();
        for (Map.Entry<String,List<String>> entry : TAB_ORDER.entrySet()) {
            JsonArray array = new JsonArray(); for (String key : entry.getValue()) array.add(new JsonPrimitive(key));
            orders.add(entry.getKey(), array);
        }
        root.add("tabOrder", orders);
        try (Writer writer = new FileWriter(saveFile)) { GSON.toJson(root, writer); }
        catch (Exception e) { FMLLog.log("AtelierCraft", Level.ERROR, e, "Could not save ateliercraft.json"); }
    }

    private static JsonArray writeItems(List<ItemStack> stacks) {
        JsonArray result = new JsonArray();
        for (ItemStack stack : stacks) {
            String id = GameData.getItemRegistry().getNameForObject(stack.getItem()); if (id == null) continue;
            JsonObject item = new JsonObject(); item.addProperty("id", id); item.addProperty("damage", stack.getItemDamage());
            if (stack.hasTagCompound()) item.addProperty("nbt", stack.getTagCompound().toString());
            result.add(item);
        }
        return result;
    }

    private static void loadUnified(File file) {
        try (Reader reader = new FileReader(file)) {
            JsonObject root = new JsonParser().parse(reader).getAsJsonObject();
            readItems(array(root, "favorites"), ITEMS);
            readItems(array(root, "hidden"), HIDDEN);
            if (root.has("tabOrder")) for (Map.Entry<String,JsonElement> entry : root.getAsJsonObject("tabOrder").entrySet()) {
                List<String> values = new ArrayList<String>(); for (JsonElement e : entry.getValue().getAsJsonArray()) values.add(e.getAsString());
                TAB_ORDER.put(entry.getKey(), values);
            }
        } catch (Exception e) { FMLLog.log("AtelierCraft", Level.ERROR, e, "Could not load ateliercraft.json"); }
    }
    private static void readItems(JsonArray array, List<ItemStack> destination) throws Exception {
        for (JsonElement e : array) {
            JsonObject object = e.getAsJsonObject(); Item item = (Item) GameData.getItemRegistry().getObject(object.get("id").getAsString());
            if (item == null) continue; ItemStack stack = new ItemStack(item, 1, object.has("damage") ? object.get("damage").getAsInt() : 0);
            if (object.has("nbt")) stack.setTagCompound((NBTTagCompound) JsonToNBT.func_150315_a(object.get("nbt").getAsString()));
            if (!contains(destination, stack)) destination.add(stack);
        }
    }
    private static boolean contains(List<ItemStack> stacks, ItemStack target) {
        if (target != null) for (ItemStack stack : stacks) if (ItemStack.areItemStacksEqual(stack, target)) return true;
        return false;
    }
    private static JsonArray array(JsonObject root, String key) {
        return root.has(key) && root.get(key).isJsonArray() ? root.getAsJsonArray(key) : new JsonArray();
    }
}
