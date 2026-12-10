package sonar.fluxnetworks.common.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.common.util.CodecsExtras;

import javax.annotation.Nonnull;
import java.util.Optional;

public record FluxDeviceConfigComponent(int networkId, Optional<String> customName, Optional<Integer> priority, Optional<Boolean> surgeMode, Optional<Long> limit, Optional<Boolean> disableLimit) {
    public static final FluxDeviceConfigComponent EMPTY = new FluxDeviceConfigComponent(FluxConstants.INVALID_NETWORK_ID, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    public static final Codec<FluxDeviceConfigComponent> CODEC = RecordCodecBuilder.create(
            instance -> instance.group(
                    CodecsExtras.NETWORK_ID.fieldOf(FluxConstants.NETWORK_ID).forGetter(FluxDeviceConfigComponent::networkId),
                    Codec.STRING.optionalFieldOf(FluxConstants.CUSTOM_NAME).forGetter(FluxDeviceConfigComponent::customName),
                    Codec.INT.optionalFieldOf(FluxConstants.PRIORITY).forGetter(FluxDeviceConfigComponent::priority),
                    Codec.BOOL.optionalFieldOf(FluxConstants.SURGE_MODE).forGetter(FluxDeviceConfigComponent::surgeMode),
                    CodecsExtras.NON_NEGATIVE_LONG.optionalFieldOf(FluxConstants.LIMIT).forGetter(FluxDeviceConfigComponent::limit),
                    Codec.BOOL.optionalFieldOf(FluxConstants.DISABLE_LIMIT).forGetter(FluxDeviceConfigComponent::disableLimit)
            )
            .apply(instance, FluxDeviceConfigComponent::new)
    );

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt(FluxConstants.NETWORK_ID, networkId);
        customName.ifPresent(value -> tag.putString(FluxConstants.CUSTOM_NAME, value));
        priority.ifPresent(value -> tag.putInt(FluxConstants.PRIORITY, value));
        surgeMode.ifPresent(value -> tag.putBoolean(FluxConstants.SURGE_MODE, value));
        limit.ifPresent(value -> tag.putLong(FluxConstants.LIMIT, value));
        disableLimit.ifPresent(value -> tag.putBoolean(FluxConstants.DISABLE_LIMIT, value));
        return tag;
    }

    public static FluxDeviceConfigComponent fromTag(CompoundTag tag) {
        return new FluxDeviceConfigComponent(
                tag.contains(FluxConstants.NETWORK_ID) ? tag.getInt(FluxConstants.NETWORK_ID) : FluxConstants.INVALID_NETWORK_ID,
                tag.contains(FluxConstants.CUSTOM_NAME) ? Optional.of(tag.getString(FluxConstants.CUSTOM_NAME)) : Optional.empty(),
                tag.contains(FluxConstants.PRIORITY) ? Optional.of(tag.getInt(FluxConstants.PRIORITY)) : Optional.empty(),
                tag.contains(FluxConstants.SURGE_MODE) ? Optional.of(tag.getBoolean(FluxConstants.SURGE_MODE)) : Optional.empty(),
                tag.contains(FluxConstants.LIMIT) ? Optional.of(Math.max(0L, tag.getLong(FluxConstants.LIMIT))) : Optional.empty(),
                tag.contains(FluxConstants.DISABLE_LIMIT) ? Optional.of(tag.getBoolean(FluxConstants.DISABLE_LIMIT)) : Optional.empty());
    }

    /** Forge network equivalent of the former StreamCodec. */
    public void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(networkId);
        buffer.writeBoolean(customName.isPresent());
        customName.ifPresent(buffer::writeUtf);
        buffer.writeBoolean(priority.isPresent());
        priority.ifPresent(buffer::writeVarInt);
        buffer.writeBoolean(surgeMode.isPresent());
        surgeMode.ifPresent(buffer::writeBoolean);
        buffer.writeBoolean(limit.isPresent());
        limit.ifPresent(buffer::writeVarLong);
        buffer.writeBoolean(disableLimit.isPresent());
        disableLimit.ifPresent(buffer::writeBoolean);
    }

    public static FluxDeviceConfigComponent read(FriendlyByteBuf buffer) {
        return new FluxDeviceConfigComponent(
                buffer.readVarInt(),
                buffer.readBoolean() ? Optional.of(buffer.readUtf()) : Optional.empty(),
                buffer.readBoolean() ? Optional.of(buffer.readVarInt()) : Optional.empty(),
                buffer.readBoolean() ? Optional.of(buffer.readBoolean()) : Optional.empty(),
                buffer.readBoolean() ? Optional.of(buffer.readVarLong()) : Optional.empty(),
                buffer.readBoolean() ? Optional.of(buffer.readBoolean()) : Optional.empty());
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof FluxDeviceConfigComponent other)) {
            return false;
        }
        return networkId() == other.networkId() &&
                customName().equals(other.customName()) &&
                priority().equals(other.priority()) &&
                surgeMode().equals(other.surgeMode()) &&
                limit().equals(other.limit()) &&
                disableLimit().equals(other.disableLimit());
    }

    public long getLimit() {
        return limit.orElse(0L);
    }

    public int getPriority() {
        return priority.orElse(0);
    }

    public FluxDeviceConfigComponent withNetwork(int networkId) {
        return new FluxDeviceConfigComponent(networkId, customName, priority, surgeMode, limit, disableLimit);
    }

    public FluxDeviceConfigComponent withNetworkAndName(int networkId, @Nonnull String name) {
        return new FluxDeviceConfigComponent(networkId, Optional.of(name), priority, surgeMode, limit, disableLimit);
    }
}
