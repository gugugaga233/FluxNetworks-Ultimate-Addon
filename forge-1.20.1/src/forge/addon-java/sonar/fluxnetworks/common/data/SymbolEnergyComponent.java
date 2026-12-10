package sonar.fluxnetworks.common.data;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;

public record SymbolEnergyComponent(CompoundTag data) {

    public SymbolEnergyComponent {
        data = data == null ? new CompoundTag() : data.copy();
    }

    public static final Codec<SymbolEnergyComponent> CODEC = CompoundTag.CODEC.xmap(SymbolEnergyComponent::new, SymbolEnergyComponent::data);
    public static SymbolEnergyComponent of(BigNumber container) {
        return new SymbolEnergyComponent(container.toContainerState().toTag());
    }

    @Override
    public CompoundTag data() { return data.copy(); }

    public CompoundTag tag() { return data.copy(); }

    /** Accepts both the current ContainerState wrapper and the former bare BigNumber tag. */
    public ContainerState containerState() {
        if (data.contains("big_number")) return ContainerState.fromTag(data);
        if (data.contains("coefficient")) {
            CompoundTag wrapper = new CompoundTag();
            wrapper.put("big_number", data.copy());
            return ContainerState.fromTag(wrapper);
        }
        return ContainerState.fromTag(data);
    }
}
