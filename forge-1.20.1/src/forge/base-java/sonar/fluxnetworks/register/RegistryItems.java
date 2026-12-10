package sonar.fluxnetworks.register;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.common.item.*;

public class RegistryItems {
    private static final ResourceLocation FLUX_DUST_KEY = FluxNetworks.location("flux_dust");
    private static final ResourceLocation FLUX_CORE_KEY = FluxNetworks.location("flux_core");
    private static final ResourceLocation FLUX_CONFIGURATOR_KEY = FluxNetworks.location("flux_configurator");
    private static final ResourceLocation ADMIN_CONFIGURATOR_KEY = FluxNetworks.location("admin_configurator");
    private static final ResourceLocation WARNING_KEY = FluxNetworks.location("warning_item");

    public static final RegistryObject<BlockItem> FLUX_BLOCK = RegistryObject.create(RegistryBlocks.FLUX_BLOCK_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxDeviceItem> FLUX_PLUG = RegistryObject.create(RegistryBlocks.FLUX_PLUG_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxDeviceItem> FLUX_POINT = RegistryObject.create(RegistryBlocks.FLUX_POINT_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxDeviceItem> FLUX_CONTROLLER = RegistryObject.create(RegistryBlocks.FLUX_CONTROLLER_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxStorageItem> BASIC_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.BASIC_FLUX_STORAGE_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxStorageItem> HERCULEAN_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.HERCULEAN_FLUX_STORAGE_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxStorageItem> GARGANTUAN_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.GARGANTUAN_FLUX_STORAGE_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxDustItem> FLUX_DUST = RegistryObject.create(FLUX_DUST_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<Item> FLUX_CORE = RegistryObject.create(FLUX_CORE_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<ItemFluxConfigurator> FLUX_CONFIGURATOR = RegistryObject.create(FLUX_CONFIGURATOR_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<ItemAdminConfigurator> ADMIN_CONFIGURATOR = RegistryObject.create(ADMIN_CONFIGURATOR_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<WarningItem> WARNING_ITEM = RegistryObject.create(WARNING_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<FluxStorageItem> ULTIMATE_FLUX_STORAGE = RegistryObject.create(RegistryBlocks.ULTIMATE_FLUX_STORAGE_KEY, ForgeRegistries.ITEMS);
    public static final RegistryObject<TestEngineItem> TEST_ENGINE = RegistryObject.create(RegistryBlocks.TEST_ENGINE_KEY, ForgeRegistries.ITEMS);

    @SuppressWarnings("unchecked")
    public static final RegistryObject<FluxDeviceItem>[] ULTIMATE_FLUX_PLUGS = new RegistryObject[11];
    @SuppressWarnings("unchecked")
    public static final RegistryObject<FluxDeviceItem>[] ULTIMATE_FLUX_POINTS = new RegistryObject[11];
    @SuppressWarnings("unchecked")
    public static final RegistryObject<FluxDeviceItem>[] PERSONAL_NETWORK_INTERFACES = new RegistryObject[9];

    static {
        for (int i = 0; i <= 10; i++) {
            ULTIMATE_FLUX_PLUGS[i] = RegistryObject.create(FluxNetworks.location("ultimate_flux_plug_" + i), ForgeRegistries.ITEMS);
            ULTIMATE_FLUX_POINTS[i] = RegistryObject.create(FluxNetworks.location("ultimate_flux_point_" + i), ForgeRegistries.ITEMS);
        }
        for (int i = 0; i <= 8; i++) {
            PERSONAL_NETWORK_INTERFACES[i] = RegistryObject.create(FluxNetworks.location("personal_network_interface_" + i), ForgeRegistries.ITEMS);
        }
    }

    static void register(RegisterEvent.RegisterHelper<Item> helper) {
        Item.Properties normalProps = new Item.Properties().fireResistant();
        Item.Properties toolProps = new Item.Properties().fireResistant().stacksTo(1);
        Item.Properties warningProps = new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.EPIC);

        helper.register(RegistryBlocks.FLUX_BLOCK_KEY, new BlockItem(RegistryBlocks.FLUX_BLOCK.get(), normalProps));
        helper.register(RegistryBlocks.FLUX_PLUG_KEY, new FluxDeviceItem(RegistryBlocks.FLUX_PLUG.get(), normalProps));
        helper.register(RegistryBlocks.FLUX_POINT_KEY, new FluxDeviceItem(RegistryBlocks.FLUX_POINT.get(), normalProps));
        helper.register(RegistryBlocks.FLUX_CONTROLLER_KEY, new FluxDeviceItem(RegistryBlocks.FLUX_CONTROLLER.get(), normalProps));
        helper.register(RegistryBlocks.BASIC_FLUX_STORAGE_KEY, new FluxStorageItem(RegistryBlocks.BASIC_FLUX_STORAGE.get(), normalProps));
        helper.register(RegistryBlocks.HERCULEAN_FLUX_STORAGE_KEY, new FluxStorageItem(RegistryBlocks.HERCULEAN_FLUX_STORAGE.get(), normalProps));
        helper.register(RegistryBlocks.GARGANTUAN_FLUX_STORAGE_KEY, new FluxStorageItem(RegistryBlocks.GARGANTUAN_FLUX_STORAGE.get(), normalProps));

        helper.register(FLUX_DUST_KEY, new FluxDustItem(normalProps));
        helper.register(FLUX_CORE_KEY, new Item(normalProps));

        helper.register(FLUX_CONFIGURATOR_KEY, new ItemFluxConfigurator(toolProps));
        helper.register(ADMIN_CONFIGURATOR_KEY, new ItemAdminConfigurator(toolProps));
        helper.register(WARNING_KEY, new WarningItem(warningProps));
        helper.register(RegistryBlocks.ULTIMATE_FLUX_STORAGE_KEY,
                new FluxStorageItem(RegistryBlocks.ULTIMATE_FLUX_STORAGE.get(), normalProps));
        helper.register(RegistryBlocks.TEST_ENGINE_KEY,
                new TestEngineItem(RegistryBlocks.TEST_ENGINE.get(), normalProps));
        for (int i = 0; i <= 10; i++) {
            helper.register(ULTIMATE_FLUX_PLUGS[i].getId(),
                    new FluxDeviceItem(RegistryBlocks.ULTIMATE_FLUX_PLUGS[i].get(), normalProps));
            helper.register(ULTIMATE_FLUX_POINTS[i].getId(),
                    new FluxDeviceItem(RegistryBlocks.ULTIMATE_FLUX_POINTS[i].get(), normalProps));
        }
        for (int i = 0; i <= 8; i++) {
            helper.register(PERSONAL_NETWORK_INTERFACES[i].getId(),
                    new FluxDeviceItem(RegistryBlocks.PERSONAL_NETWORK_INTERFACES[i].get(), normalProps));
        }
    }

    private RegistryItems() {}
}
