package sonar.fluxnetworks.client.gui;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.api.energy.AbsoluteInteger;
import sonar.fluxnetworks.api.energy.BigNumber;

/** Compact, recursively scientific GUI formatting for BigNumber values. */
public final class BigNumberDisplayFormatter {

    // Keep the GUI aligned with the NeoForge 1.0.20 display contract.  This is
    // presentation-only; BigNumber keeps its full internal precision.
    private static final int SIGNIFICANT_DIGITS = 10;
    private static final int LOCAL_DIGIT_COUNT =
            BigNumber.DIGITS_SIZE * BigNumber.EXPONENT_LAYER_COUNT;
    private static final MathContext DISPLAY_CONTEXT =
            new MathContext(SIGNIFICANT_DIGITS, RoundingMode.HALF_UP);
    private static final MathContext LOG_CONTEXT = new MathContext(50, RoundingMode.HALF_EVEN);
    private static final BigDecimal LOG10_TWO =
            new BigDecimal("0.30102999566398119521373889472449302676818988146211");
    private static final Pattern SIMPLE_SCIENTIFIC =
            Pattern.compile("^([+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+))E([+-]?\\d+)$");
    private static final String[] LOCAL_LAYERS =
            {"m", "K", "digits", "maxCounter", "maxPlus1", "maxPlus2"};

    private BigNumberDisplayFormatter() {
    }

    public static String compactEnergy(BigNumber value) {
        if (value == null || value.isZero()) return "0 FE";

        String direct = stripUnit(value.toDisplayString());
        Matcher matcher = SIMPLE_SCIENTIFIC.matcher(direct);
        if (matcher.matches()) {
            return normalizeScientific(matcher.group(1), matcher.group(2)) + " FE";
        }

        String coefficient = compactDecimal(value.getCoefficient());
        SparseInteger exponent = readDecimalExponent(value);
        return coefficient + "E(" + exponent.toRecursiveScientific() + ") FE";
    }

    public static String compactExponent(BigNumber value) {
        if (value == null || value.isZero() || value.isExponentZero()) return "0";
        String direct = stripUnit(value.toDisplayString());
        Matcher matcher = SIMPLE_SCIENTIFIC.matcher(direct);
        if (matcher.matches()) return compactInteger(matcher.group(2));
        return readDecimalExponent(value).toRecursiveScientific();
    }

    /**
     * Compacts a bounded calculation summary received from the server.
     * Network statistics cannot send the complete BigNumber container to the
     * client, so this is the string-side equivalent of compactEnergy().
     */
    public static String compactCalculation(String display) {
        if (display == null || display.isBlank()) return "0 FE";

        String direct = stripUnit(display.trim());
        if ("0".equals(direct)) return "0 FE";

        Matcher scientific = SIMPLE_SCIENTIFIC.matcher(direct);
        if (scientific.matches()) {
            return normalizeScientific(scientific.group(1), scientific.group(2)) + " FE";
        }

        String marker = " x 10^(";
        int markerIndex = direct.indexOf(marker);
        if (markerIndex > 0 && direct.endsWith(")")) {
            String coefficientText = direct.substring(0, markerIndex).trim();
            String exponentText = direct.substring(markerIndex + marker.length(), direct.length() - 1);
            try {
                BigDecimal coefficient = new BigDecimal(coefficientText)
                        .round(DISPLAY_CONTEXT)
                        .stripTrailingZeros();
                return plain(coefficient) + "E(" + compactIntegerExpression(exponentText) + ") FE";
            } catch (NumberFormatException ignored) {
                // Fall through to the bounded expression display below.
            }
        }

        return compactExpression(direct, 34) + " FE";
    }

    public static String compactEnergyLevel(BigNumber value) {
        if (value == null || value.isZero()) return "0";
        AbsoluteInteger level = value.getEnergyLevel();
        if (level.isZero()) return "0";
        return readAbsoluteInteger(level).toRecursiveScientific();
    }

    public static String compactExpression(String expression, int maximumCharacters) {
        if (expression == null || expression.isBlank()) return "0";
        String compact = expression.replace(" x ", "*").replace(" + ", "+");
        if (compact.length() <= maximumCharacters) return compact;
        return compact.substring(0, Math.max(1, maximumCharacters - 3)) + "...";
    }

    private static String normalizeScientific(String coefficientText, String exponentText) {
        BigDecimal coefficient = new BigDecimal(coefficientText).round(DISPLAY_CONTEXT).stripTrailingZeros();
        BigInteger exponent = new BigInteger(exponentText);
        if (coefficient.abs().compareTo(BigDecimal.TEN) >= 0) {
            coefficient = coefficient.movePointLeft(1).stripTrailingZeros();
            exponent = exponent.add(BigInteger.ONE);
        }
        String exponentDisplay = exponent.toString();
        if (exponent.signum() >= 0 && exponentDisplay.length() > SIGNIFICANT_DIGITS) {
            exponentDisplay = formatDecimalInteger(exponentDisplay);
            return plain(coefficient) + "E(" + exponentDisplay + ")";
        }
        return plain(coefficient) + "E" + exponentDisplay;
    }

    private static String compactDecimal(BigDecimal value) {
        return plain(value.round(DISPLAY_CONTEXT).stripTrailingZeros());
    }

    private static String compactInteger(String decimal) {
        BigInteger value = new BigInteger(decimal);
        String plain = value.toString();
        if (value.signum() >= 0 && plain.length() > SIGNIFICANT_DIGITS) {
            return formatDecimalInteger(plain);
        }
        return plain;
    }

    private static String compactIntegerExpression(String expression) {
        String value = expression.trim();
        try {
            return compactInteger(value);
        } catch (NumberFormatException ignored) {
            return compactExpression(value, 34);
        }
    }

    private static String plain(BigDecimal value) {
        if (value.scale() < 0) value = value.setScale(0);
        return value.toPlainString();
    }

    private static String stripUnit(String display) {
        return display.endsWith(" FE") ? display.substring(0, display.length() - 3) : display;
    }

    private static SparseInteger readAbsoluteInteger(AbsoluteInteger value) {
        NavigableMap<Long, Long> digits = new TreeMap<>();
        CompoundTag tag = value.toTag();
        for (String layerKey : tag.getAllKeys()) {
            if (!layerKey.startsWith("layer")) continue;
            long layer;
            try {
                layer = Long.parseLong(layerKey.substring(5));
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (layer < 0) continue;
            long offset;
            try {
                offset = Math.multiplyExact(layer, (long) BigNumber.DIGITS_SIZE);
            } catch (ArithmeticException ignored) {
                continue;
            }
            readFlatLayer(tag.getCompound(layerKey), offset, digits);
        }
        return new SparseInteger(digits);
    }

    private static SparseInteger readDecimalExponent(BigNumber value) {
        NavigableMap<Long, Long> digits = new TreeMap<>();

        for (int layer = 0; layer < LOCAL_LAYERS.length; layer++) {
            long offset = (long) layer * BigNumber.DIGITS_SIZE;
            for (int index = 0; index < BigNumber.DIGITS_SIZE; index++) {
                long digit = localDigit(value, layer, index);
                if (digit > 0) digits.put(offset + index, digit);
            }
        }

        if (!"0".equals(value.getEnergyLevelString())) {
            CompoundTag energyLevel = value.getEnergyLevel().toTag();
            for (String layerKey : energyLevel.getAllKeys()) {
                if (!layerKey.startsWith("layer")) continue;
                long layer;
                try {
                    layer = Long.parseLong(layerKey.substring(5));
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (layer < 0) continue;
                long offset;
                try {
                    offset = Math.addExact(LOCAL_DIGIT_COUNT,
                            Math.multiplyExact(layer, (long) BigNumber.DIGITS_SIZE));
                } catch (ArithmeticException ignored) {
                    continue;
                }
                readFlatLayer(energyLevel.getCompound(layerKey), offset, digits);
            }
        }
        return new SparseInteger(digits);
    }

    private static long localDigit(BigNumber value, int layer, int index) {
        return switch (layer) {
            case 0 -> value.getM(index);
            case 1 -> value.getK(index);
            case 2 -> value.getDigits(index);
            case 3 -> value.getMaxCounter(index);
            case 4 -> value.getMaxPlus1(index);
            case 5 -> value.getMaxPlus2(index);
            default -> 0L;
        };
    }

    private static void readFlatLayer(CompoundTag layer, long offset, NavigableMap<Long, Long> target) {
        for (String key : layer.getAllKeys()) {
            try {
                int index = Integer.parseInt(key);
                long digit = layer.getLong(key);
                if (index >= 0 && index < BigNumber.DIGITS_SIZE && digit > 0) {
                    target.put(offset + index, digit);
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private static String formatDecimalInteger(String decimal) {
        String digits = trimLeadingZeros(decimal);
        if (digits.length() <= SIGNIFICANT_DIGITS) return digits;

        long exponent = digits.length() - 1L;
        BigInteger leading = new BigInteger(digits.substring(0, SIGNIFICANT_DIGITS));
        if (digits.charAt(SIGNIFICANT_DIGITS) >= '5') leading = leading.add(BigInteger.ONE);
        String rounded = leading.toString();
        if (rounded.length() > SIGNIFICANT_DIGITS) {
            exponent++;
            rounded = rounded.substring(0, SIGNIFICANT_DIGITS);
        }
        String nestedExponent = recursiveLong(exponent);
        if (nestedExponent.indexOf('E') >= 0) nestedExponent = "(" + nestedExponent + ")";
        return mantissa(rounded) + "E" + nestedExponent;
    }

    private static String recursiveLong(long value) {
        String decimal = Long.toString(value);
        if (decimal.length() <= SIGNIFICANT_DIGITS) return decimal;
        return formatDecimalInteger(decimal);
    }

    private static String mantissa(String tenDigits) {
        String fraction = tenDigits.substring(1).replaceFirst("0+$", "");
        return fraction.isEmpty() ? tenDigits.substring(0, 1)
                : tenDigits.substring(0, 1) + "." + fraction;
    }

    private static boolean isUnsignedDecimal(String value) {
        if (value == null || value.isEmpty()) return false;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) < '0' || value.charAt(index) > '9') return false;
        }
        return true;
    }

    private static String trimLeadingZeros(String value) {
        int first = 0;
        while (first < value.length() && value.charAt(first) == '0') first++;
        return first == value.length() ? "0" : value.substring(first);
    }

    private static final class SparseInteger {
        private final NavigableMap<Long, Long> digits;

        private SparseInteger(NavigableMap<Long, Long> digits) {
            this.digits = digits;
        }

        private String toRecursiveScientific() {
            if (digits.isEmpty()) return "0";
            long highestPosition = digits.lastKey();
            long bitLength = Math.addExact(Math.multiplyExact(highestPosition, 63L),
                    64L - Long.numberOfLeadingZeros(digits.lastEntry().getValue()));

            if (bitLength <= 4096) {
                BigInteger exact = BigInteger.ZERO;
                for (Map.Entry<Long, Long> entry : digits.entrySet()) {
                    exact = exact.add(BigInteger.valueOf(entry.getValue())
                            .shiftLeft(Math.toIntExact(entry.getKey() * 63L)));
                }
                return formatDecimalInteger(exact.toString());
            }

            long lowestPrefixPosition = Math.max(0L, highestPosition - 5L);
            BigInteger prefix = BigInteger.ZERO;
            for (long position = highestPosition; position >= lowestPrefixPosition; position--) {
                prefix = prefix.shiftLeft(63).add(BigInteger.valueOf(digits.getOrDefault(position, 0L)));
            }

            int prefixBits = prefix.bitLength();
            double normalizedPrefix = prefix.doubleValue() / Math.scalb(1.0D, prefixBits - 1);
            long leadingBinaryExponent = bitLength - 1L;
            BigDecimal decimalLog = LOG10_TWO.multiply(
                    BigDecimal.valueOf(leadingBinaryExponent), LOG_CONTEXT)
                    .add(BigDecimal.valueOf(Math.log10(normalizedPrefix)), LOG_CONTEXT);
            long decimalExponent = decimalLog.setScale(0, RoundingMode.FLOOR).longValueExact();
            double fraction = decimalLog.subtract(BigDecimal.valueOf(decimalExponent)).doubleValue();

            long leading = Math.round(Math.pow(10.0D, fraction + SIGNIFICANT_DIGITS - 1));
            long limit = 10_000_000_000L;
            if (leading >= limit) {
                leading /= 10L;
                decimalExponent++;
            }
            String rounded = String.format(java.util.Locale.ROOT, "%010d", leading);
            String nestedExponent = recursiveLong(decimalExponent);
            if (nestedExponent.indexOf('E') >= 0) nestedExponent = "(" + nestedExponent + ")";
            return mantissa(rounded) + "E" + nestedExponent;
        }
    }
}
