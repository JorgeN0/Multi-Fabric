package io.github.jorgen0.multifabric.fabric;

import net.fabricmc.api.DedicatedServerModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MultiFabricMod implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("multifabric");

    @Override
    public void onInitializeServer() {
        LOGGER.info("MultiFabric loaded");
    }
}
