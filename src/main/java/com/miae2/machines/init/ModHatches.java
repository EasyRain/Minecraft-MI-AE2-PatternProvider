package com.miae2.machines.init;

import aztech.modern_industrialization.MI;
import aztech.modern_industrialization.machines.MachineBlockEntity;
import aztech.modern_industrialization.machines.gui.MachineGuiParameters;
import aztech.modern_industrialization.machines.init.MachineDefinition;
import aztech.modern_industrialization.machines.init.MachineRegistrationHelper;
import aztech.modern_industrialization.machines.models.MachineCasings;
import aztech.modern_industrialization.machines.multiblocks.HatchType;
import aztech.modern_industrialization.machines.multiblocks.HatchTypes;
import com.miae2.MiAe2PatternProvider;
import com.miae2.ae.MeInterfaceLogic;
import com.miae2.machines.blockentities.MeInterfaceBlockEntity;
import com.miae2.machines.blockentities.MePatternProviderBlockEntity;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/**
 * 注册 ME 样板供应仓（普通 9 样板）与 ME 扩展样板供应仓（36 样板）的自定义 HatchType 与方块。
 * 方块经 MI 的 MachineRegistrationHelper 注册（因此落在 modern_industrialization 命名空间下）。
 * 扩展版仅在安装了 ExtendedAE 时注册。
 */
public final class ModHatches {

    public static final HatchType ME_PATTERN_PROVIDER = HatchTypes.register(
            ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_pattern_provider"),
            MI.id("me_pattern_provider_hatch")
    );

    public static final HatchType ME_EXTENDED_PATTERN_PROVIDER = HatchTypes.register(
            ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_extended_pattern_provider"),
            MI.id("me_extended_pattern_provider_hatch")
    );

    /**
     * ME 接口仓（骨架，2026-11-07）。对标 AE2 的 ME Interface：配置槽按「保持库存」工作，
     * MI 侧提供索引对应的物品/流体输入视图 + 独立输出缓冲。设计与分档见
     * {@code docs/2026-11-07-ME接口仓调研/README.md}。
     */
    public static final HatchType ME_INTERFACE = HatchTypes.register(
            ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_interface"),
            MI.id("me_interface_hatch")
    );

    /** 接口仓的扩展档（36 槽，复用 ExtendedAE 的扩展接口界面；需要 ExtendedAE）。 */
    public static final HatchType ME_EXTENDED_INTERFACE = HatchTypes.register(
            ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_extended_interface"),
            MI.id("me_extended_interface_hatch")
    );

    /** 接口仓的超大档（36 槽，容量 1024 物品 / 64B 流体；需要 ExtendedAE）。 */
    public static final HatchType ME_OVERSIZE_INTERFACE = HatchTypes.register(
            ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_oversize_interface"),
            MI.id("me_oversize_interface_hatch")
    );

    // ---- ME 接口仓的槽位（原版档：两进两出，各 9 格 = 1 页 4 排 × 9）----
    // 扩展 / 超大档的槽数（36 = 4 页 × 9）
    public static final int INTERFACE_EXTENDED_SLOTS = 36;
    public static final int INTERFACE_OVERSIZE_SLOTS = 36;
    /**
     * 扩展 / 超大档的**输出**槽数（每类 18 = 2 排）。
     *
     * <p>输出只是断网缓冲，不需要和输入一样多；18 + 18 恰好一页（2 排物品 + 2 排流体），
     * 于是 MI 侧翻页正好三页：物品入 / 流体入 / 输出。2026-11-07 用户定的版式。
     */
    public static final int INTERFACE_TIER_OUTPUT_SLOTS = 18;

    public static final int INTERFACE_ITEM_INPUT_SLOTS = 9;
    public static final int INTERFACE_ITEM_OUTPUT_SLOTS = 9;
    public static final int INTERFACE_FLUID_INPUT_SLOTS = 9;
    public static final int INTERFACE_FLUID_OUTPUT_SLOTS = 9;
    /** 接口仓流体槽容量：4B = 4000 mB（对齐 AE2 原版接口；超大档为 64B）。 */
    public static final long INTERFACE_FLUID_CAPACITY = 4_000L;

    /**
     * 物品输入槽：<b>36 格（4 排 = 1 页）</b>（2026-12-30 从 9 → 36）。
     * 原因：整合包自定义机器/配方里大量不可堆叠物品（一格只能放一个）或材料种类超过 9 种时，
     * 9 格会直接塞满卡死。每格仍保持无上限容量，底层固定 36、不做可调配置（见
     * {@code MePatternProviderPagingClient} 上的取舍说明）。
     */
    public static final int ITEM_INPUT_SLOTS = 9 * 4;
    /**
     * 物品输出槽：<b>72 格（8 排 = 2 页，分页显示）</b>（2026-10-04 扩到 36；2026-12-30 扩到 72）。
     *
     * <p>为什么不能只有 1 排：EI 的处理阵列按「输出格一共还装得下多少」反推并行倍率，而它<b>真</b>插入时
     * 一格最多 {@code ItemVariant.getMaxStackSize()} = 64（不可堆叠产物更是每格只能 1 个）。
     * 72 格 ⇒ 瞬时缓冲 {@code 72 × 64 = 4608} 件，同时可容纳最多 72 个不可堆叠产物格，且一个产物能被摊到
     * 更多格子上，提高并行上限。
     *
     * <p>为什么不做 5 页全摆在一个屏上：MI 背景贴图高 256（{@code MachineScreen#renderBg} 切片上限），
     * 全摆需要 20 行 ≈ 480px，远超贴图。改用客户端翻页后，每页固定 4 行 36 格，所有页共用一个
     * {@code backgroundHeight = 206}（含底部翻页横条，详见 {@code MePatternProviderBlockEntity#pageGuiHeight()}）。
     */
    public static final int ITEM_OUTPUT_SLOTS = 9 * 8;
    /** 流体输入槽：<b>36 格</b>（2026-12-30 从 9 → 36，自定义配方可能超过 9 种流体）。 */
    public static final int FLUID_INPUT_SLOTS = 9 * 4;
    /** 流体输出槽：<b>36 格</b>（2026-12-30 从 9 → 36，多流体产物 + 输出锁定预留空间）。 */
    public static final int FLUID_OUTPUT_SLOTS = 9 * 4;
    // 超堆叠直接到上限（单等级、无升级）
    public static final long FLUID_CAPACITY = Integer.MAX_VALUE;
    /**
     * 扩展仓的样板槽数：底层库存按 <b>4 页 = 144</b> 预留，实际对外暴露几页由
     * ExtendedAE-Plus 的扩容卡决定（见 {@code MePatternProviderLogic#getPatternInv}）。
     * 无 EAEP / 取不到升级槽时会保守地只暴露 1 页（36）。
     */
    public static final int EXTENDED_PATTERN_SLOTS = 36 * 4;

    public static MachineDefinition<MePatternProviderBlockEntity> ME_PATTERN_PROVIDER_BLOCK;
    public static MachineDefinition<MePatternProviderBlockEntity> ME_EXTENDED_PATTERN_PROVIDER_BLOCK;
    public static MachineDefinition<MeInterfaceBlockEntity> ME_INTERFACE_BLOCK;
    public static MachineDefinition<MeInterfaceBlockEntity> ME_EXTENDED_INTERFACE_BLOCK;
    public static MachineDefinition<MeInterfaceBlockEntity> ME_OVERSIZE_INTERFACE_BLOCK;

    private ModHatches() {
    }

    public static void init() {
        // 自定义机壳（基础方块材质），模型见 assets/mi_ae2_pattern_provider/models/machine_casing/*.json
        MachineCasings.create(
                ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_pattern_provider_hatch"),
                "ME Pattern Provider Hatch"
        );
        MachineCasings.create(
                ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_extended_pattern_provider_hatch"),
                "ME Extended Pattern Provider Hatch"
        );
        // 接口仓机壳：骨架阶段复用样板仓的贴图（model 指向同一个 texture），后续再出独立贴图
        MachineCasings.create(
                ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_interface_hatch"),
                "ME Interface Hatch"
        );
        MachineCasings.create(
                ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_extended_interface_hatch"),
                "ME Extended Interface Hatch"
        );
        MachineCasings.create(
                ResourceLocation.fromNamespaceAndPath(MiAe2PatternProvider.MOD_ID, "me_oversize_interface_hatch"),
                "ME Oversize Interface Hatch"
        );

        ME_PATTERN_PROVIDER_BLOCK = MachineRegistrationHelper.registerMachine(
                "ME Pattern Provider",
                "me_pattern_provider_hatch",
                bet -> new MePatternProviderBlockEntity(
                        bet,
                        guiParams("me_pattern_provider_hatch"),
                        ITEM_INPUT_SLOTS, ITEM_OUTPUT_SLOTS, FLUID_INPUT_SLOTS, FLUID_OUTPUT_SLOTS, FLUID_CAPACITY,
                        ME_PATTERN_PROVIDER, 9, false,
                        () -> ME_PATTERN_PROVIDER_BLOCK.blockDefinition().asItem()
                ),
                MachineBlockEntity::registerItemApi,
                MachineBlockEntity::registerFluidApi
        );

        // 扩展版：仅在安装了 ExtendedAE 时注册方块（无 ExtendedAE 则方块不存在，进存档即消失）。
        if (ModList.get().isLoaded("extendedae")) {
            ME_EXTENDED_PATTERN_PROVIDER_BLOCK = MachineRegistrationHelper.registerMachine(
                    "ME Extended Pattern Provider",
                    "me_extended_pattern_provider_hatch",
                    bet -> new MePatternProviderBlockEntity(
                            bet,
                            guiParams("me_extended_pattern_provider_hatch"),
                            ITEM_INPUT_SLOTS, ITEM_OUTPUT_SLOTS, FLUID_INPUT_SLOTS, FLUID_OUTPUT_SLOTS, FLUID_CAPACITY,
                            ME_EXTENDED_PATTERN_PROVIDER, EXTENDED_PATTERN_SLOTS, true,
                            () -> ME_EXTENDED_PATTERN_PROVIDER_BLOCK.blockDefinition().asItem()
                    ),
                    MachineBlockEntity::registerItemApi,
                    MachineBlockEntity::registerFluidApi
            );
        }

        // ME 接口仓（原版档 9 槽）：骨架阶段先只注册基础档，扩展/超大后续接上
        ME_INTERFACE_BLOCK = MachineRegistrationHelper.registerMachine(
                "ME Interface",
                "me_interface_hatch",
                bet -> new MeInterfaceBlockEntity(
                        bet,
                        interfaceGuiParams("me_interface_hatch"),
                        INTERFACE_ITEM_INPUT_SLOTS, INTERFACE_ITEM_OUTPUT_SLOTS,
                        INTERFACE_FLUID_INPUT_SLOTS, INTERFACE_FLUID_OUTPUT_SLOTS,
                        INTERFACE_FLUID_CAPACITY,
                        MeInterfaceLogic.Tier.BASE,
                        ME_INTERFACE,
                        () -> ME_INTERFACE_BLOCK.blockDefinition().asItem()
                ),
                MachineBlockEntity::registerItemApi,
                MachineBlockEntity::registerFluidApi
        );
        registerInterfaceTiers();
    }

    private static MachineDefinition<MeInterfaceBlockEntity> registerInterfaceVariant(
            String englishName, String blockId, MeInterfaceLogic.Tier tier, HatchType hatchType,
            int itemSlots, int fluidSlots, long fluidCapacity) {
        int outSlots = INTERFACE_TIER_OUTPUT_SLOTS;
        return MachineRegistrationHelper.registerMachine(
                englishName,
                blockId,
                bet -> new MeInterfaceBlockEntity(
                        bet,
                        // 36 槽档位靠客户端翻页，一页固定 4 行 + 底部页标签横条（高 206）；
                        // 基础档（9 槽不翻页）仍用 interfaceGuiParams 的原高度 192。
                        interfaceTierGuiParams(blockId),
                        itemSlots, outSlots, fluidSlots, outSlots,
                        fluidCapacity,
                        tier,
                        hatchType,
                        () -> (blockId.equals("me_interface_hatch")
                                ? ME_INTERFACE_BLOCK
                                : blockId.equals("me_extended_interface_hatch")
                                        ? ME_EXTENDED_INTERFACE_BLOCK
                                        : ME_OVERSIZE_INTERFACE_BLOCK).blockDefinition().asItem()
                ),
                MachineBlockEntity::registerItemApi,
                MachineBlockEntity::registerFluidApi
        );
    }

    // 扩展档 / 超大档：界面复用 ExtendedAE 的 ContainerExInterface，所以需要 ExtendedAE
    private static void registerInterfaceTiers() {
        if (!ModList.get().isLoaded("extendedae")) {
            return;
        }
        ME_EXTENDED_INTERFACE_BLOCK = registerInterfaceVariant(
                "ME Extended Interface", "me_extended_interface_hatch",
                MeInterfaceLogic.Tier.EXTENDED, ME_EXTENDED_INTERFACE,
                INTERFACE_EXTENDED_SLOTS, INTERFACE_EXTENDED_SLOTS, INTERFACE_FLUID_CAPACITY);
        ME_OVERSIZE_INTERFACE_BLOCK = registerInterfaceVariant(
                "ME Oversize Interface", "me_oversize_interface_hatch",
                MeInterfaceLogic.Tier.OVERSIZE, ME_OVERSIZE_INTERFACE,
                INTERFACE_OVERSIZE_SLOTS, INTERFACE_OVERSIZE_SLOTS, 64_000L);
    }

    /**
     * 接口仓的 GUI 参数。
     *
     * <p>{@code blockId} 用**真实方块 id**：MI 用它取界面标题与背景，硬编码成基础档的话
     * 扩展/超大档的标题会错误地显示成「ME接口仓」（2026-11-07 用户实测）。
     *
     * <p>基础档不翻页、直接摆 4 行，用 {@code (9, 9)} 算出原高度 192；扩展/超大档见 {@link #interfaceTierGuiParams}。
     */
    private static MachineGuiParameters interfaceGuiParams(String blockId) {
        return new MachineGuiParameters.Builder(blockId, true)
                .backgroundHeight(MeInterfaceBlockEntity.requiredGuiHeight(9, 9, 9, 9))
                .build();
    }

    /** 扩展 / 超大档接口仓：固定 4 行 + 底部页标签横条高度 206（与供应仓翻页界面一致）。 */
    private static MachineGuiParameters interfaceTierGuiParams(String blockId) {
        return new MachineGuiParameters.Builder(blockId, true)
                .backgroundHeight(MeInterfaceBlockEntity.pageGuiHeight())
                .build();
    }

    /**
     * GUI 参数：固定使用「每页 4 行 + 底部翻页横条」的高度（{@link MePatternProviderBlockEntity#pageGuiHeight()}）。
     *
     * <p>5 页分别是：物品输入 / 流体输入 / 物品输出 1 / 物品输出 2 / 流体输出。翻页是客户端重摆槽位坐标
     * （见 {@code com.miae2.client.MeProviderPagingClient}），所以这里的高度<b>不能</b>再按总槽数算，
     * 否则玩家背包会掉到贴图外。
     */
    private static MachineGuiParameters guiParams(String blockId) {
        return new MachineGuiParameters.Builder(blockId, true)
                .backgroundHeight(MePatternProviderBlockEntity.pageGuiHeight())
                .build();
    }
}
