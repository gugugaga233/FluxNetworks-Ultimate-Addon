package sonar.fluxnetworks.common.crafting;

import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.Block;
import sonar.fluxnetworks.api.FluxDataComponents;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.block.UltimateFluxStorageBlock;
import sonar.fluxnetworks.common.device.UltimateFluxStorageHandler;
import sonar.fluxnetworks.common.device.energy.container.BigNumberStateCodec;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

public class FluxStorageRecipe extends ShapedRecipe {

    public FluxStorageRecipe(ResourceLocation idIn, String groupIn, CraftingBookCategory category, int recipeWidthIn, int recipeHeightIn,
                             NonNullList<Ingredient> recipeItemsIn, ItemStack recipeOutputIn) {
        super(idIn, groupIn, category,recipeWidthIn, recipeHeightIn, recipeItemsIn, recipeOutputIn);
    }

    public FluxStorageRecipe(@Nonnull ShapedRecipe recipe) {
        super(recipe.getId(), recipe.getGroup(), recipe.category(), recipe.getRecipeWidth(), recipe.getRecipeHeight(),
                recipe.getIngredients(), recipe.getResultItem(RegistryAccess.EMPTY));
    }

    @Nonnull
    @Override
    public ItemStack assemble(@Nonnull CraftingContainer container, @Nonnull RegistryAccess registryAccess) {
        ItemStack result = super.assemble(container, registryAccess);
        List<ItemStack> storageItems = new ArrayList<>();
        List<Long> energyValues = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            CompoundTag data = stack.getTagElement(FluxConstants.TAG_FLUX_DATA);
            if (data == null || !data.contains(FluxDataComponents.STORED_ENERGY)) continue;
            storageItems.add(stack);
            energyValues.add(data.getLong(FluxDataComponents.STORED_ENERGY));
        }
        if (storageItems.isEmpty()) {
            return result;
        }

        BigNumber totalEnergy = StorageEnergyAggregation.sum(energyValues);
        CompoundTag resultData = result.getOrCreateTagElement(FluxConstants.TAG_FLUX_DATA);
        resultData.putLong(FluxDataComponents.STORED_ENERGY, totalEnergy.getEnergyStoredLong());

        // Forge 1.20.1 has no data-component registry. Keep the exact
        // Ultimate value in the same compact state format used by the
        // Ultimate block entity, while retaining the long projection for
        // official 1.20.1 item/tooltips and old worlds.
        if (Block.byItem(result.getItem()) instanceof UltimateFluxStorageBlock) {
            resultData.putByteArray(UltimateFluxStorageHandler.PERSISTENT_STATE_KEY,
                    BigNumberStateCodec.encode(totalEnergy));
            resultData.putString(FluxDataComponents.SYMBOL_ENERGY,
                    totalEnergy.getEnergy().toString());
        }

        ItemStack firstStorage = storageItems.get(0);
        CompoundTag config = firstStorage.getTagElement(FluxDataComponents.FLUX_CONFIG);
        if (config != null) {
            result.getOrCreateTag().put(FluxDataComponents.FLUX_CONFIG, config.copy());
        }

        // Preserve the legacy network binding used by the 1.20.1 block/item
        // path as well as the newer configurator compound above.
        CompoundTag firstData = firstStorage.getTagElement(FluxConstants.TAG_FLUX_DATA);
        if (firstData != null && firstData.contains(FluxConstants.NETWORK_ID)) {
            resultData.putInt(FluxConstants.NETWORK_ID, firstData.getInt(FluxConstants.NETWORK_ID));
        }
        return result;
    }

    @Nonnull
    public RecipeSerializer<?> getSerializer() {
        return FluxStorageRecipeSerializer.INSTANCE;
    }
}
