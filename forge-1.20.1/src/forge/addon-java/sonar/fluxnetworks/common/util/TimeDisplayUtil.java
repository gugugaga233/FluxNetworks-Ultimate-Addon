package sonar.fluxnetworks.common.util;

import java.math.BigInteger;

public class TimeDisplayUtil {

    private static final long TICKS_PER_SECOND = 20;
    private static final long SECONDS_PER_MINUTE = 60;
    private static final long MINUTES_PER_HOUR = 60;
    private static final long HOURS_PER_DAY = 24;
    private static final long DAYS_PER_MONTH = 30;
    private static final long MONTHS_PER_YEAR = 12;

    private static final long TICKS_PER_MINUTE = TICKS_PER_SECOND * SECONDS_PER_MINUTE;
    private static final long TICKS_PER_HOUR = TICKS_PER_MINUTE * MINUTES_PER_HOUR;
    private static final long TICKS_PER_DAY = TICKS_PER_HOUR * HOURS_PER_DAY;
    private static final long TICKS_PER_MONTH = TICKS_PER_DAY * DAYS_PER_MONTH;
    private static final long TICKS_PER_YEAR = TICKS_PER_MONTH * MONTHS_PER_YEAR;

    public static String formatTime(BigInteger ticks) {
        if (ticks.compareTo(BigInteger.ZERO) <= 0) {
            return "0s";
        }

        long ticksLong = ticks.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();

        long years = ticksLong / TICKS_PER_YEAR;
        long remainingTicks = ticksLong % TICKS_PER_YEAR;

        long months = remainingTicks / TICKS_PER_MONTH;
        remainingTicks %= TICKS_PER_MONTH;

        long days = remainingTicks / TICKS_PER_DAY;
        remainingTicks %= TICKS_PER_DAY;

        long hours = remainingTicks / TICKS_PER_HOUR;
        remainingTicks %= TICKS_PER_HOUR;

        long minutes = remainingTicks / TICKS_PER_MINUTE;
        long seconds = remainingTicks % TICKS_PER_MINUTE / TICKS_PER_SECOND;

        StringBuilder sb = new StringBuilder();

        if (years > 0) {
            sb.append(years).append("y ");
        }
        if (months > 0) {
            sb.append(months).append("mo ");
        }
        if (days > 0) {
            sb.append(days).append("d ");
        }
        if (hours > 0) {
            sb.append(hours).append("h ");
        }
        if (minutes > 0) {
            sb.append(minutes).append("m ");
        }
        if (seconds > 0 || sb.length() == 0) {
            sb.append(seconds).append("s");
        }

        return sb.toString().trim();
    }

    public static String formatTimeRemaining(BigInteger energy, BigInteger ratePerTick) {
        if (ratePerTick.compareTo(BigInteger.ZERO) == 0) {
            return "Infinite";
        }

        if (ratePerTick.compareTo(BigInteger.ZERO) > 0) {
            BigInteger ticks = energy.divide(ratePerTick);
            return formatTime(ticks);
        } else {
            BigInteger absRate = ratePerTick.negate();
            BigInteger ticks = energy.divide(absRate);
            return "+" + formatTime(ticks);
        }
    }

    public static String formatRate(BigInteger ratePerTick) {
        if (ratePerTick.compareTo(BigInteger.ZERO) == 0) {
            return "0 FE/t";
        }

        BigInteger perSecond = ratePerTick.multiply(BigInteger.valueOf(TICKS_PER_SECOND));
        return EnergyDisplayUtil.format(perSecond, false) + "/s";
    }
}
