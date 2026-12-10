package sonar.fluxnetworks.register;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.common.capability.FluxPlayer;
import sonar.fluxnetworks.common.data.FluxPlayerData;
import sonar.fluxnetworks.common.util.FluxUtils;

/**
 * Forge replacement for NeoForge's attachment registration.
 * Player state is persisted by the existing Forge capability provider.
 */
public final class DataAttachments {
    public static final ResourceLocation PLAYER_DATA_ID = FluxNetworks.location("player_data");

    private DataAttachments() {
    }

    public static FluxPlayerData get(Player player) {
        FluxPlayer capability = FluxUtils.get(player, FluxPlayer.FLUX_PLAYER);
        FluxPlayerData result = new FluxPlayerData();
        if (capability != null) {
            result.setSuperAdmin(capability.isSuperAdmin());
            result.setWirelessMode(capability.getWirelessMode());
            result.setWirelessNetwork(capability.getWirelessNetwork());
        }
        return result;
    }
}
