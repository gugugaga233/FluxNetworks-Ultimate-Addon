package sonar.fluxnetworks.common.integration.energy;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.api.energy.IBlockEnergyConnector;

import javax.annotation.Nonnull;
import java.math.BigInteger;
import java.util.Locale;

public class EnergyTypeConverter {

    public static final long FE_PER_RF = 10L;
    public static final long FE_PER_MICRO_IE = 10L;
    public static final long FE_PER_EU = 40L;
    public static final long FE_PER_AE = 20L;
    public static final long FE_PER_GJ = 6L;
    public static final long FE_PER_J = 4L;
    public static final long FE_PER_OP = 10L;
    public static final long FE_PER_CTEU = 40L;

    public static long convertToFE(long amount, int energyType) {
        return switch (energyType) {
            case 0 -> amount;
            case 1 -> amount * FE_PER_RF;
            case 2 -> amount * FE_PER_EU;
            case 3 -> amount * FE_PER_MICRO_IE;
            case 4 -> amount * FE_PER_AE;
            case 5 -> amount * FE_PER_GJ;
            case 6 -> amount * FE_PER_J;
            case 7 -> amount * FE_PER_OP;
            case 8 -> amount * FE_PER_CTEU;
            default -> amount;
        };
    }

    public static long convertFromFE(long feAmount, int energyType) {
        return switch (energyType) {
            case 0 -> feAmount;
            case 1 -> feAmount / FE_PER_RF;
            case 2 -> feAmount / FE_PER_EU;
            case 3 -> feAmount / FE_PER_MICRO_IE;
            case 4 -> feAmount / FE_PER_AE;
            case 5 -> feAmount / FE_PER_GJ;
            case 6 -> feAmount / FE_PER_J;
            case 7 -> feAmount / FE_PER_OP;
            case 8 -> feAmount / FE_PER_CTEU;
            default -> feAmount;
        };
    }

    public static BigInteger convertToFEBigInt(BigInteger amount, int energyType) {
        return switch (energyType) {
            case 0 -> amount;
            case 1 -> amount.multiply(BigInteger.valueOf(FE_PER_RF));
            case 2 -> amount.multiply(BigInteger.valueOf(FE_PER_EU));
            case 3 -> amount.multiply(BigInteger.valueOf(FE_PER_MICRO_IE));
            case 4 -> amount.multiply(BigInteger.valueOf(FE_PER_AE));
            case 5 -> amount.multiply(BigInteger.valueOf(FE_PER_GJ));
            case 6 -> amount.multiply(BigInteger.valueOf(FE_PER_J));
            case 7 -> amount.multiply(BigInteger.valueOf(FE_PER_OP));
            case 8 -> amount.multiply(BigInteger.valueOf(FE_PER_CTEU));
            default -> amount;
        };
    }

    public static BigInteger convertFromFEBigInt(BigInteger feAmount, int energyType) {
        return switch (energyType) {
            case 0 -> feAmount;
            case 1 -> feAmount.divide(BigInteger.valueOf(FE_PER_RF));
            case 2 -> feAmount.divide(BigInteger.valueOf(FE_PER_EU));
            case 3 -> feAmount.divide(BigInteger.valueOf(FE_PER_MICRO_IE));
            case 4 -> feAmount.divide(BigInteger.valueOf(FE_PER_AE));
            case 5 -> feAmount.divide(BigInteger.valueOf(FE_PER_GJ));
            case 6 -> feAmount.divide(BigInteger.valueOf(FE_PER_J));
            case 7 -> feAmount.divide(BigInteger.valueOf(FE_PER_OP));
            case 8 -> feAmount.divide(BigInteger.valueOf(FE_PER_CTEU));
            default -> feAmount;
        };
    }

    /** Converts a compatible-mod amount into the internal FE unit. */
    public static BigNumber convertToFE(BigNumber amount, int energyType) {
        if (amount == null || amount.isZero()) return new BigNumber(0);
        long ratio = getFeRatio(energyType);
        return ratio == 1 ? amount.deepCopy() : amount.multiplySmallInteger(ratio);
    }

    /** Converts an internal FE amount into a compatible-mod unit. */
    public static BigNumber convertFromFE(BigNumber feAmount, int energyType) {
        if (feAmount == null || feAmount.isZero()) return new BigNumber(0);
        long ratio = getFeRatio(energyType);
        return ratio == 1 ? feAmount.deepCopy() : feAmount.divideSmallInteger(ratio);
    }

    private static long getFeRatio(int energyType) {
        return switch (energyType) {
            case 0 -> 1L;
            case 1 -> FE_PER_RF;
            case 2 -> FE_PER_EU;
            case 3 -> FE_PER_MICRO_IE;
            case 4 -> FE_PER_AE;
            case 5 -> FE_PER_GJ;
            case 6 -> FE_PER_J;
            case 7 -> FE_PER_OP;
            case 8 -> FE_PER_CTEU;
            default -> 1L;
        };
    }

    public static String getEnergyTypeName(int energyType) {
        return switch (energyType) {
            case 0 -> "FE";
            case 1 -> "RF";
            case 2 -> "EU";
            case 3 -> "\u00b5I";
            case 4 -> "AE";
            case 5 -> "GJ";
            case 6 -> "J";
            case 7 -> "OP";
            case 8 -> "CTEU";
            default -> "FE";
        };
    }

    public static int getEnergyTypeFromName(String name) {
        if (name == null || name.isBlank()) return 0;
        return switch (name.strip().toUpperCase(Locale.ROOT)) {
            case "FE" -> 0;
            case "RF" -> 1;
            case "EU", "GTEU" -> 2;
            case "MICRO_IE", "MICROIE", "MICRO-IE", "\u00b5I", "UI" -> 3;
            case "AE", "AE2" -> 4;
            case "GJ" -> 5;
            case "J" -> 6;
            case "OP" -> 7;
            case "CTEU" -> 8;
            default -> 0;
        };
    }
}
