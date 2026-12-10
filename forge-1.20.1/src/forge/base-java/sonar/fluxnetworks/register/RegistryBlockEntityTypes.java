package sonar.fluxnetworks.register;

import com.mojang.datafixers.DSL;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;
import sonar.fluxnetworks.common.device.TileFluxController;
import sonar.fluxnetworks.common.device.TileFluxPlug;
import sonar.fluxnetworks.common.device.TileFluxPoint;
import sonar.fluxnetworks.common.device.TileFluxStorage;
import sonar.fluxnetworks.common.device.TilePersonalNetworkInterface;
import sonar.fluxnetworks.common.device.TileTestEngine;
import sonar.fluxnetworks.common.device.TileUltimateFluxPlug;
import sonar.fluxnetworks.common.device.TileUltimateFluxPoint;
import sonar.fluxnetworks.common.device.TileUltimateFluxStorage;
import sonar.fluxnetworks.FluxNetworks;

import java.util.Set;

public class RegistryBlockEntityTypes {
    public static final RegistryObject<BlockEntityType<TileFluxPlug>> FLUX_PLUG = RegistryObject.create(RegistryBlocks.FLUX_PLUG_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileFluxPoint>> FLUX_POINT = RegistryObject.create(RegistryBlocks.FLUX_POINT_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileFluxController>> FLUX_CONTROLLER = RegistryObject.create(RegistryBlocks.FLUX_CONTROLLER_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileFluxStorage.Basic>> BASIC_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.BASIC_FLUX_STORAGE_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileFluxStorage.Herculean>> HERCULEAN_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.HERCULEAN_FLUX_STORAGE_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileFluxStorage.Gargantuan>> GARGANTUAN_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.GARGANTUAN_FLUX_STORAGE_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileUltimateFluxStorage>> ULTIMATE_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.ULTIMATE_FLUX_STORAGE_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);
    public static final RegistryObject<BlockEntityType<TileTestEngine>> TEST_ENGINE = RegistryObject.create(RegistryBlocks.TEST_ENGINE_KEY, ForgeRegistries.BLOCK_ENTITY_TYPES);

    @SuppressWarnings("unchecked")
    public static final RegistryObject<BlockEntityType<TileUltimateFluxPlug>>[] ULTIMATE_FLUX_PLUGS = new RegistryObject[11];
    @SuppressWarnings("unchecked")
    public static final RegistryObject<BlockEntityType<TileUltimateFluxPoint>>[] ULTIMATE_FLUX_POINTS = new RegistryObject[11];
    @SuppressWarnings("unchecked")
    public static final RegistryObject<BlockEntityType<TilePersonalNetworkInterface>>[] PERSONAL_NETWORK_INTERFACES = new RegistryObject[9];

    static {
        for (int i = 0; i <= 10; i++) {
            ULTIMATE_FLUX_PLUGS[i] = RegistryObject.create(FluxNetworks.location("ultimate_flux_plug_" + i), ForgeRegistries.BLOCK_ENTITY_TYPES);
            ULTIMATE_FLUX_POINTS[i] = RegistryObject.create(FluxNetworks.location("ultimate_flux_point_" + i), ForgeRegistries.BLOCK_ENTITY_TYPES);
        }
        for (int i = 0; i <= 8; i++) {
            PERSONAL_NETWORK_INTERFACES[i] = RegistryObject.create(FluxNetworks.location("personal_network_interface_" + i), ForgeRegistries.BLOCK_ENTITY_TYPES);
        }
    }

    static void register(RegisterEvent.RegisterHelper<BlockEntityType<?>> helper) {
        helper.register(RegistryBlocks.FLUX_PLUG_KEY, new BlockEntityType<>(TileFluxPlug::new, Set.of(RegistryBlocks.FLUX_PLUG.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.FLUX_POINT_KEY, new BlockEntityType<>(TileFluxPoint::new, Set.of(RegistryBlocks.FLUX_POINT.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.FLUX_CONTROLLER_KEY, new BlockEntityType<>(TileFluxController::new, Set.of(RegistryBlocks.FLUX_CONTROLLER.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.BASIC_FLUX_STORAGE_KEY, new BlockEntityType<>(TileFluxStorage.Basic::new, Set.of(RegistryBlocks.BASIC_FLUX_STORAGE.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.HERCULEAN_FLUX_STORAGE_KEY, new BlockEntityType<>(TileFluxStorage.Herculean::new, Set.of(RegistryBlocks.HERCULEAN_FLUX_STORAGE.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.GARGANTUAN_FLUX_STORAGE_KEY, new BlockEntityType<>(TileFluxStorage.Gargantuan::new, Set.of(RegistryBlocks.GARGANTUAN_FLUX_STORAGE.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.ULTIMATE_FLUX_STORAGE_KEY, new BlockEntityType<>(TileUltimateFluxStorage::new, Set.of(RegistryBlocks.ULTIMATE_FLUX_STORAGE.get()), DSL.remainderType()));
        helper.register(RegistryBlocks.TEST_ENGINE_KEY, new BlockEntityType<>(TileTestEngine::new, Set.of(RegistryBlocks.TEST_ENGINE.get()), DSL.remainderType()));
        for (int i = 0; i <= 10; i++) {
            final int tier = i;
            helper.register(RegistryBlocks.ULTIMATE_FLUX_PLUGS[i].getId(), new BlockEntityType<>(
                    (pos, state) -> new TileUltimateFluxPlug(tier, pos, state),
                    Set.of(RegistryBlocks.ULTIMATE_FLUX_PLUGS[i].get()), DSL.remainderType()));
            helper.register(RegistryBlocks.ULTIMATE_FLUX_POINTS[i].getId(), new BlockEntityType<>(
                    (pos, state) -> new TileUltimateFluxPoint(tier, pos, state),
                    Set.of(RegistryBlocks.ULTIMATE_FLUX_POINTS[i].get()), DSL.remainderType()));
        }
        for (int i = 0; i <= 8; i++) {
            final int tier = i;
            helper.register(RegistryBlocks.PERSONAL_NETWORK_INTERFACES[i].getId(), new BlockEntityType<>(
                    (pos, state) -> new TilePersonalNetworkInterface(tier, pos, state),
                    Set.of(RegistryBlocks.PERSONAL_NETWORK_INTERFACES[i].get()), DSL.remainderType()));
        }
    }

    private RegistryBlockEntityTypes() {}
}
