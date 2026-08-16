package dev.yhh.fluxnetworksultimateaddon;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(FluxNetworksUltimateAddon.MOD_ID)
public final class FluxNetworksUltimateAddon {
    public static final String MOD_ID = "fluxnetworks_ultimate_addon";
    public static final Logger LOGGER = LogUtils.getLogger();

    public FluxNetworksUltimateAddon() {
        LOGGER.info("Flux Networks Ultimate Addon loaded for Flux Networks 8.0.0");
    }
}
