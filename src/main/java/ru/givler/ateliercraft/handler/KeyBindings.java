package ru.givler.ateliercraft.handler;

import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import cpw.mods.fml.client.registry.ClientRegistry;

public class KeyBindings {

    public static KeyBinding addToFavorites;
    public static KeyBinding removeFromFavorites;
    public static KeyBinding toggleGrayscale;

    public static void init() {
        addToFavorites = new KeyBinding(
                "key.ateliercraft.add",
                Keyboard.KEY_COMMA,
                "key.categories.ateliercraft"
        );
        removeFromFavorites = new KeyBinding(
                "key.ateliercraft.remove",
                Keyboard.KEY_G,
                "key.categories.ateliercraft"
        );
        toggleGrayscale = new KeyBinding(
                "key.ateliercraft.grayscale",
                Keyboard.KEY_PERIOD,
                "key.categories.ateliercraft"
        );
        ClientRegistry.registerKeyBinding(addToFavorites);
        ClientRegistry.registerKeyBinding(removeFromFavorites);
        ClientRegistry.registerKeyBinding(toggleGrayscale);
    }
}
