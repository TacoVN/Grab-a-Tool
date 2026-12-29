package com.grabatool;

import net.fabricmc.api.ClientModInitializer;

public class GrabAToolClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		GrabAToolConfig.load();
	}
}
