package com.zoo.commandblockinspector.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.zoo.commandblockinspector.client.config.screen.ConfigScreen;

/**
 * Adds the config button in Mod Menu. This class is only loaded when Mod Menu is installed, because
 * it is declared as the {@code modmenu} entrypoint in fabric.mod.json.
 */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> new ConfigScreen(parent);
	}
}
