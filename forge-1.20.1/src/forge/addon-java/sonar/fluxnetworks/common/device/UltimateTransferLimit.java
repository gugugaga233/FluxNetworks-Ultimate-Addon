package sonar.fluxnetworks.common.device;

import net.minecraft.nbt.CompoundTag;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.energy.BigNumber;

import javax.annotation.Nullable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;
import java.util.regex.Pattern;

/** A compact input format shared by the connector screens and server settings. */
public record UltimateTransferLimit(String text, @Nullable BigNumber amount) {
    public static final String TAG = "ultimate_transfer_limit";
    public static final String UNLIMITED = "∞";
    public static final int MAX_LENGTH = 128;
    private static final Pattern DECIMAL = Pattern.compile(
            "\\+?([0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)(?:[eE]([+-]?[0-9]+))?");

    @Nullable
    public static UltimateTransferLimit parse(String input) {
        if (input.length() > MAX_LENGTH) return null;
        String value = input.strip();
        switch (value.toLowerCase(Locale.ROOT)) {
            case UNLIMITED, "unlimited", "无限", "无上限" -> {
                return new UltimateTransferLimit(UNLIMITED, null);
            }
        }
        var match = DECIMAL.matcher(value);
        if (!match.matches()) return null;
        BigDecimal coefficient = new BigDecimal(match.group(1)).stripTrailingZeros();
        if (coefficient.signum() == 0) return new UltimateTransferLimit("0", BigNumber.ZERO);
        BigInteger exponent = match.group(2) == null ? BigInteger.ZERO : new BigInteger(match.group(2));
        // The transfer limit is in whole FE. Check integrality without expanding 10^exponent.
        if (exponent.compareTo(BigInteger.valueOf(coefficient.scale())) < 0) return null;
        BigInteger power = exponent.add(BigInteger.valueOf((long) coefficient.precision() - coefficient.scale() - 1));
        BigDecimal mantissa = coefficient.scaleByPowerOfTen(coefficient.scale() - coefficient.precision() + 1);
        BigNumber amount = BigNumber.scientific(mantissa.toPlainString(), power.toString());
        // Keep the user's compact notation if canonicalization adds characters.
        String canonical = power.compareTo(BigInteger.valueOf(18)) <= 0
                ? mantissa.scaleByPowerOfTen(power.intValueExact()).toPlainString()
                : mantissa.toPlainString() + "e" + power;
        return new UltimateTransferLimit(canonical.length() <= MAX_LENGTH ? canonical : value, amount);
    }

    public CompoundTag toEditTag() {
        CompoundTag tag = new CompoundTag();
        if (amount != null) tag.putString(TAG, text);
        tag.putBoolean(FluxConstants.DISABLE_LIMIT, amount == null);
        return tag;
    }
}
