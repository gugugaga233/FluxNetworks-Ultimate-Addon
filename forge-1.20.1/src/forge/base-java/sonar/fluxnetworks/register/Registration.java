package sonar.fluxnetworks.register;

import net.minecraft.core.registries.Registries;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.common.integration.TOPIntegration;
import sonar.fluxnetworks.common.level.FluxChunkLoading;
import sonar.fluxnetworks.common.util.EnergyUtils;
import sonar.fluxnetworks.data.loot.FluxLootTableProvider;
import sonar.fluxnetworks.data.tags.FluxBlockTagsProvider;
import sonar.fluxnetworks.data.tags.FluxItemTagsProvider;

import javax.annotation.Nonnull;

@Mod.EventBusSubscriber(modid = FluxNetworks.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class Registration {

    @SubscribeEvent
    public static void setup(FMLCommonSetupEvent event) {
        Channel.sChannel = new FMLChannel();
        event.enqueueWork(FluxChunkLoading::registerCallback);
        EnergyUtils.register();
    }

    @SubscribeEvent
    public static void enqueueIMC(InterModEnqueueEvent event) {
        if (ModList.get().isLoaded("carryon")) {
            InterModComms.sendTo("carryon", "blacklistBlock", () -> FluxNetworks.MODID + ":*");
        }
        if (ModList.get().isLoaded("theoneprobe")) {
            InterModComms.sendTo("theoneprobe", "getTheOneProbe", TOPIntegration::new);
        }
    }

    @SubscribeEvent
    public static void gatherData(@Nonnull GatherDataEvent event) {
        DataGenerator generator = event.getGenerator();
        PackOutput packOutput = generator.getPackOutput();
        if (event.includeServer()) {
            generator.addProvider(true, new FluxLootTableProvider(packOutput));
            FluxBlockTagsProvider blocks = new FluxBlockTagsProvider(packOutput, event.getLookupProvider(), event.getExistingFileHelper());
            generator.addProvider(true, blocks);
            generator.addProvider(true, new FluxItemTagsProvider(packOutput, event.getLookupProvider(),
                    blocks.contentsGetter(), event.getExistingFileHelper()));
        }
    }

    @SubscribeEvent
    public static void register(@Nonnull RegisterEvent event) {
        event.register(ForgeRegistries.BLOCKS.getRegistryKey(), RegistryBlocks::register);
        event.register(ForgeRegistries.ITEMS.getRegistryKey(), RegistryItems::register);
        event.register(ForgeRegistries.BLOCK_ENTITY_TYPES.getRegistryKey(), RegistryBlockEntityTypes::register);
        event.register(ForgeRegistries.MENU_TYPES.getRegistryKey(), RegistryMenuTypes::register);
        event.register(ForgeRegistries.RECIPE_SERIALIZERS.getRegistryKey(), RegistryRecipes::register);
        event.register(ForgeRegistries.SOUND_EVENTS.getRegistryKey(), RegistrySounds::register);
        event.register(Registries.CREATIVE_MODE_TAB, RegistryCreativeModeTabs::register);
    }
}
