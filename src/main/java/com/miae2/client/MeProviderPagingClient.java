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
 * 供应仓（普通 / 扩展）的 MI 侧翻页界面 —— <b>纯客户端</b>实现。
 *
 * <p>共 5 页，每页固定 4 行 × 9 = 36 格：
 * <ol>
 *   <li>物品输入 36 格</li>
 *   <li>流体输入 36 格</li>
 *   <li>物品输出 前 36 格</li>
 *   <li>物品输出 后 36 格</li>
 *   <li>流体输出 36 格</li>
 * </ol>
 *
 * <p><b>重要：MI 会在库存变化时替换 `Slot` 实例</b>（{@code ConfigurableScreenHandler.UpdateItemSlotPacket /
 * UpdateFluidSlotPacket} 处理时执行 {@code slots.set(i, newSlot)}，新槽复制旧槽的 x/y 坐标）。
 * 所以这里<b>绝不缓存 Slot 对象引用</b>：每次布局都从 {@code menu.slots} 现取最新实例（原位替换，列表索引顺序不变），
 * 并且每帧渲染前做一次轻量身份比对 —— 一旦发现槽位实例被换掉，立刻按当前页重新摆位，
 * 否则会出现「材料串到别的页继续更新」或「有物品的格子停在 -100000 画不出来」（2026-12-30 ATM10 实测反馈）。
 */
@EventBusSubscriber(modid = MiAe2PatternProvider.MOD_ID, value = Dist.CLIENT)
public final class MeProviderPagingClient {

    private static final int PAGE_COUNT = 5;

    private static final String[] PAGE_NAME_KEYS = {
            "gui.mi_ae2_pattern_provider.page.item_input",
            "gui.mi_ae2_pattern_provider.page.fluid_input",
            "gui.mi_ae2_pattern_provider.page.item_output_a",
            "gui.mi_ae2_pattern_provider.page.item_output_b",
            "gui.mi_ae2_pattern_provider.page.fluid_output",
    };

    private static final int COLS = ClientPagingBar.COLS;
    private static final int FIRST_COL_X = ClientPagingBar.FIRST_COL_X;
    private static final int FIRST_ROW_Y = ClientPagingBar.FIRST_ROW_Y;
    private static final int ROW_HEIGHT = ClientPagingBar.ROW_HEIGHT;
    private static final int HIDDEN = ClientPagingBar.HIDDEN;
    private static final int BUTTON_Y = ClientPagingBar.BUTTON_Y_OFFSET;
    private static final int BUTTON_H = ClientPagingBar.BUTTON_H;

    private static final String BLOCK_ID_NORMAL = "me_pattern_provider_hatch";
    private static final String BLOCK_ID_EXTENDED = "me_extended_pattern_provider_hatch";

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private static Pager activePager;
    private static int lastPage = 0;

    private MeProviderPagingClient() {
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
        if (!BLOCK_ID_NORMAL.equals(path) && !BLOCK_ID_EXTENDED.equals(path)) {
            return;
        }

        List<Slot> items = new ArrayList<>();
        List<Slot> fluids = new ArrayList<>();
        collectMachineSlots(menu, items, fluids);
        int expectedItems = ModHatches.ITEM_INPUT_SLOTS + ModHatches.ITEM_OUTPUT_SLOTS; // 108
        int expectedFluids = ModHatches.FLUID_INPUT_SLOTS + ModHatches.FLUID_OUTPUT_SLOTS; // 72
        if (items.size() != expectedItems || fluids.size() != expectedFluids) {
            LOGGER.warn("[供应仓翻页] 机器槽数量与预期不符（物品 {} 应 {} / 流体 {} 应 {}），跳过翻页布局",
                    items.size(), expectedItems, fluids.size(), expectedFluids);
            return;
        }

        activePager = new Pager(screen, event::addListener, expectedItems, expectedFluids);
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

    /** 按 MI 建槽顺序收集机器槽（先全部物品槽 [输入→输出]，再全部流体槽 [输入→输出]），每次都读当前 menu.slots。 */
    static void collectMachineSlots(MachineMenuClient menu, List<Slot> outItems, List<Slot> outFluids) {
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
        private final int expectedItems;
        private final int expectedFluids;
        private final Button prevButton;
        private final Button nextButton;
        private List<Slot> itemSlots = new ArrayList<>();
        private List<Slot> fluidSlots = new ArrayList<>();
        private Slot[] slotSnapshot = new Slot[0];
        private int page;

        Pager(MachineScreen screen,
              java.util.function.Consumer<net.minecraft.client.gui.components.events.GuiEventListener> addListener,
              int expectedItems, int expectedFluids) {
            this.screen = screen;
            this.addListener = addListener;
            this.expectedItems = expectedItems;
            this.expectedFluids = expectedFluids;
            this.page = Math.max(0, Math.min(PAGE_COUNT - 1, lastPage));

            int guiX = screen.x();
            int guiY = screen.y();
            int guiW = screen.getXSize();
            this.prevButton = Button.builder(Component.literal("◀"), b -> setPage(this.page - 1))
                    .bounds(guiX + 20, guiY + BUTTON_Y, 20, BUTTON_H)
                    .tooltip(Tooltip.create(Component.translatable("gui.mi_ae2_pattern_provider.page_prev")))
                    .build();
            this.nextButton = Button.builder(Component.literal("▶"), b -> setPage(this.page + 1))
                    .bounds(guiX + guiW - 40, guiY + BUTTON_Y, 20, BUTTON_H)
                    .tooltip(Tooltip.create(Component.translatable("gui.mi_ae2_pattern_provider.page_next")))
                    .build();
        }

        void install() {
            layout();
            this.addListener.accept(this.prevButton);
            this.addListener.accept(this.nextButton);
            refreshTooltips();
        }

        /** 检测 MI 的 UpdateItemSlotPacket / UpdateFluidSlotPacket 是否原位替换过 Slot 实例；换过就按当前页重摆。 */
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
            String prevName = pageNameKey(Math.max(0, this.page - 1));
            String nextName = pageNameKey(Math.min(PAGE_COUNT - 1, this.page + 1));
            this.prevButton.setTooltip(Tooltip.create(
                    Component.translatable("gui.mi_ae2_pattern_provider.page_prev")
                            .append(" → ")
                            .append(Component.translatable(prevName))));
            this.nextButton.setTooltip(Tooltip.create(
                    Component.translatable("gui.mi_ae2_pattern_provider.page_next")
                            .append(" → ")
                            .append(Component.translatable(nextName))));
        }

        private void renderLabel(GuiGraphics graphics) {
            ClientPagingBar.drawCenteredLabel(graphics, this.screen, pageNameKey(this.page), this.page, PAGE_COUNT);
        }

        /** 从当前 menu.slots 取最新 Slot 实例，只把当前页的 36 格摆在第 0–3 行，其余全部移出画布。 */
        private void layout() {
            collectMachineSlots(this.screen.getMenu(), this.itemSlots, this.fluidSlots);
            if (this.itemSlots.size() != this.expectedItems || this.fluidSlots.size() != this.expectedFluids) {
                return;
            }
            for (Slot slot : this.itemSlots) {
                setPos(slot, HIDDEN, HIDDEN);
            }
            for (Slot slot : this.fluidSlots) {
                setPos(slot, HIDDEN, HIDDEN);
            }

            int itemIn = ModHatches.ITEM_INPUT_SLOTS;   // 36
            int fluidIn = ModHatches.FLUID_INPUT_SLOTS; // 36
            List<Slot> visible = switch (this.page) {
                case 0 -> this.itemSlots.subList(0, itemIn);
                case 1 -> this.fluidSlots.subList(0, fluidIn);
                case 2 -> this.itemSlots.subList(itemIn, itemIn + MePatternProviderBlockEntity.PAGE_SIZE);
                case 3 -> this.itemSlots.subList(itemIn + MePatternProviderBlockEntity.PAGE_SIZE,
                        ModHatches.ITEM_INPUT_SLOTS + ModHatches.ITEM_OUTPUT_SLOTS);
                default -> this.fluidSlots.subList(fluidIn, fluidIn + ModHatches.FLUID_OUTPUT_SLOTS);
            };
            for (int n = 0; n < visible.size() && n < MePatternProviderBlockEntity.PAGE_SIZE; n++) {
                int row = n / COLS;
                int col = n % COLS;
                setPos(visible.get(n), FIRST_COL_X + col * ROW_HEIGHT, FIRST_ROW_Y + row * ROW_HEIGHT);
            }

            this.slotSnapshot = this.screen.getMenu().slots.toArray(new Slot[0]);
        }

        private static String pageNameKey(int pageIndex) {
            return PAGE_NAME_KEYS[Math.max(0, Math.min(PAGE_NAME_KEYS.length - 1, pageIndex))];
        }

        private static void setPos(Slot slot, int x, int y) {
            SlotPositionAccessor accessor = (SlotPositionAccessor) slot;
            accessor.miae2$setX(x);
            accessor.miae2$setY(y);
        }
    }
}
