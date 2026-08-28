package ru.givler.favorittab;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.common.MinecraftForge;
import ru.givler.favorittab.config.FavoritesStorage;
import ru.givler.favorittab.handler.ClientEventHandler;
import ru.givler.favorittab.handler.KeyBindings;
import ru.givler.favorittab.tab.FavoritesCreativeTab;

public class ClientProxy extends CommonProxy {

	@Override
	public void preInit(FMLPreInitializationEvent event) {
		super.preInit(event);
		FavoritesStorage.init(event.getModConfigurationDirectory());
		KeyBindings.init();

		FavoritesStorage.load();
	}

	@Override
	public void init(FMLInitializationEvent event) {
		super.init(event);
		cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(new ClientEventHandler());
	}
	
	@Override
	public void postInit(FMLPostInitializationEvent event) {
		super.postInit(event);
	}

}