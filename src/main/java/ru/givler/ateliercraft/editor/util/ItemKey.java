package ru.givler.ateliercraft.editor.util;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.nio.charset.Charset;
import java.security.MessageDigest;

public final class ItemKey {
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private ItemKey() {}

    public static String of(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return "null";

        Object registryName = Item.itemRegistry.getNameForObject(stack.getItem());
        String name = registryName == null ? "unknown" : registryName.toString();
        String nbt = stack.stackTagCompound == null ? "" : stack.stackTagCompound.toString();
        String raw = name + "|" + stack.getItemDamage() + "|" + nbt;
        return sha1(raw);
    }

    public static String hashText(String value) {
        return sha1(value == null ? "" : value);
    }

    private static String sha1(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] bytes = digest.digest(value.getBytes(UTF8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                int v = b & 0xFF;
                if (v < 16) out.append('0');
                out.append(Integer.toHexString(v));
            }
            return out.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
