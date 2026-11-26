package ru.givler.ateliercraft;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import ru.givler.ateliercraft.editor.client.CreativeGuiInterceptor;
import ru.givler.ateliercraft.editor.client.HiddenCreativeTab;
import ru.givler.ateliercraft.editor.rip.client.UniversalRipOverlay;
import ru.givler.ateliercraft.editor.rip.client.WorldRipController;
import ru.givler.ateliercraft.handler.ClientEventHandler;
import ru.givler.ateliercraft.handler.KeyBindings;
import ru.givler.ateliercraft.tab.FavoritesCreativeTab;

public class ClientProxy extends CommonProxy {

	@Override
	public void preInit(FMLPreInitializationEvent event) {
		super.preInit(event);
		KeyBindings.init();
		FavoritesCreativeTab tab = FavoritesCreativeTab.INSTANCE;
		HiddenCreativeTab.init();
	}

	@Override
	public void init(FMLInitializationEvent event) {
		super.init(event);
		WorldRipController worldRip = new WorldRipController();
		ClientEventHandler clientEvents = new ClientEventHandler(worldRip);
		cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(clientEvents);
		net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new CreativeGuiInterceptor());
		net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new UniversalRipOverlay());
		net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(worldRip);
	}
	
	@Override
	public void postInit(FMLPostInitializationEvent event) {
		super.postInit(event);
	}

}
