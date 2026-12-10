package sonar.fluxnetworks.common.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** World-persistent switch for the optional Ultimate Point to Draconic pylon route. */
public final class DraconicPylonSettings extends SavedData {
    private static final String DATA_NAME = "fluxnetworks_draconic_pylon";
    private static final String ENABLED = "enabled";

    private boolean enabled;

    public static DraconicPylonSettings get(MinecraftServer server) {
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            throw new IllegalStateException("Overworld is unavailable");
        }
        return overworld.getDataStorage().computeIfAbsent(
                DraconicPylonSettings::load, DraconicPylonSettings::new, DATA_NAME);
    }

    private static DraconicPylonSettings load(CompoundTag tag) {
        DraconicPylonSettings settings = new DraconicPylonSettings();
        settings.enabled = tag.getBoolean(ENABLED);
        return settings;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean(ENABLED, enabled);
        return tag;
    }
}
