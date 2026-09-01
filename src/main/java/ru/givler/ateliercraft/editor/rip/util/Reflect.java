package ru.givler.ateliercraft.editor.rip.util;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class Reflect {
    private Reflect() {}

    public static Field field(Class<?> type, String... names) throws NoSuchFieldException {
        Class<?> cursor = type;
        while (cursor != null) {
            for (String name : names) {
                try {
                    Field f = cursor.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {}
            }
            cursor = cursor.getSuperclass();
        }
        throw new NoSuchFieldException(java.util.Arrays.toString(names));
    }

    public static Object get(Object target, String... names) throws Exception {
        return field(target instanceof Class ? (Class<?>) target : target.getClass(), names)
                .get(target instanceof Class ? null : target);
    }

    public static int getInt(Object target, String... names) throws Exception {
        return field(target.getClass(), names).getInt(target);
    }

    public static Method method(Class<?> type, Class<?>[] args, String... names) throws NoSuchMethodException {
        Class<?> cursor = type;
        while (cursor != null) {
            for (String name : names) {
                try {
                    Method m = cursor.getDeclaredMethod(name, args);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException ignored) {}
            }
            cursor = cursor.getSuperclass();
        }
        throw new NoSuchMethodException(java.util.Arrays.toString(names));
    }

    public static Object invoke(Object target, Class<?>[] args, Object[] values, String... names) throws Exception {
        return method(target.getClass(), args, names).invoke(target, values);
    }
}
