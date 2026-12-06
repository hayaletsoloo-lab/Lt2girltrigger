package com.zen.triggerbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class TriggerbotMod implements ClientModInitializer {
    private static KeyBinding toggleKey;
    private static final Triggerbot BOT = new Triggerbot();

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.triggerbot.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                "category.triggerbot"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                BOT.toggle();
                if (client.player != null) {
                    client.player.sendMessage(
                            Text.literal("§b[Triggerbot] " + (BOT.isEnabled() ? "§aON" : "§cOFF")),
                            true
                    );
                }
            }
            BOT.onEndTick(client);
        });
    }
}
