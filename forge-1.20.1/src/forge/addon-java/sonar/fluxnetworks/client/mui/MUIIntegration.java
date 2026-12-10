package sonar.fluxnetworks.client.mui;

import net.minecraft.client.gui.GuiGraphics;

public class MUIIntegration {

    public static void drawOuterFrame(GuiGraphics gr, float x, float y,
                                      float width, float height, int color) {
        int right = Math.round(x + width);
        int bottom = Math.round(y + height);
        gr.renderOutline(Math.round(x), Math.round(y), right - Math.round(x),
                bottom - Math.round(y), color | 0xFF000000);
    }
}
