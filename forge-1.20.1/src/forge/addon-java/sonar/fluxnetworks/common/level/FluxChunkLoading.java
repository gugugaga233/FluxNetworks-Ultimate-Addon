package sonar.fluxnetworks.common.level;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.world.ForgeChunkManager;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.common.device.TileFluxDevice;

public class FluxChunkLoading {
    private FluxChunkLoading() {
    }

    public static void forceChunk(ServerLevel level, BlockPos pos, boolean load) {
        if (!FluxConfig.enableChunkLoading) load = false;
        long chunk = ChunkPos.asLong(pos);
        ForgeChunkManager.forceChunk(level, FluxNetworks.MODID, pos,
                ChunkPos.getX(chunk), ChunkPos.getZ(chunk), load, true);
    }

    public static void registerCallback() {
        ForgeChunkManager.setForcedChunkLoadingCallback(FluxNetworks.MODID, (level, helper) -> {
            for (BlockPos pos : helper.getBlockTickets().keySet()) {
                if (level.getBlockEntity(pos) instanceof TileFluxDevice device) {
                    device.setForcedLoading(FluxConfig.enableChunkLoading);
                } else {
                    helper.removeAllTickets(pos);
                }
            }
        });
    }
}
