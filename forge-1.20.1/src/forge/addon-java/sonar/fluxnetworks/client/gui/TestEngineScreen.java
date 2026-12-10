package sonar.fluxnetworks.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import sonar.fluxnetworks.api.energy.BigNumber;
import sonar.fluxnetworks.client.ClientCache;
import sonar.fluxnetworks.client.gui.tab.GuiTabDetailedSelection;
import sonar.fluxnetworks.client.mui.MUIIntegration;
import sonar.fluxnetworks.common.connection.TestEngineMenu;
import sonar.fluxnetworks.register.ClientMessages;

import javax.annotation.Nonnull;

public final class TestEngineScreen extends AbstractContainerScreen<TestEngineMenu> {

    private enum Mode {
        VALUE("value"), SCIENTIFIC("scientific"), ARRAY("array");

        private final String key;

        Mode(String key) {
            this.key = key;
        }
    }

    private EditBox mCoefficient;
    private EditBox mExponent;
    private EditBox mLayer;
    private EditBox mIndex;
    private EditBox mDigit;
    private EditBox mEnergyLevel;
    private Button mValueMode;
    private Button mScientificMode;
    private Button mArrayMode;
    private Button mEnabled;
    private Mode mMode = Mode.VALUE;
    private BigNumber mInitialOutput;
    private String mInitialEnergyLevel = "0";
    private boolean mInitialEnabled;
    private int mInitialNetworkId;
    private boolean mDraftEnabled;
    private String mError = "";
    private String mDraftSignature = "";
    private BigNumber mDraftOutput = new BigNumber(0);
    private boolean mInitialized;
    private boolean mOutputEdited;
    private boolean mMagnitudeEdited;
    private boolean mEnergyLevelEdited;
    private boolean mUseDraftUntilMagnitudeEdit;
    private boolean mUpdatingFields;
    private int mStateRequestTicks;

    public TestEngineScreen(TestEngineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 360;
        imageHeight = 278;
        inventoryLabelY = imageHeight + 10;
    }

    @Override
    protected void init() {
        String coefficient = mCoefficient == null ? null : mCoefficient.getValue();
        String exponent = mExponent == null ? "300" : mExponent.getValue();
        String layer = mLayer == null ? "0" : mLayer.getValue();
        String index = mIndex == null ? "0" : mIndex.getValue();
        String digit = mDigit == null ? "300" : mDigit.getValue();
        String energyLevel = mEnergyLevel == null ? "0" : mEnergyLevel.getValue();
        Mode mode = mMode;
        super.init();
        if (!mInitialized) {
            mInitialOutput = menu.getOutputPerTick();
            mInitialEnabled = menu.isEnabled();
            mInitialNetworkId = menu.getNetworkId();
            mDraftEnabled = mInitialEnabled;
            coefficient = initialValueText(mInitialOutput);
            mInitialEnergyLevel = mInitialOutput.getEnergyLevelInputString();
            energyLevel = mInitialEnergyLevel;
            mInitialized = true;
        }

        int modeY = topPos + 27;
        mValueMode = addRenderableWidget(modeButton(Mode.VALUE, leftPos + 12, modeY));
        mScientificMode = addRenderableWidget(modeButton(Mode.SCIENTIFIC, leftPos + 124, modeY));
        mArrayMode = addRenderableWidget(modeButton(Mode.ARRAY, leftPos + 236, modeY));

        mCoefficient = addField(leftPos + 12, topPos + 74, 150, coefficient, "coefficient");
        mExponent = addField(leftPos + 170, topPos + 74, 178, exponent, "exponent");
        mLayer = addField(leftPos + 170, topPos + 74, 52, layer, "layer");
        mIndex = addField(leftPos + 230, topPos + 74, 118, index, "index");
        mDigit = addField(leftPos + 12, topPos + 104, 336, digit, "digit");
        mEnergyLevel = addField(leftPos + 12, topPos + 134, 336, energyLevel, "energy_level");

        int actionY = topPos + 246;
        Button network = addRenderableWidget(Button.builder(Component.translatable("gui.fluxnetworks.test_engine.network"),
                        button -> minecraft.setScreen(new GuiTabDetailedSelection(menu, minecraft.player)))
                .bounds(leftPos + 12, actionY, 102, 20).build());
        network.setTooltip(Tooltip.create(Component.translatable("gui.fluxnetworks.test_engine.network_help")));
        Button revert = addRenderableWidget(Button.builder(Component.translatable("gui.fluxnetworks.test_engine.revert"),
                        button -> revert())
                .bounds(leftPos + 120, actionY, 66, 20).build());
        revert.setTooltip(Tooltip.create(Component.translatable("gui.fluxnetworks.test_engine.revert_help")));
        Button apply = addRenderableWidget(Button.builder(Component.translatable("gui.fluxnetworks.button.apply"),
                        button -> apply())
                .bounds(leftPos + 192, actionY, 66, 20).build());
        apply.setTooltip(Tooltip.create(Component.translatable("gui.fluxnetworks.test_engine.apply_help")));
        mEnabled = addRenderableWidget(Button.builder(enabledLabel(), button -> {
                    mDraftEnabled = !mDraftEnabled;
                    button.setMessage(enabledLabel());
                }).bounds(leftPos + 264, actionY, 84, 20).build());
        mEnabled.setTooltip(Tooltip.create(Component.translatable("gui.fluxnetworks.test_engine.enabled_help")));

        setMode(mode);
        refreshDraft();
        ClientMessages.requestTestEngineState(menu.containerId, menu.getBlockPos());
    }

    private Button modeButton(Mode mode, int x, int y) {
        Button button = Button.builder(Component.translatable("gui.fluxnetworks.test_engine.mode." + mode.key),
                clicked -> switchMode(mode)).bounds(x, y, 112, 20).build();
        button.setTooltip(Tooltip.create(Component.translatable(
                "gui.fluxnetworks.test_engine.mode." + mode.key + "_help")));
        return button;
    }

    private EditBox addField(int x, int y, int width, String value, String tooltipKey) {
        EditBox field = addRenderableWidget(new EditBox(font, x, y, width, 18, Component.empty()));
        field.setMaxLength(4096);
        field.setValue(value);
        field.setTooltip(Tooltip.create(Component.translatable(
                "gui.fluxnetworks.test_engine.field." + tooltipKey + "_help")));
        field.setResponder(text -> {
            if (mUpdatingFields) return;
            if ("energy_level".equals(tooltipKey)) {
                mEnergyLevelEdited = true;
            } else {
                mOutputEdited = true;
                mMagnitudeEdited = true;
                mUseDraftUntilMagnitudeEdit = false;
            }
            mDraftSignature = "";
        });
        return field;
    }

    private void switchMode(Mode mode) {
        if (mode == mMode) return;
        refreshDraft();
        BigNumber current = mError.isEmpty() ? mDraftOutput : null;

        setMode(mode);
        if (current != null) {
            mDraftOutput = current.deepCopy();
            mUseDraftUntilMagnitudeEdit = true;
            mUpdatingFields = true;
            try {
                setNormalizedCoefficient(current);
                if (mode == Mode.SCIENTIFIC) {
                    try {
                        mExponent.setValue(current.toBigIntegerExponent().toString());
                    } catch (ArithmeticException ignored) {
                        mExponent.setValue("0");
                    }
                } else if (mode == Mode.ARRAY) {
                    BigNumber.ExponentDigit digit = current.getSingleExponentDigit().orElse(null);
                    mLayer.setValue(digit == null ? "0" : Integer.toString(digit.layer()));
                    mIndex.setValue(digit == null ? "0" : Integer.toString(digit.index()));
                    mDigit.setValue(digit == null ? "0" : Long.toString(digit.digit()));
                }
            } finally {
                mUpdatingFields = false;
            }
        }
        mOutputEdited = true;
        mDraftSignature = "";
    }

    private void setNormalizedCoefficient(BigNumber value) {
        var coefficient = value.getCoefficient().stripTrailingZeros();
        if (coefficient.scale() < 0) coefficient = coefficient.setScale(0);
        mCoefficient.setValue(coefficient.toPlainString());
    }

    private void setMode(Mode mode) {
        mMode = mode;
        mValueMode.active = mode != Mode.VALUE;
        mScientificMode.active = mode != Mode.SCIENTIFIC;
        mArrayMode.active = mode != Mode.ARRAY;

        mExponent.visible = mode == Mode.SCIENTIFIC;
        mExponent.active = mExponent.visible;
        mLayer.visible = mode == Mode.ARRAY;
        mLayer.active = mLayer.visible;
        mIndex.visible = mode == Mode.ARRAY;
        mIndex.active = mIndex.visible;
        mDigit.visible = mode == Mode.ARRAY;
        mDigit.active = mDigit.visible;
        mCoefficient.setWidth(mode == Mode.VALUE ? 336 : 150);
        mError = "";
    }

    private BigNumber buildOutput() {
        // A summarized exponent such as [layer=...,index=...,digit=...] is a
        // display value, not decimal input. Preserve the exact synchronized
        // container until the user actually edits an output control.
        if (mUseDraftUntilMagnitudeEdit) {
            BigNumber output = mDraftOutput.deepCopy();
            if (mEnergyLevelEdited) setEnergyLevel(output);
            return output;
        }
        if (!mMagnitudeEdited && !mEnergyLevelEdited) return mInitialOutput.deepCopy();
        if (!mMagnitudeEdited) {
            BigNumber output = mInitialOutput.deepCopy();
            setEnergyLevel(output);
            return output;
        }

        String coefficient = required(mCoefficient.getValue(), "value");
        BigNumber output = switch (mMode) {
            case VALUE -> new BigNumber(coefficient);
            case SCIENTIFIC -> BigNumber.scientific(coefficient, decimalExponent());
            case ARRAY -> buildArrayOutput(coefficient);
        };
        if (mMode != Mode.ARRAY) setEnergyLevel(output);
        if (output.signum() < 0) throw new IllegalArgumentException("output must be non-negative");
        return output;
    }

    private BigNumber buildArrayOutput(String coefficient) {
        int layer = parseIntField(mLayer, "layer", 0, BigNumber.EXPONENT_LAYER_COUNT - 1);
        int index = parseIntField(mIndex, "index", 0, BigNumber.DIGITS_SIZE - 1);
        BigNumber output = BigNumber.fromExponentDigit(coefficient, layer, index, 0);
        setEnergyLevel(output);
        try {
            output.addExponentDigitInput(layer, index, required(mDigit.getValue(), "digit"));
        } catch (IllegalArgumentException exception) {
            throw fieldError("digit");
        }
        return output;
    }

    private String energyLevel() {
        return required(mEnergyLevel.getValue(), "energy_level");
    }

    private void setEnergyLevel(BigNumber output) {
        try {
            output.setEnergyLevel(energyLevel());
        } catch (IllegalArgumentException exception) {
            throw fieldError("energy_level");
        }
    }

    private String decimalExponent() {
        String value = required(mExponent.getValue(), "exponent");
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') throw fieldError("exponent");
        }
        return value;
    }

    private int parseIntField(EditBox field, String name, int minimum, int maximum) {
        String value = required(field.getValue(), name);
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < minimum || parsed > maximum) throw fieldError(name);
            return parsed;
        } catch (NumberFormatException exception) {
            throw fieldError(name);
        }
    }

    private long parseLongField(EditBox field, String name, long minimum, long maximum) {
        String value = required(field.getValue(), name);
        try {
            long parsed = Long.parseLong(value);
            if (parsed < minimum || parsed > maximum) throw fieldError(name);
            return parsed;
        } catch (NumberFormatException exception) {
            throw fieldError(name);
        }
    }

    private IllegalArgumentException fieldError(String name) {
        return new IllegalArgumentException(Component.translatable(
                "gui.fluxnetworks.test_engine.error." + name).getString());
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value.trim();
    }

    private void apply() {
        try {
            BigNumber output = buildOutput();
            ClientMessages.applyTestEngine(menu.containerId, menu.getBlockPos(), mDraftEnabled,
                    output.toContainerState(), menu.getEnergyState(), menu.getNetworkId());
            menu.update(mDraftEnabled, output, menu.isAuthorized(), menu.getLastTickOutput(),
                    menu.getNeighborReceivable(), menu.getEnergyState(), menu.getNetworkId());
            mInitialOutput = output.deepCopy();
            mInitialEnergyLevel = output.getEnergyLevelInputString();
            mInitialEnabled = mDraftEnabled;
            mInitialNetworkId = menu.getNetworkId();
            mOutputEdited = false;
            mMagnitudeEdited = false;
            mEnergyLevelEdited = false;
            mUseDraftUntilMagnitudeEdit = false;
            mDraftSignature = "";
            mError = "";
        } catch (RuntimeException exception) {
            mError = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
        }
    }

    private void revert() {
        mMode = Mode.VALUE;
        setMode(Mode.VALUE);
        mCoefficient.setValue(initialValueText(mInitialOutput));
        mEnergyLevel.setValue(mInitialEnergyLevel);
        mOutputEdited = false;
        mMagnitudeEdited = false;
        mEnergyLevelEdited = false;
        mUseDraftUntilMagnitudeEdit = false;
        mDraftSignature = "";
        mDraftOutput = mInitialOutput.deepCopy();
        mDraftEnabled = mInitialEnabled;
        menu.setNetworkId(mInitialNetworkId);
        mEnabled.setMessage(enabledLabel());
        mError = "";
    }

    private Component enabledLabel() {
        return Component.translatable("gui.fluxnetworks.test_engine." + (mDraftEnabled ? "enabled" : "disabled"));
    }

    private static String initialValueText(BigNumber value) {
        String display = value.toDisplayString();
        return display.endsWith(" FE") ? display.substring(0, display.length() - 3) : display;
    }

    @Override
    public void containerTick() {
        super.containerTick();
        if (++mStateRequestTicks >= 20) {
            mStateRequestTicks = 0;
            ClientMessages.requestTestEngineState(menu.containerId, menu.getBlockPos());
        }
    }

    @Override
    public void render(@Nonnull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderStatus(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        renderMetricTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(@Nonnull GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xEE11161A);
        MUIIntegration.drawOuterFrame(graphics, leftPos, topPos, imageWidth, imageHeight, 0x45D483);
        graphics.fill(leftPos + 8, topPos + 56, leftPos + imageWidth - 8, topPos + 162, 0x66242B30);
        graphics.fill(leftPos + 8, topPos + 167, leftPos + imageWidth - 8, topPos + 240, 0x6630383D);
    }

    @Override
    protected void renderLabels(@Nonnull GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 12, 10, 0xFFFFFF, false);
        graphics.drawString(font, fieldLabel("coefficient"), 12, 62, 0xAEB8BF, false);
        if (mMode == Mode.SCIENTIFIC) {
            graphics.drawString(font, fieldLabel("exponent"), 170, 62, 0xAEB8BF, false);
        } else if (mMode == Mode.ARRAY) {
            graphics.drawString(font, fieldLabel("layer"), 170, 62, 0xAEB8BF, false);
            graphics.drawString(font, fieldLabel("index"), 230, 62, 0xAEB8BF, false);
            graphics.drawString(font, fieldLabel("digit"), 12, 92, 0xAEB8BF, false);
        }
        graphics.drawString(font, fieldLabel("energy_level"), 12, 122, 0xAEB8BF, false);
    }

    private Component fieldLabel(String name) {
        return Component.translatable("gui.fluxnetworks.test_engine.field." + name);
    }

    private void renderStatus(GuiGraphics graphics) {
        refreshDraft();

        int x = leftPos + 16;
        int y = topPos + 173;
        drawMetric(graphics, "configured", configuredOutputDisplay(), x, y, 0xF0C75E);
        drawMetric(graphics, "receivable", withPerTickUnit(menu.getNeighborReceivableDisplay()),
                x, y + 14, 0x64D98B);
        drawMetric(graphics, "actual", withPerTickUnit(menu.getLastTickOutputDisplay()),
                x, y + 28, 0x67B7E8);
        drawMetric(graphics, "lowest_equivalent", lowestEquivalentDisplay(),
                x, y + 42, 0xD9A7FF);

        String networkName = networkName();
        String state = Component.translatable(menu.isAuthorized()
                ? "gui.fluxnetworks.test_engine.status.authorized"
                : "gui.fluxnetworks.test_engine.status.unauthorized").getString();
        graphics.drawString(font, fit(networkName + "  |  " + state, 330), x, topPos + 231, 0x9FAAB1, false);
        if (!mError.isEmpty()) {
            graphics.drawString(font, fit(mError, 330), x, topPos + 154, 0xFF6B6B, false);
        }
    }

    private String lowestEquivalentDisplay() {
        return withPerTickUnit(mDraftOutput.toLowestLevelEquivalentString());
    }

    private String configuredOutputDisplay() {
        if (mUseDraftUntilMagnitudeEdit) {
            return perTickDisplay(mDraftOutput);
        }
        if (mMode == Mode.ARRAY && mError.isEmpty()) {
            return perTickDisplay(mDraftOutput);
        }
        if (mMode == Mode.SCIENTIFIC && mError.isEmpty()) {
            return perTickScientificDisplay(mDraftOutput);
        }
        return perTickDisplay(mDraftOutput);
    }

    private void renderMetricTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = leftPos + 12;
        int y = topPos + 169;
        if (mouseX < x || mouseX >= leftPos + imageWidth - 12 || mouseY < y || mouseY >= y + 56) return;

        if (mouseY >= y + 42) {
            graphics.renderTooltip(font, Component.literal(lowestEquivalentDisplay()), mouseX, mouseY);
            return;
        }

        if (mouseY >= y + 28) {
            graphics.renderTooltip(font, Component.literal(withPerTickUnit(menu.getLastTickOutputDisplay())),
                    mouseX, mouseY);
            return;
        }
        if (mouseY >= y + 14) {
            graphics.renderTooltip(font, Component.literal(withPerTickUnit(menu.getNeighborReceivableDisplay())),
                    mouseX, mouseY);
            return;
        }

        if (mMode == Mode.ARRAY && mError.isEmpty()) {
            if (mUseDraftUntilMagnitudeEdit) {
                graphics.renderTooltip(font, Component.literal(configuredOutputDisplay()), mouseX, mouseY);
                return;
            }
            int layer = parseIntField(mLayer, "layer", 0, BigNumber.EXPONENT_LAYER_COUNT - 1);
            int index = parseIntField(mIndex, "index", 0, BigNumber.DIGITS_SIZE - 1);
            long position = (long) layer * BigNumber.DIGITS_SIZE + index;
            long binaryPower = position * 63L;
            String digitInput = required(mDigit.getValue(), "digit");
            graphics.renderComponentTooltip(font, java.util.List.of(
                    Component.literal(configuredOutputDisplay()),
                    Component.translatable("gui.fluxnetworks.test_engine.metric.array_location",
                            layer, index, digitInput),
                    Component.translatable("gui.fluxnetworks.test_engine.metric.array_position_calculation",
                            layer, BigNumber.DIGITS_SIZE, index, position),
                    Component.translatable("gui.fluxnetworks.test_engine.metric.array_input_calculation",
                            digitInput, position, binaryPower),
                    Component.translatable("gui.fluxnetworks.test_engine.metric.array_normalized",
                            mDraftOutput.toExponentCalculationString())), mouseX, mouseY);
            return;
        }
        graphics.renderTooltip(font, Component.literal(configuredOutputDisplay()), mouseX, mouseY);
    }

    private void refreshDraft() {
        String signature = mMode + "\u0000" + mCoefficient.getValue() + "\u0000" + mExponent.getValue()
                + "\u0000" + mLayer.getValue() + "\u0000" + mIndex.getValue() + "\u0000" + mDigit.getValue()
                + "\u0000" + mEnergyLevel.getValue();
        if (signature.equals(mDraftSignature)) return;
        mDraftSignature = signature;
        try {
            mDraftOutput = buildOutput();
            mError = "";
        } catch (RuntimeException exception) {
            mDraftOutput = new BigNumber(0);
            mError = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
        }
    }

    private void drawMetric(GuiGraphics graphics, String key, String value, int x, int y, int color) {
        String label = Component.translatable("gui.fluxnetworks.test_engine.metric." + key).getString();
        graphics.drawString(font, label, x, y, 0xAEB8BF, false);
        graphics.drawString(font, fit(value, 225), x + 105, y, color, false);
    }

    private static String perTickDisplay(BigNumber value) {
        String display = value.toCalculationString();
        return withPerTickUnit(display);
    }

    private static String perTickScientificDisplay(BigNumber value) {
        return withPerTickUnit(value.toCalculationString());
    }

    private static String withPerTickUnit(String display) {
        return display.endsWith(" FE")
                ? display.substring(0, display.length() - 3) + " FE/t"
                : display + "/t";
    }

    private String networkName() {
        var network = ClientCache.getNetwork(menu.getNetworkId());
        return network.isValid()
                ? network.getNetworkName()
                : Component.translatable("gui.fluxnetworks.test_engine.no_network").getString();
    }

    private String fit(String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_RETURN) {
            apply();
            return true;
        }
        if (getFocused() instanceof EditBox editBox && editBox.isFocused()) {
            InputConstants.Key key = InputConstants.getKey(keyCode, scanCode);
            if (minecraft.options.keyInventory.isActiveAndMatches(key)) return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
