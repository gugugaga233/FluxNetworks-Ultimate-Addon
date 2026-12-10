package sonar.fluxnetworks.common.device.energy.container;

import io.netty.handler.codec.DecoderException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import sonar.fluxnetworks.api.energy.BigNumber;

/** GUI/container snapshot with a compressed wire format for oversized BigNumber states. */
public class ContainerState {

    public static final int DIGITS_SIZE = 16384;
    private static final int COMPRESSED_MAGIC = 0x464E4342;
    private static final int COMPRESSED_ENTRY_THRESHOLD = 16_384;
    // The observed Ultimate storage can legitimately contain more than 18 MiB
    // of uncompressed NBT. Keep the wire cap smaller than the NBT read cap,
    // while leaving room for future long-array growth.
    private static final int MAX_COMPRESSED_BYTES = 32 * 1024 * 1024;
    private static final long MAX_DECOMPRESSED_NBT_BYTES = 64L * 1024 * 1024;

    private final CompoundTag mTag;

    public ContainerState(CompoundTag tag) {
        this(tag, false);
    }

    private ContainerState(CompoundTag tag, boolean trustedOwnedTag) {
        if (tag == null) {
            this.mTag = new CompoundTag();
        } else {
            this.mTag = trustedOwnedTag ? tag : tag.copy();
        }
    }

    public CompoundTag toTag() { return mTag.copy(); }

    public int M() { return mTag.getInt("M"); }
    public int K() { return mTag.getInt("K"); }
    public int maxCounter() { return mTag.getInt("maxCounter"); }
    public int towerHeight() { return mTag.getInt("towerHeight"); }
    public int version() { return mTag.getInt("version"); }
    public int stateMaxK() { return DIGITS_SIZE; }
    public long digitsFingerprint() { return mTag.getLong("fingerprint"); }

    public long[] digits() {
        long[] arr = new long[DIGITS_SIZE];
        CompoundTag dt = mTag.contains("digits")
                ? mTag.getCompound("digits")
                : mTag.getCompound("big_number").getCompound("digits");
        for (String key : dt.getAllKeys()) {
            try {
                int index = Integer.parseInt(key);
                long value = dt.getLong(key);
                if (index >= 0 && index < DIGITS_SIZE && value >= 0) arr[index] = value;
            } catch (NumberFormatException ignored) {
            }
        }
        return arr;
    }

    public record DigitSummary(int usedSlots, long topDigit, long[] digits) {
        public long progress() { return topDigit; }
    }

    public DigitSummary digitSummary() {
        long[] values = digits();
        int usedSlots = 0;
        long topDigit = 0;
        for (int index = DIGITS_SIZE - 1; index >= 0; index--) {
            if (values[index] != 0) {
                usedSlots = index + 1;
                topDigit = values[index];
                break;
            }
        }
        return new DigitSummary(usedSlots, topDigit, values);
    }

    public static ContainerState fromTag(CompoundTag tag) { return new ContainerState(tag); }

    /**
     * Encodes a complete state for durable NBT storage as one bounded byte array.
     * Keeping the millions of internal entries out of the chunk tag avoids NBT
     * accounting explosions and oversized compound trees during world reload.
     */
    public byte[] toPersistentBytes() {
        byte[] compressed = compress(mTag);
        if (compressed.length > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("Compressed ContainerState exceeds persistent storage limit");
        }
        return compressed;
    }

    /** Restores a state written by {@link #toPersistentBytes()}. */
    public static ContainerState fromPersistentBytes(byte[] compressed) {
        if (compressed == null || compressed.length == 0 || compressed.length > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("Invalid persistent ContainerState length: "
                    + (compressed == null ? -1 : compressed.length));
        }
        return new ContainerState(decompress(compressed), true);
    }

    public static void encode(FriendlyByteBuf buf, ContainerState state) {
        CompoundTag tag = state == null ? new CompoundTag() : state.mTag;
        if (!needsCompression(tag)) {
            buf.writeNbt(tag);
            return;
        }

        byte[] compressed = compress(tag);
        if (compressed.length > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("Compressed ContainerState exceeds network limit");
        }
        buf.writeInt(COMPRESSED_MAGIC);
        buf.writeVarInt(compressed.length);
        buf.writeBytes(compressed);
    }

    /**
     * Writes the exact mutable BigNumber state without first expanding its
     * sparse arrays into hundreds of thousands of named NBT entries. The
     * outer frame is intentionally identical to the existing compressed
     * ContainerState frame so packet routing and fragmentation stay unchanged.
     */
    public static void encodeBigNumber(FriendlyByteBuf buf, BigNumber value) {
        encodeEncodedBigNumber(buf, BigNumberStateCodec.encode(value));
    }

    /** Writes a previously encoded exact state using the established packet frame. */
    public static void encodeEncodedBigNumber(FriendlyByteBuf buf, byte[] compact) {
        if (!BigNumberStateCodec.isEncoded(compact) || compact.length > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("Compact BigNumber state exceeds network limit");
        }
        buf.writeInt(COMPRESSED_MAGIC);
        buf.writeVarInt(compact.length);
        buf.writeBytes(compact);
    }

    public static ContainerState decode(FriendlyByteBuf buf) {
        int readerIndex = buf.readerIndex();
        if (buf.readableBytes() >= Integer.BYTES && buf.readInt() == COMPRESSED_MAGIC) {
            int length = buf.readVarInt();
            if (length < 0 || length > MAX_COMPRESSED_BYTES || length > buf.readableBytes()) {
                throw new DecoderException("Invalid compressed ContainerState length: " + length);
            }
            byte[] compressed = new byte[length];
            buf.readBytes(compressed);
            return new ContainerState(decompress(compressed), true);
        }

        buf.readerIndex(readerIndex);
        return new ContainerState(buf.readNbt(), true);
    }

    /**
     * Decodes either the new direct binary representation or every legacy
     * ContainerState packet and applies it to the existing mutable target.
     */
    public static void decodeBigNumber(FriendlyByteBuf buf, BigNumber target) {
        int readerIndex = buf.readerIndex();
        if (buf.readableBytes() >= Integer.BYTES && buf.readInt() == COMPRESSED_MAGIC) {
            int length = buf.readVarInt();
            if (length < 0 || length > MAX_COMPRESSED_BYTES || length > buf.readableBytes()) {
                throw new DecoderException("Invalid compressed ContainerState length: " + length);
            }
            byte[] encoded = new byte[length];
            buf.readBytes(encoded);
            if (BigNumberStateCodec.isEncoded(encoded)) {
                BigNumberStateCodec.decodeInto(encoded, target);
            } else {
                target.fromContainerState(new ContainerState(decompress(encoded), true));
            }
            return;
        }

        buf.readerIndex(readerIndex);
        target.fromContainerState(new ContainerState(buf.readNbt(), true));
    }

    private static boolean needsCompression(CompoundTag tag) {
        CompoundTag number = tag.contains("big_number")
                ? tag.getCompound("big_number") : tag;
        long entries = 0;
        for (String key : new String[]{"mCount", "kCount", "digitsCount", "maxCounterCount",
                "maxPlus1Count", "maxPlus2Count"}) {
            if (number.contains(key)) entries += Math.max(0, number.getInt(key));
        }
        return entries > COMPRESSED_ENTRY_THRESHOLD || number.contains("energy_level");
    }

    private static byte[] compress(CompoundTag tag) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
            DeflaterOutputStream deflater = new DeflaterOutputStream(
                    bytes, new Deflater(Deflater.BEST_SPEED));
            DataOutputStream output = new DataOutputStream(deflater);
            NbtIo.write(tag, output);
            output.close();
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to compress ContainerState", exception);
        }
    }

    private static CompoundTag decompress(byte[] compressed) {
        try {
            InflaterInputStream inflater = new InflaterInputStream(new ByteArrayInputStream(compressed));
            DataInputStream input = new DataInputStream(inflater);
            CompoundTag tag = NbtIo.read(input, new NbtAccounter(MAX_DECOMPRESSED_NBT_BYTES));
            input.close();
            return tag;
        } catch (IOException exception) {
            throw new DecoderException("Unable to decompress ContainerState", exception);
        }
    }

    public static final StreamCodec STREAM_CODEC = new StreamCodec();

    public static class StreamCodec {
        public void encode(FriendlyByteBuf buf, ContainerState state) { ContainerState.encode(buf, state); }
        public ContainerState decode(FriendlyByteBuf buf) { return ContainerState.decode(buf); }
    }

    public static class Builder {
        private final CompoundTag tag = new CompoundTag();

        public Builder M(int value) { tag.putInt("M", value); return this; }
        public Builder K(int value) { tag.putInt("K", value); return this; }
        public Builder maxCounter(int value) { tag.putInt("maxCounter", value); return this; }
        public Builder towerHeight(int value) { tag.putInt("towerHeight", value); return this; }

        public Builder digits(long[] values) {
            CompoundTag digits = new CompoundTag();
            for (int index = 0; index < values.length; index++) {
                if (values[index] != 0) digits.putLong(String.valueOf(index), values[index]);
            }
            tag.put("digits", digits);
            return this;
        }

        public Builder fingerprint(long value) { tag.putLong("fingerprint", value); return this; }
        public Builder version(long value) { tag.putInt("version", (int) value); return this; }
        public ContainerState build() { return new ContainerState(tag); }
    }
}
