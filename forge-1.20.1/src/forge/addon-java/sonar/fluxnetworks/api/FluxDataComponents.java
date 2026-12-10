package sonar.fluxnetworks.api;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/**
 * Forge 1.20.1 storage bridge for the 1.21 data-component names.
 *
 * <p>1.20.1 has no vanilla data-component registry.  The Forge port keeps
 * the same logical values in the established FluxData NBT compound, which is
 * also what the official 1.20.1 Flux Networks jar reads and writes.</p>
 */
public final class FluxDataComponents {
    public static final String FLUX_CONFIG = FluxConstants.TAG_FLUX_CONFIG;
    public static final String FLUX_COLOR = FluxConstants.FLUX_COLOR;
    public static final String STORED_ENERGY = FluxConstants.ENERGY;
    public static final String SYMBOL_ENERGY = "energy_symbol";
    public static final String TEST_ENGINE_AUTHORIZED = "authorized";

    private FluxDataComponents() {
    }

    public static CompoundTag fluxData(ItemStack stack) {
        return stack.getOrCreateTagElement(FluxConstants.TAG_FLUX_DATA);
    }

    public static CompoundTag fluxConfig(ItemStack stack) {
        return stack.getOrCreateTagElement(FluxConstants.TAG_FLUX_CONFIG);
    }
}
