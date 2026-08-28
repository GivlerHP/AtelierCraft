package ru.givler.favorittab.config;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;

import cpw.mods.fml.common.registry.GameData;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ru.givler.favorittab.tab.FavoritesCreativeTab;

public class FavoritesStorage {

    private static File saveFile;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static void init(File configDir) {
        saveFile = new File(configDir, "favorites.json");
    }

    public static void addItem(ItemStack stack) {
        if (stack == null) return;

        for (ItemStack s : FavoritesCreativeTab.savedItems) {
            if (ItemStack.areItemStacksEqual(s, stack)) return;
        }

        FavoritesCreativeTab.savedItems.add(stack.copy());
        save();
    }

    public static void removeItem(ItemStack stack) {
        if (stack == null) return;

        FavoritesCreativeTab.savedItems.removeIf(s -> ItemStack.areItemStacksEqual(s, stack));
        save();
    }

    public static void save() {
        if (saveFile == null) return;

        JsonArray array = new JsonArray();

        for (ItemStack stack : FavoritesCreativeTab.savedItems) {
            String id = GameData.getItemRegistry().getNameForObject(stack.getItem());
            if (id == null) continue;

            JsonObject obj = new JsonObject();
            obj.addProperty("id", id);
            obj.addProperty("damage", stack.getItemDamage());

            if (stack.hasTagCompound()) {
                obj.addProperty("nbt", stack.getTagCompound().toString());
            }

            array.add(obj);
        }

        try (FileWriter writer = new FileWriter(saveFile)) {
            GSON.toJson(array, writer);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void load() {
        if (saveFile == null || !saveFile.exists()) return;

        try (FileReader reader = new FileReader(saveFile)) {
            JsonArray array = new JsonParser().parse(reader).getAsJsonArray();
            FavoritesCreativeTab.savedItems = new ArrayList<>();

            for (JsonElement el : array) {
                JsonObject obj = el.getAsJsonObject();

                String id = obj.get("id").getAsString();
                int damage = obj.get("damage").getAsInt();

                Item item = (Item) GameData.getItemRegistry().getObject(id);
                if (item == null) continue;

                ItemStack stack = new ItemStack(item, 1, damage);

                if (obj.has("nbt")) {
                    NBTTagCompound nbt = (NBTTagCompound) JsonToNBT.func_150315_a(obj.get("nbt").getAsString());
                    stack.setTagCompound(nbt);
                }

                FavoritesCreativeTab.savedItems.add(stack);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}