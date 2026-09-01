package ru.givler.ateliercraft;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.Mod.Instance;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import ru.givler.ateliercraft.editor.config.CreativeItemState;

@Mod(modid = AtelierCraft.ID, name = AtelierCraft.NAME, version = AtelierCraft.VERSION,
		acceptableRemoteVersions = "*")
public class AtelierCraft {
	public static final String ID = "ateliercraft";
	public static final String NAME = "AtelierCraft";
	public static final String VERSION = "@VERSION@";
	
	@Instance(ID)
	public static AtelierCraft instance;

	@SidedProxy(
			clientSide = "ru.givler.ateliercraft.ClientProxy",
			serverSide = "ru.givler.ateliercraft.CommonProxy"
	)
	public static CommonProxy proxy;


	@EventHandler
	public void preInit(FMLPreInitializationEvent event) {
		CreativeItemState.init(event.getModConfigurationDirectory());
		proxy.preInit(event);
	}
	
	@EventHandler
	public void init(FMLInitializationEvent event){
		proxy.init(event);
	}
	
	@EventHandler
	public void postInit(FMLPostInitializationEvent event) {
		proxy.postInit(event);
	}
}
