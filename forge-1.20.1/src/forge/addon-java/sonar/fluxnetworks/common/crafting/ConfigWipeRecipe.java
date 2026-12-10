package sonar.fluxnetworks.common.crafting;

import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

import javax.annotation.Nonnull;

/**
 * save Flux Storage energy when wiping NBT
 */
public class ConfigWipeRecipe extends NBTWipeRecipe {
    public ConfigWipeRecipe(ResourceLocation id, String group, CraftingBookCategory category,
                            ItemStack result, NonNullList<Ingredient> ingredients) {
        super(id, group, category, result, ingredients);
    }

    public ConfigWipeRecipe(@Nonnull ShapelessRecipe recipe) {
        super(recipe);
    }
}
