package sonar.fluxnetworks.common.util;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.common.data.DraconicPylonSettings;
import sonar.fluxnetworks.common.data.FluxPlayerData;
import sonar.fluxnetworks.register.Messages;

import javax.annotation.Nonnull;
import java.util.Collection;

public class FluxCommands {

    public static void register(@Nonnull CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(FluxNetworks.MODID)
                .then(Commands.literal("draconic_pylon_input")
                        .requires(s -> s.hasPermission(2))
                        .executes(s -> pylonInput(s.getSource(), null))
                        .then(Commands.argument("enable", BoolArgumentType.bool())
                                .executes(s -> pylonInput(s.getSource(), BoolArgumentType.getBool(s, "enable")))))
                .then(Commands.literal("superadmin")
                        .requires(s -> s.hasPermission(1))
                        .then(Commands.argument("targets", GameProfileArgument.gameProfile())
                                .then(Commands.argument("enable", BoolArgumentType.bool())
                                        .executes(s -> superAdmin(s.getSource(),
                                                GameProfileArgument.getGameProfiles(s, "targets"),
                                                BoolArgumentType.getBool(s, "enable"))
                                        )
                                )
                        )
                )
        );
    }

    private static int pylonInput(CommandSourceStack source, Boolean enabled) {
        DraconicPylonSettings settings = DraconicPylonSettings.get(source.getServer());
        if (enabled != null) {
            settings.setEnabled(enabled);
        }
        String message = enabled == null
                ? "commands.fluxnetworks.draconic_pylon_input.status"
                : settings.isEnabled()
                ? "commands.fluxnetworks.draconic_pylon_input.enabled"
                : "commands.fluxnetworks.draconic_pylon_input.disabled";
        source.sendSuccess(() -> Component.translatable(message,
                Component.translatable(settings.isEnabled() ? "options.on" : "options.off")), true);
        // Disabling a feature is still a successful command execution.
        return 1;
    }

    private static int superAdmin(@Nonnull CommandSourceStack source,
                                  @Nonnull Collection<GameProfile> profiles, boolean enable) {
        PlayerList playerList = source.getServer().getPlayerList();
        int success = 0;

        for (GameProfile profile : profiles) {
            ServerPlayer player = playerList.getPlayer(profile.getId());
            if (player != null) {
                final FluxPlayerData fp = FluxUtils.getPlayerData(player);
                if (fp != null &&
                        (((fp.isSuperAdmin() || FluxConfig.enableSuperAdmin) && source.hasPermission(3)) ||
                                (player == source.getEntity() && (fp.isSuperAdmin() || FluxPlayerData.canActivateSuperAdmin(player)))) &&
                        fp.setSuperAdmin(enable)) {
                    Messages.syncCapability(player);
                    player.sendSystemMessage(Component.translatable(enable ?
                            "gui.fluxnetworks.superadmin.on" : "gui.fluxnetworks.superadmin.off"));
                    success++;
                }
            }
        }

        return success;
    }
}
