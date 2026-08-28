package ru.givler.favorittab;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.Mod.Instance;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import ru.givler.favorittab.tab.FavoritesCreativeTab;

@Mod(modid= FavoritTab.ID, name= FavoritTab.NAME, version= FavoritTab.VERSION)
public class FavoritTab {
	public static final String ID = "favorittab";
	public static final String NAME = "FavoritTab";
	public static final String VERSION = "@VERSION@";
	
	@Instance(ID)
	public static FavoritTab instance;

	@SidedProxy(
			clientSide = "ru.givler.favorittab.ClientProxy",
			serverSide = "ru.givler.favorittab.CommonProxy"
	)
	public static CommonProxy proxy;


	@EventHandler
	public void preInit(FMLPreInitializationEvent event) {
		FavoritesCreativeTab tab = FavoritesCreativeTab.INSTANCE;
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
