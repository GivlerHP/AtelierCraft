package ru.givler.ateliercraft.editor.rip.capture;

import net.minecraft.client.renderer.Tessellator;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Java-8 compatible temporary replacement of Tessellator.instance. */
public final class TessellatorSwap implements AutoCloseable {
    private final Object unsafe;
    private final Method putObjectVolatile;
    private final Object base;
    private final long offset;
    private final Tessellator original;

    private TessellatorSwap(Object unsafe, Method putObjectVolatile, Object base, long offset, Tessellator original) {
        this.unsafe = unsafe;
        this.putObjectVolatile = putObjectVolatile;
        this.base = base;
        this.offset = offset;
        this.original = original;
    }

    public static TessellatorSwap install(Tessellator replacement) throws Exception {
        Field field;
        try { field = Tessellator.class.getDeclaredField("instance"); }
        catch (NoSuchFieldException ignored) { field = Tessellator.class.getDeclaredField("field_78398_a"); }
        field.setAccessible(true);
        Tessellator original = (Tessellator) field.get(null);

        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        Method staticFieldBase = unsafeClass.getMethod("staticFieldBase", Field.class);
        Method staticFieldOffset = unsafeClass.getMethod("staticFieldOffset", Field.class);
        Method putObjectVolatile = unsafeClass.getMethod("putObjectVolatile", Object.class, Long.TYPE, Object.class);
        Object base = staticFieldBase.invoke(unsafe, field);
        long offset = ((Number) staticFieldOffset.invoke(unsafe, field)).longValue();
        putObjectVolatile.invoke(unsafe, base, Long.valueOf(offset), replacement);
        return new TessellatorSwap(unsafe, putObjectVolatile, base, offset, original);
    }

    @Override
    public void close() {
        try {
            putObjectVolatile.invoke(unsafe, base, Long.valueOf(offset), original);
        } catch (Throwable ignored) {
        }
    }
}
