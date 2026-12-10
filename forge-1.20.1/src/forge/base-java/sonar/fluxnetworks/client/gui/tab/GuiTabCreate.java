package sonar.fluxnetworks.client.gui.tab;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.glfw.GLFW;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.FluxTranslate;
import sonar.fluxnetworks.api.gui.EnumNetworkColor;
import sonar.fluxnetworks.api.network.SecurityLevel;
import sonar.fluxnetworks.client.gui.EnumNavigationTab;
import sonar.fluxnetworks.client.gui.basic.GuiButtonCore;
import sonar.fluxnetworks.client.gui.button.ColorButton;
import sonar.fluxnetworks.client.gui.button.SimpleButton;
import sonar.fluxnetworks.common.connection.FluxMenu;
import sonar.fluxnetworks.common.connection.FluxNetwork;
import sonar.fluxnetworks.common.connection.TestEngineMenu;
import sonar.fluxnetworks.register.ClientMessages;

import javax.annotation.Nonnull;

public class GuiTabCreate extends GuiTabEditAbstract {

    public SimpleButton mCreate;

    public GuiTabCreate(@Nonnull FluxMenu menu, @Nonnull Player player) {
        super(menu, player);
        mSecurityLevel = SecurityLevel.PRIVATE;
    }

    @Override
    public EnumNavigationTab getNavigationTab() {
        return EnumNavigationTab.TAB_CREATE;
    }

    @Override
    public void init() {
        super.init();
        mNetworkName.setValue(FluxTranslate.PLAYERS_NETWORK.format(mPlayer.getGameProfile().getName()));

        // two rows
        for (int i = 0; i < EnumNetworkColor.VALUES.length; i++) {
            final EnumNetworkColor color = EnumNetworkColor.VALUES[i];
            ColorButton button = new ColorButton(this,
                    leftPos + 48 + (i % 7) * 16, topPos + 87 + (i / 7) * 16, color.getRGB());
            if (i == 0) {
                mColorButton = button;
                button.setSelected(true);
            }
            mButtons.add(button);
        }

        mCreate = new SimpleButton(this, leftPos + (imageWidth / 2) - 24, topPos + 150, 48, 12,
                FluxTranslate.CREATE.get());
        mCreate.setClickable(false);
        mButtons.add(mCreate);
        onEditSettingsChanged();
    }

    @Override
    protected void drawForegroundLayer(GuiGraphics gr, int mouseX, int mouseY, float deltaTicks) {
        super.drawForegroundLayer(gr, mouseX, mouseY, deltaTicks);
        if (menu instanceof TestEngineMenu && getCurrentPopup() == null) {
            renderTestEngineTooltip(gr, mouseX, mouseY);
        }
    }

    private void renderTestEngineTooltip(GuiGraphics gr, int mouseX, int mouseY) {
        Component tooltip = null;
        if (mouseX >= leftPos + 16 && mouseX < leftPos + 160
                && mouseY >= topPos + 28 && mouseY < topPos + 40) {
            tooltip = Component.translatable("gui.fluxnetworks.test_engine.create.name_help",
                    FluxNetwork.MAX_NETWORK_NAME_LENGTH);
        } else if (mouseX >= leftPos + 16 && mouseX < leftPos + 144
                && mouseY >= topPos + 44 && mouseY < topPos + 59) {
            String security = switch (mSecurityLevel) {
                case PUBLIC -> "public";
                case ENCRYPTED -> "encrypted";
                case PRIVATE -> "private";
            };
            tooltip = Component.translatable("gui.fluxnetworks.test_engine.create.security." + security + "_help");
        } else if (mPassword.isVisible() && mouseX >= leftPos + 16 && mouseX < leftPos + 160
                && mouseY >= topPos + 62 && mouseY < topPos + 74) {
            tooltip = Component.translatable("gui.fluxnetworks.test_engine.create.password_help",
                    FluxNetwork.MAX_PASSWORD_LENGTH);
        } else if (mouseX >= leftPos + 44 && mouseX < leftPos + 162
                && mouseY >= topPos + 83 && mouseY < topPos + 119) {
            tooltip = Component.translatable("gui.fluxnetworks.test_engine.create.color_help");
        } else if (mCreate.isMouseHovered(mouseX, mouseY)) {
            tooltip = Component.translatable("gui.fluxnetworks.test_engine.create.submit_help");
        }
        if (tooltip != null) {
            gr.renderTooltip(font, tooltip, mouseX, mouseY);
        }
    }

    @Override
    public void onButtonClicked(GuiButtonCore button, float mouseX, float mouseY, int mouseButton) {
        super.onButtonClicked(button, mouseX, mouseY, mouseButton);
        if (mouseButton == GLFW.GLFW_MOUSE_BUTTON_LEFT && button == mCreate) {
            //PacketHandler.CHANNEL.sendToServer(new GeneralPacket(GeneralPacketEnum.CREATE_NETWORK,
            // GeneralPacketHandler.getCreateNetworkPacket(name.getText(), color.color, securityType, energyType,
            // password.getText())));

            //C2SNetMsg.createNetwork(nameField.getText(), colorBtn.color, mSecurityLevel, passwordField.getText());

            ClientMessages.createNetwork(getToken(), mNetworkName.getValue(),
                    mColorButton.mColor, mSecurityLevel, mPassword.getValue());
            mCreate.setClickable(false);
        }
    }

    @Override
    public void onEditSettingsChanged() {
        if (mCreate != null) {
            mCreate.setClickable((mSecurityLevel != SecurityLevel.ENCRYPTED || !mPassword.getValue().isEmpty()) &&
                    !mNetworkName.getValue().isEmpty());
        }
    }

    @Override
    protected void onResponseAction(int key, int code) {
        super.onResponseAction(key, code);
        if (key == FluxConstants.REQUEST_CREATE_NETWORK) {
            if (code == FluxConstants.RESPONSE_SUCCESS) {
                switchTab(EnumNavigationTab.TAB_SELECTION, false);
            }
        }
    }
}
