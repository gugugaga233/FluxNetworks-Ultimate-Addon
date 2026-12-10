package sonar.fluxnetworks.common.device;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import sonar.fluxnetworks.common.device.energy.container.BigNumberStateCodec;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** World-level durable state for Ultimate storages that are not loaded in a chunk. */
public final class UltimateFluxStorageSavedData extends SavedData {
    public static final String DATA_NAME = "fluxnetworks_ultimate_storage_states";
    private static final String STATES_KEY = "states";
    private static final String OWNER_KEY = "owner";
    private static final String STATE_KEY = "state";
    private static final int MAX_ENTRIES = 100_000;

    private final Map<UUID, Entry> entries = new HashMap<>();

    public static UltimateFluxStorageSavedData get(ServerLevel level) {
        ServerLevel overworld = level.getServer().getLevel(Level.OVERWORLD);
        if (overworld == null) throw new IllegalStateException("Overworld is unavailable");
        return overworld.getDataStorage().computeIfAbsent(
                UltimateFluxStorageSavedData::load, UltimateFluxStorageSavedData::new, DATA_NAME);
    }

    static UltimateFluxStorageSavedData load(CompoundTag tag) {
        UltimateFluxStorageSavedData data = new UltimateFluxStorageSavedData();
        CompoundTag states = tag.getCompound(STATES_KEY);
        for (String idText : states.getAllKeys()) {
            if (data.entries.size() >= MAX_ENTRIES) break;
            try {
                UUID id = UUID.fromString(idText);
                CompoundTag saved = states.getCompound(idText);
                byte[] encoded = saved.getByteArray(STATE_KEY);
                if (BigNumberStateCodec.isEncoded(encoded)) {
                    data.entries.put(id, new Entry(saved.getString(OWNER_KEY), encoded));
                }
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed entries and keep the rest of the world loadable.
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag states = new CompoundTag();
        for (Map.Entry<UUID, Entry> mapEntry : entries.entrySet()) {
            byte[] encoded = mapEntry.getValue().snapshot();
            if (encoded == null) continue;
            CompoundTag saved = new CompoundTag();
            saved.putString(OWNER_KEY, mapEntry.getValue().owner);
            saved.putByteArray(STATE_KEY, encoded);
            states.put(mapEntry.getKey().toString(), saved);
        }
        tag.put(STATES_KEY, states);
        return tag;
    }

    public UUID attach(UUID requestedId, String owner, UltimateFluxStorageHandler handler) {
        if (handler == null) throw new IllegalArgumentException("Ultimate handler is required");
        String safeOwner = owner == null ? "" : owner;
        UUID id = requestedId;
        Entry entry = id == null ? null : entries.get(id);

        // A copied block must not alias the original block's durable energy.
        if (entry != null && !entry.owner.equals(safeOwner)) {
            byte[] source = entry.snapshot();
            if (source != null) handler.restoreEncodedState(source);
            id = null;
            entry = null;
        }

        if (entry == null) {
            if (entries.size() >= MAX_ENTRIES) {
                throw new IllegalStateException("Too many Ultimate Flux Storage SavedData entries");
            }
            do {
                if (id == null) id = UUID.randomUUID();
            } while (entries.containsKey(id));
            entry = new Entry(safeOwner, null);
            entries.put(id, entry);
            setDirty();
        } else {
            if (entry.liveHandler != null && entry.liveHandler != handler) {
                entry.snapshot();
                entry.liveHandler.setStateChangeListener(null);
            }
            if (entry.encodedState != null) {
                handler.restoreEncodedState(entry.encodedState);
                entry.encodedRevision = handler.getStateRevision();
            }
        }

        entry.owner = safeOwner;
        entry.liveHandler = handler;
        handler.setStateChangeListener(this::setDirty);
        return id;
    }

    public void detach(UUID id, UltimateFluxStorageHandler handler) {
        if (id == null) return;
        Entry entry = entries.get(id);
        if (entry == null || entry.liveHandler != handler) return;
        long previousRevision = entry.encodedRevision;
        entry.snapshot();
        if (entry.encodedRevision != previousRevision) setDirty();
        handler.setStateChangeListener(null);
        entry.liveHandler = null;
    }

    public void remove(UUID id, UltimateFluxStorageHandler handler) {
        if (id == null) return;
        Entry entry = entries.get(id);
        if (entry == null || entry.liveHandler != null && entry.liveHandler != handler) return;
        if (entry.liveHandler != null) entry.liveHandler.setStateChangeListener(null);
        entries.remove(id);
        setDirty();
    }

    public boolean contains(UUID id) {
        return id != null && entries.containsKey(id);
    }

    private static final class Entry {
        private String owner;
        private byte[] encodedState;
        private long encodedRevision = Long.MIN_VALUE;
        private UltimateFluxStorageHandler liveHandler;

        private Entry(String owner, byte[] encodedState) {
            this.owner = owner == null ? "" : owner;
            this.encodedState = encodedState;
        }

        private byte[] snapshot() {
            if (liveHandler != null
                    && (encodedState == null || encodedRevision != liveHandler.getStateRevision())) {
                encodedState = liveHandler.snapshotEncodedState();
                encodedRevision = liveHandler.getStateRevision();
            }
            return encodedState;
        }
    }
}
