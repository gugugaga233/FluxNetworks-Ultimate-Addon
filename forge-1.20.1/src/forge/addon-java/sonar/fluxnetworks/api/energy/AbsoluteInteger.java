package sonar.fluxnetworks.api.energy;

import java.math.BigInteger;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;

/**
 * Non-negative integer using the same base-2^63 digit layout as BigNumber's
 * exponent. Layers are allocated lazily and grow with the represented integer;
 * BigNumber's coefficient precision window does not apply here.
 */
public final class AbsoluteInteger implements Comparable<AbsoluteInteger> {

    public enum Distance {
        EQUAL,
        THIS_ONE_HIGHER,
        OTHER_ONE_HIGHER,
        THIS_AT_LEAST_TWO_HIGHER,
        OTHER_AT_LEAST_TWO_HIGHER
    }

    private static final int LEGACY_LAYER_COUNT = 4;
    // BigNumber still uses these values to size its local exponent rollover window.
    static final int DIGIT_CAPACITY = BigNumber.DIGITS_SIZE * LEGACY_LAYER_COUNT;
    static final long BINARY_CAPACITY_BITS = (long) DIGIT_CAPACITY * 63L;
    private static final int MAX_EXACT_BITS = 4096;
    private long[][] layers = new long[0][];
    private int[] nonZeroCounts = new int[0];
    private int highestPosition = -1;

    public AbsoluteInteger() {
    }

    public static AbsoluteInteger parse(String decimal) {
        String value = normalizeDecimal(decimal);

        int firstNonZero = 0;
        while (firstNonZero < value.length() && value.charAt(firstNonZero) == '0') firstNonZero++;
        AbsoluteInteger result = new AbsoluteInteger();
        if (firstNonZero == value.length()) return result;
        value = value.substring(firstNonZero);

        int capacity = value.length() / 18 + 2;
        long[] parsed = new long[Math.max(1, capacity)];
        int used = 1;
        for (int character = 0; character < value.length(); character++) {
            long carry = value.charAt(character) - '0';
            for (int position = 0; position < used; position++) {
                long current = parsed[position];
                long productLow = current * 10L;
                long productHigh = Math.multiplyHigh(current, 10L);
                long lowWithCarry = productLow + carry;
                if (Long.compareUnsigned(lowWithCarry, productLow) < 0) productHigh++;
                parsed[position] = lowWithCarry & BigNumber.DIGIT_MAX;
                carry = productHigh * 2L + (lowWithCarry >>> 63);
            }
            if (carry != 0) {
                if (used == parsed.length) {
                    parsed = Arrays.copyOf(parsed, Math.addExact(used, 16));
                }
                parsed[used++] = carry;
            }
        }
        for (int position = 0; position < used; position++) result.set(position, parsed[position]);
        return result;
    }

    private static String normalizeDecimal(String input) {
        if (input == null) throw new IllegalArgumentException("energy level is required");
        String value = input.trim();
        if (value.isEmpty()) throw new IllegalArgumentException("energy level is required");

        int exponentMarker = -1;
        int decimalPoint = -1;
        int mantissaEnd = value.length();
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == 'e' || character == 'E') {
                if (exponentMarker >= 0) throw invalidEnergyLevel();
                exponentMarker = index;
                mantissaEnd = index;
            } else if (index < mantissaEnd && character == '.') {
                if (decimalPoint >= 0) throw invalidEnergyLevel();
                decimalPoint = index;
            } else if (index < mantissaEnd && (character < '0' || character > '9')) {
                throw invalidEnergyLevel();
            }
        }
        if (mantissaEnd == 0 || (decimalPoint == 0 && mantissaEnd == 1)) throw invalidEnergyLevel();

        StringBuilder digitsBuilder = new StringBuilder(mantissaEnd);
        for (int index = 0; index < mantissaEnd; index++) {
            char character = value.charAt(index);
            if (character != '.') digitsBuilder.append(character);
        }
        if (digitsBuilder.isEmpty()) throw invalidEnergyLevel();

        int firstNonZero = 0;
        while (firstNonZero < digitsBuilder.length() && digitsBuilder.charAt(firstNonZero) == '0') firstNonZero++;
        if (firstNonZero == digitsBuilder.length()) {
            if (exponentMarker >= 0) parseScientificExponent(value, exponentMarker + 1, 0);
            return "0";
        }

        long fractionDigits = decimalPoint < 0 ? 0L : mantissaEnd - decimalPoint - 1L;
        long scientificExponent = exponentMarker < 0
                ? 0L
                : parseScientificExponent(value, exponentMarker + 1, fractionDigits);
        long decimalShift = scientificExponent - fractionDigits;
        String digits = digitsBuilder.substring(firstNonZero);

        if (decimalShift >= 0) {
            long resultLength = digits.length() + decimalShift;
            if (resultLength > Integer.MAX_VALUE - 8L) {
                throw new IllegalArgumentException("integer is too large for a JVM string");
            }
            return decimalShift == 0 ? digits : digits + "0".repeat((int) decimalShift);
        }

        long removedDigits = -decimalShift;
        if (removedDigits >= digits.length()) throw invalidEnergyLevel();
        int integerLength = digits.length() - (int) removedDigits;
        for (int index = integerLength; index < digits.length(); index++) {
            if (digits.charAt(index) != '0') throw invalidEnergyLevel();
        }
        return digits.substring(0, integerLength);
    }

    private static long parseScientificExponent(String value, int start, long fractionDigits) {
        if (start >= value.length()) throw invalidEnergyLevel();
        boolean negative = false;
        char sign = value.charAt(start);
        if (sign == '+' || sign == '-') {
            negative = sign == '-';
            start++;
        }
        if (start >= value.length()) throw invalidEnergyLevel();
        while (start < value.length() && value.charAt(start) == '0') start++;
        if (start == value.length()) return 0L;

        long limit = Integer.MAX_VALUE - 8L + fractionDigits;
        long exponent = 0L;
        for (int index = start; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character < '0' || character > '9') throw invalidEnergyLevel();
            int digit = character - '0';
            if (exponent > (limit - digit) / 10L) {
                if (negative) throw invalidEnergyLevel();
                throw new IllegalArgumentException("integer is too large for a JVM string");
            }
            exponent = exponent * 10L + digit;
        }
        return negative ? -exponent : exponent;
    }

    private static IllegalArgumentException invalidEnergyLevel() {
        return new IllegalArgumentException(
                "energy level must be a non-negative integer or exact scientific notation");
    }

    public boolean isZero() {
        return highestPosition < 0;
    }

    public long getLowDigit() {
        return get(0);
    }

    public AbsoluteInteger copy() {
        AbsoluteInteger copy = new AbsoluteInteger();
        copy.layers = new long[layers.length][];
        copy.nonZeroCounts = nonZeroCounts.clone();
        for (int layer = 0; layer < layers.length; layer++) {
            if (layers[layer] != null) copy.layers[layer] = layers[layer].clone();
        }
        copy.highestPosition = highestPosition;
        return copy;
    }

    public void increment() {
        for (int position = 0; position < Integer.MAX_VALUE; position++) {
            long current = get(position);
            if (current != BigNumber.DIGIT_MAX) {
                set(position, current + 1);
                return;
            }
            set(position, 0);
        }
        throw new IllegalStateException("absolute integer exceeds JVM index range");
    }

    void addPowerOfTwo(long binaryPower) {
        if (binaryPower < 0 || binaryPower / 63L >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("absolute integer exceeds JVM index range");
        }
        int position = (int) (binaryPower / 63L);
        long amount = 1L << (int) (binaryPower % 63L);
        while (position < Integer.MAX_VALUE) {
            long current = get(position);
            long available = BigNumber.DIGIT_MAX - current;
            if (amount <= available) {
                set(position, current + amount);
                return;
            }
            set(position, amount - available - 1L);
            amount = 1L;
            position++;
        }
        throw new IllegalArgumentException("absolute integer exceeds JVM index range");
    }

    void addDigits(long[] amount, int offset, int length, long initialCarry) {
        int source = offset;
        int end = offset + length;
        int position = 0;
        long carry = initialCarry;
        while (source < end || carry != 0) {
            long current = get(position);
            long incoming = source < end ? amount[source] : 0L;
            long available = BigNumber.DIGIT_MAX - current;
            long next;
            if (carry == 0) {
                if (incoming <= available) {
                    next = current + incoming;
                } else {
                    next = incoming - available - 1L;
                    carry = 1L;
                }
            } else if (incoming < available) {
                next = current + incoming + 1L;
                carry = 0L;
            } else {
                next = incoming - available;
                carry = 1L;
            }
            set(position, next);
            source++;
            position++;
        }
    }

    /** Adds another non-negative base-2^63 integer without expanding it. */
    public void add(AbsoluteInteger other) {
        if (other == null || other.isZero()) return;

        int maximumPosition = Math.max(highestPosition, other.highestPosition);
        long carry = 0;
        for (int position = 0; position <= maximumPosition || carry != 0; position++) {
            long current = get(position);
            long incoming = other.get(position);
            long available = BigNumber.DIGIT_MAX - current;
            long next;
            if (carry == 0) {
                if (incoming <= available) {
                    next = current + incoming;
                } else {
                    next = incoming - available - 1L;
                    carry = 1;
                }
            } else if (incoming < available) {
                next = current + incoming + 1L;
                carry = 0;
            } else {
                next = incoming - available;
                carry = 1;
            }
            set(position, next);
        }
    }

    /** Adds a finite positive transfer amount directly to the exact digit array. */
    public void add(long amount) {
        if (amount <= 0) return;
        int position = 0;
        long carry = amount;
        while (carry != 0) {
            long current = get(position);
            long available = BigNumber.DIGIT_MAX - current;
            if (carry <= available) {
                set(position, current + carry);
                return;
            }
            set(position, carry - available - 1L);
            carry = 1L;
            position++;
        }
    }

    /** Subtracts another exact non-negative integer. */
    public void subtract(AbsoluteInteger other) {
        if (other == null || other.isZero()) return;
        if (compareTo(other) < 0) {
            throw new ArithmeticException("absolute integer subtraction underflow");
        }

        long borrow = 0L;
        int maximumPosition = highestPosition;
        for (int position = 0; position <= maximumPosition; position++) {
            long current = get(position);
            long incoming = other.get(position);
            long next;
            if (borrow == 0L) {
                if (current >= incoming) {
                    next = current - incoming;
                } else {
                    next = BigNumber.DIGIT_MAX - incoming + current + 1L;
                    borrow = 1L;
                }
            } else if (current > incoming) {
                next = current - incoming - 1L;
                borrow = 0L;
            } else {
                next = BigNumber.DIGIT_MAX - incoming + current;
                borrow = 1L;
            }
            set(position, next);
        }
        if (borrow != 0L) throw new IllegalStateException("absolute integer borrow underflow");
    }

    /** Returns an exact product by a non-negative primitive factor. */
    public AbsoluteInteger multiply(long multiplier) {
        if (multiplier < 0L) throw new IllegalArgumentException("multiplier must be non-negative");
        if (multiplier == 0L || isZero()) return new AbsoluteInteger();
        if (multiplier == 1L) return copy();

        AbsoluteInteger result = new AbsoluteInteger();
        long carry = 0L;
        for (int position = 0; position <= highestPosition; position++) {
            long digit = get(position);
            long productLow = digit * multiplier;
            long productHigh = Math.multiplyHigh(digit, multiplier);
            long lowDigit = productLow & BigNumber.DIGIT_MAX;
            long sum = lowDigit + carry;
            long radixCarry = sum < 0L ? 1L : 0L;
            result.set(position, sum & BigNumber.DIGIT_MAX);
            carry = (productHigh << 1) + (productLow >>> 63) + radixCarry;
        }
        if (carry != 0L) result.set(highestPosition + 1, carry);
        return result;
    }

    /** Exact quotient and primitive remainder for a positive small divisor. */
    public Division divideAndRemainder(long divisor) {
        if (divisor <= 0L) throw new IllegalArgumentException("divisor must be positive");
        if (isZero()) return new Division(new AbsoluteInteger(), 0L);

        AbsoluteInteger quotient = new AbsoluteInteger();
        long remainder = 0L;
        for (int position = highestPosition; position >= 0; position--) {
            long source = get(position);
            long quotientDigit = 0L;
            for (int bit = 62; bit >= 0; bit--) {
                long shifted = (remainder << 1) | ((source >>> bit) & 1L);
                if (Long.compareUnsigned(shifted, divisor) >= 0) {
                    remainder = shifted - divisor;
                    quotientDigit |= 1L << bit;
                } else {
                    remainder = shifted;
                }
            }
            quotient.set(position, quotientDigit);
        }
        return new Division(quotient, remainder);
    }

    public record Division(AbsoluteInteger quotient, long remainder) {
    }

    /** Saturating projection for legacy APIs and UI packets. */
    public long toLongSaturated() {
        if (highestPosition > 0) return Long.MAX_VALUE;
        return get(0);
    }

    /** Saturating projection for legacy APIs and UI packets. */
    public int toIntSaturated() {
        return (int) Math.min(Integer.MAX_VALUE, toLongSaturated());
    }

    /** Returns the finite amount available to an ordinary long-based transfer API. */
    public long quoteChunk(long maximum) {
        if (maximum <= 0 || isZero()) return 0;
        if (highestPosition > 0) return maximum;
        return Math.min(get(0), maximum);
    }

    /**
     * Extracts a finite transfer batch with exact base-2^63 borrowing. This is
     * intended for item, fluid, and legacy energy APIs whose request is a
     * primitive value while the authoritative balance remains absolute.
     */
    public long extractChunk(long maximum) {
        long extracted = quoteChunk(maximum);
        if (extracted <= 0) return 0;

        long low = get(0);
        if (low >= extracted) {
            set(0, low - extracted);
            return extracted;
        }

        long borrowedAmount = extracted - low;
        set(0, BigNumber.DIGIT_MAX - borrowedAmount + 1L);
        int position = 1;
        while (position <= highestPosition && get(position) == 0) {
            set(position, BigNumber.DIGIT_MAX);
            position++;
        }
        if (position > highestPosition) {
            throw new IllegalStateException("absolute integer borrow underflow");
        }
        set(position, get(position) - 1L);
        return extracted;
    }

    public void decrement() {
        if (isZero()) throw new IllegalStateException("energy level is already zero");
        for (int position = 0; position <= highestPosition; position++) {
            long current = get(position);
            if (current != 0) {
                set(position, current - 1);
                return;
            }
            set(position, BigNumber.DIGIT_MAX);
        }
    }

    public Distance distanceFrom(AbsoluteInteger other) {
        int comparison = compareTo(other);
        if (comparison == 0) return Distance.EQUAL;
        AbsoluteInteger larger = comparison > 0 ? this : other;
        AbsoluteInteger smaller = comparison > 0 ? other : this;
        boolean adjacent = larger.isExactlyOneMoreThan(smaller);
        if (comparison > 0) {
            return adjacent ? Distance.THIS_ONE_HIGHER : Distance.THIS_AT_LEAST_TWO_HIGHER;
        }
        return adjacent ? Distance.OTHER_ONE_HIGHER : Distance.OTHER_AT_LEAST_TWO_HIGHER;
    }

    private boolean isExactlyOneMoreThan(AbsoluteInteger smaller) {
        if (highestPosition == 0 && smaller.highestPosition <= 0) {
            long lower = smaller.get(0);
            return lower != BigNumber.DIGIT_MAX && get(0) == lower + 1;
        }

        int pivot = 0;
        int maximumPosition = Math.max(highestPosition, smaller.highestPosition);
        while (pivot <= maximumPosition && smaller.get(pivot) == BigNumber.DIGIT_MAX) {
            if (get(pivot) != 0) return false;
            pivot++;
        }
        if (pivot == Integer.MAX_VALUE) return false;
        if (get(pivot) != smaller.get(pivot) + 1) return false;
        for (int position = pivot + 1; position <= maximumPosition; position++) {
            if (get(position) != smaller.get(position)) return false;
        }
        return true;
    }

    @Override
    public int compareTo(AbsoluteInteger other) {
        if (other == null) return 1;
        if (highestPosition != other.highestPosition) {
            return Integer.compare(highestPosition, other.highestPosition);
        }
        for (int position = highestPosition; position >= 0; position--) {
            int comparison = Long.compareUnsigned(get(position), other.get(position));
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    public String toCalculationString() {
        if (isZero()) return "0";
        if (highestPosition * 63L + 63L <= MAX_EXACT_BITS) return toBigIntegerExact().toString();
        int layer = highestPosition / BigNumber.DIGITS_SIZE;
        int index = highestPosition % BigNumber.DIGITS_SIZE;
        long power = (long) highestPosition * 63L;
        return Long.toString(get(highestPosition)) + " x 2^" + power
                + (countNonZero() > 1 ? " + ..." : "")
                + " [layer=" + layer + ",index=" + index + "]";
    }

    public String toInputString() {
        if (isZero()) return "0";
        if (highestPosition * 63L + 63L > MAX_EXACT_BITS) return toCalculationString();
        return toBigIntegerExact().toString();
    }

    @Override
    public int hashCode() {
        int result = highestPosition;
        for (int layer = 0; layer < layers.length; layer++) {
            if (layers[layer] == null || nonZeroCounts[layer] == 0) continue;
            result = 31 * result + Arrays.hashCode(layers[layer]);
        }
        return result;
    }

    public BigInteger toBigIntegerExact() {
        BigInteger result = BigInteger.ZERO;
        for (int position = highestPosition; position >= 0; position--) {
            long digit = get(position);
            if (digit != 0) result = result.add(BigInteger.valueOf(digit).shiftLeft(position * 63));
        }
        return result;
    }

    public static AbsoluteInteger fromBigInteger(BigInteger value) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException("value must be non-negative");
        }
        AbsoluteInteger result = new AbsoluteInteger();
        if (value.signum() == 0) return result;

        byte[] bytes = value.toByteArray();
        int position = 0;
        int digitBits = 0;
        long digit = 0L;
        for (int index = bytes.length - 1; index >= 0; index--) {
            int nextByte = bytes[index] & 0xFF;
            int availableBits = 63 - digitBits;
            if (availableBits >= Byte.SIZE) {
                digit |= (long) nextByte << digitBits;
                digitBits += Byte.SIZE;
                if (digitBits == 63) {
                    result.set(position++, digit);
                    digit = 0L;
                    digitBits = 0;
                }
            } else {
                int lowMask = (1 << availableBits) - 1;
                digit |= (long) (nextByte & lowMask) << digitBits;
                result.set(position++, digit);
                digit = nextByte >>> availableBits;
                digitBits = Byte.SIZE - availableBits;
            }
        }
        if (digit != 0L) result.set(position, digit);
        return result;
    }

    int highestDigitPosition() {
        return highestPosition;
    }

    long digitAt(int position) {
        return get(position);
    }

    AbsoluteInteger shiftedDigits(int positions) {
        if (positions < 0) throw new IllegalArgumentException("positions must be non-negative");
        AbsoluteInteger result = new AbsoluteInteger();
        for (int position = positions; position <= highestPosition; position++) {
            long value = get(position);
            if (value != 0L) result.set(position - positions, value);
        }
        return result;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        for (int layer = 0; layer < layers.length; layer++) {
            if (layers[layer] == null || nonZeroCounts[layer] == 0) continue;
            CompoundTag layerTag = new CompoundTag();
            for (int index = 0; index < layers[layer].length; index++) {
                if (layers[layer][index] != 0) layerTag.putLong(Integer.toString(index), layers[layer][index]);
            }
            tag.put("layer" + layer, layerTag);
        }
        return tag;
    }

    public static AbsoluteInteger fromTag(CompoundTag tag) {
        AbsoluteInteger result = new AbsoluteInteger();
        if (tag == null) return result;
        for (String layerKey : tag.getAllKeys()) {
            if (!layerKey.startsWith("layer")) continue;
            int layer;
            try {
                layer = Integer.parseInt(layerKey.substring(5));
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (layer < 0 || layer > Integer.MAX_VALUE / BigNumber.DIGITS_SIZE) continue;
            CompoundTag layerTag = tag.getCompound(layerKey);
            for (String key : layerTag.getAllKeys()) {
                try {
                    int index = Integer.parseInt(key);
                    long value = layerTag.getLong(key);
                    if (index >= 0 && index < BigNumber.DIGITS_SIZE && value >= 0) {
                        result.set(layer * BigNumber.DIGITS_SIZE + index, value);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return result;
    }

    static AbsoluteInteger fromLegacyOverflow(CompoundTag tag) {
        AbsoluteInteger result = new AbsoluteInteger();
        readLegacyLayer(result, tag.getCompound("m"), 0);
        readLegacyLayer(result, tag.getCompound("K"), 1);
        readLegacyLayer(result, tag.getCompound("digits"), 2);
        readLegacyLayer(result, tag.getCompound("maxCounter"), 3);
        if (tag.contains("overflow")) {
            result.fillLegacyMaximum();
        } else if (result.isZero() && tag.contains("coefficient")
                && !"0".equals(tag.getString("coefficient"))) {
            // The oldest format used new BigNumber(1) to represent level one.
            result.increment();
        }
        return result;
    }

    private static void readLegacyLayer(AbsoluteInteger result, CompoundTag tag, int layer) {
        for (String key : tag.getAllKeys()) {
            try {
                int index = Integer.parseInt(key);
                long value = tag.getLong(key);
                if (index >= 0 && index < BigNumber.DIGITS_SIZE && value >= 0) {
                    result.set(layer * BigNumber.DIGITS_SIZE + index, value);
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private long get(int position) {
        if (position < 0) return 0;
        int layer = position / BigNumber.DIGITS_SIZE;
        int index = position % BigNumber.DIGITS_SIZE;
        if (layer >= layers.length || layers[layer] == null || index >= layers[layer].length) return 0;
        return layers[layer][index];
    }

    private void set(int position, long value) {
        int layer = position / BigNumber.DIGITS_SIZE;
        int index = position % BigNumber.DIGITS_SIZE;
        if (layer < 0 || value < 0) {
            throw new IllegalArgumentException("invalid absolute-integer digit");
        }
        if (value == 0 && (layer >= layers.length || layers[layer] == null
                || index >= layers[layer].length)) return;
        ensureLayerCapacity(layer);
        if (layers[layer] == null) {
            layers[layer] = new long[Math.min(BigNumber.DIGITS_SIZE, Math.max(16, index + 1))];
        } else if (index >= layers[layer].length) {
            int nextLength = Math.min(
                    BigNumber.DIGITS_SIZE,
                    Math.max(index + 1, Math.max(16, layers[layer].length * 2)));
            layers[layer] = Arrays.copyOf(layers[layer], nextLength);
        }
        long previous = layers[layer][index];
        if (previous == 0 && value != 0) nonZeroCounts[layer]++;
        if (previous != 0 && value == 0) nonZeroCounts[layer]--;
        layers[layer][index] = value;
        if (value != 0 && position > highestPosition) highestPosition = position;
        if (value == 0 && position == highestPosition) updateHighestPosition();
    }

    private void updateHighestPosition() {
        for (int layer = layers.length - 1; layer >= 0; layer--) {
            if (layers[layer] == null || nonZeroCounts[layer] == 0) continue;
            for (int index = layers[layer].length - 1; index >= 0; index--) {
                if (layers[layer][index] != 0) {
                    highestPosition = layer * BigNumber.DIGITS_SIZE + index;
                    return;
                }
            }
        }
        highestPosition = -1;
    }

    private int countNonZero() {
        int total = 0;
        for (int count : nonZeroCounts) total += count;
        return total;
    }

    private void ensureLayerCapacity(int layer) {
        if (layer < layers.length) return;
        int nextLength = Math.max(layer + 1, Math.max(1, layers.length * 2));
        layers = Arrays.copyOf(layers, nextLength);
        nonZeroCounts = Arrays.copyOf(nonZeroCounts, nextLength);
    }

    private void fillLegacyMaximum() {
        ensureLayerCapacity(LEGACY_LAYER_COUNT - 1);
        for (int layer = 0; layer < LEGACY_LAYER_COUNT; layer++) {
            if (layers[layer] == null || layers[layer].length < BigNumber.DIGITS_SIZE) {
                layers[layer] = new long[BigNumber.DIGITS_SIZE];
            }
            Arrays.fill(layers[layer], BigNumber.DIGIT_MAX);
            nonZeroCounts[layer] = BigNumber.DIGITS_SIZE;
        }
        highestPosition = BigNumber.DIGITS_SIZE * LEGACY_LAYER_COUNT - 1;
    }
}
