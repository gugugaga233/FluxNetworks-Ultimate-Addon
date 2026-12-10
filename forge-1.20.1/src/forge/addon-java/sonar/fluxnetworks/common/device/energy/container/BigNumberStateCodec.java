package sonar.fluxnetworks.common.device.energy.container;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.zip.InflaterInputStream;
import sonar.fluxnetworks.api.energy.AbsoluteInteger;
import sonar.fluxnetworks.api.energy.BigNumber;

/**
 * Compact exact codec for the patched BigNumber implementation.
 *
 * <p>The legacy state codec first expanded every sparse exponent digit into an
 * individual named NBT entry. Large Ultimate values therefore allocated and
 * hashed hundreds of thousands of strings and tags whenever a chunk was saved
 * or a GUI was opened. This codec snapshots the same private arrays directly,
 * preserves every digit, and writes dense or sparse binary arrays depending on
 * which representation is smaller.</p>
 */
public final class BigNumberStateCodec {

    private static final int MAGIC = 0x55465342; // UFSB
    private static final int COMPRESSED_VERSION = 1;
    private static final int RAW_VERSION = 2;
    private static final int MAX_ENCODED_BYTES = 32 * 1024 * 1024;
    private static final long MAX_INFLATED_BYTES = 96L * 1024 * 1024;
    private static final int MAX_BIG_ARRAY_LENGTH = 1 << 20;
    private static final int MAX_ABSOLUTE_LAYERS = 32_768;
    private static final int MAX_ABSOLUTE_LAYER_LENGTH = BigNumber.DIGITS_SIZE;
    private static final long MAX_TOTAL_LONGS = 8L * 1024 * 1024;
    private static final int MAX_BIG_INTEGER_BYTES = 4 * 1024 * 1024;

    private static final Field COEFFICIENT = field(BigNumber.class, "coefficient");
    private static final Field M = field(BigNumber.class, "m");
    private static final Field K = field(BigNumber.class, "K");
    private static final Field DIGITS = field(BigNumber.class, "digits");
    private static final Field MAX_COUNTER = field(BigNumber.class, "maxCounter");
    private static final Field MAX_PLUS_1 = field(BigNumber.class, "maxPlus1");
    private static final Field MAX_PLUS_2 = field(BigNumber.class, "maxPlus2");
    private static final Field ENERGY_LEVEL = field(BigNumber.class, "energyLevel");
    private static final Field M_NON_ZERO = field(BigNumber.class, "mNonZeroCount");
    private static final Field K_NON_ZERO = field(BigNumber.class, "kNonZeroCount");
    private static final Field DIGITS_NON_ZERO = field(BigNumber.class, "digitsNonZeroCount");
    private static final Field MAX_COUNTER_NON_ZERO = field(BigNumber.class, "maxCounterNonZeroCount");
    private static final Field MAX_PLUS_1_NON_ZERO = field(BigNumber.class, "maxPlus1NonZeroCount");
    private static final Field MAX_PLUS_2_NON_ZERO = field(BigNumber.class, "maxPlus2NonZeroCount");
    private static final Field DIGEST_HIGH = field(BigNumber.class, "digestHigh");
    private static final Field DIGEST_LOW = field(BigNumber.class, "digestLow");
    private static final Field DIGEST_DIRTY = field(BigNumber.class, "digestDirty");

    private static final Field ABSOLUTE_LAYERS = field(AbsoluteInteger.class, "layers");
    private static final Field ABSOLUTE_NON_ZERO_COUNTS = field(AbsoluteInteger.class, "nonZeroCounts");
    private static final Field ABSOLUTE_HIGHEST_POSITION = field(AbsoluteInteger.class, "highestPosition");

    private BigNumberStateCodec() {
    }

    public static boolean isEncoded(byte[] bytes) {
        if (bytes == null || bytes.length < Integer.BYTES + 1 || readInt(bytes, 0) != MAGIC) return false;
        int version = bytes[Integer.BYTES] & 0xFF;
        return version == COMPRESSED_VERSION || version == RAW_VERSION;
    }

    public static byte[] encode(BigNumber value) {
        if (value == null) throw new IllegalArgumentException("BigNumber state cannot be null");
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
            DataOutputStream envelope = new DataOutputStream(bytes);
            envelope.writeInt(MAGIC);
            envelope.writeByte(RAW_VERSION);

            // Version 2 deliberately keeps the compact binary body uncompressed.
            // Real late-game states contain mostly high-entropy 63-bit digits, so
            // Deflate saved only a few percent while consuming over 100 ms whenever
            // the GUI was opened. Region/SavedData NBT is compressed by Minecraft
            // itself, while network fragmentation already handles this bounded body.
            DataOutputStream output = envelope;
            writeBigDecimal(output, (BigDecimal) COEFFICIENT.get(value));
            writeLongArray(output, (long[]) M.get(value));
            writeLongArray(output, (long[]) K.get(value));
            writeLongArray(output, (long[]) DIGITS.get(value));
            writeLongArray(output, (long[]) MAX_COUNTER.get(value));
            writeLongArray(output, (long[]) MAX_PLUS_1.get(value));
            writeLongArray(output, (long[]) MAX_PLUS_2.get(value));
            writeAbsoluteInteger(output, (AbsoluteInteger) ENERGY_LEVEL.get(value));
            output.close();

            byte[] encoded = bytes.toByteArray();
            if (encoded.length > MAX_ENCODED_BYTES) {
                throw new IllegalArgumentException("Compact BigNumber state exceeds storage limit");
            }
            return encoded;
        } catch (ReflectiveOperationException | IOException exception) {
            throw new IllegalStateException("Unable to encode compact BigNumber state", exception);
        }
    }

    public static void decodeInto(byte[] encoded, BigNumber target) {
        if (target == null) throw new IllegalArgumentException("BigNumber target cannot be null");
        if (!isEncoded(encoded) || encoded.length > MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException("Invalid compact BigNumber state");
        }

        try {
            int version = encoded[Integer.BYTES] & 0xFF;
            InputStream payload = new ByteArrayInputStream(
                    encoded, Integer.BYTES + 1, encoded.length - Integer.BYTES - 1);
            if (version == COMPRESSED_VERSION) payload = new InflaterInputStream(payload);
            InputStream bounded = new BoundedInputStream(payload, MAX_INFLATED_BYTES);
            DataInputStream input = new DataInputStream(bounded);
            BigDecimal coefficient = readBigDecimal(input);
            ReadBudget budget = new ReadBudget();
            long[] m = readLongArray(input, MAX_BIG_ARRAY_LENGTH, budget);
            long[] k = readLongArray(input, MAX_BIG_ARRAY_LENGTH, budget);
            long[] digits = readLongArray(input, MAX_BIG_ARRAY_LENGTH, budget);
            long[] maxCounter = readLongArray(input, MAX_BIG_ARRAY_LENGTH, budget);
            long[] maxPlus1 = readLongArray(input, MAX_BIG_ARRAY_LENGTH, budget);
            long[] maxPlus2 = readLongArray(input, MAX_BIG_ARRAY_LENGTH, budget);
            AbsoluteInteger energyLevel = readAbsoluteInteger(input, budget);
            if (input.read() != -1) throw new IOException("Trailing compact BigNumber data");
            input.close();

            COEFFICIENT.set(target, coefficient);
            M.set(target, m);
            K.set(target, k);
            DIGITS.set(target, digits);
            MAX_COUNTER.set(target, maxCounter);
            MAX_PLUS_1.set(target, maxPlus1);
            MAX_PLUS_2.set(target, maxPlus2);
            ENERGY_LEVEL.set(target, energyLevel);
            M_NON_ZERO.setInt(target, countNonZero(m));
            K_NON_ZERO.setInt(target, countNonZero(k));
            DIGITS_NON_ZERO.setInt(target, countNonZero(digits));
            MAX_COUNTER_NON_ZERO.setInt(target, countNonZero(maxCounter));
            MAX_PLUS_1_NON_ZERO.setInt(target, countNonZero(maxPlus1));
            MAX_PLUS_2_NON_ZERO.setInt(target, countNonZero(maxPlus2));
            DIGEST_HIGH.setLong(target, 0L);
            DIGEST_LOW.setLong(target, 0L);
            DIGEST_DIRTY.setBoolean(target, true);
        } catch (ReflectiveOperationException | IOException exception) {
            throw new IllegalArgumentException("Unable to decode compact BigNumber state", exception);
        }
    }

    private static void writeBigDecimal(DataOutputStream output, BigDecimal value) throws IOException {
        BigDecimal safe = value == null ? BigDecimal.ZERO : value;
        byte[] unscaled = safe.unscaledValue().toByteArray();
        if (unscaled.length > MAX_BIG_INTEGER_BYTES) {
            throw new IOException("BigNumber coefficient is too large");
        }
        output.writeInt(safe.scale());
        output.writeInt(unscaled.length);
        output.write(unscaled);
    }

    private static BigDecimal readBigDecimal(DataInputStream input) throws IOException {
        int scale = input.readInt();
        int length = input.readInt();
        if (length <= 0 || length > MAX_BIG_INTEGER_BYTES) {
            throw new IOException("Invalid BigNumber coefficient length: " + length);
        }
        byte[] unscaled = new byte[length];
        input.readFully(unscaled);
        return new BigDecimal(new BigInteger(unscaled), scale);
    }

    private static void writeAbsoluteInteger(DataOutputStream output, AbsoluteInteger value)
            throws IOException, IllegalAccessException {
        AbsoluteInteger safe = value == null ? new AbsoluteInteger() : value;
        long[][] layers = (long[][]) ABSOLUTE_LAYERS.get(safe);
        if (layers == null) layers = new long[0][];
        if (layers.length > MAX_ABSOLUTE_LAYERS) {
            throw new IOException("Too many AbsoluteInteger layers: " + layers.length);
        }
        output.writeInt(layers.length);
        for (long[] layer : layers) writeNullableLongArray(output, layer);
    }

    private static AbsoluteInteger readAbsoluteInteger(DataInputStream input, ReadBudget budget)
            throws IOException, IllegalAccessException {
        int layerCount = input.readInt();
        if (layerCount < 0 || layerCount > MAX_ABSOLUTE_LAYERS) {
            throw new IOException("Invalid AbsoluteInteger layer count: " + layerCount);
        }
        long[][] layers = new long[layerCount][];
        int[] nonZeroCounts = new int[layerCount];
        int highestPosition = -1;
        for (int layerIndex = 0; layerIndex < layerCount; layerIndex++) {
            long[] layer = readNullableLongArray(input, MAX_ABSOLUTE_LAYER_LENGTH, budget);
            layers[layerIndex] = layer;
            if (layer == null) continue;
            int count = countNonZero(layer);
            nonZeroCounts[layerIndex] = count;
            if (count != 0) {
                for (int index = layer.length - 1; index >= 0; index--) {
                    if (layer[index] != 0) {
                        highestPosition = layerIndex * BigNumber.DIGITS_SIZE + index;
                        break;
                    }
                }
            }
        }
        AbsoluteInteger result = new AbsoluteInteger();
        ABSOLUTE_LAYERS.set(result, layers);
        ABSOLUTE_NON_ZERO_COUNTS.set(result, nonZeroCounts);
        ABSOLUTE_HIGHEST_POSITION.setInt(result, highestPosition);
        return result;
    }

    private static void writeNullableLongArray(DataOutputStream output, long[] values) throws IOException {
        if (values == null) {
            output.writeInt(-1);
            return;
        }
        writeLongArrayBody(output, values);
    }

    private static void writeLongArray(DataOutputStream output, long[] values) throws IOException {
        writeLongArrayBody(output, values == null ? new long[0] : values);
    }

    private static void writeLongArrayBody(DataOutputStream output, long[] values) throws IOException {
        int nonZero = countNonZero(values);
        boolean dense = (long) nonZero * (Integer.BYTES + Long.BYTES) >= (long) values.length * Long.BYTES;
        output.writeInt(values.length);
        output.writeInt(nonZero);
        output.writeBoolean(dense);
        if (dense) {
            for (long value : values) output.writeLong(value);
        } else {
            for (int index = 0; index < values.length; index++) {
                long value = values[index];
                if (value != 0) {
                    output.writeInt(index);
                    output.writeLong(value);
                }
            }
        }
    }

    private static long[] readNullableLongArray(DataInputStream input, int maximumLength, ReadBudget budget)
            throws IOException {
        int length = input.readInt();
        if (length == -1) return null;
        return readLongArrayBody(input, length, maximumLength, budget);
    }

    private static long[] readLongArray(DataInputStream input, int maximumLength, ReadBudget budget)
            throws IOException {
        return readLongArrayBody(input, input.readInt(), maximumLength, budget);
    }

    private static long[] readLongArrayBody(DataInputStream input, int length, int maximumLength, ReadBudget budget)
            throws IOException {
        if (length < 0 || length > maximumLength) {
            throw new IOException("Invalid compact array length: " + length);
        }
        budget.add(length);
        int nonZero = input.readInt();
        if (nonZero < 0 || nonZero > length) {
            throw new IOException("Invalid compact non-zero count: " + nonZero);
        }
        boolean dense = input.readBoolean();
        long[] values = new long[length];
        if (dense) {
            for (int index = 0; index < length; index++) values[index] = input.readLong();
            if (countNonZero(values) != nonZero) {
                throw new IOException("Dense compact array count mismatch");
            }
        } else {
            int previous = -1;
            for (int entry = 0; entry < nonZero; entry++) {
                int index = input.readInt();
                long value = input.readLong();
                if (index <= previous || index >= length || value == 0) {
                    throw new IOException("Invalid sparse compact array entry");
                }
                values[index] = value;
                previous = index;
            }
        }
        return values;
    }

    private static int countNonZero(long[] values) {
        int count = 0;
        if (values != null) {
            for (long value : values) if (value != 0) count++;
        }
        return count;
    }

    private static int readInt(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) << 24
                | (bytes[offset + 1] & 0xFF) << 16
                | (bytes[offset + 2] & 0xFF) << 8
                | bytes[offset + 3] & 0xFF;
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            if (!field.trySetAccessible()) {
                throw new IllegalStateException("Cannot access " + owner.getName() + '.' + name);
            }
            return field;
        } catch (ReflectiveOperationException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static final class ReadBudget {
        private long longs;

        private void add(int amount) throws IOException {
            longs += amount;
            if (longs > MAX_TOTAL_LONGS) throw new IOException("Compact BigNumber state is too large");
        }
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private long remaining;

        private BoundedInputStream(InputStream input, long maximumBytes) {
            super(input);
            remaining = maximumBytes;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) throw new IOException("Inflated compact state exceeds limit");
            int value = super.read();
            if (value >= 0) remaining--;
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            if (remaining <= 0) throw new IOException("Inflated compact state exceeds limit");
            int allowed = (int) Math.min(length, remaining);
            int read = super.read(bytes, offset, allowed);
            if (read > 0) remaining -= read;
            return read;
        }
    }
}
