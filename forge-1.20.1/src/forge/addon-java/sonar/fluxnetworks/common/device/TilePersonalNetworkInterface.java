package sonar.fluxnetworks.common.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import sonar.fluxnetworks.api.FluxCapabilities;
import sonar.fluxnetworks.api.device.FluxDeviceType;
import sonar.fluxnetworks.api.energy.IFNEnergyStorage;
import sonar.fluxnetworks.register.RegistryBlockEntityTypes;
import sonar.fluxnetworks.register.RegistryItems;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
public final class TilePersonalNetworkInterface extends TileFluxConnector {

    private final int mEnergyState;
    private final PersonalNetworkInterfaceHandler mHandler;
    private final EnergyStorage mStorage = new EnergyStorage();
    private final LazyOptional<EnergyStorage> mStorageCapability = LazyOptional.of(() -> mStorage);

    public TilePersonalNetworkInterface(int energyState, BlockPos pos, BlockState state) {
        super(RegistryBlockEntityTypes.PERSONAL_NETWORK_INTERFACES[energyState].get(), pos, state);
        mEnergyState = energyState;
        mHandler = new PersonalNetworkInterfaceHandler(energyState);
    }

    @Override protected void onFirstTick() { mHandler.setOwner(getOwnerUUID()); super.onFirstTick(); }
    @Nonnull @Override public FluxDeviceType getDeviceType() { return FluxDeviceType.STORAGE; }
    @Nonnull @Override public PersonalNetworkInterfaceHandler getTransferHandler() { return mHandler; }
    @Nonnull @Override public ItemStack getDisplayStack() { return new ItemStack(RegistryItems.PERSONAL_NETWORK_INTERFACES[mEnergyState].get()); }
    @Override public boolean canPlayerAccess(@Nonnull Player player) { return player.getUUID().equals(getOwnerUUID()); }

    @Override public void onPlayerInteract(@Nonnull Player player) {
        if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty()) {
            player.displayClientMessage(Component.literal(mHandler.getBuffer() + " FE"), true);
            return;
        }
        super.onPlayerInteract(player);
    }

    @Override public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
        if (cap == FluxCapabilities.FN_ENERGY_STORAGE || cap == ForgeCapabilities.ENERGY) {
            return mStorageCapability.cast();
        }
        return super.getCapability(cap, side);
    }

    private final class EnergyStorage implements IFNEnergyStorage, IEnergyStorage {
        @Override public int receiveEnergy(int maxReceive, boolean simulate) { return (int) receiveEnergyL(maxReceive, simulate); }
        @Override public int extractEnergy(int maxExtract, boolean simulate) { return (int) extractEnergyL(maxExtract, simulate); }
        @Override public int getEnergyStored() { return (int) Math.min(getEnergyStoredL(), Integer.MAX_VALUE); }
        @Override public int getMaxEnergyStored() { return Integer.MAX_VALUE; }
        @Override public long receiveEnergyL(long maxReceive, boolean simulate) { return mHandler.receive(maxReceive, simulate); }
        @Override public long extractEnergyL(long maxExtract, boolean simulate) { return mHandler.extract(maxExtract, simulate); }
        @Override public long getEnergyStoredL() { return mHandler.getBuffer(); }
        @Override public long getMaxEnergyStoredL() { return Long.MAX_VALUE; }
        @Override public boolean canExtract() { return true; }
        @Override public boolean canReceive() { return true; }
    }
}
