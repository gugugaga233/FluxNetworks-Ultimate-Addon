package sonar.fluxnetworks.common.device;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.server.ServerLifecycleHooks;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.FluxNetworks;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.energy.IItemEnergyConnector;
import sonar.fluxnetworks.api.network.NetworkMember;
import sonar.fluxnetworks.api.network.WirelessType;
import sonar.fluxnetworks.common.capability.FluxPlayer;
import sonar.fluxnetworks.common.connection.FluxNetwork;
import sonar.fluxnetworks.common.connection.TransferHandler;
import sonar.fluxnetworks.common.integration.CuriosIntegration;
import sonar.fluxnetworks.common.util.EnergyUtils;
import sonar.fluxnetworks.common.util.FluxUtils;

import javax.annotation.Nonnull;
import java.util.*;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;
import java.util.function.Predicate;

public class FluxControllerHandler extends TransferHandler {

    private static final Predicate<ItemStack> NOT_EMPTY = s -> !s.isEmpty();

    private final Map<ServerPlayer, Iterable<WirelessHandler>> mPlayers = new HashMap<>();
    private int mTimer;

    private long mDesired;

    final TileFluxController mDevice;

    public FluxControllerHandler(TileFluxController fluxController) {
        super(FluxConfig.defaultLimit);
        mDevice = fluxController;
    }

    @Override
    public void onCycleStart() {
        /*if (!WirelessType.ENABLE_WIRELESS.isActivated(mDevice.getNetwork())) {
            demand = 0;
            clearPlayers();
            return;
        }*/
        if (mTimer == 0) {
            updatePlayers();
        }
        if ((mTimer & 0x3) == 2) {
            // keep demand
            mDesired = chargeAllItems(getLimit(), true);
        }
    }

    @Override
    public void onCycleEnd() {
        mBuffer += mChange = -sendToConsumers(Math.min(mBuffer, getLimit()));
        mTimer = ++mTimer & 0x3f;
    }

    @Override
    public void addToBuffer(long energy) {
        mBuffer += energy;
    }

    @Override
    public long getRequest() {
        return Math.max(mDesired - mBuffer, 0);
    }

    @Override
    public void onNetworkChanged() {
        super.onNetworkChanged();
        mPlayers.clear();
    }

    @Override
    public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.writeCustomTag(tag, type);
        tag.putLong(FluxConstants.BUFFER, mBuffer);
    }

    private long sendToConsumers(long energy) {
        //if (!mDevice.isActive()) return 0;
        if ((mTimer & 0x3) != 0) return 0;
        //if (!WirelessType.ENABLE_WIRELESS.isActivated(mDevice.getNetwork())) return 0;
        return chargeAllItems(energy, false);
    }

    private long chargeAllItems(long energy, boolean simulate) {
        return chargeAllItems(mPlayers, energy, simulate);
    }

    /**
     * Charges every enabled player in a network without requiring a controller
     * block to be present.  The simulation pass is intentionally separate from
     * the commit pass so the caller can reserve energy from network buffers
     * and return any unused reservation afterwards.
     */
    public static long chargeNetworkPlayers(FluxNetwork network, long energy, boolean simulate) {
        if (network == null || !network.isValid() || energy <= 0) {
            return 0;
        }
        return chargeAllItems(collectPlayers(network), energy, simulate);
    }

    /**
     * Reserves exactly the amount currently demanded by wireless items, takes
     * it from the caller's network buffers, then commits the charge.  If the
     * commit accepts less than the reservation, the caller receives a refund
     * for the shortfall.
     */
    public static long chargeNetworkPlayers(FluxNetwork network, long energy,
                                            LongFunction<Long> extract,
                                            LongConsumer refund) {
        if (network == null || !network.isValid() || energy <= 0 || extract == null) {
            return 0;
        }

        Map<ServerPlayer, Iterable<WirelessHandler>> players = collectPlayers(network);
        long demand = chargeAllItems(players, energy, true);
        if (demand <= 0) {
            return 0;
        }

        long reserved;
        try {
            Long extracted = extract.apply(demand);
            reserved = extracted == null ? 0 : extracted;
        } catch (RuntimeException ignored) {
            return 0;
        }
        reserved = Math.max(0, Math.min(demand, reserved));
        if (reserved <= 0) {
            return 0;
        }

        long accepted = chargeAllItems(players, reserved, false);
        long shortfall = reserved - accepted;
        if (shortfall > 0 && refund != null) {
            try {
                refund.accept(shortfall);
            } catch (RuntimeException ignored) {
                // A broken refund path must not abort the server tick.
            }
        }
        return accepted;
    }

    private static long chargeAllItems(Map<ServerPlayer, Iterable<WirelessHandler>> players,
                                       long energy, boolean simulate) {
        if (energy <= 0) {
            return 0;
        }

        long remaining = energy;
        for (var player : players.entrySet()) {
            // dead, or quit game
            if (!player.getKey().isAlive()) {
                continue;
            }
            for (WirelessHandler handler : player.getValue()) {
                remaining = handler.chargeItems(remaining, simulate);
                if (remaining <= 0) {
                    return energy;
                }
            }
        }
        return energy - remaining;
    }

    private void updatePlayers() {
        mPlayers.clear();
        mPlayers.putAll(collectPlayers(mDevice.getNetwork()));
    }

    private static Map<ServerPlayer, Iterable<WirelessHandler>> collectPlayers(FluxNetwork network) {
        Map<ServerPlayer, Iterable<WirelessHandler>> players = new HashMap<>();
        if (network == null || !network.isValid()) {
            return players;
        }

        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return players;
        }

        PlayerList playerList = server.getPlayerList();
        for (NetworkMember p : network.getAllMembers()) {
            ServerPlayer player = playerList.getPlayer(p.getPlayerUUID());
            if (player == null || !player.isAlive()) {
                continue;
            }
            FluxPlayer fluxPlayer = FluxUtils.get(player, FluxPlayer.FLUX_PLAYER);
            if (fluxPlayer == null) {
                continue;
            }
            if (fluxPlayer.getWirelessNetwork() != network.getNetworkID()) {
                continue;
            }
            int wirelessMode = fluxPlayer.getWirelessMode();
            if (!WirelessType.ENABLE_WIRELESS.isActivated(wirelessMode)) {
                continue;
            }
            if ((wirelessMode & ~(1 << WirelessType.ENABLE_WIRELESS.ordinal())) == 0) {
                continue;
            }
            final Inventory inventory = player.getInventory();
            final List<WirelessHandler> handlers = new ArrayList<>();
            if (WirelessType.MAIN_HAND.isActivated(wirelessMode)) {
                handlers.add(new WirelessHandler(() -> new Iterator<>() {
                    private boolean mHasNext = true;

                    @Override
                    public boolean hasNext() {
                        return mHasNext;
                    }

                    @Override
                    public ItemStack next() {
                        if (mHasNext) {
                            mHasNext = false;
                            return inventory.getSelected();
                        }
                        throw new NoSuchElementException();
                    }
                }, NOT_EMPTY));
            }
            if (WirelessType.OFF_HAND.isActivated(wirelessMode)) {
                handlers.add(new WirelessHandler(inventory.offhand, NOT_EMPTY));
            }
            if (WirelessType.HOT_BAR.isActivated(wirelessMode)) {
                handlers.add(new WirelessHandler(inventory.items.subList(0, Inventory.getSelectionSize()),
                        stack -> {
                            ItemStack heldItem;
                            return !stack.isEmpty() &&
                                    ((heldItem = inventory.getSelected()).isEmpty() || heldItem != stack);
                        }));
            }
            if (WirelessType.INVENTORY.isActivated(wirelessMode)) {
                handlers.add(new WirelessHandler(
                        inventory.items.subList(Inventory.getSelectionSize(), inventory.items.size()),
                        NOT_EMPTY));
            }
            if (WirelessType.ARMOR.isActivated(wirelessMode)) {
                handlers.add(new WirelessHandler(inventory.armor, NOT_EMPTY));
            }
            if (WirelessType.CURIOS.isActivated(wirelessMode) && FluxNetworks.isCuriosLoaded()) {
                handlers.add(new WirelessHandler(CuriosIntegration.getFlatStacks(player), NOT_EMPTY));
            }
            if (!handlers.isEmpty()) {
                players.put(player, handlers);
            }
        }
        return players;
    }

    private record WirelessHandler(
            Iterable<ItemStack> stacks,
            Predicate<ItemStack> validator) {

        private long chargeItems(long remaining, boolean simulate) {
            if (remaining <= 0) {
                return 0;
            }
            for (ItemStack stack : stacks) {
                IItemEnergyConnector connector;
                if (!validator.test(stack) || (connector = EnergyUtils.getConnector(stack)) == null) {
                    continue;
                }
                try {
                    if (!connector.canSendTo(stack)) {
                        continue;
                    }
                    long accepted = Math.min(remaining,
                            Math.max(0, connector.sendTo(remaining, stack, simulate)));
                    remaining -= accepted;
                    if (remaining <= 0) {
                        return 0;
                    }
                } catch (RuntimeException ignored) {
                    // A broken item capability must not abort network ticking.
                }
            }
            return remaining;
        }
    }
}
