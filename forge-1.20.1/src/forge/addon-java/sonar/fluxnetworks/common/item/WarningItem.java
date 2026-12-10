package sonar.fluxnetworks.common.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import javax.annotation.ParametersAreNonnullByDefault;
import java.util.List;
import java.util.Random;

@ParametersAreNonnullByDefault
public class WarningItem extends Item {

    private static final Random RANDOM = new Random();

    private static final char[] GLITCH_CHARS = {
        '!', '"', '#', '$', '%', '&', '\'', '(', ')', '*', '+', ',', '-', '.', '/',
        '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', ':', ';', '<', '=', '>', '?',
        '@', 'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M', 'N', 'O',
        'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z', '[', '\\', ']', '^', '_',
        '`', 'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l', 'm', 'n', 'o',
        'p', 'q', 'r', 's', 't', 'u', 'v', 'w', 'x', 'y', 'z', '{', '|', '}', '~'
    };

    public WarningItem(Properties props) {
        super(props);
    }

    private static String generateGlitchText(int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(GLITCH_CHARS[RANDOM.nextInt(GLITCH_CHARS.length)]);
        }
        return sb.toString();
    }

    @Override
    public Component getName(ItemStack stack) {
        String glitch1 = generateGlitchText(2);
        String glitch2 = generateGlitchText(2);
        return Component.literal("§c" + glitch1 + " §c§l警告 - 魔改版本 §c" + glitch2);
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("§c§l该mod还在魔改中，使用前请先备份存档！"));
        tooltip.add(Component.literal("§e§lThis mod is still being modified, please backup your save before using!"));
        super.appendHoverText(stack, level, tooltip, flag);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
