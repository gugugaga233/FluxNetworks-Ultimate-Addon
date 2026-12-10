package sonar.fluxnetworks.common.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

public final class DraconicPylonSettings extends SavedData {
    private static final String ENABLED = "enabled";
    private static final Factory<DraconicPylonSettings> FACTORY =
            new Factory<>(DraconicPylonSettings::new, DraconicPylonSettings::load);

    private boolean enabled;

    private static DraconicPylonSettings load(CompoundTag tag, HolderLookup.Provider registries) {
        DraconicPylonSettings settings = new DraconicPylonSettings();
        settings.enabled = tag.getBoolean(ENABLED);
        return settings;
    }

    public static DraconicPylonSettings get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "fluxnetworks_draconic_pylon");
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
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean(ENABLED, enabled);
        return tag;
    }
}
