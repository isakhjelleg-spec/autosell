package autosell;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.lwjgl.glfw.GLFW;

public class AutoSell implements ClientModInitializer {
	// Settings you can change (20 ticks = 1 second)
	private static final boolean KEEP_HOTBAR = false; // true = do not sell the hotbar
	private static final int CLICK_DELAY = 2;         // ticks between each item moved
	private static final int OPEN_WAIT = 10;          // ticks to wait after the menu opens
	private static final int TIMEOUT = 100;           // give up if /sell opens nothing
	private static final int REPEAT_DELAY = 40;       // ticks to wait between each /sell

	private enum State { IDLE, WAITING, SELLING }

	private State state = State.IDLE;
	private boolean running = false;
	private int failures = 0;
	private int timer = 0;
	private int cooldown = 0;
	private int nextSlot = 0;
	private int menuId = -1;

	@Override
	public void onInitializeClient() {
		KeyMapping sellKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.autosell.sell", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, KeyMapping.Category.MISC));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null || client.gameMode == null) {
				state = State.IDLE;
				running = false;
				return;
			}
			while (sellKey.consumeClick()) toggle(client);
			tick(client);
		});

		// Normal key presses are ignored while a menu is open, so also listen there
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
				ScreenKeyboardEvents.afterKeyPress(screen).register((current, event) -> {
					if (running && sellKey.matches(event)) toggle(client);
				}));
	}

	private void toggle(Minecraft client) {
		running = !running;
		failures = 0;
		cooldown = 0;
		say(client, "AutoSell: " + (running ? "ON" : "OFF"));
		if (!running && state != State.IDLE) {
			if (state == State.SELLING) client.player.closeContainer();
			state = State.IDLE;
		}
	}

	private boolean hasItems(Minecraft client) {
		for (int i = KEEP_HOTBAR ? 9 : 0; i < 36; i++) {
			if (!client.player.getInventory().getItem(i).isEmpty()) return true;
		}
		return false;
	}

	private void tick(Minecraft client) {
		if (cooldown > 0) cooldown--;

		if (state == State.IDLE) {
			if (running && cooldown == 0 && client.screen == null && hasItems(client)) {
				client.player.connection.sendCommand("sell");
				state = State.WAITING;
				timer = 0;
			}
			return;
		}

		AbstractContainerMenu menu = client.player.containerMenu;

		if (state == State.WAITING) {
			if (menu != client.player.inventoryMenu) {
				state = State.SELLING;
				failures = 0;
				menuId = menu.containerId;
				nextSlot = 0;
				timer = OPEN_WAIT;
			} else if (++timer > TIMEOUT) {
				state = State.IDLE;
				cooldown = REPEAT_DELAY;
				if (++failures >= 3) {
					running = false;
					say(client, "AutoSell stopped: /sell did not open a menu");
				}
			}
			return;
		}

		// SELLING: stop if the menu was closed or swapped
		if (menu == client.player.inventoryMenu || menu.containerId != menuId) {
			state = State.IDLE;
			cooldown = REPEAT_DELAY;
			return;
		}
		if (timer-- > 0) return;

		while (nextSlot < menu.slots.size()) {
			Slot slot = menu.slots.get(nextSlot++);
			if (slot.container != client.player.getInventory() || !slot.hasItem()) continue;
			int index = slot.getContainerSlot(); // 0-8 hotbar, 9-35 main inventory
			if (index > 35 || (KEEP_HOTBAR && index < 9)) continue;
			client.gameMode.handleInventoryMouseClick(menuId, slot.index, 0, ClickType.QUICK_MOVE, client.player);
			timer = CLICK_DELAY;
			return;
		}

		client.player.closeContainer();
		state = State.IDLE;
		cooldown = REPEAT_DELAY;
	}

	private static void say(Minecraft client, String text) {
		client.player.displayClientMessage(Component.literal(text), true);
	}
}
