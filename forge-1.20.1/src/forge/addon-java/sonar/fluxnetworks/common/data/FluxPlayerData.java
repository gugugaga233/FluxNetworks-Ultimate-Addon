package sonar.fluxnetworks.common.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.INBTSerializable;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.common.capability.FluxPlayer;
import sonar.fluxnetworks.common.util.FluxUtils;

import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;

import static sonar.fluxnetworks.api.FluxConstants.INVALID_NETWORK_ID;

@ParametersAreNonnullByDefault
public class FluxPlayerData implements INBTSerializable<CompoundTag> {

    private boolean superAdmin = false;
    private int wirelessMode = 0;
    private int wirelessNetwork = INVALID_NETWORK_ID;

    public boolean isSuperAdmin() {
        return superAdmin;
    }

    public boolean setSuperAdmin(boolean superAdmin) {
        if (this.superAdmin != superAdmin) {
            this.superAdmin = superAdmin;
            return true;
        }
        return false;
    }

    public int getWirelessMode() {
        return this.wirelessMode;
    }

    public void setWirelessMode(int wirelessMode) {
        this.wirelessMode = wirelessMode;
    }

    public int getWirelessNetwork() {
        return this.wirelessNetwork;
    }

    public void setWirelessNetwork(int wirelessNetwork) {
        this.wirelessNetwork = wirelessNetwork;
    }

    public void copy(FluxPlayerData other) {
        superAdmin = other.superAdmin;
        wirelessMode = other.wirelessMode;
        wirelessNetwork = other.wirelessNetwork;
    }

    // Utils (Server-side only)
    public static boolean canActivateSuperAdmin(ServerPlayer player) {
        return FluxConfig.enableSuperAdmin && player.hasPermissions(FluxConfig.superAdminRequiredPermission);
    }

    public static boolean isPlayerSuperAdmin(@Nonnull ServerPlayer player) {
        if (FluxConfig.enableSuperAdmin) {
            FluxPlayer data = FluxUtils.get(player, FluxPlayer.FLUX_PLAYER);
            return data != null && data.isSuperAdmin();
        }
        return false;
    }

    @Nonnull
    @Override
    public CompoundTag serializeNBT() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(FluxPlayer.SUPER_ADMIN_KEY, superAdmin);
        tag.putInt("wirelessMode", wirelessMode);
        tag.putInt("wirelessNetwork", wirelessNetwork);
        return tag;
    }

    @Override
    public void deserializeNBT(CompoundTag nbt) {
        superAdmin = nbt.getBoolean(FluxPlayer.SUPER_ADMIN_KEY);
        wirelessMode = nbt.getInt("wirelessMode");
        wirelessNetwork = nbt.getInt("wirelessNetwork");
    }
}
