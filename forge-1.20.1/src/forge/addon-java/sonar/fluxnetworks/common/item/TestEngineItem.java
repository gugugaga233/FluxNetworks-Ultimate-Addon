package sonar.fluxnetworks.common.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.register.RegistryItems;

import javax.annotation.ParametersAreNonnullByDefault;
import java.util.List;

@ParametersAreNonnullByDefault
public final class TestEngineItem extends BlockItem {

    public TestEngineItem(Block block, Properties properties) {
        super(block, properties);
    }

    public static ItemStack createAuthorizedStack() {
        ItemStack stack = new ItemStack(RegistryItems.TEST_ENGINE.get());
        stack.getOrCreateTag().putBoolean("authorized", true);
        return stack;
    }

    public static boolean isAuthorized(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.getBoolean("authorized");
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level level,
                                 List<Component> tooltip, TooltipFlag flag) {
        boolean authorized = isAuthorized(stack);
        String key = authorized ? "tooltip.fluxnetworks.test_engine.authorized"
                : "tooltip.fluxnetworks.test_engine.unauthorized";
        tooltip.add(Component.translatable(key).withStyle(authorized ? ChatFormatting.GREEN : ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.fluxnetworks.test_engine.usage").withStyle(ChatFormatting.GRAY));
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
