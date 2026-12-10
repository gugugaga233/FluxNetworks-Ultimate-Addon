package sonar.fluxnetworks.common.util;

import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.common.integration.energy.EnergyTypeConverter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.NavigableMap;
import java.util.TreeMap;

public class EnergyDisplayUtil {

    private static final NavigableMap<BigInteger, String> SUFFIXES = new TreeMap<>();

    private static final String[] SUFFIX_NAMES = {
            "K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No",
            "Dc", "Ud", "Dd", "Td", "Qad", "Qid", "Sxd", "Spd", "Ocd", "Nod",
            "Vg", "Uvg", "Dvg", "Tvg", "Qavg", "Qivg", "Sxvg", "Spvg", "Ocvg", "Novg",
            "Tg", "Utg", "Dtg", "Ttg", "Qatg", "Qitg", "Sxtg", "Sptg", "Octg", "Notg",
            "Qag", "Uqag", "Dqag", "Tqag", "Qaqag", "Qiqag", "Sxqag", "Spqag", "Ocqag", "Noqag",
            "Qig", "UQig", "DQig", "TQig", "QaQig", "QiQig", "SxQig", "SpQig", "OcQig", "NoQig",
            "Sxg", "USxg", "DSxg", "TSxg", "QaSxg", "QiSxg", "SxSxg", "SpSxg", "OcSxg", "NoSxg",
            "Spg", "USpg", "DSpg", "TSpg", "QaSpg", "QiSpg", "SxSpg", "SpSpg", "OcSpg", "NoSpg",
            "Ocg", "UOcg", "DOcg", "TOcg", "QaOcg", "QiOcg", "SxOcg", "SpOcg", "OcOcg", "NoOcg",
            "Nog", "UNog", "DNog", "TNog", "QaNog", "QiNog", "SxNog", "SpNog", "OcNog", "NoNog",
            "C", "Uc"
    };

    static {
        BigInteger thousand = BigInteger.valueOf(1000);
        BigInteger current = thousand;
        for (String suffix : SUFFIX_NAMES) {
            SUFFIXES.put(current, suffix);
            current = current.multiply(thousand);
        }
    }

    private static final BigInteger UC_THRESHOLD = new BigInteger("999000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000");

    public static String format(BigInteger value) {
        return format(value, false, 0);
    }

    public static String format(BigInteger value, boolean scientificNotation) {
        return format(value, scientificNotation, 0);
    }

    public static String format(BigInteger value, boolean scientificNotation, int energyType) {
        String suffix = energyType == 0 ? "FE" : EnergyTypeConverter.getEnergyTypeName(energyType);

        if (value.compareTo(BigInteger.ZERO) == 0) {
            return "0 " + suffix;
        }

        if (scientificNotation) {
            return formatScientific(value, suffix);
        }

        if (value.compareTo(BigInteger.valueOf(1_000_000)) < 0) {
            return value.toString() + " " + suffix;
        }

        if (value.compareTo(UC_THRESHOLD) > 0) {
            return formatScientific(value, suffix);
        }

        BigInteger threshold = SUFFIXES.floorKey(value);
        if (threshold != null) {
            BigInteger[] divRem = value.divideAndRemainder(threshold);
            BigInteger whole = divRem[0];
            BigInteger fraction = divRem[1].multiply(BigInteger.valueOf(100)).divide(threshold);
            String suffixName = SUFFIXES.get(threshold);
            if (fraction.intValue() == 0) {
                return whole + " " + suffixName + " " + suffix;
            }
            return whole + "." + (fraction.intValue() < 10 ? "0" : "") + fraction + " " + suffixName + " " + suffix;
        }

        return formatScientific(value, suffix);
    }

    /** Full-precision display path for public BigNumber energy integrations. */
    public static String format(BigNumber value, String suffix) {
        if (value == null || value.isZero()) return "0 " + suffix;
        return value.getExactEnergy()
                .map(exact -> format(exact, false, 0).replace(" FE", " " + suffix))
                .orElseGet(() -> replaceEnergySuffix(value.toCalculationString(), suffix));
    }

    private static String replaceEnergySuffix(String value, String suffix) {
        return value.endsWith(" FE")
                ? value.substring(0, value.length() - 3) + " " + suffix
                : value;
    }

    public static String formatScientific(BigInteger value) {
        return formatScientific(value, "FE");
    }

    public static String formatScientific(BigInteger value, String suffix) {
        if (value.compareTo(BigInteger.ZERO) == 0) {
            return "0 " + suffix;
        }

        int exponent = (int) value.toString().length() - 1;

        BigDecimal bd = new BigDecimal(value);
        BigDecimal mantissa = bd.divide(BigDecimal.TEN.pow(exponent), 2, RoundingMode.HALF_UP);

        String exponentStr = formatExponent(BigInteger.valueOf(exponent));

        return mantissa.stripTrailingZeros().toPlainString() + "E" + exponentStr + " " + suffix;
    }

    public static String formatExponent(BigInteger exponent) {
        if (exponent.compareTo(BigInteger.valueOf(1000)) < 0) {
            return exponent.toString();
        }

        BigInteger threshold = SUFFIXES.floorKey(exponent);
        if (threshold != null) {
            BigInteger[] divRem = exponent.divideAndRemainder(threshold);
            BigInteger whole = divRem[0];
            String suffixName = SUFFIXES.get(threshold);
            return whole + suffixName;
        }

        return exponent.toString();
    }

    public static String formatStateDisplay(int stateLevel, long overflowCount, BigInteger boundedEnergy) {
        return formatStateDisplay(stateLevel, overflowCount, boundedEnergy, 0);
    }

    public static String formatStateDisplay(int stateLevel, long overflowCount, BigInteger boundedEnergy, int energyType) {
        String suffix = energyType == 0 ? "FE" : EnergyTypeConverter.getEnergyTypeName(energyType);

        if (stateLevel == 0) {
            return format(boundedEnergy, false, energyType);
        } else if (stateLevel == 1) {
            // EXPONENT 阶段：溢出计数决定显示
            if (overflowCount == 0) return "EXP" + suffix;
            return overflowCount + "×EXP" + suffix;
        } else {
            // TOWER 阶段：用层级数字表示，无 aleph 符号
            int towerLevel = stateLevel - 2;
            if (overflowCount == 0) return "L" + towerLevel + suffix;
            return overflowCount + "×L" + towerLevel + suffix;
        }
    }

    public static String formatStateDisplayFinal(int stateLevel, BigInteger overflowCount, BigInteger boundedEnergy) {
        return formatStateDisplayFinal(stateLevel, overflowCount, boundedEnergy, 0);
    }

    public static String formatStateDisplayFinal(int stateLevel, BigInteger overflowCount, BigInteger boundedEnergy, int energyType) {
        String suffix = energyType == 0 ? "FE" : EnergyTypeConverter.getEnergyTypeName(energyType);
        if (stateLevel == 9) {
            if (overflowCount.signum() == 0) return "L9" + suffix;
            return formatBigIntegerCompact(overflowCount) + "×L9" + suffix;
        }
        return formatStateDisplay(stateLevel, overflowCount.longValue(), boundedEnergy, energyType);
    }

    private static String formatBigIntegerCompact(BigInteger value) {
        if (value.compareTo(BigInteger.valueOf(1000)) < 0) {
            return value.toString();
        }
        BigInteger[] divRem = value.divideAndRemainder(BigInteger.valueOf(1000));
        int level = 0;
        while (divRem[0].compareTo(BigInteger.valueOf(1000)) >= 0 && level < SUFFIX_NAMES.length - 1) {
            divRem = divRem[0].divideAndRemainder(BigInteger.valueOf(1000));
            level++;
        }
        return divRem[0] + SUFFIX_NAMES[level];
    }

    public static String formatStateDisplay(int stateLevel, long overflowCount, BigInteger boundedEnergy, boolean scientificNotation) {
        return formatStateDisplay(stateLevel, overflowCount, boundedEnergy, scientificNotation, 0);
    }

    public static String formatStateDisplay(int stateLevel, long overflowCount, BigInteger boundedEnergy, boolean scientificNotation, int energyType) {
        String suffix = energyType == 0 ? "FE" : EnergyTypeConverter.getEnergyTypeName(energyType);

        if (stateLevel == 0) {
            return format(boundedEnergy, scientificNotation, energyType);
        } else if (stateLevel == 1) {
            if (overflowCount == 0) return "EXP" + suffix;
            return overflowCount + "×EXP" + suffix;
        } else {
            int towerLevel = stateLevel - 2;
            if (overflowCount == 0) return "L" + towerLevel + suffix;
            return overflowCount + "×L" + towerLevel + suffix;
        }
    }

    public static BigInteger parseEnergyString(String str) {
        str = str.trim().toUpperCase();
        str = str.replace(",", "").replace(" ", "");

        for (int i = str.length() - 1; i >= 0; i--) {
            char c = str.charAt(i);
            if (!Character.isDigit(c) && c != '.') {
                String suffix = str.substring(i + 1);
                String number = str.substring(0, i);

                BigInteger suffixValue = getSuffixValue(suffix);
                if (suffixValue != null) {
                    BigDecimal num = new BigDecimal(number);
                    return num.multiply(new BigDecimal(suffixValue)).toBigInteger();
                }
                break;
            }
        }

        try {
            return new BigInteger(str.replace("FE", ""));
        } catch (NumberFormatException e) {
            return BigInteger.ZERO;
        }
    }

    private static BigInteger getSuffixValue(String suffix) {
        for (var entry : SUFFIXES.entrySet()) {
            if (entry.getValue().equals(suffix)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static String formatEnergy(long value, boolean scientificNotation) {
        return format(BigInteger.valueOf(value), scientificNotation, 0);
    }

    public static String formatEnergy(long value) {
        return formatEnergy(value, false);
    }

    public static String formatEnergy(BigInteger value, boolean scientificNotation) {
        return format(value, scientificNotation, 0);
    }

    public static String formatEnergy(BigInteger value) {
        return formatEnergy(value, false);
    }
}
