package ru.givler.ateliercraft.editor.core;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;

import java.util.Map;

/**
 * Loads before normal mods and installs the Deep Render Hook transformer.
 * The normal @Mod lives in the same jar (FMLCorePluginContainsFMLMod=true).
 */
@IFMLLoadingPlugin.Name("AtelierCraftDeepHook")
@IFMLLoadingPlugin.MCVersion("1.7.10")
@IFMLLoadingPlugin.TransformerExclusions({"ru.givler.ateliercraft.editor.core."})
public final class AtelierCraftLoadingPlugin implements IFMLLoadingPlugin {
    @Override
    public String[] getASMTransformerClass() {
        return new String[] { "ru.givler.ateliercraft.editor.core.DeepRenderTransformer" };
    }

    @Override public String getModContainerClass() { return null; }
    @Override public String getSetupClass() { return null; }
    @Override public void injectData(Map<String, Object> data) { }
    @Override public String getAccessTransformerClass() { return null; }
}
