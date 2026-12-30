package com.miae2.client;

import aztech.modern_industrialization.client.machines.gui.MachineMenuClient;
import aztech.modern_industrialization.client.machines.gui.MachineScreen;
import com.miae2.MiAe2PatternProvider;
import com.miae2.machines.blockentities.MePatternProviderBlockEntity;
import com.miae2.machines.init.ModHatches;
import com.miae2.mixin.SlotPositionAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * 接口仓（扩展 / 超大 36 槽档位）的 MI 侧翻页界面 —— <b>纯客户端</b>实现。
 *
 * <p>与供应仓翻页共用底部 20px 横条（{@link ClientPagingBar}）以及「不缓存 Slot 引用、替换自动重排」的防串页机制：
 * MI 在库存变化时会用 {@code UpdateItemSlotPacket / UpdateFluidSlotPacket} 原位替换菜单里的 Slot 对象
 * （{@code slots.set(i, newSlot)}），不跟上的话物品会串页或停留在隐藏坐标。
 *
 * <p>3 页布局：① 物品输入 36；② 流体输入 36；③ 混合页（上 2 排物品输出 18 + 下 2 排流体输出 18）。
 * 基础档（9 槽）不翻页。
 */
@EventBusSubscriber(modid = MiAe2PatternProvider.MOD_ID, value = Dist.CLIENT)
public final class MeInterfacePagingClient {

    private static final int PAGE_COUNT = 3;
    private static final String[] PAGE_NAME_KEYS = {
            "gui.mi_ae2_pattern_provider.page.item_input",
            "gui.mi_ae2_pattern_provider.page.fluid_input",
            "gui.mi_ae2_pattern_provider.page.item_fluid_output",
    };

    private static final int GROUP = ModHatches.INTERFACE_EXTENDED_SLOTS; // 36
    private static final int OUT_GROUP = ModHatches.INTERFACE_TIER_OUTPUT_SLOTS; // 18
    private static final int PER_TYPE = GROUP + OUT_GROUP; // 54

    private static final String BLOCK_ID_EXTENDED = "me_extended_interface_hatch";
    private static final String BLOCK_ID_OVERSIZE = "me_oversize_interface_hatch";

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private static Pager activePager;
    private static int lastPage = 0;

    private MeInterfacePagingClient() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof MachineScreen screen)) {
            return;
        }
        MachineMenuClient menu = screen.getMenu();
        if (menu == null || menu.getGuiParams() == null) {
            return;
        }
        String path = menu.getGuiParams().blockId.getPath();
        if (!BLOCK_ID_EXTENDED.equals(path) && !BLOCK_ID_OVERSIZE.equals(path)) {
            return;
        }

        List<Slot> itemSlots = new ArrayList<>();
        List<Slot> fluidSlots = new ArrayList<>();
        collectMachineSlots(menu, itemSlots, fluidSlots);
        if (itemSlots.size() != PER_TYPE || fluidSlots.size() != PER_TYPE) {
            LOGGER.warn("[接口翻页] 槽位分组不符预期（物品 {} / 流体 {}，每组需要 {}），跳过布局",
                    itemSlots.size(), fluidSlots.size(), PER_TYPE);
            return;
        }

        LOGGER.debug("[接口翻页] 打开界面 blockId={}，启用 3 页翻页布局", path);
        activePager = new Pager(screen, event::addListener);
        activePager.install();
    }

    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        Pager pager = activePager;
        if (pager == null || pager.screen != event.getScreen()) {
            return;
        }
        pager.checkSlotReplacements();
        pager.renderLabel(event.getGuiGraphics());
    }

    private static void collectMachineSlots(MachineMenuClient menu, List<Slot> outItems, List<Slot> outFluids) {
        outItems.clear();
        outFluids.clear();
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) {
                continue;
            }
            if (slot.getClass().getSimpleName().contains("Fluid")) {
                outFluids.add(slot);
            } else {
                outItems.add(slot);
            }
        }
    }

    private static final class Pager {
        private final MachineScreen screen;
        private final java.util.function.Consumer<net.minecraft.client.gui.components.events.GuiEventListener> addListener;
        private final Button prevButton;
        private final Button nextButton;
        private List<Slot> itemSlots = new ArrayList<>();
        private List<Slot> fluidSlots = new ArrayList<>();
        private Slot[] slotSnapshot = new Slot[0];
        private int page;

        Pager(MachineScreen screen,
              java.util.function.Consumer<net.minecraft.client.gui.components.events.GuiEventListener> addListener) {
            this.screen = screen;
            this.addListener = addListener;
            this.page = Math.max(0, Math.min(PAGE_COUNT - 1, lastPage));

            int guiX = screen.x();
            int guiY = screen.y();
            int guiW = screen.getXSize();
            int buttonY = guiY + ClientPagingBar.BUTTON_Y_OFFSET;
            this.prevButton = Button.builder(Component.literal("◀"), b -> setPage(this.page - 1))
                    .bounds(guiX + 20, buttonY, 20, ClientPagingBar.BUTTON_H)
                    .build();
            this.nextButton = Button.builder(Component.literal("▶"), b -> setPage(this.page + 1))
                    .bounds(guiX + guiW - 40, buttonY, 20, ClientPagingBar.BUTTON_H)
                    .build();
        }

        void install() {
            layout();
            this.addListener.accept(this.prevButton);
            this.addListener.accept(this.nextButton);
            refreshTooltips();
        }

        void checkSlotReplacements() {
            List<Slot> current = this.screen.getMenu().slots;
            if (current.size() != this.slotSnapshot.length) {
                layout();
                return;
            }
            for (int i = 0; i < current.size(); i++) {
                if (current.get(i) != this.slotSnapshot[i]) {
                    layout();
                    return;
                }
            }
        }

        private void setPage(int requested) {
            int clamped = Math.max(0, Math.min(PAGE_COUNT - 1, requested));
            if (clamped == this.page) {
                return;
            }
            this.page = clamped;
            lastPage = clamped;
            layout();
            refreshTooltips();
        }

        private void refreshTooltips() {
            this.prevButton.setTooltip(Tooltip.create(arrowTooltip(true)));
            this.nextButton.setTooltip(Tooltip.create(arrowTooltip(false)));
        }

        private Component arrowTooltip(boolean prevDirection) {
            int target = Math.max(0, Math.min(PAGE_COUNT - 1, this.page + (prevDirection ? -1 : 1)));
            Component base = Component.translatable(
                            prevDirection ? "gui.mi_ae2_pattern_provider.page_prev" : "gui.mi_ae2_pattern_provider.page_next")
                    .append(" → ")
                    .append(Component.translatable(PAGE_NAME_KEYS[target]));
            if (target == 2) {
                return base.copy().append("\n").append(
                        Component.translatable("gui.mi_ae2_pattern_provider.page.mixed_hint"));
            }
            return base;
        }

        private void renderLabel(GuiGraphics graphics) {
            ClientPagingBar.drawCenteredLabel(graphics, this.screen, PAGE_NAME_KEYS[this.page], this.page, PAGE_COUNT);
        }

        private void layout() {
            collectMachineSlots(this.screen.getMenu(), this.itemSlots, this.fluidSlots);
            if (this.itemSlots.size() != PER_TYPE || this.fluidSlots.size() != PER_TYPE) {
                return;
            }
            for (int i = 0; i < PER_TYPE; i++) {
                setPos(this.itemSlots.get(i), ClientPagingBar.HIDDEN, ClientPagingBar.HIDDEN);
                setPos(this.fluidSlots.get(i), ClientPagingBar.HIDDEN, ClientPagingBar.HIDDEN);
            }

            switch (this.page) {
                case 0 -> place(this.itemSlots.subList(0, GROUP), 0);
                case 1 -> place(this.fluidSlots.subList(0, GROUP), 0);
                default -> {
                    place(this.itemSlots.subList(GROUP, GROUP + OUT_GROUP), 0);
                    place(this.fluidSlots.subList(GROUP, GROUP + OUT_GROUP), 2);
                }
            }
            this.slotSnapshot = this.screen.getMenu().slots.toArray(new Slot[0]);
        }

        private void place(List<Slot> group, int startRow) {
            int maxRow = MePatternProviderBlockEntity.PAGE_ROWS;
            for (int n = 0; n < group.size(); n++) {
                int row = startRow + n / ClientPagingBar.COLS;
                if (row >= maxRow) {
                    break;
                }
                int col = n % ClientPagingBar.COLS;
                setPos(group.get(n),
                        ClientPagingBar.FIRST_COL_X + col * ClientPagingBar.ROW_HEIGHT,
                        ClientPagingBar.FIRST_ROW_Y + row * ClientPagingBar.ROW_HEIGHT);
            }
        }

        private static void setPos(Slot slot, int x, int y) {
            SlotPositionAccessor accessor = (SlotPositionAccessor) slot;
            accessor.miae2$setX(x);
            accessor.miae2$setY(y);
        }
    }
}
