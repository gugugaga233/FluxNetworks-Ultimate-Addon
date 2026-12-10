package sonar.fluxnetworks.common.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import sonar.fluxnetworks.common.device.TileFluxDevice;
import sonar.fluxnetworks.common.device.TilePersonalNetworkInterface;
import sonar.fluxnetworks.register.RegistryBlockEntityTypes;

import javax.annotation.Nullable;

public final class PersonalNetworkInterfaceBlock extends FluxConnectorBlock {

    private final int mEnergyState;

    public PersonalNetworkInterfaceBlock(Properties properties, int energyState) {
        super(properties);
        mEnergyState = energyState;
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TilePersonalNetworkInterface(mEnergyState, pos, state);
    }

    @Nullable @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return type == RegistryBlockEntityTypes.PERSONAL_NETWORK_INTERFACES[mEnergyState].get()
                ? TileFluxDevice.getTicker(level) : null;
    }
}
