package sonar.fluxnetworks.common.connection;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.server.ServerLifecycleHooks;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.device.*;
import sonar.fluxnetworks.api.network.*;
import sonar.fluxnetworks.common.capability.FluxPlayer;
import sonar.fluxnetworks.common.device.TileFluxDevice;
import sonar.fluxnetworks.common.device.InternalBigNumberTransfer;
import sonar.fluxnetworks.common.device.FluxStorageHandler;
import sonar.fluxnetworks.common.device.FluxControllerHandler;
import sonar.fluxnetworks.api.energy.BigNumber;

import javax.annotation.Nonnull;
import java.lang.reflect.Array;
import java.util.*;

/**
 * The class represents a flux Network on the logical server side.
 */
public class ServerFluxNetwork extends FluxNetwork {

    private static final Comparator<TileFluxDevice> sDescendingOrder =
            (lhs, rhs) -> Integer.compare(rhs.getTransferHandler().getPriority(),
                    lhs.getTransferHandler().getPriority());

    /**
     * See {@link #ANY}
     */
    private static final Class<?>[] sLogicalTypes =
            {IFluxDevice.class, IFluxPlug.class, IFluxPoint.class, IFluxStorage.class, IFluxController.class};

    private final ArrayList<TileFluxDevice>[] mDevices;

    // LinkedList doesn't create large arrays, should be better
    private final LinkedList<TileFluxDevice> mToAdd = new LinkedList<>();
    private final LinkedList<TileFluxDevice> mToRemove = new LinkedList<>();

    private boolean mSortConnections = true;

    private long mBufferLimiter = 0;
    private int mWirelessTimer;
    private long mWirelessDemand;

    private String mPassword;

    {
        @SuppressWarnings("unchecked") final ArrayList<TileFluxDevice>[] devices =
                (ArrayList<TileFluxDevice>[]) Array.newInstance(ArrayList.class, sLogicalTypes.length);
        Arrays.setAll(devices, type -> new ArrayList<>());
        mDevices = devices;
    }

    ServerFluxNetwork() {
    }

    ServerFluxNetwork(int id, String name, int color, @Nonnull SecurityLevel security, @Nonnull Player owner,
                      @Nonnull String password) {
        super(id, name, color, security, owner);
        mPassword = password;
    }

    /*public void addConnections() {
        if (toAdd.isEmpty()) {
            return;
        }
        Iterator<IFluxConnector> iterator = toAdd.iterator();
        while (iterator.hasNext()) {
            IFluxConnector flux = iterator.next();
            FluxCacheType.getValidTypes(flux).forEach(t -> FluxUtils.addWithCheck(getConnections(t), flux));
            MinecraftForge.EVENT_BUS.post(new FluxConnectionEvent.Connected(flux, this));
            iterator.remove();
            sortConnections = true;
        }
    }

    public void removeConnections() {
        if (toRemove.isEmpty()) {
            return;
        }
        Iterator<IFluxConnector> iterator = toRemove.iterator();
        while (iterator.hasNext()) {
            IFluxConnector flux = iterator.next();
            FluxCacheType.getValidTypes(flux).forEach(t -> getConnections(t).removeIf(f -> f == flux));
            iterator.remove();
            sortConnections = true;
        }
    }*/

    private void handleConnectionQueue() {
        TileFluxDevice device;
        while ((device = mToAdd.poll()) != null) {
            for (int type = 0; type < sLogicalTypes.length; type++) {
                if (sLogicalTypes[type].isInstance(device)) {
                    var list = getLogicalDevices(type);
                    assert !list.contains(device);
                    mSortConnections |= list.add(device);
                }
            }
        }
        while ((device = mToRemove.poll()) != null) {
            for (int type = 0; type < sLogicalTypes.length; type++) {
                if (sLogicalTypes[type].isInstance(device)) {
                    var list = getLogicalDevices(type);
                    assert list.contains(device);
                    mSortConnections |= list.remove(device);
                }
            }
        }
        if (mSortConnections) {
            getLogicalDevices(PLUG).sort(sDescendingOrder);
            getLogicalDevices(POINT).sort(sDescendingOrder);
            getLogicalDevices(STORAGE).sort(sDescendingOrder);
            mSortConnections = false;
        }
    }

    @Nonnull
    @Override
    public ArrayList<TileFluxDevice> getLogicalDevices(int logic) {
        return mDevices[logic];
    }

    @Override
    public void onEndServerTick() {
        mStatistics.startProfiling();

        handleConnectionQueue();

        mBufferLimiter = 0;

        List<TileFluxDevice> devices = getLogicalDevices(ANY);
        for (var d : devices) {
            d.getTransferHandler().onCycleStart();
        }

        List<TileFluxDevice> plugs = getLogicalDevices(PLUG);
        List<TileFluxDevice> points = getLogicalDevices(POINT);
        List<TileFluxDevice> storages = getLogicalDevices(STORAGE);

        if (!points.isEmpty() && !plugs.isEmpty()) {
            transferLongPairs(deviceHandlers(plugs, PLUG), deviceHandlers(points, POINT));
        }

        performBigNumberTransfers(plugs, points, storages);

        if (!storages.isEmpty() && (!plugs.isEmpty() || !points.isEmpty())) {
            for (TileFluxDevice storage : storages) {
                TransferHandler storageHandler = storage.getTransferHandler();
                if (!plugs.isEmpty()) {
                    long toInsert = storageHandler.getRequest();
                    if (toInsert > 0) {
                        for (TileFluxDevice plug : plugs) {
                            TransferHandler plugHandler = plug.getTransferHandler();
                            if (isInternalBigNumberPair(plugHandler, storageHandler)) continue;
                            long actual = plugHandler.removeFromBuffer(toInsert);
                            if (actual > 0) {
                                storageHandler.addToBuffer(actual);
                                break;
                            }
                        }
                    }
                }
                if (!points.isEmpty()) {
                    long toExtract = storageHandler.getBuffer();
                    if (toExtract > 0) {
                        for (TileFluxDevice point : points) {
                            TransferHandler pointHandler = point.getTransferHandler();
                            if (isInternalBigNumberPair(pointHandler, storageHandler)) continue;
                            long actual = storageHandler.removeFromBuffer(pointHandler.getRequest());
                            if (actual > 0) pointHandler.addToBuffer(actual);
                        }
                    }
                }
            }
        }

        // Wireless charging is a network service in 1.0.11.  A placed
        // controller still uses the normal controller buffer path above, but
        // a controller-free network charges players directly from its plugs
        // and storages every fourth server tick.
        if (getLogicalDevices(CONTROLLER).isEmpty() && (mWirelessTimer++ & 0x3) == 0) {
            chargeWirelessPlayersFromNetwork();
        }

        long limiter = 0;
        for (var d : devices) {
            TransferHandler h = d.getTransferHandler();
            h.onCycleEnd();
            if (h instanceof InternalBigNumberTransfer bigNumberHandler) {
                BigNumber externalOutput = bigNumberHandler.drainExternalOutputContainer();
                if (!externalOutput.isEmpty()) mStatistics.recordExternalOutput(externalOutput);
            }
            long request = h.getRequest();
            if (h instanceof InternalBigNumberTransfer bigNumberHandler) {
                request = Math.max(request, bigNumberHandler.getBufferContainerRequestLong());
            }
            if (request > 0 && limiter < Long.MAX_VALUE - request) {
                limiter += request;
            } else if (request > 0) {
                limiter = Long.MAX_VALUE;
            }
            if (h.getChange() != 0) {
                d.markEnergyChanged();
            }
        }
        if (getLogicalDevices(CONTROLLER).isEmpty()) {
            mBufferLimiter = saturatingAdd(limiter, mWirelessDemand);
        } else {
            mBufferLimiter = limiter;
        }

        mStatistics.stopProfiling();
    }

    private void performBigNumberTransfers(List<TileFluxDevice> plugs, List<TileFluxDevice> points,
                                           List<TileFluxDevice> storages) {
        List<TransferHandler> ultimatePlugs = internalHandlers(plugs, PLUG);
        List<TransferHandler> ultimatePoints = internalHandlers(points, POINT);
        List<TransferHandler> ultimateStorages = internalHandlers(storages);

        long[] remainingRequests = new long[ultimatePoints.size()];
        for (int i = 0; i < ultimatePoints.size(); i++) {
            TransferHandler point = ultimatePoints.get(i);
            transferRequestedContainers(ultimatePlugs, point);
            remainingRequests[i] = transferRequestedLong(ultimatePlugs, point, point.getRequest());
        }
        for (TransferHandler storage : ultimateStorages) {
            for (TransferHandler plug : ultimatePlugs) {
                transferEntireContainer(plug, storage);
            }
        }
        for (int i = 0; i < ultimatePoints.size(); i++) {
            transferRequestedContainers(ultimateStorages, ultimatePoints.get(i));
            long remaining = remainingRequests[i];
            if (remaining > 0) {
                transferRequestedLong(ultimateStorages, ultimatePoints.get(i), remaining);
            }
        }
    }

    private static List<TransferHandler> internalHandlers(List<TileFluxDevice> devices) {
        return internalHandlers(devices, ANY);
    }

    private static List<TransferHandler> internalHandlers(List<TileFluxDevice> devices, int logicalType) {
        List<TransferHandler> handlers = new ArrayList<>();
        for (TileFluxDevice device : devices) {
            if (logicalType == PLUG && device.getDeviceType() != FluxDeviceType.PLUG) continue;
            if (logicalType == POINT && device.getDeviceType() != FluxDeviceType.POINT) continue;
            TransferHandler handler = device.getTransferHandler();
            if (handler instanceof InternalBigNumberTransfer) handlers.add(handler);
        }
        return handlers;
    }

    private static List<TransferHandler> deviceHandlers(List<TileFluxDevice> devices, int logicalType) {
        List<TransferHandler> handlers = new ArrayList<>();
        for (TileFluxDevice device : devices) {
            if (logicalType == PLUG && device.getDeviceType() != FluxDeviceType.PLUG) continue;
            if (logicalType == POINT && device.getDeviceType() != FluxDeviceType.POINT
                    && !device.getDeviceType().isController()) continue;
            handlers.add(device.getTransferHandler());
        }
        return handlers;
    }

    private void chargeWirelessPlayersFromNetwork() {
        mWirelessDemand = 0;
        if (FluxConfig.defaultLimit <= 0) {
            return;
        }

        List<TileFluxDevice> reservedDevices = new ArrayList<>();
        List<Long> reservedAmounts = new ArrayList<>();
        long[] demandHolder = {0};
        long accepted = FluxControllerHandler.chargeNetworkPlayers(this, FluxConfig.defaultLimit,
                demand -> {
                    demandHolder[0] = demand;
                    return extractWirelessEnergy(demand, reservedDevices, reservedAmounts);
                },
                shortfall -> refundWirelessEnergy(shortfall, reservedDevices, reservedAmounts));
        mWirelessDemand = demandHolder[0];
        if (accepted > 0) {
            mStatistics.recordExternalOutput(BigNumber.valueOf(accepted));
        }
    }

    private long extractWirelessEnergy(long amount, List<TileFluxDevice> reservedDevices,
                                       List<Long> reservedAmounts) {
        if (amount <= 0) {
            return 0;
        }

        long extracted = extractWirelessEnergyFromDevices(
                getLogicalDevices(PLUG), true, amount, reservedDevices, reservedAmounts);
        long remaining = amount - extracted;
        if (remaining > 0) {
            long fromStorages = extractWirelessEnergyFromDevices(
                    getLogicalDevices(STORAGE), false, remaining, reservedDevices, reservedAmounts);
            extracted = saturatingAdd(extracted, fromStorages);
        }
        return extracted;
    }

    private long extractWirelessEnergyFromDevices(List<TileFluxDevice> devices, boolean plugsOnly,
                                                  long amount, List<TileFluxDevice> reservedDevices,
                                                  List<Long> reservedAmounts) {
        if (amount <= 0) {
            return 0;
        }

        long remaining = amount;
        long extracted = 0;
        for (TileFluxDevice device : devices) {
            FluxDeviceType type = device.getDeviceType();
            if (plugsOnly ? type != FluxDeviceType.PLUG : !type.isStorage()) {
                continue;
            }

            TransferHandler handler = device.getTransferHandler();
            long available;
            try {
                available = handler.getBuffer();
            } catch (RuntimeException ignored) {
                continue;
            }
            if (available <= 0) {
                continue;
            }

            long requested = Math.min(remaining, available);
            long actual;
            try {
                actual = Math.min(requested, Math.max(0, handler.removeFromBuffer(requested)));
            } catch (RuntimeException ignored) {
                continue;
            }
            if (actual <= 0) {
                continue;
            }

            reservedDevices.add(device);
            reservedAmounts.add(actual);
            device.markEnergyChanged();
            extracted = saturatingAdd(extracted, actual);
            remaining -= actual;
            if (remaining <= 0) {
                break;
            }
        }
        return extracted;
    }

    private static void refundWirelessEnergy(long amount, List<TileFluxDevice> reservedDevices,
                                             List<Long> reservedAmounts) {
        if (amount <= 0) {
            return;
        }

        long remaining = amount;
        for (int index = reservedDevices.size() - 1; index >= 0 && remaining > 0; index--) {
            long refund = Math.min(remaining, reservedAmounts.get(index));
            if (refund <= 0) {
                continue;
            }
            try {
                TileFluxDevice device = reservedDevices.get(index);
                device.getTransferHandler().addToBuffer(refund);
                device.markEnergyChanged();
            } catch (RuntimeException ignored) {
                // A device becoming invalid during a tick must not abort it.
            }
            remaining -= refund;
        }
    }

    private static long saturatingAdd(long current, long amount) {
        if (amount <= 0) {
            return current;
        }
        return current > Long.MAX_VALUE - amount ? Long.MAX_VALUE : current + amount;
    }

    static void transferLongPairs(List<? extends TransferHandler> sources,
                                  List<? extends TransferHandler> targets) {
        List<TransferHandler> normalSources = new ArrayList<>();
        for (TransferHandler source : sources) {
            if (!(source instanceof InternalBigNumberTransfer)) normalSources.add(source);
        }

        Set<TransferHandler> unavailable = Collections.newSetFromMap(new IdentityHashMap<>());
        TransferSourceCursor allSourceCursor = new TransferSourceCursor(sources, unavailable);
        TransferSourceCursor normalSourceCursor = new TransferSourceCursor(normalSources, unavailable);

        for (TransferHandler target : targets) {
            TransferSourceCursor cursor = target instanceof InternalBigNumberTransfer
                    ? normalSourceCursor : allSourceCursor;
            while (true) {
                long request = target.getRequest();
                if (request <= 0) break;
                TransferHandler source = cursor.current();
                if (source == null) break;
                if (source == target) {
                    cursor.advance();
                    continue;
                }

                long actual = source.removeFromBuffer(request);
                if (actual <= 0) {
                    cursor.markUnavailable();
                    continue;
                }

                target.addToBuffer(actual);
                if (target.getRequest() > 0) cursor.markUnavailable();
            }
        }
    }

    /**
     * Public because the Forge coremod relocates this nested helper into the
     * addon module while the transformed official class still instantiates it.
     */
    public static final class TransferSourceCursor {
        private final List<? extends TransferHandler> sources;
        private final Set<TransferHandler> unavailable;
        private int index;

        public TransferSourceCursor(List<? extends TransferHandler> sources,
                                    Set<TransferHandler> unavailable) {
            this.sources = sources;
            this.unavailable = unavailable;
        }

        public TransferHandler current() {
            while (index < sources.size() && unavailable.contains(sources.get(index))) index++;
            return index < sources.size() ? sources.get(index) : null;
        }

        public void advance() {
            index++;
        }

        public void markUnavailable() {
            TransferHandler source = current();
            if (source != null) unavailable.add(source);
            advance();
        }
    }

    static long transferRequestedLong(List<? extends TransferHandler> sources, TransferHandler targetHandler,
                                      long request) {
        if (request <= 0) return 0;
        long remaining = request;
        for (TransferHandler sourceHandler : sources) {
            if (sourceHandler == targetHandler) continue;
            long actual = sourceHandler.removeFromBuffer(remaining);
            if (actual <= 0) continue;
            targetHandler.addToBuffer(actual);
            remaining -= actual;
            if (remaining <= 0) return 0;
        }
        return remaining;
    }

    static boolean transferEntireContainer(TransferHandler sourceHandler, TransferHandler targetHandler) {
        if (sourceHandler == targetHandler) return false;
        if (sourceHandler.getBuffer() <= 0) return false;
        InternalBigNumberTransfer source = (InternalBigNumberTransfer) sourceHandler;
        InternalBigNumberTransfer target = (InternalBigNumberTransfer) targetHandler;
        BigNumber available = source.getBufferContainer();
        if (available.isEmpty()) return false;
        BigNumber actual = source.removeFromBufferContainer(available);
        if (actual.isEmpty()) return false;
        target.addToBufferContainer(actual);
        return true;
    }

    static void transferRequestedContainers(List<? extends TransferHandler> sources,
                                            TransferHandler targetHandler) {
        InternalBigNumberTransfer target = (InternalBigNumberTransfer) targetHandler;
        for (TransferHandler sourceHandler : sources) {
            if (sourceHandler == targetHandler || sourceHandler.getBuffer() <= 0) continue;
            InternalBigNumberTransfer source = (InternalBigNumberTransfer) sourceHandler;
            BigNumber available = source.getBufferContainer();
            if (available.isEmpty()) continue;
            BigNumber requested = target.getBufferContainerRequest(available);
            if (requested == null || requested.signum() <= 0) continue;
            if (requested.compareTo(available) > 0) requested = available;
            BigNumber actual = source.removeFromBufferContainer(requested);
            if (!actual.isEmpty()) target.addToBufferContainer(actual);
        }
    }

    private static boolean isInternalBigNumberPair(TransferHandler first, TransferHandler second) {
        return first instanceof InternalBigNumberTransfer && second instanceof InternalBigNumberTransfer;
    }

    @Override
    public long getBufferLimiter() {
        return mBufferLimiter;
    }

    @Override
    public long addEnergy(long amount, boolean simulate) {
        if (amount <= 0) return 0;
        List<TileFluxDevice> storages = getLogicalDevices(STORAGE);
        for (TileFluxDevice storage : storages) {
            TransferHandler handler = storage.getTransferHandler();
            if (handler instanceof InternalBigNumberTransfer) {
                if (!simulate) {
                    handler.addToBuffer(amount);
                    storage.markEnergyChanged();
                }
                return amount;
            }
        }
        for (TileFluxDevice storage : storages) {
            TransferHandler handler = storage.getTransferHandler();
            long request = handler.getRequest();
            if (request <= 0) continue;
            long accepted = Math.min(amount, request);
            if (!simulate) {
                handler.addToBuffer(accepted);
                storage.markEnergyChanged();
            }
            return accepted;
        }
        return 0;
    }

    @Override
    public long addEnergyRawTick(long amount, boolean simulate) {
        if (amount <= 0) return 0;
        List<RawTickStorage> storages = new ArrayList<>();
        for (TileFluxDevice storage : getLogicalDevices(STORAGE)) {
            TransferHandler handler = storage.getTransferHandler();
            storages.add(new RawTickStorage() {
                @Override
                public long request() {
                    return handler.getRequest();
                }

                @Override
                public boolean canAccept(long accepted) {
                    if (handler instanceof FluxStorageHandler.Ultimate ultimate) {
                        return ultimate.canAddRawTick(accepted);
                    }
                    return !(handler instanceof InternalBigNumberTransfer);
                }

                @Override
                public void commit(long accepted) {
                    handler.commitRawTick(accepted);
                    storage.markEnergyChanged();
                }
            });
        }
        return transferRawTick(amount, simulate, storages);
    }

    public interface RawTickStorage {
        long request();
        boolean canAccept(long amount);
        void commit(long amount);
    }

    static long transferRawTick(long amount, boolean simulate, Iterable<? extends RawTickStorage> storages) {
        if (amount <= 0) return 0;
        long remaining = amount;
        long totalAccepted = 0;
        for (RawTickStorage storage : storages) {
            if (remaining <= 0) break;
            long accepted;
            try {
                accepted = Math.min(remaining, Math.max(0, storage.request()));
                if (accepted <= 0 || !storage.canAccept(accepted)) continue;
                if (!simulate) storage.commit(accepted);
            } catch (RuntimeException ignored) {
                continue;
            }
            totalAccepted = totalAccepted > Long.MAX_VALUE - accepted
                    ? Long.MAX_VALUE : totalAccepted + accepted;
            remaining -= accepted;
        }
        return totalAccepted;
    }

    @Override
    @Deprecated
    public long addEnergyContainerLong(long amount, boolean simulate) {
        return addEnergyRawTick(amount, simulate);
    }

    @Override
    public BigNumber addEnergyContainer(BigNumber amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0) return new BigNumber(0);
        for (TileFluxDevice storage : getLogicalDevices(STORAGE)) {
            TransferHandler handler = storage.getTransferHandler();
            if (!(handler instanceof InternalBigNumberTransfer target)) continue;
            BigNumber accepted = amount.deepCopy();
            if (!simulate) {
                target.addToBufferContainer(accepted);
                getStatistics().recordExternalInput(accepted);
                storage.markEnergyChanged();
            }
            return accepted;
        }
        return new BigNumber(0);
    }

    @Nonnull
    @Override
    public AccessLevel getPlayerAccess(@Nonnull Player player) {
        if (FluxPlayer.isPlayerSuperAdmin(player)) {
            return AccessLevel.SUPER_ADMIN;
        }
        return super.getPlayerAccess(player);
    }

    @Override
    public boolean canPlayerAccess(@Nonnull Player player, @Nonnull String password) {
        if (super.canPlayerAccess(player, password)) {
            return true;
        }
        // password is required if non-public network and non-network member
        return !password.isEmpty() && password.equals(mPassword);
    }

    @Override
    public void onDelete() {
        super.onDelete();
        getLogicalDevices(ANY).forEach(TileFluxDevice::disconnect);
        Arrays.fill(mDevices, null);
        mToAdd.clear();
        mToRemove.clear();
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public boolean enqueueConnectionAddition(@Nonnull TileFluxDevice device) {
        if (device.getDeviceType().isController() && getLogicalDevices(CONTROLLER).size() > 0) {
            return false;
        }
        if (!mToAdd.contains(device) && !getLogicalDevices(ANY).contains(device)) {
            mToAdd.offer(device);
            mToRemove.remove(device);
            mConnectionMap.put(device.getGlobalPos(), device);
            return true;
        }
        return false;
    }

    @Override
    public void enqueueConnectionRemoval(@Nonnull TileFluxDevice device, boolean unload) {
        if (!mToRemove.contains(device) && getLogicalDevices(ANY).contains(device)) {
            mToRemove.offer(device);
            mToAdd.remove(device);
            if (unload) {
                // create a fake device on server side, representing it has ever connected to
                // this network but currently unloaded
                mConnectionMap.put(device.getGlobalPos(), PhantomFluxDevice.makeUnloaded(device));
            } else {
                // remove the tile entity
                mConnectionMap.remove(device.getGlobalPos());
            }
        }
    }

    public void setPassword(@Nonnull String password) {
        mPassword = password;
    }

    public void markSortConnections() {
        mSortConnections = true;
    }

    @Override
    public int changeMembership(@Nonnull Player player, @Nonnull UUID targetUUID, byte type) {
        final AccessLevel access = getPlayerAccess(player);
        boolean editPermission = access.canEdit();
        boolean ownerPermission = access.canDelete();
        // check permission
        if (!editPermission) {
            return FluxConstants.RESPONSE_NO_ADMIN;
        }

        // editing yourself
        final boolean self = player.getUUID().equals(targetUUID);
        // current member in the network
        final NetworkMember current = getMemberByUUID(targetUUID);

        // create new member
        if (type == FluxConstants.MEMBERSHIP_SET_USER && current == null) {
            final Player target = ServerLifecycleHooks.getCurrentServer()
                    .getPlayerList().getPlayer(targetUUID);
            if (target != null) {
                NetworkMember m = NetworkMember.create(target, AccessLevel.USER);
                mMemberMap.put(m.getPlayerUUID(), m);
                return FluxConstants.RESPONSE_SUCCESS;
            } else {
                // the player is offline now
                return FluxConstants.RESPONSE_INVALID_USER;
            }
        } else if (current != null) {
            // super admin can still transfer ownership to self
            if (self && current.getAccessLevel() == AccessLevel.OWNER) {
                return FluxConstants.RESPONSE_INVALID_USER;
            }
            boolean changed = false;
            if (type == FluxConstants.MEMBERSHIP_SET_ADMIN) {
                // we are not owner or super admin
                if (!ownerPermission) {
                    return FluxConstants.RESPONSE_NO_OWNER;
                }
                changed = current.setAccessLevel(AccessLevel.ADMIN);
            } else if (type == FluxConstants.MEMBERSHIP_SET_USER) {
                changed = current.setAccessLevel(AccessLevel.USER);
            } else if (type == FluxConstants.MEMBERSHIP_CANCEL_MEMBERSHIP) {
                changed = mMemberMap.remove(targetUUID) != null;
            } else if (type == FluxConstants.MEMBERSHIP_TRANSFER_OWNERSHIP) {
                if (!ownerPermission) {
                    return FluxConstants.RESPONSE_NO_OWNER;
                }
                getAllMembers().forEach(f -> {
                    if (f.getAccessLevel().canDelete()) {
                        f.setAccessLevel(AccessLevel.USER);
                    }
                });
                mOwnerUUID = targetUUID;
                current.setAccessLevel(AccessLevel.OWNER);
                changed = true;
            }
            return changed ? FluxConstants.RESPONSE_SUCCESS : FluxConstants.RESPONSE_INVALID_USER;
        } else if (type == FluxConstants.MEMBERSHIP_TRANSFER_OWNERSHIP) {
            if (!ownerPermission) {
                return FluxConstants.RESPONSE_NO_OWNER;
            }
            // super admin can still transfer ownership to self
            if (self && access == AccessLevel.OWNER) {
                return FluxConstants.RESPONSE_INVALID_USER;
            }
            Player target = ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayer(targetUUID);
            // is online
            if (target != null) {
                getAllMembers().forEach(f -> {
                    if (f.getAccessLevel().canDelete()) {
                        f.setAccessLevel(AccessLevel.USER);
                    }
                });
                NetworkMember m = NetworkMember.create(target, AccessLevel.OWNER);
                mMemberMap.put(m.getPlayerUUID(), m);
                mOwnerUUID = targetUUID;
                return FluxConstants.RESPONSE_SUCCESS;
            } else {
                return FluxConstants.RESPONSE_INVALID_USER;
            }
        } else {
            return FluxConstants.RESPONSE_INVALID_USER;
        }
    }

    @Override
    public void writeCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.writeCustomTag(tag, type);
        if (type == FluxConstants.NBT_SAVE_ALL) {
            tag.putString("password", mPassword);
        }
    }

    @Override
    public void readCustomTag(@Nonnull CompoundTag tag, byte type) {
        super.readCustomTag(tag, type);
        mPassword = tag.getString("password");
    }

    /*private void addToLite(IFluxDevice flux) {
        Optional<IFluxDevice> c = all_connectors.getValue().stream().filter(f -> f.getCoords().equals(flux.getCoords
        ())).findFirst();
        if (c.isPresent()) {
            changeChunkLoaded(flux, true);
        } else {
            SimpleFluxDevice lite = new SimpleFluxDevice(flux);
            all_connectors.getValue().add(lite);
        }
    }

    private void removeFromLite(IFluxDevice flux) {
        all_connectors.getValue().removeIf(f -> f.getCoords().equals(flux.getCoords()));
    }

    private void changeChunkLoaded(IFluxDevice flux, boolean chunkLoaded) {
        Optional<IFluxDevice> c = all_connectors.getValue().stream().filter(f -> f.getCoords().equals(flux.getCoords
        ())).findFirst();
        c.ifPresent(fluxConnector -> fluxConnector.setChunkLoaded(chunkLoaded));
    }

    @Override
    public void addNewMember(String name) {
        NetworkMember a = NetworkMember.createMemberByUsername(name);
        if (network_players.getValue().stream().noneMatch(f -> f.getPlayerUUID().equals(a.getPlayerUUID()))) {
            network_players.getValue().add(a);
        }
    }

    @Override
    public void removeMember(UUID uuid) {
        network_players.getValue().removeIf(p -> p.getPlayerUUID().equals(uuid) && !p.getAccessPermission().canDelete
        ());
    }*/
}
