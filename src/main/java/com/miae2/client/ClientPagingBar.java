package com.miae2.client;

import aztech.modern_industrialization.client.machines.gui.MachineScreen;
import com.miae2.machines.blockentities.MePatternProviderBlockEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 供应仓与接口仓共用的底部翻页横条几何与标签绘制（保证两种机器的翻页界面像素级一致）。
 * 横条位于最后一排机器槽底边（y=92）与 MI 背包标题（y=112）之间，不碰顶栏标题与右上锁按钮。
 */
final class ClientPagingBar {

    static final int COLS = 9;
    static final int FIRST_COL_X = 8;
    static final int FIRST_ROW_Y = MePatternProviderBlockEntity.SLOT_FIRST_ROW_Y; // 20
    static final int ROW_HEIGHT = MePatternProviderBlockEntity.SLOT_ROW_HEIGHT;   // 18
    /** 隐藏槽坐标：移出画布外，既不渲染也点不到（槽位点击走索引，服务端不受影响）。 */
    static final int HIDDEN = -100_000;

    private static final int LAST_ROW_BOTTOM = FIRST_ROW_Y + MePatternProviderBlockEntity.PAGE_ROWS * ROW_HEIGHT; // 92
    static final int BUTTON_Y_OFFSET = LAST_ROW_BOTTOM + 3; // 95（按钮高 14 → 95..109）
    static final int BUTTON_H = 14;
    static final int LABEL_Y_OFFSET = LAST_ROW_BOTTOM + 6;  // 98（文字高 9 → 98..107）
    private static final int MI_LABEL_COLOR = 4210752;      // #404040，与 MI 自带标签同色、无阴影

    private ClientPagingBar() {
    }

    static void drawCenteredLabel(GuiGraphics graphics, MachineScreen screen, String pageNameKey, int page, int pageCount) {
        Component label = Component.translatable(
                "gui.mi_ae2_pattern_provider.page.label",
                Component.translatable(pageNameKey), page + 1, pageCount);
        Font font = net.minecraft.client.Minecraft.getInstance().font;
        int xSize = screen.getXSize();
        int x = screen.x() + (xSize - font.width(label)) / 2;
        graphics.drawString(font, label, x, screen.y() + LABEL_Y_OFFSET, MI_LABEL_COLOR, false);
    }
}
