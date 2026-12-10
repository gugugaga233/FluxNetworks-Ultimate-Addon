package sonar.fluxnetworks.api.energy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalLong;
import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;

/**
 * BigNumber - 超大规模数值类（long[] 数组版）
 *
 * 设计：coefficient × 10^exponent
 * - coefficient: BigDecimal，范围 [0.1, 10)
 * - exponent: six long-array layers with 65536 base-2^63 digits each
 *
 * 用途：替代 BigInteger，用于 Flux Networks 的能量容器内部存储。
 */
public final class BigNumber implements Comparable<BigNumber> {

    /** One non-zero base-2^63 exponent digit exposed for array-mode editors. */
    public record ExponentDigit(int layer, int index, long digit) {
    }

    /** Non-zero base-2^63 digit counts for the exponent-array layers. */
    public record ExponentLayerUsage(
            int m, int k, int digits, int maxCounter, int maxPlus1, int maxPlus2) {
        public ExponentLayerUsage(int m, int k, int digits, int maxCounter) {
            this(m, k, digits, maxCounter, 0, 0);
        }

        public int total() {
            return m + k + digits + maxCounter + maxPlus1 + maxPlus2;
        }
    }

    // —— 常量 ——
    /**
     * Decimal precision window for coefficient and local-exponent arithmetic.
     * Energy-level storage is exact and does not use this threshold.
     */
    public static final int PRECISION_THRESHOLD = 60;
    public static final int DIGITS_SIZE = 65536;
    public static final int EXPONENT_LAYER_COUNT = 6;
    /** Binary power of the decimal-exponent span represented by one energy level. */
    public static final long ENERGY_LEVEL_EXPONENT_POWER =
            (long) DIGITS_SIZE * EXPONENT_LAYER_COUNT * 63L;
    public static final long DIGIT_MAX = Long.MAX_VALUE;
    public static final int MAX_NESTING_DEPTH = 64;
    private static final int MAX_EXACT_EXPONENT_BITS = 4096;
    /**
     * Heap-safe upper bound for a legacy BigInteger transfer materialization.
     * Larger finite values stay in the existing saturated chunk projection.
     */
    private static final int MAX_EXACT_BIG_INTEGER_TRANSFER_DIGITS = 1_000_000;
    private static final MathContext DISPLAY_COEFFICIENT_CONTEXT =
            new MathContext(8, RoundingMode.HALF_UP);
    /** 基数：2^63。仅用于旧格式投影，不参与正常检索、比较和加减。 */
    public static final BigInteger BASE = BigInteger.ONE.shiftLeft(63);
    /** 1e300 阈值（超过则进入指数阶段） */
    public static final BigDecimal THRESHOLD_1E300 = new BigDecimal("1E300");
    /** 1e300 的 BigInteger */
    public static final BigInteger THRESHOLD_1E300_BI = BigInteger.TEN.pow(300);
    /** 最大 K 值 */
    public static final int MAX_K = 16384;
    private static final BigNumber DOUBLE_MAX = new BigNumber(
            new BigDecimal(Double.toString(Double.MAX_VALUE)), true);
    private static final BigNumber NEGATIVE_DOUBLE_MAX = new BigNumber(
            new BigDecimal(Double.toString(-Double.MAX_VALUE)), true);

    // —— 系数 ——
    private BigDecimal coefficient;

    // —— 指数存储（固定大小数组）——
    private long[] m;
    private long[] K;
    private long[] digits;
    private long[] maxCounter;
    private long[] maxPlus1;
    private long[] maxPlus2;
    /** Exact energy-level index, independent from {@link #PRECISION_THRESHOLD}. */
    private AbsoluteInteger energyLevel = new AbsoluteInteger();

    // —— 非零计数器 ——
    private int mNonZeroCount;
    private int kNonZeroCount;
    private int digitsNonZeroCount;
    private int maxCounterNonZeroCount;
    private int maxPlus1NonZeroCount;
    private int maxPlus2NonZeroCount;

    // —— 摘要缓存 ——
    private long digestHigh;
    private long digestLow;
    private boolean digestDirty;

    // —— 不可变标记 ——
    private final boolean immutable;

    // —— 全局零值（不可变）——
    public static final BigNumber ZERO = new BigNumber(BigDecimal.ZERO, true);

    // —— 构造函数 ——
    public BigNumber(BigDecimal coefficient) {
        this(coefficient, false);
    }

    public BigNumber(BigDecimal coefficient, boolean immutable) {
        if (coefficient == null) {
            throw new IllegalArgumentException("coefficient cannot be null");
        }
        this.immutable = immutable;
        initZero();
        initializeCoefficient(coefficient);
    }

    public BigNumber(double coeff) {
        this(new BigDecimal(Double.toString(coeff)));
    }

    public BigNumber(String coeff) {
        this(new BigDecimal(coeff));
    }

    public BigNumber(long value) {
        this(BigDecimal.valueOf(value));
    }

    /** 从普通整数创建 */
    public static BigNumber valueOf(long value) {
        return new BigNumber(BigDecimal.valueOf(value), false);
    }

    /**
     * Creates coefficient * 10^exponent without expanding the exponent through
     * BigInteger. The normal path writes the low base-2^63 digit directly.
     */
    public static BigNumber scientific(String coefficient, long exponent) {
        if (exponent < 0) throw new IllegalArgumentException("exponent must be non-negative");
        BigNumber result = new BigNumber(coefficient);
        result.addExponent(exponent);
        return result;
    }

    /**
     * Creates coefficient * 10^exponent from an arbitrarily long decimal
     * exponent. Decimal digits are accumulated directly into the base-2^63
     * exponent arrays; this path does not parse through long or BigInteger.
     */
    public static BigNumber scientific(String coefficient, String exponent) {
        BigNumber result = new BigNumber(coefficient);
        result.addExponent(exponent);
        return result;
    }

    /** Creates coefficient * 10^exponent from the exact absolute-integer API. */
    public static BigNumber scientific(String coefficient, AbsoluteInteger exponent) {
        BigNumber result = new BigNumber(coefficient);
        result.addExponent(exponent);
        return result;
    }

    /** Creates an exact positive integer value from the absolute-integer API. */
    public static BigNumber valueOf(AbsoluteInteger value) {
        if (value == null || value.isZero()) return new BigNumber(0);
        return new BigNumber(new BigDecimal(value.toBigIntegerExact()), false);
    }

    /**
     * Creates a value with one explicitly selected exponent digit. This is the
     * stable construction entry point for diagnostics and compatibility mods.
     */
    public static BigNumber fromExponentDigit(String coefficient, int layer, int index, long digit) {
        if (layer < 0 || layer >= EXPONENT_LAYER_COUNT) {
            throw new IllegalArgumentException("layer must be in [0, " + (EXPONENT_LAYER_COUNT - 1) + "]");
        }
        if (index < 0 || index >= DIGITS_SIZE) throw new IllegalArgumentException("index must be in [0, 65535]");
        if (digit < 0) throw new IllegalArgumentException("digit must be in [0, Long.MAX_VALUE]");
        BigDecimal parsed = new BigDecimal(coefficient).stripTrailingZeros();
        BigDecimal absolute = parsed.abs();
        if (parsed.signum() != 0 && (absolute.compareTo(new BigDecimal("0.1")) < 0
                || absolute.compareTo(BigDecimal.TEN) >= 0)) {
            throw new IllegalArgumentException("coefficient must be normalized to [0.1, 10)");
        }
        BigNumber result = new BigNumber(parsed);
        if (digit != 0) {
            switch (layer) {
                case 0 -> result.setM(index, digit);
                case 1 -> result.setK(index, digit);
                case 2 -> result.setDigits(index, digit);
                case 3 -> result.setMaxCounter(index, digit);
                case 4 -> result.setMaxPlus1(index, digit);
                case 5 -> result.setMaxPlus2(index, digit);
                default -> throw new IllegalStateException("unreachable layer");
            }
        }
        return result;
    }

    /**
     * Creates a value from an exponent-array input that may span subsequent
     * base-2^63 slots. For example, {@code 2^63} at slot zero is normalized to
     * digit {@code 1} at slot one instead of overflowing a signed long.
     */
    public static BigNumber fromExponentDigitInput(
            String coefficient, int layer, int index, String digitInput) {
        BigNumber result = fromExponentDigit(coefficient, layer, index, 0);
        result.addExponentDigitInput(layer, index, digitInput);
        return result;
    }

    /**
     * Parses an exponent-array digit from decimal or {@code 2^n} notation.
     */
    public static long parseExponentDigitInput(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("exponent digit is required");
        }
        String value = input.strip();
        int powerMarker = value.indexOf('^');
        if (powerMarker < 0) {
            try {
                long digit = Long.parseLong(value);
                if (digit < 0) throw new NumberFormatException();
                return digit;
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("exponent digit must be 0..Long.MAX_VALUE or 2^0..2^62");
            }
        }
        if (powerMarker != value.lastIndexOf('^') || !value.substring(0, powerMarker).strip().equals("2")) {
            throw new IllegalArgumentException("exponent digit must be 0..Long.MAX_VALUE or 2^0..2^62");
        }
        String exponentText = value.substring(powerMarker + 1).strip();
        if (exponentText.isEmpty()) {
            throw new IllegalArgumentException("exponent digit must be 0..Long.MAX_VALUE or 2^0..2^62");
        }
        int firstNonZero = 0;
        while (firstNonZero < exponentText.length() && exponentText.charAt(firstNonZero) == '0') firstNonZero++;
        String significantExponent = exponentText.substring(firstNonZero);
        if (significantExponent.isEmpty()) return 1L;
        for (int index = 0; index < significantExponent.length(); index++) {
            char character = significantExponent.charAt(index);
            if (character < '0' || character > '9') {
                throw new IllegalArgumentException("exponent digit must be 0..Long.MAX_VALUE or 2^0..2^62");
            }
        }
        if (significantExponent.length() > 2) {
            throw new IllegalArgumentException("exponent digit must be 0..Long.MAX_VALUE or 2^0..2^62");
        }
        int exponent = Integer.parseInt(significantExponent);
        if (exponent > 62) {
            throw new IllegalArgumentException("exponent digit must be 0..Long.MAX_VALUE or 2^0..2^62");
        }
        return 1L << exponent;
    }

    /**
     * Adds a complete non-negative value at an exponent-array slot. Decimal
     * input is split into base-2^63 digits; {@code 2^n} is positioned directly
     * and can carry across slots or into the next energy level.
     */
    public void addExponentDigitInput(int layer, int index, String input) {
        checkMutable();
        if (layer < 0 || layer >= EXPONENT_LAYER_COUNT) {
            throw new IllegalArgumentException("layer must be in [0, " + (EXPONENT_LAYER_COUNT - 1) + "]");
        }
        if (index < 0 || index >= DIGITS_SIZE) {
            throw new IllegalArgumentException("index must be in [0, 65535]");
        }
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("exponent digit is required");
        }
        if (coefficient.signum() == 0) return;
        String value = input.strip();
        int startPosition = layer * DIGITS_SIZE + index;
        int powerMarker = value.indexOf('^');
        if (powerMarker < 0) {
            addExponentDecimalAtPosition(value, startPosition);
            return;
        }
        if (powerMarker != value.lastIndexOf('^') || !value.substring(0, powerMarker).strip().equals("2")) {
            throw invalidSpanningDigit();
        }
        String exponentText = value.substring(powerMarker + 1).strip();
        long startBinaryPower = (long) startPosition * 63L;
        long maximumPower = ENERGY_LEVEL_EXPONENT_POWER + AbsoluteInteger.BINARY_CAPACITY_BITS
                - 1L - startBinaryPower;
        long inputPower = parseBoundedNonNegativeLong(exponentText, maximumPower);
        long totalBinaryPower = startBinaryPower + inputPower;
        if (totalBinaryPower < ENERGY_LEVEL_EXPONENT_POWER) {
            int targetPosition = (int) (totalBinaryPower / 63L);
            long digit = 1L << (int) (totalBinaryPower % 63L);
            addExponentDigitAtPosition(targetPosition, digit);
            return;
        }

        AbsoluteInteger nextLevel = energyLevel.copy();
        nextLevel.addPowerOfTwo(totalBinaryPower - ENERGY_LEVEL_EXPONENT_POWER);
        energyLevel = nextLevel;
        digestDirty = true;
    }

    private static long parseBoundedNonNegativeLong(String input, long maximum) {
        if (input.isEmpty()) throw invalidSpanningDigit();
        int firstNonZero = 0;
        while (firstNonZero < input.length() && input.charAt(firstNonZero) == '0') firstNonZero++;
        for (int i = 0; i < input.length(); i++) {
            char character = input.charAt(i);
            if (character < '0' || character > '9') throw invalidSpanningDigit();
        }
        if (firstNonZero == input.length()) return 0L;
        String significant = input.substring(firstNonZero);
        String limit = Long.toString(maximum);
        if (significant.length() > limit.length()
                || significant.length() == limit.length() && significant.compareTo(limit) > 0) {
            throw invalidSpanningDigit();
        }
        return Long.parseLong(significant);
    }

    private static IllegalArgumentException invalidSpanningDigit() {
        return new IllegalArgumentException(
                "exponent digit must be a non-negative decimal integer or an in-range power of two");
    }

    /** 从 BigInteger 创建 */
    public static BigNumber valueOf(BigInteger value) {
        return new BigNumber(new BigDecimal(value), false);
    }

    private void initZero() {
        this.digestHigh = 0;
        this.digestLow = 0;
        this.digestDirty = false;
    }

    private void initializeCoefficient(BigDecimal value) {
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.signum() == 0) {
            this.coefficient = BigDecimal.ZERO;
            return;
        }

        int decimalExponent = normalized.precision() - normalized.scale() - 1;
        if (decimalExponent > 0) {
            this.coefficient = normalized.scaleByPowerOfTen(-decimalExponent);
            m = new long[1];
            m[0] = decimalExponent;
            mNonZeroCount = 1;
            digestDirty = true;
            return;
        }
        this.coefficient = normalized;
    }

    private void checkMutable() {
        if (immutable) {
            throw new UnsupportedOperationException("Cannot modify immutable BigNumber");
        }
    }

    // ========================================================================
    // 基础访问
    // ========================================================================

    public BigDecimal getCoefficient() { return coefficient; }
    public boolean isImmutable() { return immutable; }
    public boolean isZero() { return coefficient.signum() == 0; }
    public int signum() { return coefficient.signum(); }

    public boolean isMFull() { return mNonZeroCount >= DIGITS_SIZE; }
    public boolean isKFull() { return kNonZeroCount >= DIGITS_SIZE; }
    public boolean isDigitsFull() { return digitsNonZeroCount >= DIGITS_SIZE; }
    public boolean isMaxCounterFull() { return maxCounterNonZeroCount >= DIGITS_SIZE; }
    public boolean isMaxPlus1Full() { return maxPlus1NonZeroCount >= DIGITS_SIZE; }
    public boolean isMaxPlus2Full() { return maxPlus2NonZeroCount >= DIGITS_SIZE; }

    /** Returns all layer usage counters without scanning the exponent arrays. */
    public ExponentLayerUsage getExponentLayerUsage() {
        return new ExponentLayerUsage(
                mNonZeroCount, kNonZeroCount, digitsNonZeroCount, maxCounterNonZeroCount,
                maxPlus1NonZeroCount, maxPlus2NonZeroCount);
    }

    // —— 层访问 ——
    public long getM(int index) {
        if (index < 0 || index >= DIGITS_SIZE || m == null || index >= m.length) return 0L;
        return m[index];
    }
    public long getK(int index) {
        if (index < 0 || index >= DIGITS_SIZE || K == null || index >= K.length) return 0L;
        return K[index];
    }
    public long getDigits(int index) {
        if (index < 0 || index >= DIGITS_SIZE || digits == null || index >= digits.length) return 0L;
        return digits[index];
    }
    public long getMaxCounter(int index) {
        if (index < 0 || index >= DIGITS_SIZE || maxCounter == null || index >= maxCounter.length) return 0L;
        return maxCounter[index];
    }
    public long getMaxPlus1(int index) {
        if (index < 0 || index >= DIGITS_SIZE || maxPlus1 == null || index >= maxPlus1.length) return 0L;
        return maxPlus1[index];
    }
    public long getMaxPlus2(int index) {
        if (index < 0 || index >= DIGITS_SIZE || maxPlus2 == null || index >= maxPlus2.length) return 0L;
        return maxPlus2[index];
    }

    /** Returns the exponent as one array digit when that representation is exact. */
    public Optional<ExponentDigit> getSingleExponentDigit() {
        int nonZeroCount = localExponentDigitCount();
        if (nonZeroCount == 0) return Optional.of(new ExponentDigit(0, 0, 0));
        if (nonZeroCount != 1) return Optional.empty();
        ensureDigestClean();
        int layer = (int) (digestHigh >>> 61);
        int index = (int) ((digestHigh >>> 45) & 0xFFFF);
        return Optional.of(new ExponentDigit(layer, index, getLayerValue(layer, index)));
    }

    public void setM(int index, long value) {
        checkMutable();
        if (index < 0 || index >= DIGITS_SIZE) return;
        requireValidExponentDigit(value);
        long old = getM(index);
        if (old == value) return;
        m = ensureLayerCapacity(0, index + 1);
        if (old == 0 && value != 0) mNonZeroCount++;
        if (old != 0 && value == 0) mNonZeroCount--;
        m[index] = value;
        if (mNonZeroCount == 0) m = null;
        digestDirty = true;
    }
    public void setK(int index, long value) {
        checkMutable();
        if (index < 0 || index >= DIGITS_SIZE) return;
        requireValidExponentDigit(value);
        long old = getK(index);
        if (old == value) return;
        K = ensureLayerCapacity(1, index + 1);
        if (old == 0 && value != 0) kNonZeroCount++;
        if (old != 0 && value == 0) kNonZeroCount--;
        K[index] = value;
        if (kNonZeroCount == 0) K = null;
        digestDirty = true;
    }
    public void setDigits(int index, long value) {
        checkMutable();
        if (index < 0 || index >= DIGITS_SIZE) return;
        requireValidExponentDigit(value);
        long old = getDigits(index);
        if (old == value) return;
        digits = ensureLayerCapacity(2, index + 1);
        if (old == 0 && value != 0) digitsNonZeroCount++;
        if (old != 0 && value == 0) digitsNonZeroCount--;
        digits[index] = value;
        if (digitsNonZeroCount == 0) digits = null;
        digestDirty = true;
    }
    public void setMaxCounter(int index, long value) {
        checkMutable();
        if (index < 0 || index >= DIGITS_SIZE) return;
        requireValidExponentDigit(value);
        long old = getMaxCounter(index);
        if (old == value) return;
        maxCounter = ensureLayerCapacity(3, index + 1);
        if (old == 0 && value != 0) maxCounterNonZeroCount++;
        if (old != 0 && value == 0) maxCounterNonZeroCount--;
        maxCounter[index] = value;
        if (maxCounterNonZeroCount == 0) maxCounter = null;
        digestDirty = true;
    }
    public void setMaxPlus1(int index, long value) {
        checkMutable();
        if (index < 0 || index >= DIGITS_SIZE) return;
        requireValidExponentDigit(value);
        long old = getMaxPlus1(index);
        if (old == value) return;
        maxPlus1 = ensureLayerCapacity(4, index + 1);
        if (old == 0 && value != 0) maxPlus1NonZeroCount++;
        if (old != 0 && value == 0) maxPlus1NonZeroCount--;
        maxPlus1[index] = value;
        if (maxPlus1NonZeroCount == 0) maxPlus1 = null;
        digestDirty = true;
    }
    public void setMaxPlus2(int index, long value) {
        checkMutable();
        if (index < 0 || index >= DIGITS_SIZE) return;
        requireValidExponentDigit(value);
        long old = getMaxPlus2(index);
        if (old == value) return;
        maxPlus2 = ensureLayerCapacity(5, index + 1);
        if (old == 0 && value != 0) maxPlus2NonZeroCount++;
        if (old != 0 && value == 0) maxPlus2NonZeroCount--;
        maxPlus2[index] = value;
        if (maxPlus2NonZeroCount == 0) maxPlus2 = null;
        digestDirty = true;
    }

    private static void requireValidExponentDigit(long value) {
        if (value < 0) throw new IllegalArgumentException("exponent digit must be in [0, Long.MAX_VALUE]");
    }

    // ========================================================================
    // 摘要缓存
    // ========================================================================

    public void ensureDigestClean() {
        if (digestDirty) {
            scanAndUpdateDigest();
            digestDirty = false;
        }
    }

    public void updateDigestDirect(int layer, int index, long value) {
        this.digestDirty = false;
        this.digestHigh = ((long)(layer & 0b111) << 61) | ((long)index << 45);
        this.digestLow = value;
    }

    private void scanAndUpdateDigest() {
        for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0; layer--) {
            long[] values = getLayerOrNull(layer);
            int index = getHighestNonZero(values);
            if (index >= 0) {
                updateDigestDirect(layer, index, values[index]);
                return;
            }
        }
        updateDigestDirect(0, 0, 0);
    }

    private int getHighestNonZero(long[] layer) {
        if (layer == null) return -1;
        for (int i = layer.length - 1; i >= 0; i--) {
            if (layer[i] != 0) return i;
        }
        return -1;
    }

    // ========================================================================
    // 比较
    // ========================================================================

    @Override
    public int compareTo(BigNumber other) {
        if (other == null) return 1;
        int signThis = this.coefficient.signum();
        int signOther = other.coefficient.signum();
        if (signThis != signOther) return Integer.compare(signThis, signOther);
        if (signThis == 0) return 0;

        int levelCmp = this.energyLevel.compareTo(other.energyLevel);
        if (levelCmp != 0) return (signThis < 0) ? -levelCmp : levelCmp;

        this.ensureDigestClean();
        other.ensureDigestClean();

        int cmp = Long.compareUnsigned(this.digestHigh, other.digestHigh);
        if (cmp != 0) return (signThis < 0) ? -cmp : cmp;
        cmp = Long.compareUnsigned(this.digestLow, other.digestLow);
        if (cmp != 0) return (signThis < 0) ? -cmp : cmp;

        // 摘要相同，详细比较
        int expResult = this.compareExponentLevel(other);
        if (expResult != 0) return (signThis < 0) ? -expResult : expResult;
        return this.coefficient.compareTo(other.coefficient);
    }

    public int compareExponentLevel(BigNumber other) {
        if (this.coefficient.signum() == 0 && other.coefficient.signum() == 0) return 0;
        if (this.coefficient.signum() == 0) return -1;
        if (other.coefficient.signum() == 0) return 1;
        int levelCmp = this.energyLevel.compareTo(other.energyLevel);
        if (levelCmp != 0) return levelCmp;
        for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0; layer--) {
            int cmp = compareLayerLevel(this.getLayerOrNull(layer), other.getLayerOrNull(layer));
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private int compareLayerLevel(long[] thisLayer, long[] otherLayer) {
        int thisHighest = getHighestNonZero(thisLayer);
        int otherHighest = getHighestNonZero(otherLayer);
        if (thisHighest > otherHighest + PRECISION_THRESHOLD) return 1;
        if (otherHighest > thisHighest + PRECISION_THRESHOLD) return -1;
        int highest = Math.max(thisHighest, otherHighest);
        for (int i = highest; i >= 0; i--) {
            long thisValue = getArrayValue(thisLayer, i);
            long otherValue = getArrayValue(otherLayer, i);
            int cmp = Long.compareUnsigned(thisValue, otherValue);
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    /**
     * Returns the signed exponent difference when its absolute value is within
     * the precision window. A null result means the difference is larger.
     */
    private Integer smallExponentDifference(BigNumber other) {
        AbsoluteInteger.Distance levelDistance = this.energyLevel.distanceFrom(other.energyLevel);
        if (levelDistance == AbsoluteInteger.Distance.THIS_AT_LEAST_TWO_HIGHER
                || levelDistance == AbsoluteInteger.Distance.OTHER_AT_LEAST_TWO_HIGHER) return null;
        if (levelDistance == AbsoluteInteger.Distance.THIS_ONE_HIGHER) {
            Integer distance = adjacentLevelExponentDistance(this, other);
            return distance;
        }
        if (levelDistance == AbsoluteInteger.Distance.OTHER_ONE_HIGHER) {
            Integer distance = adjacentLevelExponentDistance(other, this);
            return distance == null ? null : -distance;
        }

        int comparison = compareExponentLevel(other);
        if (comparison == 0) return 0;

        // Nearly every energy operation stays in the low decimal-exponent
        // digit. Resolve that case in O(1); the cross-digit borrow walk below
        // is deliberately the last resort for values around a radix boundary.
        if (hasOnlyLowExponentDigit() && other.hasOnlyLowExponentDigit()) {
            long difference = this.getM(0) - other.getM(0);
            if (Math.abs(difference) > PRECISION_THRESHOLD) return null;
            return (int) difference;
        }

        this.ensureDigestClean();
        other.ensureDigestClean();
        long thisPosition = digestHigh >>> 45;
        long otherPosition = other.digestHigh >>> 45;
        long positionDifference = thisPosition >= otherPosition
                ? thisPosition - otherPosition : otherPosition - thisPosition;
        if (positionDifference > 1) return null;

        BigNumber larger = comparison > 0 ? this : other;
        BigNumber smaller = comparison > 0 ? other : this;
        boolean borrow = false;
        long lowDigit = 0;
        int position = 0;

        for (int layer = 0; layer < EXPONENT_LAYER_COUNT; layer++) {
            long[] largerLayer = larger.getLayerOrNull(layer);
            long[] smallerLayer = smaller.getLayerOrNull(layer);
            int length = Math.max(arrayLength(largerLayer), arrayLength(smallerLayer));
            for (int i = 0; i < length; i++, position++) {
                    long a = getArrayValue(largerLayer, i);
                    long b = getArrayValue(smallerLayer, i);
                    long digit;
                    if (!borrow) {
                        if (a >= b) {
                            digit = a - b;
                        } else {
                            digit = Long.MAX_VALUE - (b - a) + 1;
                            borrow = true;
                        }
                    } else if (a > b) {
                        digit = a - b - 1;
                        borrow = false;
                    } else {
                        digit = Long.MAX_VALUE - (b - a);
                    }

                    if (position == 0) {
                        lowDigit = digit;
                    } else if (digit != 0) {
                        return null;
                    }
            }
            if (borrow && length < DIGITS_SIZE) return null;
            position += DIGITS_SIZE - length;
        }

        if (borrow || lowDigit > PRECISION_THRESHOLD) return null;
        int difference = (int) lowDigit;
        return comparison > 0 ? difference : -difference;
    }

    private static Integer adjacentLevelExponentDistance(BigNumber higherLevel, BigNumber lowerLevel) {
        Integer higherLocalExponent = higherLevel.smallLocalDecimalExponent(PRECISION_THRESHOLD);
        if (higherLocalExponent == null) return null;
        Integer lowerBoundaryDistance = lowerLevel.distanceToNextEnergyLevel(PRECISION_THRESHOLD);
        if (lowerBoundaryDistance == null) return null;
        int distance = higherLocalExponent + lowerBoundaryDistance;
        return distance <= PRECISION_THRESHOLD ? distance : null;
    }

    private Integer distanceToNextEnergyLevel(int maximum) {
        if (getM(0) < DIGIT_MAX - maximum + 1) return null;
        for (int layer = 0; layer < EXPONENT_LAYER_COUNT; layer++) {
            long[] values = getLayerOrNull(layer);
            if (values == null || values.length < DIGITS_SIZE) return null;
            int start = layer == 0 ? 1 : 0;
            for (int index = start; index < DIGITS_SIZE; index++) {
                if (values[index] != DIGIT_MAX) return null;
            }
        }
        return (int) (DIGIT_MAX - getM(0) + 1);
    }

    private boolean hasOnlyLowExponentDigit() {
        return kNonZeroCount == 0 && digitsNonZeroCount == 0
                && maxCounterNonZeroCount == 0 && maxPlus1NonZeroCount == 0
                && maxPlus2NonZeroCount == 0
                && (mNonZeroCount == 0 || (mNonZeroCount == 1 && getM(0) != 0));
    }

    public boolean isExponentZero() {
        return mNonZeroCount == 0 && kNonZeroCount == 0
            && digitsNonZeroCount == 0 && maxCounterNonZeroCount == 0
            && maxPlus1NonZeroCount == 0 && maxPlus2NonZeroCount == 0
            && energyLevel.isZero();
    }

    // ========================================================================
    // 加法与减法
    // ========================================================================

    public BigNumber add(BigNumber other) {
        checkMutable();
        if (other == null || other.isZero()) return this;
        if (isZero()) { copyFrom(other); return this; }
        if (this == other) {
            this.coefficient = this.coefficient.multiply(BigDecimal.valueOf(2));
            normalize();
            return this;
        }
        this.ensureDigestClean();
        other.ensureDigestClean();

        // 精确计算指数差，判断是否可以安全跳过精确运算
        Integer diff = smallExponentDifference(other);
        if (diff == null) {
            // 指数差超过阈值：较小者的系数在精度范围内可忽略
            if (compareExponentLevel(other) < 0) {
                copyFrom(other);
            }
            return this;
        }

        // 指数差 ≤ PRECISION_THRESHOLD：精确加法
        int absDiff = Math.abs(diff);
        if (diff < 0) {
            // other 更大：将 this 的系数缩放到 other 的指数尺度后相加
            BigDecimal alignedCoeff = this.coefficient.scaleByPowerOfTen(-absDiff);
            this.coefficient = alignedCoeff.add(other.coefficient);
            copyExponentFrom(other);
        } else {
            // this 更大或相等：直接将 other 的系数缩放后相加
            BigDecimal alignedCoeff = other.coefficient.scaleByPowerOfTen(-absDiff);
            this.coefficient = this.coefficient.add(alignedCoeff);
        }
        normalize();
        return this;
    }

    public BigNumber subtract(BigNumber other) {
        checkMutable();
        if (other == null || other.isZero()) return this;
        if (isZero() || compareTo(other) <= 0) {
            clear();
            return this;
        }
        if (this == other) {
            clear();
            return this;
        }
        this.ensureDigestClean();
        other.ensureDigestClean();

        Integer diff = smallExponentDifference(other);
        if (diff == null) {
            // 指数差超过阈值
            if (compareExponentLevel(other) < 0) {
                // other 远大于 this：this - other ≈ -other，截断为 ZERO
                clear();
            }
            // else: this 远大于 other，结果 ≈ this，无需修改
            return this;
        }

        // 指数差 ≤ PRECISION_THRESHOLD：精确减法
        int absDiff = Math.abs(diff);
        if (diff < 0) {
            // other 更大
            BigDecimal alignedCoeff = this.coefficient.scaleByPowerOfTen(-absDiff);
            this.coefficient = alignedCoeff.subtract(other.coefficient);
            copyExponentFrom(other);
        } else {
            // this 更大或相等
            BigDecimal alignedCoeff = other.coefficient.scaleByPowerOfTen(-absDiff);
            this.coefficient = this.coefficient.subtract(alignedCoeff);
        }
        normalize();
        return this;
    }

    // ========================================================================
    // 归一化
    // ========================================================================

    public void normalize() {
        checkMutable();
        if (coefficient.signum() == 0) {
            clear();
            return;
        }

        int sign = coefficient.signum();
        BigDecimal abs = coefficient.abs();

        while (abs.compareTo(BigDecimal.TEN) >= 0) {
            abs = abs.scaleByPowerOfTen(-1);
            this.incrementExponent();
        }
        while (abs.compareTo(BigDecimal.ONE) < 0) {
            if (isExponentZero()) break;
            abs = abs.multiply(BigDecimal.TEN);
            this.decrementExponent();
        }
        this.coefficient = abs.multiply(BigDecimal.valueOf(sign));
        this.digestDirty = true;
    }

    // ========================================================================
    // 指数递增/递减
    // ========================================================================

    public void incrementExponent() {
        checkMutable();
        if (coefficient.signum() == 0) return;
        for (int layer = 0; layer < EXPONENT_LAYER_COUNT; layer++) {
            if (!incrementLayerIterative(layer)) {
                digestDirty = true;
                return;
            }
        }
        energyLevel.increment();
        digestDirty = true;
    }

    /** Adds a non-negative decimal exponent using the base-2^63 long array. */
    public void addExponent(long amount) {
        checkMutable();
        if (amount < 0) throw new IllegalArgumentException("amount must be non-negative");
        if (amount == 0 || coefficient.signum() == 0) return;

        long current = getM(0);
        long available = DIGIT_MAX - current;
        if (amount <= available) {
            setM(0, current + amount);
            return;
        }

        setM(0, amount - available - 1);
        incrementExponentDigit(1);
    }

    /** Adds a non-negative decimal exponent without narrowing it to a primitive. */
    public void addExponent(String decimalAmount) {
        addExponentDecimalAtPosition(decimalAmount, 0);
    }

    /** Adds an exact absolute exponent without converting it to decimal text. */
    public void addExponent(AbsoluteInteger amount) {
        checkMutable();
        if (amount == null || amount.isZero() || coefficient.signum() == 0) return;

        int localCapacity = DIGITS_SIZE * EXPONENT_LAYER_COUNT;
        int localHighest = Math.min(amount.highestDigitPosition(), localCapacity - 1);
        for (int position = 0; position <= localHighest; position++) {
            long digit = amount.digitAt(position);
            if (digit != 0L) addExponentDigitAtPosition(position, digit);
        }
        if (amount.highestDigitPosition() >= localCapacity) {
            AbsoluteInteger nextLevel = energyLevel.copy();
            nextLevel.add(amount.shiftedDigits(localCapacity));
            energyLevel = nextLevel;
            digestDirty = true;
        }
    }

    private void addExponentDecimalAtPosition(String decimalAmount, int startPosition) {
        checkMutable();
        if (decimalAmount == null) throw new IllegalArgumentException("exponent is required");
        String value = decimalAmount.trim();
        if (value.isEmpty()) throw new IllegalArgumentException("exponent is required");
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                throw new IllegalArgumentException("exponent must be a non-negative decimal integer");
            }
        }
        int firstNonZero = 0;
        while (firstNonZero < value.length() && value.charAt(firstNonZero) == '0') firstNonZero++;
        if (firstNonZero == value.length() || coefficient.signum() == 0) return;
        value = value.substring(firstNonZero);

        int maximumDigits = DIGITS_SIZE * EXPONENT_LAYER_COUNT - startPosition
                + AbsoluteInteger.DIGIT_CAPACITY;
        int capacity = value.length() / 18 + 2;
        if (capacity > maximumDigits) {
            throw new IllegalArgumentException("exponent exceeds BigNumber array capacity");
        }

        long[] parsed = new long[capacity];
        int used = 1;
        for (int character = 0; character < value.length(); character++) {
            long carry = value.charAt(character) - '0';
            for (int position = 0; position < used; position++) {
                long current = parsed[position];
                long productLow = current * 10L;
                long productHigh = Math.multiplyHigh(current, 10L);
                long lowWithCarry = productLow + carry;
                if (Long.compareUnsigned(lowWithCarry, productLow) < 0) productHigh++;
                parsed[position] = lowWithCarry & DIGIT_MAX;
                carry = productHigh * 2L + (lowWithCarry >>> 63);
            }
            if (carry != 0) {
                if (used >= maximumDigits) {
                    throw new IllegalArgumentException("exponent exceeds BigNumber array capacity");
                }
                if (used == parsed.length) parsed = Arrays.copyOf(parsed, Math.min(maximumDigits, used + 16));
                parsed[used++] = carry;
            }
        }
        addExponentDigits(parsed, used, startPosition);
    }

    private void addExponentDigits(long[] amount, int length, int startPosition) {
        long carry = 0;
        int position = startPosition;
        int amountIndex = 0;
        int maximumDigits = DIGITS_SIZE * EXPONENT_LAYER_COUNT;
        while (amountIndex < length || carry != 0) {
            if (position >= maximumDigits) {
                AbsoluteInteger nextLevel = energyLevel.copy();
                nextLevel.addDigits(amount, amountIndex, length - amountIndex, carry);
                energyLevel = nextLevel;
                digestDirty = true;
                return;
            }
            int layerIndex = position / DIGITS_SIZE;
            int digitIndex = position % DIGITS_SIZE;
            long current = getLayerValue(layerIndex, digitIndex);
            long incoming = amountIndex < length ? amount[amountIndex] : 0;
            long available = DIGIT_MAX - current;
            long next;
            if (carry == 0) {
                if (incoming <= available) {
                    next = current + incoming;
                    carry = 0;
                } else {
                    next = incoming - available - 1;
                    carry = 1;
                }
            } else if (incoming < available) {
                next = current + incoming + 1;
                carry = 0;
            } else {
                next = incoming - available;
                carry = 1;
            }
            setLayerValue(layerIndex, digitIndex, next);
            position++;
            amountIndex++;
        }
    }

    private void addExponentDigitAtPosition(int position, long amount) {
        int maximumDigits = DIGITS_SIZE * EXPONENT_LAYER_COUNT;
        while (position < maximumDigits) {
            long current = getLayerValue(position / DIGITS_SIZE, position % DIGITS_SIZE);
            long available = DIGIT_MAX - current;
            if (amount <= available) {
                setLayerValue(position / DIGITS_SIZE, position % DIGITS_SIZE, current + amount);
                return;
            }
            setLayerValue(position / DIGITS_SIZE, position % DIGITS_SIZE, amount - available - 1L);
            amount = 1L;
            position++;
        }
        energyLevel.increment();
        digestDirty = true;
    }

    private void incrementExponentDigit(int position) {
        int maximumDigits = DIGITS_SIZE * EXPONENT_LAYER_COUNT;
        while (position < maximumDigits) {
            int layerIndex = position / DIGITS_SIZE;
            int digitIndex = position % DIGITS_SIZE;
            long value = getLayerValue(layerIndex, digitIndex);
            if (value != DIGIT_MAX) {
                setLayerValue(layerIndex, digitIndex, value + 1);
                return;
            }
            setLayerValue(layerIndex, digitIndex, 0);
            position++;
        }
        energyLevel.increment();
        digestDirty = true;
    }

    private void setLayerValue(int layer, int index, long value) {
        switch (layer) {
            case 0 -> setM(index, value);
            case 1 -> setK(index, value);
            case 2 -> setDigits(index, value);
            case 3 -> setMaxCounter(index, value);
            case 4 -> setMaxPlus1(index, value);
            case 5 -> setMaxPlus2(index, value);
            default -> throw new IllegalArgumentException(
                    "layer must be in [0, " + (EXPONENT_LAYER_COUNT - 1) + "]");
        }
    }

    public void decrementExponent() {
        checkMutable();
        if (coefficient.signum() == 0) {
            throw new IllegalStateException("Cannot decrement exponent of ZERO");
        }
        if (isExponentZero()) {
            throw new IllegalStateException("Exponent is already 0");
        }
        digestDirty = true;

        for (int layer = 0; layer < EXPONENT_LAYER_COUNT; layer++) {
            if (decrementLayer(layer)) {
                for (int lowerLayer = 0; lowerLayer < layer; lowerLayer++) fillLayer(lowerLayer);
                return;
            }
        }
        if (!energyLevel.isZero()) {
            energyLevel.decrement();
            for (int layer = 0; layer < EXPONENT_LAYER_COUNT; layer++) fillLayer(layer);
        }
    }

    private boolean incrementLayerIterative(int layerIndex) {
        long[] layer = getOrCreateLayer(layerIndex);
        int count = getLayerNonZeroCount(layerIndex);
        int idx = 0;
        while (idx < DIGITS_SIZE) {
            if (idx >= layer.length) {
                layer = ensureLayerCapacity(layerIndex, idx + 1);
            }
            long oldVal = layer[idx];
            if (oldVal == Long.MAX_VALUE) {
                layer[idx] = 0;
                count--;
                idx++;
            } else {
                if (oldVal == 0) count++;
                layer[idx] = oldVal + 1;
                setLayerNonZeroCount(layerIndex, count);
                return false;
            }
        }
        setLayerNonZeroCount(layerIndex, 0);
        releaseLazyLayerIfEmpty(layerIndex);
        return true;
    }

    private boolean decrementLayer(int layerIndex) {
        long[] layer = getLayerOrNull(layerIndex);
        if (layer == null) return false;
        int lowest = findLowestNonZero(layer);
        if (lowest < 0) return false;
        int count = getLayerNonZeroCount(layerIndex);
        if (layer[lowest] == 1) count--;
        layer[lowest]--;
        for (int i = 0; i < lowest; i++) {
            if (layer[i] == 0) count++;
            layer[i] = DIGIT_MAX;
        }
        setLayerNonZeroCount(layerIndex, count);
        releaseLazyLayerIfEmpty(layerIndex);
        return true;
    }

    private int findLowestNonZero(long[] layer) {
        for (int i = 0; i < layer.length; i++) {
            if (layer[i] != 0) return i;
        }
        return -1;
    }

    private void fillLayer(int layerIndex) {
        long[] layer = ensureLayerCapacity(layerIndex, DIGITS_SIZE);
        Arrays.fill(layer, DIGIT_MAX);
        setLayerNonZeroCount(layerIndex, DIGITS_SIZE);
    }

    // ========================================================================
    // 复制与转换
    // ========================================================================

    public BigNumber deepCopy() {
        BigNumber copy = new BigNumber(this.coefficient, false);
        copy.m = copyLazyLayer(this.m);
        copy.K = copyLazyLayer(this.K);
        copy.digits = copyLazyLayer(this.digits);
        copy.maxCounter = copyLazyLayer(this.maxCounter);
        copy.maxPlus1 = copyLazyLayer(this.maxPlus1);
        copy.maxPlus2 = copyLazyLayer(this.maxPlus2);
        copy.mNonZeroCount = this.mNonZeroCount;
        copy.kNonZeroCount = this.kNonZeroCount;
        copy.digitsNonZeroCount = this.digitsNonZeroCount;
        copy.maxCounterNonZeroCount = this.maxCounterNonZeroCount;
        copy.maxPlus1NonZeroCount = this.maxPlus1NonZeroCount;
        copy.maxPlus2NonZeroCount = this.maxPlus2NonZeroCount;
        copy.energyLevel = this.energyLevel.copy();
        copy.digestHigh = this.digestHigh;
        copy.digestLow = this.digestLow;
        copy.digestDirty = this.digestDirty;
        return copy;
    }

    private void copyFrom(BigNumber source) {
        checkMutable();
        this.coefficient = source.coefficient;
        this.m = copyLazyLayer(source.m);
        this.K = copyLazyLayer(source.K);
        this.digits = copyLazyLayer(source.digits);
        this.maxCounter = copyLazyLayer(source.maxCounter);
        this.maxPlus1 = copyLazyLayer(source.maxPlus1);
        this.maxPlus2 = copyLazyLayer(source.maxPlus2);
        this.mNonZeroCount = source.mNonZeroCount;
        this.kNonZeroCount = source.kNonZeroCount;
        this.digitsNonZeroCount = source.digitsNonZeroCount;
        this.maxCounterNonZeroCount = source.maxCounterNonZeroCount;
        this.maxPlus1NonZeroCount = source.maxPlus1NonZeroCount;
        this.maxPlus2NonZeroCount = source.maxPlus2NonZeroCount;
        this.energyLevel = source.energyLevel.copy();
        this.digestHigh = source.digestHigh;
        this.digestLow = source.digestLow;
        this.digestDirty = source.digestDirty;
    }

    private void copyExponentFrom(BigNumber source) {
        this.m = copyLazyLayer(source.m);
        this.K = copyLazyLayer(source.K);
        this.digits = copyLazyLayer(source.digits);
        this.maxCounter = copyLazyLayer(source.maxCounter);
        this.maxPlus1 = copyLazyLayer(source.maxPlus1);
        this.maxPlus2 = copyLazyLayer(source.maxPlus2);
        this.mNonZeroCount = source.mNonZeroCount;
        this.kNonZeroCount = source.kNonZeroCount;
        this.digitsNonZeroCount = source.digitsNonZeroCount;
        this.maxCounterNonZeroCount = source.maxCounterNonZeroCount;
        this.maxPlus1NonZeroCount = source.maxPlus1NonZeroCount;
        this.maxPlus2NonZeroCount = source.maxPlus2NonZeroCount;
        this.energyLevel = source.energyLevel.copy();
        this.digestHigh = source.digestHigh;
        this.digestLow = source.digestLow;
        this.digestDirty = source.digestDirty;
    }

    private static long[] copyLazyLayer(long[] source) {
        return source == null ? null : Arrays.copyOf(source, source.length);
    }

    // ========================================================================
    // 到/从 BigInteger
    // ========================================================================

    /**
     * 将 BigNumber 转换为 BigInteger（仅适用于小数值）。
     * 大数会返回饱和值 Long.MAX_VALUE。
     */
    public BigInteger toBigIntegerSaturated() {
        return getEnergy();
    }

    /**
     * Converts this value at a legacy BigInteger capability boundary.
     *
     * Finite values whose decimal exponent can be materialized by the JVM are
     * expanded exactly and truncated toward zero, matching BigInteger energy
     * operations.  Values backed by an energy level or an exponent outside the
     * JVM's addressable BigDecimal scale retain the existing Long.MAX_VALUE
     * chunk projection; ordinary long/int capability semantics are unchanged.
     */
    public BigInteger toBigIntegerTransferValue() {
        if (isZero()) return BigInteger.ZERO;
        if (!energyLevel.isZero()) return getEnergy();
        try {
            int exponent = toBigIntegerExponent().intValueExact();
            long integerDigits = (long) coefficient.precision() - coefficient.scale() + exponent;
            if (integerDigits > MAX_EXACT_BIG_INTEGER_TRANSFER_DIGITS) return getEnergy();
            return coefficient.scaleByPowerOfTen(exponent).toBigInteger();
        } catch (ArithmeticException exception) {
            return getEnergy();
        }
    }

    /**
     * Exact decimal for a concrete integer endpoint. Unlike the legacy
     * projection, this never replaces a symbolic amount with a long chunk.
     */
    public BigDecimal toExactTransferDecimal() {
        if (!energyLevel.isZero()) return null;
        try {
            int exponent = toBigIntegerExponent().intValueExact();
            long scale = (long) coefficient.scale() - exponent;
            long integerDigits = coefficient.precision() - scale;
            // log2(10), rounded upward. BigInteger uses a signed int bit length.
            long maxBits = Math.max(0, integerDigits) * 3322 / 1000;
            if (maxBits >= Integer.MAX_VALUE) return null;
            if (maxBits > 524_288) {
                Runtime runtime = Runtime.getRuntime();
                long available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
                // Allow room for power expansion, arithmetic and byte-array serialization.
                if (maxBits > available / 8) return null;
            }
            return coefficient.scaleByPowerOfTen(exponent);
        } catch (ArithmeticException ignored) {
            return null;
        }
    }

    /** Converts without expanding exponent arrays; overflow is projected to infinity. */
    public double toDoubleSaturated() {
        if (isZero()) return 0.0D;
        if (compareTo(DOUBLE_MAX) > 0) return Double.POSITIVE_INFINITY;
        if (compareTo(NEGATIVE_DOUBLE_MAX) < 0) return Double.NEGATIVE_INFINITY;
        Integer exponent = smallDecimalExponent(400);
        if (exponent == null) {
            return signum() < 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        }
        return coefficient.scaleByPowerOfTen(exponent).doubleValue();
    }

    /**
     * 将 BigNumber 转换为精确的 BigInteger（递归展开指数）。
     * 注意：仅适用于小到中等规模的数，大数会 OOM。
     */
    public BigInteger toBigIntegerExponent() {
        if (!energyLevel.isZero()) {
            throw new ArithmeticException("Energy level is too large to expand exactly: "
                    + energyLevel.toCalculationString());
        }
        int highestBit = highestExponentBit();
        if (highestBit > MAX_EXACT_EXPONENT_BITS) {
            throw new ArithmeticException("Exponent is too large to expand exactly: " + exponentSummary());
        }
        return toLocalBigIntegerExponent();
    }

    private BigInteger toLocalBigIntegerExponent() {
        BigInteger result = BigInteger.ZERO;
        for (int layer = 0; layer < EXPONENT_LAYER_COUNT; layer++) {
            long[] values = getLayerOrNull(layer);
            if (values == null) continue;
            int offset = layer * DIGITS_SIZE;
            for (int i = 0; i < values.length; i++) {
                if (values[i] != 0) {
                    result = result.add(BigInteger.valueOf(values[i]).shiftLeft((i + offset) * 63));
                }
            }
        }
        return result;
    }

    private int highestExponentBit() {
        if (!energyLevel.isZero()) return Integer.MAX_VALUE;
        if (getHighestNonZero(maxPlus2) >= 0) return Integer.MAX_VALUE;
        if (getHighestNonZero(maxPlus1) >= 0) return Integer.MAX_VALUE;
        if (getHighestNonZero(maxCounter) >= 0) return Integer.MAX_VALUE;
        if (getHighestNonZero(digits) >= 0) return Integer.MAX_VALUE;
        if (getHighestNonZero(K) >= 0) return Integer.MAX_VALUE;
        int highest = getHighestNonZero(m);
        if (highest < 0) return 0;
        long bit = (long) highest * 63L + 63L;
        return bit > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) bit;
    }

    // ========================================================================
    // 从 BigDecimal 创建（用于合并大指数数值）
    // ========================================================================

    /**
     * 从 BigDecimal 创建 BigNumber。
     * 支持科学计数法（如 1E300）和整数。
     */
    public static BigNumber fromBigDecimal(BigDecimal value) {
        if (value == null || value.signum() == 0) return new BigNumber(0);
        return new BigNumber(value, false);
    }

    private void setCoefficient(BigDecimal value) {
        checkMutable();
        this.coefficient = value.stripTrailingZeros();
        if (coefficient.scale() <= 0) {
            this.coefficient = coefficient.setScale(0);
        }
        normalize();
    }

    // ========================================================================
    // 工具方法
    // ========================================================================

    /**
     * 快速比较两个 BigNumber 的大小（用于合并决策）。
     * 使用摘要缓存，O(1) 平均。
     */
    public static boolean isWithinPrecision(BigNumber a, BigNumber b) {
        if (a == null || b == null) return false;
        if (a.isZero() && b.isZero()) return true;
        return a.smallExponentDifference(b) != null;
    }

    @Override
    public String toString() {
        return toScientificString();
    }

    /**
     * 将 BigNumber 格式化为科学计数法字符串。
     * 格式：mantissa E exponent FE
     * 例如：1E2 FE（coefficient=1, exponent=2）
     */
    public String toScientificString() {
        ensureDigestClean();
        if (coefficient.signum() == 0) return "0 FE";

        // 计算十进制指数
        String expStr = decimalExponentFromLayers();

        // 规范化系数到 [1, 10)
        BigDecimal coeff = coefficient.stripTrailingZeros();
        if (coeff.scale() < 0) coeff = coeff.setScale(0);
        BigDecimal abs = coeff.abs();
        int sign = coeff.signum();

        // 调整系数到 [1, 10)，同时修正指数
        while (abs.compareTo(BigDecimal.TEN) >= 0) {
            abs = abs.scaleByPowerOfTen(-1);
            expStr = adjustExponentString(expStr, 1);
        }
        while (abs.compareTo(BigDecimal.ONE) < 0) {
            abs = abs.multiply(BigDecimal.TEN);
            expStr = adjustExponentString(expStr, -1);
        }
        if (sign < 0) abs = abs.negate();

        String mantissa = abs.stripTrailingZeros().toPlainString();
        if (!mantissa.equals("0") && mantissa.contains(".")) {
            // 去掉末尾零后保留有效数字
            mantissa = abs.stripTrailingZeros().toPlainString();
        }
        return mantissa + "E" + expStr + " FE";
    }

    /** 将两个十进制指数字符串相加：a + b */
    private static String adjustExponentString(String exponent, int delta) {
        if (delta == 0) return exponent;
        if (exponent.startsWith("[")) {
            return exponent + (delta > 0 ? "+" : "") + delta;
        }
        return new BigInteger(exponent).add(BigInteger.valueOf(delta)).toString();
    }

    /** 将十进制指数字符串减一：a - 1 */
    /**
     * Converts the six base-2^63 exponent arrays to a decimal string.
     * 从最高层到底层累加：result = result * BASE + layerValue
     */
    private String decimalExponentFromLayers() {
        ensureDigestClean();
        if (isExponentZero()) return "0";
        if (highestExponentBit() <= MAX_EXACT_EXPONENT_BITS) {
            return toBigIntegerExponent().toString();
        }
        return exponentSummary();
    }

    private String exponentSummary() {
        if (!energyLevel.isZero()) {
            return "[energyLevel=" + energyLevel.toCalculationString() + ",local="
                    + localExponentSummary() + "]";
        }
        return localExponentSummary();
    }

    private String localExponentSummary() {
        for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0; layer--) {
            long[] values = getLayerOrNull(layer);
            int index = getHighestNonZero(values);
            if (index >= 0) {
                return "[layer=" + layer + ",index=" + index
                    + ",digit=" + Long.toUnsignedString(values[index]) + "]";
            }
        }
        return "0";
    }

    /**
     * Returns a readable, exact calculation for the decimal exponent whenever
     * it fits in a short decimal form. Larger exponents are shown directly in
     * terms of the base-2^63 array used by this class.
     */
    public String toExponentCalculationString() {
        ensureDigestClean();
        if (isExponentZero()) return "0";
        if (!usesExtendedExponentDigits() && highestExponentBit() <= MAX_EXACT_EXPONENT_BITS) {
            return toBigIntegerExponent().toString();
        }

        Optional<ExponentDigit> singleDigit = getSingleExponentDigit();
        if (energyLevel.isZero() && localExponentDigitCount() > 0 && singleDigit.isPresent()) {
            ExponentDigit digit = singleDigit.get();
            StringBuilder expression = new StringBuilder();
            long position = (long) digit.layer() * DIGITS_SIZE + digit.index();
            appendExponentTerm(expression, Long.toString(digit.digit()), position * 63L);
            return expression.toString();
        }

        int localTerms = localExponentDigitCount();
        StringBuilder expression = new StringBuilder();
        int remainingTerms = localTerms;
        int displayedTerms = 0;

        if (!energyLevel.isZero()) {
            appendExponentTerm(expression, "(" + energyLevel.toCalculationString() + ")",
                    (long) DIGITS_SIZE * EXPONENT_LAYER_COUNT * 63L);
            displayedTerms++;
        }

        for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0 && displayedTerms < 4; layer--) {
            long[] values = getLayerOrNull(layer);
            if (values == null) continue;
            for (int index = values.length - 1; index >= 0 && displayedTerms < 4; index--) {
                long value = values[index];
                if (value == 0) continue;
                long position = (long) layer * DIGITS_SIZE + index;
                appendExponentTerm(expression, Long.toString(value), position * 63L);
                displayedTerms++;
                remainingTerms--;
            }
        }

        if (remainingTerms > 0) {
            expression.append(" + ... (").append(remainingTerms).append(" lower array digits)");
        }
        return expression.toString();
    }

    private int localExponentDigitCount() {
        return mNonZeroCount + kNonZeroCount + digitsNonZeroCount + maxCounterNonZeroCount
                + maxPlus1NonZeroCount + maxPlus2NonZeroCount;
    }

    private static void appendExponentTerm(StringBuilder expression, String multiplier, long binaryPower) {
        if (!expression.isEmpty()) expression.append(" + ");
        if (binaryPower == 0) {
            expression.append(multiplier);
        } else if ("1".equals(multiplier)) {
            expression.append("2^").append(binaryPower);
        } else {
            expression.append(multiplier).append(" x 2^").append(binaryPower);
        }
    }

    /**
     * Human-readable energy display intended for GUIs and compatibility mods.
     * Unlike {@link #toScientificString()}, this never exposes the internal
     * [layer=...,index=...,digit=...] diagnostic summary.
     */
    public String toCalculationString() {
        if (coefficient.signum() == 0) return "0 FE";
        if (energyLevel.isZero() && !usesExtendedExponentDigits()) return toScientificString();

        BigDecimal displayedCoefficient = coefficient.stripTrailingZeros();
        if (displayedCoefficient.scale() < 0) displayedCoefficient = displayedCoefficient.setScale(0);
        return displayedCoefficient.toPlainString() + " x 10^(" + toExponentCalculationString() + ") FE";
    }

    private boolean usesExtendedExponentDigits() {
        return !energyLevel.isZero() || kNonZeroCount != 0 || digitsNonZeroCount != 0
                || maxCounterNonZeroCount != 0 || maxPlus1NonZeroCount != 0
                || maxPlus2NonZeroCount != 0 || mNonZeroCount > 1
                || (mNonZeroCount == 1 && getM(0) == 0);
    }

    private long[] getLayerOrNull(int layer) {
        return switch (layer) {
            case 0 -> m;
            case 1 -> K;
            case 2 -> digits;
            case 3 -> maxCounter;
            case 4 -> maxPlus1;
            case 5 -> maxPlus2;
            default -> throw new IllegalArgumentException(
                    "layer must be in [0, " + (EXPONENT_LAYER_COUNT - 1) + "]");
        };
    }

    private long[] getOrCreateLayer(int layer) {
        long[] values = getLayerOrNull(layer);
        if (values != null) return values;
        return ensureLayerCapacity(layer, 1);
    }

    private long[] ensureLayerCapacity(int layer, int required) {
        if (required < 0 || required > DIGITS_SIZE) {
            throw new IllegalArgumentException("exponent layer capacity must be in [0, " + DIGITS_SIZE + "]");
        }
        long[] current = getLayerOrNull(layer);
        if (required == 0 || (current != null && current.length >= required)) return current;

        int capacity = current == null ? 1 : current.length;
        while (capacity < required && capacity < DIGITS_SIZE) {
            capacity = Math.min(DIGITS_SIZE, Math.max(required, capacity << 1));
        }
        long[] expanded = current == null ? new long[capacity] : Arrays.copyOf(current, capacity);
        switch (layer) {
            case 0 -> m = expanded;
            case 1 -> K = expanded;
            case 2 -> digits = expanded;
            case 3 -> maxCounter = expanded;
            case 4 -> maxPlus1 = expanded;
            case 5 -> maxPlus2 = expanded;
            default -> throw new IllegalArgumentException("invalid exponent layer");
        }
        return expanded;
    }

    private long getLayerValue(int layer, int index) {
        long[] values = getLayerOrNull(layer);
        return getArrayValue(values, index);
    }

    private static int arrayLength(long[] values) {
        return values == null ? 0 : values.length;
    }

    private static long getArrayValue(long[] values, int index) {
        return values == null || index < 0 || index >= values.length ? 0 : values[index];
    }

    private int getLayerNonZeroCount(int layer) {
        return switch (layer) {
            case 0 -> mNonZeroCount;
            case 1 -> kNonZeroCount;
            case 2 -> digitsNonZeroCount;
            case 3 -> maxCounterNonZeroCount;
            case 4 -> maxPlus1NonZeroCount;
            case 5 -> maxPlus2NonZeroCount;
            default -> throw new IllegalArgumentException("invalid exponent layer");
        };
    }

    private void setLayerNonZeroCount(int layer, int count) {
        switch (layer) {
            case 0 -> mNonZeroCount = count;
            case 1 -> kNonZeroCount = count;
            case 2 -> digitsNonZeroCount = count;
            case 3 -> maxCounterNonZeroCount = count;
            case 4 -> maxPlus1NonZeroCount = count;
            case 5 -> maxPlus2NonZeroCount = count;
            default -> throw new IllegalArgumentException("invalid exponent layer");
        }
    }

    private void releaseLazyLayerIfEmpty(int layer) {
        if (getLayerNonZeroCount(layer) != 0) return;
        switch (layer) {
            case 0 -> m = null;
            case 1 -> K = null;
            case 2 -> digits = null;
            case 3 -> maxCounter = null;
            case 4 -> maxPlus1 = null;
            case 5 -> maxPlus2 = null;
            default -> throw new IllegalArgumentException("invalid exponent layer");
        }
    }

    private void clearExponentLayers() {
        m = null;
        K = null;
        digits = null;
        maxCounter = null;
        maxPlus1 = null;
        maxPlus2 = null;
        mNonZeroCount = kNonZeroCount = digitsNonZeroCount = maxCounterNonZeroCount = 0;
        maxPlus1NonZeroCount = maxPlus2NonZeroCount = 0;
    }

    // ==================== Energy operations ====================

    /** 从本数中提取最多 amount 的能量（不修改 this） */
    public BigNumber extract(BigNumber amount) {
        if (amount == null || amount.signum() <= 0) return new BigNumber(0);
        checkMutable();
        BigNumber taken = compareTo(amount) <= 0 ? deepCopy() : amount.deepCopy();
        subtract(taken);
        return taken;
    }

    /** 查询能提取的最大量（不修改 this） */
    public BigNumber quote(BigNumber max) {
        if (max == null || max.signum() <= 0) return new BigNumber(0);
        int cmp = compareTo(max);
        return cmp >= 0 ? max.deepCopy() : this.deepCopy();
    }

    /** 返回实际存储值的能级：0=零, 1=有指数（四数组非零） */
    public int getStateLevel() {
        if (isZero()) return 0;
        return isExponentZero() ? 1 : 2;
    }

    // ==================== Energy projection ====================

    /** 返回饱和能量值（用于对外暴露，超出 long 范围返回 Long.MAX_VALUE） */
    public BigInteger getEnergy() {
        return BigInteger.valueOf(getEnergyStoredLong());
    }

    /** Saturating long projection for ordinary Forge/Flux energy APIs. */
    public long getEnergyStoredLong() {
        if (isZero()) return 0;
        Integer exponent = smallDecimalExponent(18);
        if (exponent == null) return Long.MAX_VALUE;
        BigDecimal value = coefficient.scaleByPowerOfTen(exponent);
        if (value.signum() <= 0) return 0;
        if (value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) >= 0) return Long.MAX_VALUE;
        return value.longValue();
    }

    /**
     * Exact primitive projection for the common low-exponent path. This keeps
     * ordinary FE/Flux transfers out of BigInteger while retaining the public
     * compatibility projection below.
     */
    public OptionalLong getExactEnergyLong() {
        Integer exponent = smallDecimalExponent(18);
        if (exponent == null) return OptionalLong.empty();
        try {
            return OptionalLong.of(coefficient.scaleByPowerOfTen(exponent).longValueExact());
        } catch (ArithmeticException exception) {
            return OptionalLong.empty();
        }
    }

    public Optional<BigInteger> getExactEnergy() {
        OptionalLong value = getExactEnergyLong();
        return value.isPresent() ? Optional.of(BigInteger.valueOf(value.getAsLong())) : Optional.empty();
    }

    private Integer smallDecimalExponent(int maximum) {
        if (!energyLevel.isZero()) return null;
        return smallLocalDecimalExponent(maximum);
    }

    private Integer smallLocalDecimalExponent(int maximum) {
        if (kNonZeroCount != 0 || digitsNonZeroCount != 0
            || maxCounterNonZeroCount != 0 || maxPlus1NonZeroCount != 0
            || maxPlus2NonZeroCount != 0 || mNonZeroCount > 1) {
            return null;
        }
        if (mNonZeroCount == 0) return 0;
        if (getM(0) == 0 || getM(0) > maximum) return null;
        return (int) getM(0);
    }

    /** 是否为空（零能量） */
    public boolean isEmpty() { return isZero(); }

    /** 科学计数法显示字符串 */
    public String toDisplayString() { return toScientificString(); }

    /** 将本数提高到 n 次方（仅用于构造初始状态，n 不大时可用） */
    public BigNumber pow(int n) {
        if (n < 0) throw new IllegalArgumentException("negative powers are not supported");
        if (n == 0) return BigNumber.valueOf(1L);
        if (n == 1) return deepCopy();
        BigNumber result = BigNumber.valueOf(1L);
        BigNumber factor = deepCopy();
        int remaining = n;
        while (remaining > 0) {
            if ((remaining & 1) != 0) result.multiply(factor);
            remaining >>>= 1;
            if (remaining != 0) factor.multiply(factor);
        }
        return result;
    }

    /** 两数相乘 */
    public BigNumber multiply(BigNumber other) {
        checkMutable();
        if (other == null || other.isZero() || isZero()) {
            clear();
            return this;
        }

        // Multiplication must merge both compact exponents before normalizing
        // the exact coefficient product.
        BigNumber exponentSource = this == other ? other.deepCopy() : other;
        this.coefficient = this.coefficient.multiply(exponentSource.coefficient);
        addExponentFrom(exponentSource);
        normalize();
        return this;
    }

    private void addExponentFrom(BigNumber other) {
        long carry = 0;
        int maximumPosition = Math.max(highestLocalExponentPosition(), other.highestLocalExponentPosition());
        int localCapacity = DIGITS_SIZE * EXPONENT_LAYER_COUNT;

        for (int position = 0; position <= maximumPosition || carry != 0; position++) {
            if (position >= localCapacity) {
                AbsoluteInteger nextLevel = energyLevel.copy();
                nextLevel.increment();
                energyLevel = nextLevel;
                break;
            }
            int layer = position / DIGITS_SIZE;
            int index = position % DIGITS_SIZE;
            long current = getLayerValue(layer, index);
            long incoming = other.getLayerValue(layer, index);
            long available = DIGIT_MAX - current;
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
            setLayerValue(layer, index, next);
        }

        if (!other.energyLevel.isZero()) {
            AbsoluteInteger nextLevel = energyLevel.copy();
            nextLevel.add(other.energyLevel);
            energyLevel = nextLevel;
        }
        digestDirty = true;
    }

    private int highestLocalExponentPosition() {
        for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0; layer--) {
            int index = getHighestNonZero(getLayerOrNull(layer));
            if (index >= 0) return layer * DIGITS_SIZE + index;
        }
        return -1;
    }

    // ==================== NBT 序列化 ====================

    /** Multiplies by a positive small integer without creating a second number. */
    public BigNumber multiplySmallInteger(long multiplier) {
        if (multiplier <= 0) {
            throw new IllegalArgumentException("multiplier must be positive");
        }
        if (isZero()) {
            return new BigNumber(0);
        }
        BigNumber result = deepCopy();
        result.coefficient = result.coefficient.multiply(BigDecimal.valueOf(multiplier));
        result.normalize();
        return result;
    }

    /**
     * Divides by a positive small integer without expanding the exponent into
     * a BigInteger. Values that fit the exact decimal path are truncated toward
     * zero, matching the primitive and BigInteger energy APIs. Larger values
     * retain the compact coefficient/exponent representation.
     */
    public BigNumber divideSmallInteger(long divisor) {
        if (divisor <= 0) {
            throw new IllegalArgumentException("divisor must be positive");
        }
        if (isZero()) {
            return new BigNumber(0);
        }

        Long exponent = exactDecimalExponent(4096);
        if (exponent != null) {
            BigDecimal value = coefficient.scaleByPowerOfTen(exponent.intValue());
            return fromBigDecimal(value.divideToIntegralValue(BigDecimal.valueOf(divisor)));
        }

        BigNumber result = deepCopy();
        result.coefficient = result.coefficient.divide(
                BigDecimal.valueOf(divisor), PRECISION_THRESHOLD, RoundingMode.DOWN);
        result.normalize();
        result.normalizeSmallIntegerQuotient();
        return result;
    }

    /**
     * Floors this non-negative value after division and returns an exact count.
     * The materialized result grows only with the count's actual binary digits.
     */
    public AbsoluteInteger floorDivideToAbsoluteInteger(long divisor) {
        if (divisor <= 0L) throw new IllegalArgumentException("divisor must be positive");
        if (signum() < 0) throw new IllegalStateException("negative values cannot become an absolute integer");
        if (isZero()) return new AbsoluteInteger();
        BigInteger exponent = toBigIntegerExponent();
        if (exponent.bitLength() > 31) {
            throw new ArithmeticException("integer needs more addressable JVM digits than can be allocated");
        }
        BigInteger integer = coefficient.scaleByPowerOfTen(exponent.intValueExact()).toBigInteger();
        return AbsoluteInteger.fromBigInteger(integer.divide(BigInteger.valueOf(divisor)));
    }

    private void normalizeSmallIntegerQuotient() {
        while (coefficient.abs().compareTo(BigDecimal.ONE) < 0 && !isExponentZero()) {
            coefficient = coefficient.multiply(BigDecimal.TEN);
            decrementExponent();
        }
        digestDirty = true;
    }

    private Long exactDecimalExponent(long maximum) {
        if (!energyLevel.isZero() || kNonZeroCount != 0 || digitsNonZeroCount != 0
                || maxCounterNonZeroCount != 0 || maxPlus1NonZeroCount != 0
                || maxPlus2NonZeroCount != 0 || mNonZeroCount > 1) {
            return null;
        }
        int highest = getHighestNonZero(m);
        if (highest < 0) return 0L;
        if (highest != 0 || getM(0) > maximum) return null;
        return getM(0);
    }

    public CompoundTag toTag() {
        ensureDigestClean();
        CompoundTag tag = new CompoundTag();
        tag.putString("coefficient", coefficient.toPlainString());
        tag.putInt("mCount", mNonZeroCount);
        tag.putInt("kCount", kNonZeroCount);
        tag.putInt("digitsCount", digitsNonZeroCount);
        tag.putInt("maxCounterCount", maxCounterNonZeroCount);
        tag.putInt("maxPlus1Count", maxPlus1NonZeroCount);
        tag.putInt("maxPlus2Count", maxPlus2NonZeroCount);
        writeLayer(tag, "m", m, mNonZeroCount);
        writeLayer(tag, "K", K, kNonZeroCount);
        writeLayer(tag, "digits", digits, digitsNonZeroCount);
        writeLayer(tag, "maxCounter", maxCounter, maxCounterNonZeroCount);
        writeLayer(tag, "maxPlus1", maxPlus1, maxPlus1NonZeroCount);
        writeLayer(tag, "maxPlus2", maxPlus2, maxPlus2NonZeroCount);
        if (!energyLevel.isZero()) tag.put("energy_level", energyLevel.toTag());
        return tag;
    }

    private static void writeLayer(CompoundTag target, String key, long[] layer, int nonZeroCount) {
        if (layer == null || nonZeroCount == 0) return;
        CompoundTag layerTag = new CompoundTag();
        int remaining = nonZeroCount;
        for (int i = 0; i < layer.length && remaining > 0; i++) {
            if (layer[i] == 0) continue;
            layerTag.putLong(String.valueOf(i), layer[i]);
            remaining--;
        }
        target.put(key, layerTag);
    }

    public CompoundTag toNBT() { return toTag(); }

    public static BigNumber fromTag(CompoundTag tag) {
        if (tag == null) return new BigNumber(0);
        BigDecimal coefficient;
        try {
            coefficient = tag.contains("coefficient")
                    ? new BigDecimal(tag.getString("coefficient"))
                    : BigDecimal.ONE;
        } catch (NumberFormatException exception) {
            return new BigNumber(0);
        }
        BigNumber num = new BigNumber(BigDecimal.ONE, false);
        coefficient = coefficient.stripTrailingZeros();
        if (coefficient.signum() != 0 && (coefficient.abs().compareTo(new BigDecimal("0.1")) < 0
                || coefficient.abs().compareTo(BigDecimal.TEN) >= 0)) {
            return new BigNumber(0);
        }
        num.coefficient = coefficient;
        if (num.isZero()) return num;
        readLayer(tag.getCompound("m"), num::setM);
        readLayer(tag.getCompound("K"), num::setK);
        readLayer(tag.getCompound("digits"), num::setDigits);
        readLayer(tag.getCompound("maxCounter"), num::setMaxCounter);
        readLayer(tag.getCompound("maxPlus1"), num::setMaxPlus1);
        readLayer(tag.getCompound("maxPlus2"), num::setMaxPlus2);
        if (tag.contains("energy_level")) {
            num.energyLevel = AbsoluteInteger.fromTag(tag.getCompound("energy_level"));
        } else if (tag.contains("overflow")) {
            num.energyLevel = AbsoluteInteger.fromLegacyOverflow(tag.getCompound("overflow"));
        }
        num.digestDirty = true;
        return num;
    }

    public static BigNumber fromNBT(CompoundTag tag) { return fromTag(tag); }

    private static void readLayer(CompoundTag tag, LayerSetter setter) {
        for (String key : tag.getAllKeys()) {
            try {
                int index = Integer.parseInt(key);
                long value = tag.getLong(key);
                if (index >= 0 && index < DIGITS_SIZE && value >= 0) setter.set(index, value);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @FunctionalInterface
    private interface LayerSetter { void set(int index, long value); }

    // ==================== Energy mutation ====================

    public void addEnergy(BigInteger amount) {
        checkMutable();
        if (amount == null || amount.signum() <= 0) return;
        add(fromBigDecimal(new BigDecimal(amount)));
    }

    /** Adds a long-precision amount to this BigNumber (only effective in RAW stage). */
    public void addEnergy(long amount) {
        checkMutable();
        if (amount <= 0) return;
        if (isZero()) {
            initializeCoefficient(BigDecimal.valueOf(amount));
            digestDirty = true;
            return;
        }

        Integer exponent = smallDecimalExponent(PRECISION_THRESHOLD);
        if (exponent == null) return;
        BigDecimal value = coefficient.scaleByPowerOfTen(exponent).add(BigDecimal.valueOf(amount));
        replaceLowExponentValue(value);
    }

    public void addEnergy(BigNumber other) {
        checkMutable();
        if (other == null || other.signum() <= 0) return;
        if (isZero()) {
            copyFrom(other);
            return;
        }
        this.ensureDigestClean();
        other.ensureDigestClean();
        if (this.isExponentZero() && other.isExponentZero()) {
            // 两者都是 RAW 阶段：直接加系数
            this.coefficient = this.coefficient.add(other.coefficient);
            this.normalize();
            return;
        }
        // 精确指数差比较：差 > PRECISION_THRESHOLD 时小者忽略
        Integer diff = smallExponentDifference(other);
        if (diff == null) {
            if (compareExponentLevel(other) < 0) {
                copyFrom(other);
            }
            this.normalize();
            return;
        }
        // 指数接近：精确相加
        int absDiff = Math.abs(diff);
        if (diff < 0) {
            BigDecimal divisor = BigDecimal.TEN.pow(absDiff);
            BigDecimal alignedCoeff = this.coefficient.divide(
                divisor, PRECISION_THRESHOLD, RoundingMode.HALF_EVEN);
            this.coefficient = alignedCoeff.add(other.coefficient);
            copyExponentFrom(other);
        } else {
            BigDecimal divisor = BigDecimal.TEN.pow(absDiff);
            BigDecimal alignedCoeff = other.coefficient.divide(
                divisor, PRECISION_THRESHOLD, RoundingMode.HALF_EVEN);
            this.coefficient = this.coefficient.add(alignedCoeff);
        }
        normalize();
    }

    public BigInteger extractBigInteger(BigInteger max) {
        if (max == null || max.signum() <= 0) return BigInteger.ZERO;
        if (isZero()) return BigInteger.ZERO;
        BigNumber taken = extract(fromBigDecimal(new BigDecimal(max.toString())));
        return taken.toBigIntegerTransferValue();
    }

    public long quoteChunk(long max) {
        if (max <= 0) return 0;
        return Math.min(getEnergyStoredLong(), max);
    }

    public long extractChunk(long max) {
        if (max <= 0 || isZero()) return 0;
        long toExtract = quoteChunk(max);
        if (toExtract <= 0) return 0;
        int amountExponent = Long.toString(toExtract).length() - 1;
        Integer exponent = smallDecimalExponent(PRECISION_THRESHOLD + amountExponent);
        if (exponent != null && exponent - amountExponent <= PRECISION_THRESHOLD) {
            BigDecimal value = coefficient.scaleByPowerOfTen(exponent)
                    .subtract(BigDecimal.valueOf(toExtract));
            replaceLowExponentValue(value);
        }
        return toExtract;
    }

    private void replaceLowExponentValue(BigDecimal value) {
        coefficient = BigDecimal.ZERO;
        if (mNonZeroCount != 0) {
            setM(0, 0);
        }
        initializeCoefficient(value.max(BigDecimal.ZERO));
        digestDirty = true;
    }

    public BigNumber quoteContainer(BigNumber amount) { return quote(amount); }

    public BigNumber extractContainer(BigNumber amount) { return extract(amount); }

    public BigInteger quoteBigInteger(BigInteger max) {
        if (max == null || max.signum() <= 0) return BigInteger.ZERO;
        BigNumber q = quote(fromBigDecimal(new BigDecimal(max.toString())));
        return q.toBigIntegerTransferValue();
    }

    public BigInteger getDisplayEnergy() { return getEnergy(); }

    public long getOverflowCount() {
        if (energyLevel.isZero()) return 0;
        String input = energyLevel.toInputString();
        try {
            return Long.parseLong(input);
        } catch (NumberFormatException ignored) {
            return Long.MAX_VALUE;
        }
    }

    /** Exact, non-expanded energy-level representation for public integrations. */
    public AbsoluteInteger getEnergyLevel() { return energyLevel.copy(); }

    public String getEnergyLevelString() { return energyLevel.toCalculationString(); }

    public String getEnergyLevelInputString() { return energyLevel.toInputString(); }

    public void setEnergyLevel(String decimalLevel) {
        checkMutable();
        energyLevel = AbsoluteInteger.parse(decimalLevel);
        digestDirty = true;
    }

    public String toLowestLevelEquivalentString() {
        if (isZero()) return "0 FE";
        if (energyLevel.isZero() && !usesExtendedExponentDigits()) {
            return toCompactScientificString();
        }
        String displayedCoefficient = formatDisplayCoefficient(coefficient);
        String localExponent = localExponentCalculationString();
        if (energyLevel.isZero()) {
            return displayedCoefficient + " x 10^(" + localExponent + ") FE";
        }
        return displayedCoefficient + " x 10^((" + energyLevel.toCalculationString()
                + ") x 2^" + ENERGY_LEVEL_EXPONENT_POWER
                + ("0".equals(localExponent) ? "" : " + " + localExponent) + ") FE";
    }

    private String toCompactScientificString() {
        String exponent = decimalExponentFromLayers();
        BigDecimal normalized = coefficient.stripTrailingZeros();
        int sign = normalized.signum();
        normalized = normalized.abs();
        while (normalized.compareTo(BigDecimal.TEN) >= 0) {
            normalized = normalized.scaleByPowerOfTen(-1);
            exponent = adjustExponentString(exponent, 1);
        }
        while (normalized.compareTo(BigDecimal.ONE) < 0) {
            normalized = normalized.scaleByPowerOfTen(1);
            exponent = adjustExponentString(exponent, -1);
        }

        normalized = normalized.round(DISPLAY_COEFFICIENT_CONTEXT);
        if (normalized.compareTo(BigDecimal.TEN) >= 0) {
            normalized = normalized.scaleByPowerOfTen(-1);
            exponent = adjustExponentString(exponent, 1);
        }
        if (sign < 0) normalized = normalized.negate();
        return formatPlainDecimal(normalized) + "E" + exponent + " FE";
    }

    private static String formatDisplayCoefficient(BigDecimal value) {
        return formatPlainDecimal(value.round(DISPLAY_COEFFICIENT_CONTEXT));
    }

    private static String formatPlainDecimal(BigDecimal value) {
        BigDecimal displayed = value.stripTrailingZeros();
        if (displayed.scale() < 0) displayed = displayed.setScale(0);
        return displayed.toPlainString();
    }

    /** Lowest-level energy represented by one point at energy level one. */
    public static String getEnergyLevelUnitCalculationString() {
        return "10^(2^" + ENERGY_LEVEL_EXPONENT_POWER + ") FE";
    }

    private String localExponentCalculationString() {
        int localTerms = localExponentDigitCount();
        if (localTerms == 0) return "0";
        if (kNonZeroCount == 0 && digitsNonZeroCount == 0 && maxCounterNonZeroCount == 0
                && maxPlus1NonZeroCount == 0 && maxPlus2NonZeroCount == 0
                && mNonZeroCount <= 1 && highestExponentBitIgnoringLevel() <= MAX_EXACT_EXPONENT_BITS) {
            return toLocalBigIntegerExponent().toString();
        }
        if (localTerms == 1) {
            for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0; layer--) {
                int index = getHighestNonZero(getLayerOrNull(layer));
                if (index >= 0) {
                    StringBuilder expression = new StringBuilder();
                    long position = (long) layer * DIGITS_SIZE + index;
                    appendExponentTerm(expression, Long.toString(getLayerValue(layer, index)), position * 63L);
                    return expression.toString();
                }
            }
        }

        StringBuilder expression = new StringBuilder();
        int displayed = 0;
        for (int layer = EXPONENT_LAYER_COUNT - 1; layer >= 0 && displayed < 4; layer--) {
            long[] values = getLayerOrNull(layer);
            if (values == null) continue;
            for (int index = values.length - 1; index >= 0 && displayed < 4; index--) {
                if (values[index] == 0) continue;
                long position = (long) layer * DIGITS_SIZE + index;
                appendExponentTerm(expression, Long.toString(values[index]), position * 63L);
                displayed++;
            }
        }
        if (localTerms > displayed) expression.append(" + ...");
        return expression.toString();
    }

    private int highestExponentBitIgnoringLevel() {
        if (getHighestNonZero(maxPlus2) >= 0 || getHighestNonZero(maxPlus1) >= 0
                || getHighestNonZero(maxCounter) >= 0 || getHighestNonZero(digits) >= 0
                || getHighestNonZero(K) >= 0) return Integer.MAX_VALUE;
        int highest = getHighestNonZero(m);
        if (highest < 0) return 0;
        long bit = (long) highest * 63L + 63L;
        return bit > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) bit;
    }

    /** Creates a ContainerState snapshot for GUI/network display */
    public ContainerState toContainerState() {
        ensureDigestClean();
        CompoundTag tag = new CompoundTag();
        tag.put("big_number", toTag());
        tag.putInt("M", getHighestNonZero(m) + 1);
        tag.putInt("K", getHighestNonZero(K) + 1);
        tag.putInt("maxCounter", getHighestNonZero(maxCounter) + 1);
        tag.putInt("towerHeight", energyLevel.isZero() ? (isZero() ? 0 : 1) : 2);
        tag.putInt("version", 6);
        long fp = coefficient.hashCode() ^ digestHigh ^ digestLow ^ energyLevel.hashCode()
                ^ mNonZeroCount ^ ((long) kNonZeroCount << 8)
                ^ ((long) digitsNonZeroCount << 16) ^ ((long) maxCounterNonZeroCount << 24)
                ^ ((long) maxPlus1NonZeroCount << 32) ^ ((long) maxPlus2NonZeroCount << 40);
        tag.putLong("fingerprint", fp);
        return new ContainerState(tag);
    }

    /** Restores state from a ContainerState */
    public void fromContainerState(ContainerState state) {
        if (state == null) return;
        checkMutable();
        CompoundTag stateTag = state.toTag();
        if (stateTag.contains("big_number")) {
            copyFrom(fromTag(stateTag.getCompound("big_number")));
            return;
        }
        clear();
        this.digestDirty = true;
        long[] src = state.digits();
        int mSize = Math.min(Math.max(state.M(), 0), Math.min(DIGITS_SIZE, src.length));
        for (int i = 0; i < mSize; i++) { long v = src[i]; if (v != 0) setM(i, v); }
        kNonZeroCount = 0; K = null;
        int kStart = mSize;
        int kSize = Math.min(Math.max(state.K(), 0), Math.min(DIGITS_SIZE, src.length - kStart));
        for (int i = 0; i < kSize; i++) { long v = src[kStart + i]; if (v != 0) setK(i, v); }
        digitsNonZeroCount = 0; digits = null;
        int dStart = kStart + kSize;
        int reservedMaxCounter = Math.min(Math.max(state.maxCounter(), 0), src.length - dStart);
        int dSize = Math.min(DIGITS_SIZE, src.length - dStart - reservedMaxCounter);
        for (int i = 0; i < dSize; i++) { long v = src[dStart + i]; if (v != 0) setDigits(i, v); }
        maxCounterNonZeroCount = 0; maxCounter = null;
        maxPlus1 = null; maxPlus1NonZeroCount = 0;
        maxPlus2 = null; maxPlus2NonZeroCount = 0;
        int mcStart = dStart + dSize;
        int mcSize = Math.min(reservedMaxCounter, Math.min(DIGITS_SIZE, src.length - mcStart));
        for (int i = 0; i < mcSize; i++) { long v = src[mcStart + i]; if (v != 0) setMaxCounter(i, v); }
        if (state.towerHeight() > 0 && isZero()) {
            coefficient = BigDecimal.ONE;
            for (int i = 0; i < 300; i++) incrementExponent();
        }
    }

    private void clear() {
        coefficient = BigDecimal.ZERO;
        clearExponentLayers();
        energyLevel = new AbsoluteInteger();
        digestDirty = true;
    }
}
