package sonar.fluxnetworks.client.gui;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.client.gui.basic.GuiTabCore;
import sonar.fluxnetworks.common.connection.FluxMenu;
import sonar.fluxnetworks.common.connection.NetworkStatistics;
import sonar.fluxnetworks.common.device.TileUltimateFluxStorage;
import sonar.fluxnetworks.common.device.energy.container.ContainerState;
import sonar.fluxnetworks.register.ClientMessages;

public class GuiUltimateFluxStorage extends GuiTabCore {

    private BigNumber mNetworkInput = BigNumber.ZERO;
    private BigNumber mNetworkOutput = BigNumber.ZERO;
    private int mInputOutputComparison;
    private boolean mInputFitsLong = true;
    private boolean mOutputFitsLong = true;
    private int mInputUpdateTimer;
    private String mTimeToEmpty = "";
    private String mCachedStored = "0 FE";
    private String mCachedExponent = "0";
    private String mCachedLevel = "0";
    private String mCachedExactLevel = "0";
    private String mCachedExactValue = "0 FE";
    private String mCachedExactExponent = "0";
    private String mCachedLowestEquivalent = "0 FE";
    private String mCachedInput = "0 FE/t";
    private String mCachedOutput = "0 FE/t";
    private String mCachedExactInput = "0 FE/t";
    private String mCachedExactOutput = "0 FE/t";
    private long mCachedSymbolVersion = Long.MIN_VALUE;
    private int mCachedStateMaxK = -1;
    private int mCachedM = -1;
    private int mCachedK = -1;
    private int mCachedMaxCounter = -1;
    private int mCachedTowerHeight = -1;
    private long mCachedDigitsFingerprint;
    private BigNumber.ExponentLayerUsage mCachedLayerUsage =
            new BigNumber.ExponentLayerUsage(0, 0, 0, 0, 0, 0);
    private int mLevelUpAnimationTicks;
    private int mLastEnergyLevel;

    public GuiUltimateFluxStorage(@Nonnull FluxMenu menu, @Nonnull Player player) {
        super(menu, player);
        if (getNetwork().isValid()) {
            ClientMessages.updateNetwork(getToken(), getNetwork(), FluxConstants.NBT_NET_STATISTICS);
        }
    }

    @Override
    public EnumNavigationTab getNavigationTab() {
        return EnumNavigationTab.TAB_HOME;
    }

    @Override
    protected void drawForegroundLayer(GuiGraphics graphics, int mouseX, int mouseY, float deltaTicks) {
        super.drawForegroundLayer(graphics, mouseX, mouseY, deltaTicks);

        int textX = leftPos + 16;
        int textWidth = imageWidth - 32;
        int y = topPos + 8;
        List<Component> tooltip = null;

        drawFittedString(graphics,
                Component.translatable("gui.fluxnetworks.ultimate.title").getString(),
                textX, y, 0x55FF88, textWidth);
        y += 16;

        TileUltimateFluxStorage tile = getUltimateStorage();
        if (tile == null) {
            drawFittedString(graphics,
                    Component.translatable("gui.fluxnetworks.ultimate.stored").getString() + ": 0 FE",
                    textX, y, 0x55FF88, textWidth);
            return;
        }

        graphics.drawString(font,
                Component.translatable("gui.fluxnetworks.ultimate.stored"),
                textX, y, 0xAEB8BF, false);
        y += 11;
        drawFittedString(graphics, mCachedStored, textX, y, 0xFFB84D, textWidth);
        if (isAreaHovered(mouseX, mouseY, textX, y - 11, textWidth, 22)) {
            tooltip = storedTooltip();
        }
        y += 14;
        graphics.fill(textX, y - 2, textX + textWidth, y - 1, 0xFF34434A);

        String levelLine = Component.translatable("gui.fluxnetworks.ultimate.state").getString()
                + ": " + mCachedLevel;
        drawFittedString(graphics, levelLine, textX, y, 0x66E08A, textWidth);
        if (isLineHovered(mouseX, mouseY, textX, y, textWidth)) {
            tooltip = levelTooltip(levelLine);
        }
        y += 13;

        String exponentLine = Component.translatable("gui.fluxnetworks.ultimate.exponent",
                mCachedExponent).getString();
        drawFittedString(graphics, exponentLine, textX, y, 0xC6A6FF, textWidth);
        if (isLineHovered(mouseX, mouseY, textX, y, textWidth)) {
            tooltip = exponentTooltip();
        }
        y += 13;

        String inputLine = Component.translatable("gui.fluxnetworks.ultimate.network_input").getString()
                + ": " + mCachedInput;
        drawFittedString(graphics, inputLine, textX, y, 0x55FF88, textWidth);
        if (isLineHovered(mouseX, mouseY, textX, y, textWidth)) {
            tooltip = flowTooltip(true);
        }
        y += 13;

        String outputLine = Component.translatable("gui.fluxnetworks.ultimate.network_output").getString()
                + ": " + mCachedOutput;
        drawFittedString(graphics, outputLine, textX, y, 0xFF8A47, textWidth);
        if (isLineHovered(mouseX, mouseY, textX, y, textWidth)) {
            tooltip = flowTooltip(false);
        }
        y += 13;

        boolean netDraining = mInputOutputComparison < 0;
        String timingLine = netDraining
                ? Component.translatable("gui.fluxnetworks.ultimate.time_to_empty").getString()
                        + ": " + mTimeToEmpty
                : Component.translatable("gui.fluxnetworks.ultimate.never_full").getString();
        drawFittedString(graphics, timingLine, textX, y,
                netDraining ? 0xFF8A47 : 0xFFB84D, textWidth);
        if (isLineHovered(mouseX, mouseY, textX, y, textWidth)) {
            tooltip = List.of(
                    Component.translatable("gui.fluxnetworks.ultimate.time_help"),
                    Component.literal(timingLine));
        }
        y += 13;

        int capacity = BigNumber.DIGITS_SIZE * BigNumber.EXPONENT_LAYER_COUNT;
        String usageLine = Component.translatable("gui.fluxnetworks.ultimate.exponent_usage_compact",
                mCachedLayerUsage.total(), capacity).getString();
        drawFittedString(graphics, usageLine, textX, y, 0xFFD24A, textWidth);
        if (isLineHovered(mouseX, mouseY, textX, y, textWidth)) {
            tooltip = usageTooltip(usageLine);
        }
        if (mLevelUpAnimationTicks > 0) {
            graphics.fill(0, 0, width, height, 0x99000000);
            String text = Component.translatable(
                    "gui.fluxnetworks.ultimate.level_up", mLastEnergyLevel).getString();
            graphics.drawCenteredString(font, text, width / 2, height / 2, 0xFFD700);
        }
        if (tooltip != null) {
            graphics.renderComponentTooltip(font, tooltip, mouseX, mouseY);
        }
    }

    private List<Component> storedTooltip() {
        List<Component> tooltip = new ArrayList<>();
        String lowestEquivalent = Component.translatable("gui.fluxnetworks.ultimate.lowest_equivalent")
                .getString() + ": " + mCachedStored;
        if (!Screen.hasShiftDown()) {
            tooltip.add(Component.literal(lowestEquivalent));
            tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.shift_details"));
            return tooltip;
        }
        tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.compact_help"));
        addWrapped(tooltip,
                Component.translatable("gui.fluxnetworks.ultimate.exact_value").getString()
                        + ": " + mCachedExactValue);
        addWrapped(tooltip,
                Component.translatable("gui.fluxnetworks.ultimate.lowest_equivalent").getString()
                        + ": " + mCachedLowestEquivalent);
        return tooltip;
    }

    private List<Component> levelTooltip(String levelLine) {
        List<Component> tooltip = new ArrayList<>();
        if (!Screen.hasShiftDown()) {
            tooltip.add(Component.literal(levelLine));
            tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.shift_details"));
            return tooltip;
        }
        tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.state_help"));
        tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.level_unit_help",
                BigNumber.getEnergyLevelUnitCalculationString()));
        addWrapped(tooltip,
                Component.translatable("gui.fluxnetworks.ultimate.state").getString()
                        + ": " + mCachedExactLevel);
        return tooltip;
    }

    private List<Component> exponentTooltip() {
        List<Component> tooltip = new ArrayList<>();
        if (!Screen.hasShiftDown()) {
            tooltip.add(Component.literal(Component.translatable(
                    "gui.fluxnetworks.ultimate.exponent", mCachedExponent).getString()));
            tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.shift_details"));
            return tooltip;
        }
        tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.exponent_help"));
        addWrapped(tooltip,
                Component.translatable("gui.fluxnetworks.ultimate.exact_exponent").getString()
                        + ": " + mCachedExactExponent);
        return tooltip;
    }

    private List<Component> flowTooltip(boolean input) {
        List<Component> tooltip = new ArrayList<>();
        String label = Component.translatable(input
                ? "gui.fluxnetworks.ultimate.network_input"
                : "gui.fluxnetworks.ultimate.network_output").getString();
        if (!Screen.hasShiftDown()) {
            tooltip.add(Component.literal(label + ": " + (input ? mCachedInput : mCachedOutput)));
            tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.shift_details"));
            return tooltip;
        }
        tooltip.add(Component.translatable(input
                ? "gui.fluxnetworks.ultimate.network_input_help"
                : "gui.fluxnetworks.ultimate.network_output_help"));
        addWrapped(tooltip, input ? mCachedExactInput : mCachedExactOutput);
        return tooltip;
    }

    private List<Component> usageTooltip(String usageLine) {
        List<Component> tooltip = new ArrayList<>();
        tooltip.add(Component.translatable("gui.fluxnetworks.ultimate.exponent_usage_help"));
        tooltip.add(Component.literal(usageLine));
        tooltip.add(Component.literal("M: " + mCachedLayerUsage.m() + " / " + BigNumber.DIGITS_SIZE));
        tooltip.add(Component.literal("K: " + mCachedLayerUsage.k() + " / " + BigNumber.DIGITS_SIZE));
        tooltip.add(Component.literal("digits: " + mCachedLayerUsage.digits()
                + " / " + BigNumber.DIGITS_SIZE));
        tooltip.add(Component.literal("maxCounter: " + mCachedLayerUsage.maxCounter()
                + " / " + BigNumber.DIGITS_SIZE));
        tooltip.add(Component.literal("max+1: " + mCachedLayerUsage.maxPlus1()
                + " / " + BigNumber.DIGITS_SIZE));
        tooltip.add(Component.literal("max+2: " + mCachedLayerUsage.maxPlus2()
                + " / " + BigNumber.DIGITS_SIZE));
        return tooltip;
    }

    private void addWrapped(List<Component> lines, String text) {
        String remaining = text;
        int maximumWidth = Math.min(280, width - 24);
        while (!remaining.isEmpty()) {
            String line = font.plainSubstrByWidth(remaining, maximumWidth);
            if (line.isEmpty()) line = remaining.substring(0, 1);
            lines.add(Component.literal(line));
            remaining = remaining.substring(line.length());
        }
    }

    private void drawFittedString(GuiGraphics graphics, String text,
                                  int x, int y, int color, int maximumWidth) {
        if (font.width(text) <= maximumWidth) {
            graphics.drawString(font, text, x, y, color, false);
            return;
        }
        String ellipsis = "...";
        String fitted = font.plainSubstrByWidth(text,
                Math.max(0, maximumWidth - font.width(ellipsis)));
        graphics.drawString(font, fitted + ellipsis, x, y, color, false);
    }

    private static boolean isLineHovered(int mouseX, int mouseY, int x, int y, int width) {
        return isAreaHovered(mouseX, mouseY, x, y, width, 10);
    }

    private static boolean isAreaHovered(int mouseX, int mouseY,
                                         int x, int y, int areaWidth, int areaHeight) {
        return mouseX >= x && mouseX < x + areaWidth && mouseY >= y && mouseY < y + areaHeight;
    }

    private TileUltimateFluxStorage getUltimateStorage() {
        return menu.mProvider instanceof TileUltimateFluxStorage tile ? tile : null;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateDisplayCache();
        if (mLevelUpAnimationTicks > 0) mLevelUpAnimationTicks--;

        mInputUpdateTimer++;
        if (mInputUpdateTimer >= 20) {
            mInputUpdateTimer = 0;
            if (getNetwork().isValid()) {
                ClientMessages.updateNetwork(getToken(), getNetwork(), FluxConstants.NBT_NET_STATISTICS);
            }
            updateNetworkIO();
            updateTimeToEmpty();
        }
    }

    private void updateDisplayCache() {
        TileUltimateFluxStorage tile = getUltimateStorage();
        if (tile == null) return;
        ContainerState state = tile.getContainerState();
        if (state.version() == mCachedSymbolVersion
                && state.stateMaxK() == mCachedStateMaxK
                && state.M() == mCachedM
                && state.K() == mCachedK
                && state.maxCounter() == mCachedMaxCounter
                && state.towerHeight() == mCachedTowerHeight
                && state.digitsFingerprint() == mCachedDigitsFingerprint) {
            return;
        }

        BigNumber value = tile.getContainer();
        mLastEnergyLevel = state.towerHeight();
        mCachedStored = BigNumberDisplayFormatter.compactEnergy(value);
        mCachedExponent = BigNumberDisplayFormatter.compactExponent(value);
        mCachedLevel = BigNumberDisplayFormatter.compactEnergyLevel(value);
        mCachedExactLevel = value.getEnergyLevelString();
        mCachedExactValue = value.toCalculationString();
        mCachedExactExponent = value.toExponentCalculationString();
        mCachedLowestEquivalent = value.toLowestLevelEquivalentString();
        mCachedLayerUsage = value.getExponentLayerUsage();
        mCachedSymbolVersion = state.version();
        mCachedStateMaxK = state.stateMaxK();
        mCachedM = state.M();
        mCachedK = state.K();
        mCachedMaxCounter = state.maxCounter();
        mCachedTowerHeight = state.towerHeight();
        mCachedDigitsFingerprint = state.digitsFingerprint();
    }

    private void updateNetworkIO() {
        if (getNetwork().isValid()) {
            NetworkStatistics statistics = getNetwork().getStatistics();
            mNetworkInput = statistics.energyInputContainer;
            mNetworkOutput = statistics.energyOutputContainer;
            mInputOutputComparison = mNetworkInput.compareTo(mNetworkOutput);
            mInputFitsLong = mNetworkInput.getExactEnergy().isPresent();
            mOutputFitsLong = mNetworkOutput.getExactEnergy().isPresent();
            mCachedInput = appendPerTick(BigNumberDisplayFormatter.compactEnergy(mNetworkInput));
            mCachedOutput = appendPerTick(BigNumberDisplayFormatter.compactEnergy(mNetworkOutput));
            mCachedExactInput = appendPerTick(mNetworkInput.toCalculationString());
            mCachedExactOutput = appendPerTick(mNetworkOutput.toCalculationString());
        } else {
            mNetworkInput = BigNumber.ZERO;
            mNetworkOutput = BigNumber.ZERO;
            mInputOutputComparison = 0;
            mInputFitsLong = true;
            mOutputFitsLong = true;
            mCachedInput = "0 FE/t";
            mCachedOutput = "0 FE/t";
            mCachedExactInput = "0 FE/t";
            mCachedExactOutput = "0 FE/t";
        }
    }

    private static String appendPerTick(String value) {
        if (value == null || value.isEmpty()) return "0 FE/t";
        return value.endsWith(" FE") ? value + "/t" : value + " FE/t";
    }

    private void updateTimeToEmpty() {
        if (mInputOutputComparison >= 0) {
            mTimeToEmpty = "";
            return;
        }
        if (!mInputFitsLong || !mOutputFitsLong) {
            mTimeToEmpty = Component.translatable(
                    "gui.fluxnetworks.ultimate.time_out_of_range").getString();
            return;
        }

        TileUltimateFluxStorage tile = getUltimateStorage();
        if (tile == null) {
            mTimeToEmpty = "";
            return;
        }

        var storedEnergy = tile.getContainer().getExactEnergy();
        BigNumber drain = mNetworkOutput.deepCopy().subtract(mNetworkInput);
        var netDrain = drain.getExactEnergy();
        if (storedEnergy.isEmpty() || netDrain.isEmpty()) {
            mTimeToEmpty = Component.translatable(
                    "gui.fluxnetworks.ultimate.time_out_of_range").getString();
            return;
        }
        if (storedEnergy.get().signum() <= 0) {
            mTimeToEmpty = "0 " + Component.translatable(
                    "gui.fluxnetworks.ultimate.seconds").getString();
            return;
        }
        if (netDrain.get().signum() <= 0) {
            mTimeToEmpty = "";
            return;
        }

        BigInteger seconds = storedEnergy.get().divide(netDrain.get()).divide(BigInteger.valueOf(20));
        mTimeToEmpty = formatTime(seconds);
    }

    private String formatTime(BigInteger totalSeconds) {
        BigInteger[] units = {
                BigInteger.valueOf(365L * 24 * 3600),
                BigInteger.valueOf(30L * 24 * 3600),
                BigInteger.valueOf(24L * 3600),
                BigInteger.valueOf(3600),
                BigInteger.valueOf(60)
        };
        String[] keys = {"years", "months", "days", "hours", "minutes"};
        StringBuilder result = new StringBuilder();
        boolean started = false;
        for (int index = 0; index < units.length; index++) {
            BigInteger[] division = totalSeconds.divideAndRemainder(units[index]);
            if (started || division[0].signum() > 0) {
                if (!result.isEmpty()) result.append(' ');
                result.append(division[0]).append(Component.translatable(
                        "gui.fluxnetworks.ultimate." + keys[index]).getString());
                started = true;
            }
            totalSeconds = division[1];
        }
        if (!result.isEmpty()) result.append(' ');
        result.append(totalSeconds).append(Component.translatable(
                "gui.fluxnetworks.ultimate.seconds").getString());
        return result.toString();
    }
}
