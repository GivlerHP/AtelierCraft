package ru.givler.ateliercraft.editor.rip.debug;

import java.lang.reflect.Method;

/** Reflection-only Forge 1.7.10 renderer discovery, avoiding hard binary coupling. */
public final class ForgeRenderProbe {
    private ForgeRenderProbe() {}

    public static Object getInventoryItemRenderer(Object stack) {
        RipDebug d=RipDebug.current();
        try{
            Class<?> client=Class.forName("net.minecraftforge.client.MinecraftForgeClient");
            Class<?> type=Class.forName("net.minecraftforge.client.IItemRenderer$ItemRenderType");
            Object inventory=Enum.valueOf((Class)type,"INVENTORY");
            Method target=null;
            for(Method m:client.getMethods()) if(m.getName().equals("getItemRenderer")&&m.getParameterTypes().length==2){target=m;break;}
            if(target==null)throw new NoSuchMethodException("MinecraftForgeClient.getItemRenderer");
            Object r=target.invoke(null,stack,inventory);
            if(d!=null){d.kv("forge.itemRenderer",r==null?"<none>":r.getClass().getName());if(r!=null)ClassModelProbe.inspect(r,"IItemRenderer");}
            return r;
        }catch(Throwable e){if(d!=null)d.throwable("ForgeRenderProbe.getInventoryItemRenderer",e);return null;}
    }

    public static Object findBlockHandler(int renderId) {
        RipDebug d=RipDebug.current();
        try{
            Class<?> rr=Class.forName("cpw.mods.fml.client.registry.RenderingRegistry");
            Method instance=rr.getMethod("instance"); Object reg=instance.invoke(null);
            java.lang.reflect.Field[] fs=rr.getDeclaredFields();
            for(java.lang.reflect.Field f:fs){
                try{
                    f.setAccessible(true); Object v=f.get(reg);
                    if(v instanceof java.util.Map){
                        java.util.Map map=(java.util.Map)v;
                        Object h=map.get(Integer.valueOf(renderId));
                        if(h!=null){if(d!=null){d.kv("forge.blockHandler",h.getClass().getName());ClassModelProbe.inspect(h,"ISBRH");}return h;}
                    }
                }catch(Throwable ignored){}
            }
            if(d!=null)d.kv("forge.blockHandler","<not found for renderId="+renderId+">");
        }catch(Throwable e){if(d!=null)d.throwable("ForgeRenderProbe.findBlockHandler",e);}
        return null;
    }
}
