package dev.gugugaga233.fluxnetworksultimateaddon;

import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(FluxNetworksUltimateAddon.MOD_ID)
public final class FluxNetworksUltimateAddon {
    public static final String MOD_ID = "fluxnetworks_ultimate_addon";
    private static final Logger LOGGER = LogManager.getLogger("FluxNetworksUltimateAddon");

    public FluxNetworksUltimateAddon() {
        LOGGER.info("Flux Networks Ultimate Addon loaded for Flux Networks 7.2.1.15");
    }
}
