package autosell;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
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
	private static final int AUTO_COOLDOWN = 200;     // ticks between automatic sells

	private enum State { IDLE, WAITING, SELLING }

	private State state = State.IDLE;
	private boolean auto = false;
	private int timer = 0;
	private int cooldown = 0;
	private int nextSlot = 0;
	private int menuId = -1;

	@Override
	public void onInitializeClient() {
		KeyMapping sellKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.autosell.sell", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, KeyMapping.Category.MISC));
		KeyMapping autoKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.autosell.auto", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, KeyMapping.Category.MISC));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null || client.gameMode == null) {
				state = State.IDLE;
				auto = false;
				return;
			}
			while (autoKey.consumeClick()) {
				auto = !auto;
				say(client, "AutoSell auto mode: " + (auto ? "ON" : "OFF"));
			}
			boolean pressed = false;
			while (sellKey.consumeClick()) pressed = true;
			tick(client, pressed);
		});
	}

	private void tick(Minecraft client, boolean pressed) {
		if (cooldown > 0) cooldown--;

		if (state == State.IDLE) {
			boolean full = auto && cooldown == 0 && client.player.getInventory().getFreeSlot() == -1;
			if ((pressed || full) && client.screen == null) {
				client.player.connection.sendCommand("sell");
				state = State.WAITING;
				timer = 0;
				cooldown = AUTO_COOLDOWN;
			}
			return;
		}

		AbstractContainerMenu menu = client.player.containerMenu;

		if (state == State.WAITING) {
			if (menu != client.player.inventoryMenu) {
				state = State.SELLING;
				menuId = menu.containerId;
				nextSlot = 0;
				timer = OPEN_WAIT;
			} else if (++timer > TIMEOUT) {
				state = State.IDLE;
				say(client, "AutoSell: /sell did not open a menu");
			}
			return;
		}

		// SELLING: stop if the menu was closed or swapped
		if (menu == client.player.inventoryMenu || menu.containerId != menuId) {
			state = State.IDLE;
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
	}

	private static void say(Minecraft client, String text) {
		client.player.displayClientMessage(Component.literal(text), true);
	}
}
