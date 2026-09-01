package ru.givler.ateliercraft.editor.rip.capture;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Best-effort reset so vanilla ModelRenderer display lists are rebuilt through our capture Tessellator. */
public final class ModelDisplayListInvalidator {
    private ModelDisplayListInvalidator() {}

    public static void invalidate(Object root) {
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        walk(root, seen, 0);
    }

    private static void walk(Object obj, Set<Object> seen, int depth) {
        if (obj == null || depth > 5 || seen.contains(obj)) return;
        seen.add(obj);
        Class<?> cls = obj.getClass();
        String name = cls.getName();
        if (name.equals("net.minecraft.client.model.ModelRenderer")) {
            setBoolean(obj, false, "compiled", "field_78812_q");
            setInt(obj, 0, "displayList", "field_78811_r");
        }

        if (cls.isArray()) {
            if (!cls.getComponentType().isPrimitive()) {
                int len = Array.getLength(obj);
                for (int i = 0; i < len; i++) walk(Array.get(obj, i), seen, depth + 1);
            }
            return;
        }
        if (obj instanceof Iterable) {
            for (Object child : (Iterable) obj) walk(child, seen, depth + 1);
            return;
        }
        if (name.startsWith("java.") || name.startsWith("javax.")) return;

        Class<?> cursor = cls;
        while (cursor != null && cursor != Object.class) {
            Field[] fields = cursor.getDeclaredFields();
            for (Field f : fields) {
                if ((f.getModifiers() & java.lang.reflect.Modifier.STATIC) != 0) continue;
                Class<?> t = f.getType();
                if (t.isPrimitive() || t == String.class || Number.class.isAssignableFrom(t)) continue;
                try {
                    f.setAccessible(true);
                    walk(f.get(obj), seen, depth + 1);
                } catch (Throwable ignored) {}
            }
            cursor = cursor.getSuperclass();
        }
    }

    private static void setBoolean(Object obj, boolean value, String... names) {
        for (String n : names) {
            try { Field f = obj.getClass().getDeclaredField(n); f.setAccessible(true); f.setBoolean(obj, value); return; }
            catch (Throwable ignored) {}
        }
    }
    private static void setInt(Object obj, int value, String... names) {
        for (String n : names) {
            try { Field f = obj.getClass().getDeclaredField(n); f.setAccessible(true); f.setInt(obj, value); return; }
            catch (Throwable ignored) {}
        }
    }
}
