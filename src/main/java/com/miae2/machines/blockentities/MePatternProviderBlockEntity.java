package com.miae2.machines.blockentities;

import appeng.api.config.Actionable;
import appeng.api.AECapabilities;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.api.util.AECableType;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderReturnInventory;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.menu.MenuOpener;
import appeng.menu.implementations.PatternProviderMenu;
import appeng.menu.locator.MenuLocators;
import aztech.modern_industrialization.inventory.AbstractConfigurableStack;
import aztech.modern_industrialization.inventory.ConfigurableFluidStack;
import aztech.modern_industrialization.thirdparty.fabrictransfer.api.fluid.FluidVariant;
import aztech.modern_industrialization.thirdparty.fabrictransfer.api.item.ItemVariant;
import aztech.modern_industrialization.inventory.ConfigurableItemStack;
import aztech.modern_industrialization.inventory.MIInventory;
import aztech.modern_industrialization.inventory.SlotPositions;
import aztech.modern_industrialization.machines.BEP;
import aztech.modern_industrialization.machines.MachineBlock;
import aztech.modern_industrialization.machines.MachineBlockEntity;
import aztech.modern_industrialization.machines.MachineComponent;
import aztech.modern_industrialization.machines.components.OrientationComponent;
import aztech.modern_industrialization.machines.gui.MachineGuiParameters;
import aztech.modern_industrialization.machines.multiblocks.HatchBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.HatchType;
import com.miae2.ae.ExtendedAeMenuCompat;
import com.miae2.ae.MePatternProviderLogic;
import com.miae2.machines.init.ModHatches;
import com.miae2.util.IControllerPosHolder;
import com.miae2.util.IUnboundedItemAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.Nameable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.swedz.tesseract.neoforge.compat.mi.api.ComponentStackHolder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * ME 样板供应仓：单方块同时承担物品输入/输出 + 流体输入/输出四种接口，并且是 AE2 网格节点 +
 * 样板供应器。合成请求把输入推进自身仓库存，成品从自身仓库存抽回 ME 网络。
 */
public class MePatternProviderBlockEntity extends HatchBlockEntity
        implements IInWorldGridNodeHost, IGridNodeListener<MePatternProviderBlockEntity>, PatternProviderLogicHost, IActionHost, Nameable, IControllerPosHolder {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 槽位区几何：第一行的 y（相对 GUI 左上角）与行距，与 MI 的 {@code SlotPositions} 一致。
     *
     * <p>四组槽位从上到下依次排：物品输入、流体输入、物品输出、流体输出。MI 的机器界面把玩家背包首行
     * 放在 {@code backgroundHeight - 82}、背包标题放在 {@code backgroundHeight - 94}
     * （见 {@code MachineGuiParameters.Builder#backgroundHeight} 与 {@code MachineScreen#inventoryLabelY}），
     * 所以 GUI 高度必须 ≥ {@link #requiredGuiHeight}，否则最下面几行槽位会被背包盖住。
     */
    public static final int SLOT_FIRST_ROW_Y = 20;
    public static final int SLOT_ROW_HEIGHT = 18;
    /** 槽位区下方给背包标题与背包本体留的余量（见 {@link #requiredGuiHeight}）。 */
    public static final int GUI_BOTTOM_MARGIN = 100;
    /** 翻页界面：每页固定显示的机器槽行数（4 行 × 9 = 36 格）。 */
    public static final int PAGE_ROWS = 4;
    /** 翻页界面：每页槽位数。 */
    public static final int PAGE_SIZE = 9 * PAGE_ROWS;
    /**
     * 翻页横条高度：放在最后一排机器槽底边与 MI 背包标题之间。
     * <p>MI 的背包标题固定在 {@code backgroundHeight - 94}、背包首行在 {@code backgroundHeight - 82}；
     * 最后一排槽底边是 {@code 20 + 18*4 = 92}，加 20px 横条后是 112 ⇒ {@code backgroundHeight = 112 + 94 = 206}。
     * 横条上下都是空白背景，跟机器标题、右上锁按钮、玩家背包物理隔离，不会重叠。
     */
    public static final int PAGER_STRIP_HEIGHT = 20;

    private final List<ConfigurableItemStack> itemInputs;
    private final List<ConfigurableItemStack> itemOutputs;
    private final List<ConfigurableFluidStack> fluidInputs;
    private final List<ConfigurableFluidStack> fluidOutputs;
    private final MIInventory inventory;

    private final IManagedGridNode mainNode;
    private final MePatternProviderLogic logic;

    // 本仓的仓类型（普通 vs 扩展）与样板槽数量、方块图标
    private final HatchType hatchType;
    private final int patternSlots;
    private final boolean extended;
    private final Supplier<Item> iconSupplier;

    // 当前正在处理（累计发配材料中 / 机器制作中）的样板；null 表示空闲
    private IPatternDetails activePattern;
    private int miae2$stuckTicks;
    /**
     * 拆卸时用来**拦截** {@link #dropExtra()} 的收集器。
     *
     * <p>非 null 时 {@code dropExtra()} 把内容塞进它并返回空列表 ⇒ MI 的
     * `MachineBlock#onRemove` 就不会把东西弹到地上，改由我们自己塞进背包。
     * 这样不依赖实体扫描，也就不会被磁铁 / 自动拾取类 mod 抢走（2026-11-11 用户提问）。
     */
    private List<ItemStack> miae2$capturedDrops;
    /** 当前在途的样板（给「智能阻挡」判断用：同一样板不算挡住）。 */
    public IPatternDetails miae2$activePattern() {
        return this.activePattern;
    }

    // 输出格容量守卫的告警去重：只在「口径不一致」这个状态第一次出现时报一次，恢复正常后重置
    private boolean capacityGuardWarned;

    /** 读档初始化只做一次（见 tick()）。 */
    private boolean loadInitDone;

    /** 「网络不再请求」需要连续这么多 tick 才判定任务结束（避开两次 push 之间的空隙）。 */
    private static final int IDLE_CLEANUP_TICKS = 40;

    /** 空闲计时（见 updateActivePattern()）。 */
    private int idleTicks;

    /**
     * 「本仓这一份样板已交付完毕」的去抖计时（见 {@link #updateActivePattern()}）。
     *
     * <p>与 {@link #idleTicks} 分开的原因：多仓单活里，A 交完自己那一份后**整单可能还在跑**（要 B 接着做），
     * 全局 CPU 一定还是忙的；如果拿「整单结束」当放行条件，A 永远不放手、B 永远进不来 —— 死等。
     */
    private int claimIdleTicks;

    /** 「本仓交付完毕」需要连续这么多 tick（避开同一单内两次发配之间的空隙）。 */
    private static final int CLAIM_RELEASE_TICKS = 40;

    // 多方块控制器（处理阵列）的位置，由 ShapeMatcherMixin 在成形时写入
    private BlockPos controllerPos;

    // 阵列内「能源输入仓」的位置，由 ShapeMatcherMixin 在成形时写入；供感应卡定向供电
    private List<BlockPos> energyInputHatchPositions = List.of();

    /**
     * 同一阵列里<b>其它</b> ME 样板供应仓的位置（由 {@code ShapeMatcherMixin} 在成形时写入）。
     *
     * <p>用于「多仓单活」仲裁：同一时刻只允许一个仓接单，其余仓锁输出 + 拒绝 pushPattern，
     * 这样阵列的产物只会落进活动仓 —— 否则每个仓的 returnInv / LOCK_UNTIL_RESULT 是按仓独立的，
     * 产物落到别的仓会让发料仓永远等不到自己的产物而卡死。
     */
    private List<BlockPos> providerSiblingPositions = List.of();

    /** 本 tick 内 AE 调用 pushPattern 的计数（用于按 tick 缓存重检查）。 */
    private int miae2$pushesThisTick;
    private long miae2$pushTickStamp = Long.MIN_VALUE;
    /** 每 tick 只算一次的重检查结果：AE 一 tick 会调 pushPattern 几百上千次，逐次算会卡服务端。 */
    private boolean miae2$cachedMatched;
    private boolean miae2$cachedBusyOrDirty;
    private boolean miae2$cachedCapacityTruthful;
    private IPatternDetails miae2$cachedCheckPattern;


    public MePatternProviderBlockEntity(
            BEP bep,
            MachineGuiParameters guiParams,
            int itemInSlots,
            int itemOutSlots,
            int fluidInSlots,
            int fluidOutSlots,
            long fluidCapacity,
            HatchType hatchType,
            int patternSlots,
            boolean extended,
            Supplier<Item> iconSupplier
    ) {
        super(bep, guiParams, OrientationComponent.Params.noFacingNoOutput());
        this.hatchType = hatchType;
        this.patternSlots = patternSlots;
        this.extended = extended;
        this.iconSupplier = iconSupplier;

        this.itemInputs = new ArrayList<>();
        this.itemOutputs = new ArrayList<>();
        this.fluidInputs = new ArrayList<>();
        this.fluidOutputs = new ArrayList<>();

        for (int i = 0; i < itemInSlots; i++) {
            this.itemInputs.add(unboundedItemInputSlot());
        }
        for (int i = 0; i < itemOutSlots; i++) {
            this.itemOutputs.add(itemOutputSlot());
        }
        for (int i = 0; i < fluidInSlots; i++) {
            this.fluidInputs.add(ConfigurableFluidStack.standardInputSlot(fluidCapacity));
        }
        for (int i = 0; i < fluidOutSlots; i++) {
            this.fluidOutputs.add(ConfigurableFluidStack.standardOutputSlot(fluidCapacity));
        }

        // 槽位容量策略：输入槽无上限、输出槽普通容量 —— 原因见 miae2$enforceSlotCapacityPolicy()
        this.miae2$enforceSlotCapacityPolicy();

        List<ConfigurableItemStack> allItems = new ArrayList<>(this.itemInputs);
        allItems.addAll(this.itemOutputs);
        List<ConfigurableFluidStack> allFluids = new ArrayList<>(this.fluidInputs);
        allFluids.addAll(this.fluidOutputs);

        int itemInY = SLOT_FIRST_ROW_Y;
        int fluidInY = itemInY + SLOT_ROW_HEIGHT * rowsOf(itemInSlots);
        int itemOutY = fluidInY + SLOT_ROW_HEIGHT * rowsOf(fluidInSlots);
        int fluidOutY = itemOutY + SLOT_ROW_HEIGHT * rowsOf(itemOutSlots);

        SlotPositions itemPositions = new SlotPositions.Builder()
                .addSlots(8, itemInY, 9, rowsOf(itemInSlots))
                .addSlots(8, itemOutY, 9, rowsOf(itemOutSlots))
                .build();
        SlotPositions fluidPositions = new SlotPositions.Builder()
                .addSlots(8, fluidInY, 9, rowsOf(fluidInSlots))
                .addSlots(8, fluidOutY, 9, rowsOf(fluidOutSlots))
                .build();

        this.inventory = new MIInventory(allItems, allFluids, itemPositions, fluidPositions);
        this.registerComponents(this.inventory);
        this.miae2$rebindInventoryStacks();

        // AE2 节点与样板供应器逻辑
        this.mainNode = GridHelper.createManagedNode(this, this)
                .setVisualRepresentation(iconSupplier.get())
                .setInWorldNode(true)
                .setTagName("me_pattern_provider");
        this.logic = new MePatternProviderLogic(this.mainNode, this, this, patternSlots);
        this.registerComponents(new LogicComponent());
        this.registerComponents(new CustomNameComponent());
    }

    // ---------- AE2 网格节点生命周期 ----------

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        GridHelper.onFirstTick(this, be -> this.miae2$ensureNode());
    }

    /**
     * 确保 AE 网格节点已创建。
     *
     * <p>不只在 {@code GridHelper.onFirstTick} 里做（那次回调在某些加载/替换方块实体的场景下不触发，
     * 我们已经在读档初始化上踩过一次），{@code tick()} 每帧也会兜一次，创建成功后是个纯判断、几乎零开销。
     *
     * <p>创建成功后补一次 {@code miae2$restoreChannelCard()}：EAEP 的频道卡是在
     * {@code PatternProviderLogic.readFromNBT} 的 TAIL 就 {@code onLoaded()} 的，那时我们的节点还不存在，
     * 它内部的 {@code wakeNode} 会落空 → 链路再也建不起来（表现为「频道卡连接，重进存档后一直断开」，
     * 而电缆连接不受影响）。节点就绪后重新请它恢复一次即可。
     */
    private void miae2$ensureNode() {
        if (this.mainNode.getNode() != null || this.level == null) {
            return;
        }
        this.mainNode.create(this.level, this.getBlockPos());
        if (this.level != null && !this.level.isClientSide()) {
            miae2$INSTANCES.add(new java.lang.ref.WeakReference<>(this));
        }
        this.miae2$ensureOwner();
        this.miae2$restoreChannelCard();
    }

    /**
     * 补写 AE 节点 owner（读档 / 旧存档兼容）。
     *
     * <p>{@link #onPlaced} 只在放置时设 owner；升级前摆出去的仓没有 owner ⇒ 未绑定的频道卡仍然连不上。
     * 这里用 MI 自己持久化的「放置者」（{@code placedBy.placerId}）回填：只要放置者在线就补上。
     * 纯兜底，找不到人就等下次读档——不会有副作用。
     */
    /** 补写结束后就不再重试（成功、或信息不全放弃）。 */
    private boolean miae2$ownerSettled;

    private void miae2$ensureOwner() {
        if (this.miae2$ownerSettled || this.level == null) {
            return;
        }
        var node = this.mainNode.getNode();
        if (node == null) {
            return; // 节点还没建好，下一秒再试
        }
        if (node.getOwningPlayerProfileId() != null) {
            this.miae2$ownerSettled = true;
            return;
        }
        java.util.UUID placer = this.placedBy.placerId;
        if (placer == null || this.level.getServer() == null) {
            this.miae2$ownerSettled = true; // 没有放置者记录 ⇒ 放弃，不再每秒重试
            return;
        }
        var player = this.level.getServer().getPlayerList().getPlayer(placer);
        if (player != null) {
            this.mainNode.setOwningPlayer(player);
            this.miae2$ownerSettled = true;
            LOGGER.info("[节点] 已按放置者补写 AE 节点 owner @ {}", this.getBlockPos());
        }
        // 玩家还不在线（读档瞬间）⇒ 保留未 settled，下一秒继续
    }


    /** 反射请求 EAEP 的频道卡控制器重新建立无线链路；没装 EAEP 时静默跳过。 */
    private void miae2$restoreChannelCard() {
        try {
            Method getController = this.logic.getClass().getMethod("eap$getChannelCardController");
            Object controller = getController.invoke(this.logic);
            if (controller == null) {
                return;
            }
            controller.getClass().getMethod("onLoaded").invoke(controller);
            LOGGER.info("[节点] 网格节点就绪，已请求 EAEP 重新建立频道卡连接 @ {}", this.getBlockPos());
        } catch (NoSuchMethodException ignored) {
            // 未安装 ExtendedAE-Plus（或它没有频道卡功能）→ 正常
        } catch (Throwable t) {
            LOGGER.warn("[节点] 重建频道卡连接失败", t);
        }
    }

    /**
     * 读档 / 区块重载后的一次性初始化。
     *
     * <p>AE2 自己的供应器在 {@code PatternProviderBlockEntity#onReady()} 里做这些事，而我们的方块实体
     * 继承的是 MI 的 {@code HatchBlockEntity}，没有那个钩子，必须自己补——这两步缺失正是
     * 「重进存档后失效 / 阵列不工作 / 重放才好」那一组 bug 的根因。
     */
    private void miae2$onLoadInit() {
        // ⓪ MIInventory.readNbt 会**换掉**它库存里的那批 stack 对象（每读一次档换一批），
        //    所以每次读档后都必须重新绑定，否则我们手里的又变成旧对象 → 阵列与 GUI 各看一套。
        this.miae2$rebindInventoryStacks();

        // ⓪' 顺带把槽位容量策略再摁一遍：输入槽必须无上限、输出槽必须是普通容量。
        //     我们的槽对象每次读档都由构造函数新建（策略在构造时已就位），这里是安全带 ——
        //     一旦有任何路径让 MI 读档后的对象被采纳，输出槽就会带着旧存档的 `miae2$unbounded`
        //     标记回来，那会让处理阵列算错并行倍率并静默销毁产物（见 miae2$enforceSlotCapacityPolicy）。
        this.miae2$enforceSlotCapacityPolicy();

        // ⓪'' 把「空着且没锁」的输出格补锁成空（AIR / 空流体）—— 这是 lockOutputs 一直在维持的不变量：
        //      处理阵列靠 `areAllOutputSlotsLocked()` 消除配方歧义（**全锁住**时遇到第一个匹配配方就 break，
        //      否则可能 matchesMultipleRecipes 直接放弃开工）。
        //      为什么要在这里补：**槽数会变**。2026-10-04 物品输出从 1 排（9 格）扩到 4 排（36 格），
        //      旧存档里只有前几格带着原来的锁，新增的格子是「空且未锁」——不管的话阵列会一直看到
        //      「输出格没全锁」，直到下一次 pushPattern 才恢复正常。
        //      ⚠️ 只锁**空且未锁**的格：已经锁着的（产品锁、或上次遗留的锁）一律不碰 —— 解锁会让在途产物
        //      被当成「不该收」而静默销毁（根因③）。
        this.lockAllEmpty(this.itemOutputs);
        this.lockAllEmpty(this.fluidOutputs);

        // ① 把样板库存重建进 patterns 列表，并通知合成服务。没有这一步，读档后
        //    getAvailablePatterns() 是空的 —— 终端里看得见供应器与样板，但样板完全不参与合成。
        //    （手动把样板拿出来重插会触发 AE2 的库存变更回调，于是又「活」过来，正是这个原因。）
        ItemStack slot0 = this.logic.getPatternInv().getStackInSlot(0);
        this.logic.updatePatterns();
        LOGGER.debug("[读档初始化] 样板槽0={}，重建后 patterns={}",
                slot0.isEmpty() ? "空" : slot0.getItem(), this.logic.getAvailablePatterns().size());

        // ② 读档后**绝不能**去动输出格上已经存在的玩家锁（唯一例外见 ⓪''：给「空且未锁」的新格补锁）。
        //
        //    MI 的处理阵列靠 CrafterComponent#updateActiveRecipe 里的
        //    `boolean outputsLocked = this.areAllOutputSlotsLocked();` 来消除配方歧义：
        //    输出格**全被玩家锁住**时它遇到第一个匹配配方就 break（否则遇到重叠配方会设
        //    matchesMultipleRecipes 并直接放弃开工）。我们的 lockOutputs 正是靠「锁产物格 +
        //    lockAllEmpty 锁掉其余空格」来命中这个机制，让阵列走确定性配方匹配。
        //
        //    我上一版在这里调了 unlockAllOutputs()（想「等同于打掉重放」）——那是错的：
        //    把全锁解掉之后阵列重新看到多个重叠配方 → matchesMultipleRecipes → 拒绝开工，
        //    表现就是「材料发配到缓存里但阵列不工作，打掉重放才好」。玩家重放后重新下单会走一次
        //    pushPattern → lockOutputs 重新上锁 → 于是又正常。
        //
        //    残留输入也不再主动退回网络：那是臆测的修复，反而可能把阵列正在用的料抽走。
        //    锁的清理由 lockOutputs 自己保证（它开头就会 unlockAllOutputs），无需读档时插手。
        this.activePattern = null;
    }

    /**
     * 把四个列表重新指向 {@link MIInventory} <b>当前</b>真正持有的那批 stack。
     *
     * <p>为什么必须这么做：{@code MIInventory} 构造时会对传入的列表做 {@code new ArrayList<>(...)}，
     * 但真正的问题是 {@code MIInventory.readNbt} —— 它 {@code new ConfigurableItemStack(...)} 造一批
     * <b>新对象</b>再 {@code SlotConfig.readSlotList} 塞回自己的列表里。于是：
     * <ul>
     *   <li>构造后、读档前：MI 手里可能是另一批对象（{@code MIItemStorage} 侧也会另建）；</li>
     *   <li><b>每次读档后</b>：MI 手里<b>一定</b>是一批新对象，我们手上的旧引用就悬空了。</li>
     * </ul>
     * 而 {@code appendItemInputs/Outputs}（处理阵列读的）用的是我们的列表，GUI / Jade / 方块能力
     * 用的却是 MI 的那份 —— 两边一分家就会出现「阵列能合成但 GUI 看不到」或反过来的症状。
     * 用对象身份探针实测过：{@code 同一对象=false}。
     *
     * <p>顺序与我们传入 MI 时一致（先输入后输出），所以按当前槽数切分即可；槽数不变，可重复调用。
     */
    private void miae2$rebindInventoryStacks() {
        List<ConfigurableItemStack> miItems = this.inventory.getItemStacks();
        List<ConfigurableFluidStack> miFluids = this.inventory.getFluidStacks();
        int itemIn = this.itemInputs.size();
        int itemOut = this.itemOutputs.size();
        int fluidIn = this.fluidInputs.size();
        int fluidOut = this.fluidOutputs.size();
        if (miItems.size() < itemIn + itemOut || miFluids.size() < fluidIn + fluidOut) {
            LOGGER.warn("[读档初始化] MIInventory 槽数与预期不符（物品 {}/{}，流体 {}/{}），跳过库存重绑定",
                    miItems.size(), itemIn + itemOut, miFluids.size(), fluidIn + fluidOut);
            return;
        }

        // ① MIInventory.readNbt 每次读档都会 new 一批 ConfigurableItemStack 并把内容读进**它们**，
        //    同时用 SlotConfig.readSlotList 把**锁**留在原有对象上（内容在新、锁在旧）。
        //    所以先把内容从 MI 的新对象搬回**我们自始至终不变的那批对象**（锁本来就在我们这儿）。
        miae2$copyItemContents(miItems.subList(0, itemIn), this.itemInputs);
        miae2$copyItemContents(miItems.subList(itemIn, itemIn + itemOut), this.itemOutputs);
        miae2$copyFluidContents(miFluids.subList(0, fluidIn), this.fluidInputs);
        miae2$copyFluidContents(miFluids.subList(fluidIn, fluidIn + fluidOut), this.fluidOutputs);

        // ② 再让 MIInventory 的列表反过来指向**我们的对象**。
        //
        //    ★ 这一步是整套修复的关键：处理阵列在 MultiblockInventoryComponent.rebuild() 里会把我们
        //    （经 appendItemInputs 交出）的 stack **收集进它自己的列表**，而重匹配发生在区块加载时
        //    —— 早于我们这次初始化。所以只要我们的对象**永不更换**，阵列手里的引用就永不悬空；
        //    反过来（改成采用 MI 的新对象）则必然让阵列那边指向一批被抛弃的空对象，症状就是
        //    「读档后阵列能把持久化的旧配方做完，但那配方一结束就再也匹配不到新配方，永久空闲」。
        miItems.clear();
        miItems.addAll(this.itemInputs);
        miItems.addAll(this.itemOutputs);
        miFluids.clear();
        miFluids.addAll(this.fluidInputs);
        miFluids.addAll(this.fluidOutputs);

        // 不变量自检：重绑定后 MIInventory 的列表必须就是我们的对象。一旦分家，
        // GUI/Jade/方块能力 与 处理阵列 会各看一套库存（这正是「能合成但 GUI 看不到」那类 bug）。
        if ((!miItems.isEmpty() && !this.itemInputs.isEmpty() && miItems.get(0) != this.itemInputs.get(0))
                || (!miFluids.isEmpty() && !this.fluidInputs.isEmpty()
                        && miFluids.get(0) != this.fluidInputs.get(0))) {
            LOGGER.warn("[读档初始化] 库存重绑定后 MIInventory 与本地列表仍不是同一批对象，"
                    + "GUI 与处理阵列可能各看一套");
        }
    }

    /** 把 src 的内容拷进 dst（保留 dst 自身的锁/配置）。 */
    private static void miae2$copyItemContents(List<ConfigurableItemStack> src, List<ConfigurableItemStack> dst) {
        for (int i = 0; i < dst.size() && i < src.size(); i++) {
            ConfigurableItemStack from = src.get(i);
            ConfigurableItemStack to = dst.get(i);
            if (from.isEmpty()) {
                to.setAmount(0);
            } else {
                to.setKey(from.getResource());
                to.setAmount(from.getAmount());
            }
        }
    }

    private static void miae2$copyFluidContents(List<ConfigurableFluidStack> src, List<ConfigurableFluidStack> dst) {
        for (int i = 0; i < dst.size() && i < src.size(); i++) {
            ConfigurableFluidStack from = src.get(i);
            ConfigurableFluidStack to = dst.get(i);
            if (from.isEmpty()) {
                to.setAmount(0);
            } else {
                to.setKey(from.getResource());
                to.setAmount(from.getAmount());
            }
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        this.mainNode.destroy();
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        this.mainNode.destroy();
    }

    /**
     * 放置时把<b>放置者</b>设为 AE 节点的 owner。
     *
     * <p>为什么必须做：ExtendedAE-Plus 的频道卡在匹配「同频 + 同所有权」时，对<b>未绑定</b>的卡会用
     * {@code IGridNode#getOwningPlayerProfileId()}（即节点的 owner）作为回退所有者（见 EAEP 的
     * {@code PatternProviderLogicCompatMixin#eap$getFallbackOwner}）。AE2 自己的方块在放置时会设这个 owner，
     * 我们的 MI 仓以前没设 ⇒ 回退所有者是 {@code null}，与收发器主端的 owner 不相等 ⇒ 未绑定的频道卡连不上，
     * 只有显式绑定过的卡能连（用户 2026-11-07 在 ATM10 上实测到的现象）。
     */
    @Override
    public void onPlaced(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.item.ItemStack stack) {
        super.onPlaced(entity, stack);
        if (entity instanceof Player player) {
            this.mainNode.setOwningPlayer(player);
        }
        // 继承物品的自定义名（AE 的行为：改名后挖下来再放回去，名字还在）
        var itemName = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        if (itemName != null && !itemName.getString().isBlank()) {
            this.miae2$setCustomName(itemName);
        }
    }

    @Override
    public void tick() {
        if (this.level != null && !this.level.isClientSide()) {
        }
        super.tick();
        if (this.level == null || this.level.isClientSide()) {
            return;
        }
        // 读档初始化走这里、而不是 AE2 的 GridHelper.onFirstTick：后者在「手动创建/替换方块实体」
        // 的场景（我们的升级路径、以及单元测试复现读档）下不一定触发，挂在它上面会静默不执行。
        // 节点创建也兜在这里（不只靠 GridHelper.onFirstTick）：创建成功后是纯判断，几乎零开销。
        this.miae2$ensureNode();
        if (!this.loadInitDone) {
            this.loadInitDone = true;
            this.miae2$onLoadInit();
        }
        this.drainOutputsToReturnInv();
        this.updateActivePattern();
        this.miae2$ensureIdleOutputLock();
        // 诊断：有料在输入格、但阵列没有在途订单 ⇒ 机器没吃料（卡住）
        if (this.miae2$hasAnyInput() && !this.miae2$isAnyCraftInFlight()) {
            if (++this.miae2$stuckTicks % 100 == 0) {
            }
        } else {
            this.miae2$stuckTicks = 0;
        }
        this.miae2$ensureOwner();
    }

    // ---------- IInWorldGridNodeHost ----------

    @Nullable
    @Override
    public IGridNode getGridNode(Direction dir) {
        return this.mainNode.getNode();
    }

    @Override
    public AECableType getCableConnectionType(Direction dir) {
        return AECableType.SMART;
    }

    // ---------- IActionHost ----------

    @Override
    public IGridNode getActionableNode() {
        return this.mainNode.getNode();
    }

    // ---------- IGridNodeListener ----------

    @Override
    public void onSaveChanges(MePatternProviderBlockEntity nodeOwner, IGridNode node) {
        this.setChanged();
    }

    @Override
    public void onGridChanged(MePatternProviderBlockEntity nodeOwner, IGridNode node) {
        this.setChanged();
    }

    @Override
    public void onStateChanged(MePatternProviderBlockEntity nodeOwner, IGridNode node, State state) {
        this.setChanged();
    }

    // ---------- PatternProviderLogicHost ----------

    /** 全网络已加载的供应仓（环检测要按整张网络算，见 logic 的环检测）。 */
    private static final java.util.List<java.lang.ref.WeakReference<MePatternProviderBlockEntity>> miae2$INSTANCES =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** 有效的、和服务端同 level 的供应仓。 */
    public static java.util.List<MePatternProviderBlockEntity> miae2$liveProviders(net.minecraft.world.level.Level level) {
        var out = new java.util.ArrayList<MePatternProviderBlockEntity>();
        for (var ref : miae2$INSTANCES) {
            var provider = ref.get();
            if (provider != null && !provider.isRemoved() && provider.getLevel() == level) {
                out.add(provider);
            }
        }
        return out;
    }

    /** 同阵列的兄弟供应仓位置（环检测的兜底：正常情况下按全网络算）。 */
    public List<BlockPos> miae2$siblingPositions() {
        return this.providerSiblingPositions;
    }

    @NotNull
    @Override
    public MePatternProviderLogic getLogic() {
        return this.logic;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity() {
        return this;
    }

    @Override
    public EnumSet<Direction> getTargets() {
        // 自身库存即 push 目标，无相邻目标
        return EnumSet.noneOf(Direction.class);
    }

    @Override
    public void saveChanges() {
        this.setChanged();
    }

    @Override
    public AEItemKey getTerminalIcon() {
        // 注意：**不要**在这里现场读控制器方块（getBlockEntity/getBlockState）——
        // 该方法会在菜单/终端构建路径被调用，实测会让多方块成型后右边的升级卡槽插不了卡
        // （2026-11-13 二分定位：只有改成控制器图标后才复现，回退即恢复）。
        return AEItemKey.of(this.iconSupplier.get());
    }

    @Override
    public ItemStack getMainMenuIcon() {
        return new ItemStack(this.iconSupplier.get());
    }

    /**
     * 右键打开 AE2 的样板供应器界面（放样板），而不是 MI 的槽位界面。
     *
     * <p>扩展仓走 ExtendedAE 自己的扩展供应器菜单（EAEP 的样板分页注入在那两个类上）。
     * 但那条路**引用了可选 mod 的类**：如果 ExtendedAE 缺失、版本不匹配，或类加载本身失败
     * （实测过一次：客户端运行中被替换 jar ⇒ `NoClassDefFoundError`），绝不能把服务端线程带崩 ——
     * 退回普通样板界面即可，玩家至少还能放样板、改配置。2026-11-07 用户实测崩溃后加的兜底。
     */
    @Override
    public void openMenu(ServerPlayer player) {
        if (this.extended) {
            try {
                ExtendedAeMenuCompat.openExtendedPatternProvider(player, MenuLocators.forBlockEntity(this));
                return;
            } catch (LinkageError | RuntimeException e) {
                LOGGER.warn("[界面] 扩展供应仓菜单打开失败，退回普通样板界面 @ {}", this.getBlockPos(), e);
            }
        }
        MenuOpener.open(PatternProviderMenu.TYPE, player, MenuLocators.forBlockEntity(this));
    }

    /** 是否是扩展仓（4 页样板容量）。 */
    public boolean isExtended() {
        return this.extended;
    }

    /** 手持任意扳手右键：打开 MI 原生槽位界面（用于手动取出卡住的物品/流体）。 */
    @Override
    public boolean useWrench(Player player, InteractionHand hand, BlockHitResult hitResult) {
        // 扳手 + Shift：直接拆下方块（与 AE2 的扳手行为一致，2026-11-09 ATM10 反馈）
        if (this.miae2$dismantleIfShift(player)) {
            return true;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            super.openMenu(serverPlayer);
        }
        return true;
    }

    /** 挖掘掉落：额外掉落 AE2 样板、返回区物品与在途输出（否则这些会直接消失）。 */
    @Override
    public List<ItemStack> dropExtra() {
        List<ItemStack> drops = super.dropExtra();
        this.logic.addDrops(drops);
        if (this.miae2$capturedDrops != null) {
            this.miae2$capturedDrops.addAll(drops);
            return List.of();   // 交给拆卸流程进背包，不弹到地上
        }
        return drops;
    }

    /** 把当前普通供应仓原位替换为扩展供应仓，保留库存与样板数据（由 RightClickBlock 事件触发）。 */
    public boolean upgradeToExtended() {
        if (this.extended || this.level == null || this.level.isClientSide() || ModHatches.ME_EXTENDED_PATTERN_PROVIDER_BLOCK == null) {
            return false;
        }
        BlockPos pos = this.getBlockPos();
        BlockState extState = ModHatches.ME_EXTENDED_PATTERN_PROVIDER_BLOCK.asBlock().defaultBlockState();
        CompoundTag contents = this.saveWithFullMetadata(this.level.registryAccess());
        BlockEntity newTile = ModHatches.ME_EXTENDED_PATTERN_PROVIDER_BLOCK.blockEntityType().get().create(pos, extState);
        if (newTile == null) {
            return false;
        }
        this.level.removeBlockEntity(pos);
        this.level.removeBlock(pos, false);
        this.level.setBlock(pos, extState, 3);
        this.level.setBlockEntity(newTile);
        newTile.loadWithComponents(contents, this.level.registryAccess());
        newTile.setChanged();
        return true;
    }

    public static boolean isPatternProviderUpgrade(ItemStack stack) {
        return ResourceLocation.fromNamespaceAndPath("extendedae", "pattern_provider_upgrade")
                .equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }


    /** AE2 切割刀：打开 AE 的重命名界面（不要让 MI 的方块交互把它吞掉）。 */
    private net.minecraft.world.ItemInteractionResult miae2$knifeOrPass(
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand,
            net.minecraft.core.Direction side) {
        var stack = player.getItemInHand(hand);
        if (stack.getItem() instanceof appeng.items.tools.quartz.QuartzCuttingKnifeItem
                && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            // AE2 的切割刀只能重命名**物品**（名称压印模板），没有「重命名已放置方块」的路径，
            // 所以这里打开本 mod 自己的重命名界面（客户端 Screen，不占菜单）。
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(serverPlayer,
                    new com.miae2.net.HatchNamePayloads.OpenEditor(this.getBlockPos()));
            return net.minecraft.world.ItemInteractionResult.SUCCESS;
        }
        return null; // 不是切割刀 → 交回调用方
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand, net.minecraft.core.Direction side) {
        var knife = this.miae2$knifeOrPass(player, hand, side);
        if (knife != null) {
            return knife;
        }
        return super.useItemOn(player, hand, side);
    }

    /** 扳手 + Shift：直接把方块拆下来（与 AE2 一致）。 */

    /**
     * 拆卸前把 MI 侧物品槽清空并收集出来。
     *
     * <p>为什么必须做：MI 移除方块时会把它自己的库存也弹到地上（`MachineBlock#onRemove` 那条路），
     * 和我们的「拦截 dropExtra → 进背包」各走各的 ⇒ **同一份东西既进背包又掉地**（2026-11-11 实测
     * 接口仓双份、供应仓 MI 侧东西掉地）。先把槽位掏空，MI 就没东西可弹。
     */
    private void miae2$drainItemSlots(java.util.List<net.minecraft.world.item.ItemStack> out) {
        for (var slot : this.itemInputs) {
            miae2$drainOneSlot(slot, out);
        }
        for (var slot : this.itemOutputs) {
            miae2$drainOneSlot(slot, out);
        }
    }

    private static void miae2$drainOneSlot(aztech.modern_industrialization.inventory.ConfigurableItemStack slot,
                                           java.util.List<net.minecraft.world.item.ItemStack> out) {
        long amount = slot.getAmount();
        if (amount <= 0) {
            return;
        }
        var variant = slot.getResource();
        if (variant == null || variant.equals(aztech.modern_industrialization.thirdparty.fabrictransfer.api.item.ItemVariant.blank())) {
            return;
        }
        int stackAmount = (int) Math.min(amount, Integer.MAX_VALUE);
        if (stackAmount > 0) {
            out.add(variant.toStack(stackAmount));
        }
        slot.setAmount(0);
    }

    private boolean miae2$dismantleIfShift(net.minecraft.world.entity.player.Player player) {
        if (!player.isShiftKeyDown()) {
            return false;
        }
        if (!this.level.isClientSide) {
            var pos = this.getBlockPos();

            // 1) 方块本体（带自定义名）先收进背包
            var blockItem = new net.minecraft.world.item.ItemStack(this.getBlockState().getBlock());
            if (this.customName != null && !this.customName.getString().isBlank()) {
                blockItem.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, this.customName);
            }
            if (!player.getInventory().add(blockItem) && !blockItem.isEmpty()) {
                net.minecraft.world.level.block.Block.popResource(this.level, pos, blockItem);
            }

            // 2) 移除方块：MI 的 `MachineBlock#onRemove` 会调 `dropExtra()`。
            //    我们把它的返回“拦截”下来（见 miae2$capturedDrops），所以不会有东西被弹到地上，
            //    也就不会被磁铁 / 自动拾取类 mod 抢走。
            var captured = new java.util.ArrayList<net.minecraft.world.item.ItemStack>();
            this.miae2$capturedDrops = captured;
            // 先把 MI 侧槽位掏空（否则 MI 移除方块时会另弹一份到地上）
            this.miae2$drainItemSlots(captured);
            try {
                this.level.removeBlock(pos, false);
            } finally {
                this.miae2$capturedDrops = null;
            }

            // 3) 内部东西：优先进背包，放不下才掉地
            for (var stack : captured) {
                if (stack.isEmpty()) {
                    continue;
                }
                boolean added = player.getInventory().add(stack);
                if (!stack.isEmpty()) {
                    net.minecraft.world.level.block.Block.popResource(this.level, pos, stack);
                }
            }

            this.level.playSound(null, pos,
                    net.minecraft.sounds.SoundEvents.ITEM_PICKUP,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.6F, 1.0F);
        }
        return true;
    }

    /** 自定义名的持久化：MI 的 saveAdditional/loadAdditional 是 final，只能走组件。 */
    private final class CustomNameComponent implements aztech.modern_industrialization.machines.MachineComponent {
        private static final String KEY = "miae2_custom_name";

        @Override
        public void writeNbt(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            var name = MePatternProviderBlockEntity.this.getCustomName();
            if (name != null) {
                tag.putString(KEY, net.minecraft.network.chat.Component.Serializer.toJson(name, registries));
            }
        }

        @Override
        public void readNbt(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries,
                boolean client) {
            if (tag.contains(KEY)) {
                try {
                    MePatternProviderBlockEntity.this.miae2$setCustomName(
                            net.minecraft.network.chat.Component.Serializer.fromJson(tag.getString(KEY), registries));
                } catch (Throwable ignored) {
                    // 坏名字不影响加载
                }
            }
        }
    }

    // ---------- Nameable / 自动命名 ----------

    /** 玩家用切割刀设的自定义名（null = 没设过）—— 读档持久化。 */
    private Component customName;

    @Override
    public Component getName() {
        // 有自定义名就用它，否则用默认方块名（「ME样板供应仓」这类），不落到 AE2 的「样板供应器」。
        return this.customName != null ? this.customName : this.getDisplayName();
    }

    @Override
    public boolean hasCustomName() {
        return this.customName != null;
    }

    /**
     * 只在**玩家设过**名字时返回非 null。
     *
     * <p>以前的实现恒返回显示名，导致 Jade 显示「自定义名称：ME样板供应仓」、AE 界面标题也走这条
     * （2026-11-09 ATM10 实机反馈）。`Nameable` 的语义是「自定义名」，没设就该是 null。
     */
    @Override
    public Component getCustomName() {
        return this.customName;
    }

    /** 设置/清除自定义名（切割刀重命名界面用）。 */
    /** 仅客户端：写入本地名字，不触发 sync（客户端调 sync 会抛异常）。 */
    public void miae2$setCustomNameLocal(Component name) {
        this.customName = name;
    }

    public void miae2$setCustomName(Component name) {
        this.customName = name;
        this.setChanged();
        // ⚠️ `onPlaced` 在**客户端**也会跑（放置预测），MI 的 sync() 在逻辑客户端会直接抛
        // `IllegalStateException: Cannot call sync() on the logical client!`（2026-11-09 实机崩溃）。
        if (this.level != null && !this.level.isClientSide()) {
            this.sync();
        }
    }

    @Override
    public PatternContainerGroup getTerminalGroup() {
        // 终端里保留带宿主名的完整命名：「电力高炉样板供应仓」「轧线机处理阵列样板供应仓」，
        // 见 computeAutoName()。
        // 玩家改过名就用自定义名（AE 的语义：自定义名就是这个名字），否则用自动名。
        Component terminalName = this.getCustomName() != null ? this.getCustomName() : this.computeAutoName();
        return new PatternContainerGroup(this.getTerminalIcon(), terminalName, List.of());
    }

    @Override
    public void miae2$setControllerPos(BlockPos pos) {
        this.controllerPos = pos;
    }

    @Override
    public void miae2$setEnergyInputHatchPositions(List<BlockPos> positions) {
        this.energyInputHatchPositions = positions;
    }

    @Override
    public void miae2$setProviderSiblingPositions(List<BlockPos> positions) {
        this.providerSiblingPositions = List.copyOf(positions);
    }

    /** 本仓当前是否有订单在进行（供同阵列的其它仓判断要不要让位）。 */
    public boolean miae2$hasActiveOrder() {
        return this.activePattern != null || this.miae2$isAnyPatternRequested();
    }

    /**
     * 同阵列里是否**别的**供应仓正在做订单 —— 有的话本仓必须让位。
     *
     * <p>判据只看「对方有没有订单在飞」，不看 CPU 忙不忙：CPU 是**全网**的，
     * 用它会让不同阵列互相让位。
     */
    /**
     * 同阵列里是否**别的**供应仓 push 过订单、且还没收尾 —— 多仓单活仲裁的**严格**判据。
     *
     * <p>为什么不用 {@link #miae2$hasActiveOrder()}（含 {@code isAnyPatternRequested()}）：
     * 两个仓装同一张样板时，网络请求该产物会让**两个仓**的判据都为真 ⇒ 互相认为对方在忙 ⇒ 双锁死。
     * 只有「我 push 过、还没收尾」这个状态才真正代表**这个仓当前在干活**。
     */
    public boolean miae2$anotherProviderHasPushedPattern() {
        if (this.level == null || this.providerSiblingPositions.isEmpty()) {
            return false;
        }
        for (BlockPos pos : this.providerSiblingPositions) {
            if (this.level.getBlockEntity(pos) instanceof MePatternProviderBlockEntity other
                    && other.activePattern != null) {
                return true;
            }
        }
        return false;
    }

    // ---------- 让位锁（多仓单活） ----------

    /** 让位锁是否已施加（只用来避免重复 toggle）。 */
    private boolean yieldLocksApplied;

    /**
     * 空闲态「输出全锁」是否已施加。
     *
     * <p>为什么空闲也要锁：接口仓会按「保持量」持续供料，机器就会**在订单之外**一直跑配方；
     * 那些产物不该落进供应仓（会占掉一格、还会在下一单里变成「锁着但没用的格」）。
     * 空闲时把输出全锁成 AIR ⇒ 产物只能进接口仓自己的输出缓冲（那正是它们该去的地方）。
     */
    private boolean idleOutputsLocked;

    /**
     * 空闲态：把输出格锁成 AIR（不允许任何产物落进来）。
     *
     * <p>只在「没有自己的订单、且没在让位」时生效；每 tick 补一次锁，因为残料被抽走后
     * 空出来的格还需要重新锁上（否则下一 tick 又变成可接纳空间）。
     */
    private void miae2$ensureIdleOutputLock() {
        if (this.activePattern != null || this.yieldLocksApplied) {
            return;
        }
        if (!this.idleOutputsLocked) {
            // 首次进入空闲：清掉上一单留下的产品锁，统一改成 AIR 锁
            this.unlockAllOutputs();
            this.idleOutputsLocked = true;
        }
        boolean changed = false;
        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (!stack.isPlayerLocked() && stack.isEmpty()) {
                stack.togglePlayerLock();
                changed = true;
            }
        }
        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (!stack.isPlayerLocked() && stack.isEmpty()) {
                stack.togglePlayerLock();
                changed = true;
            }
        }
        if (changed) {
            this.setChanged();
        }
    }

    /**
     * 让位时锁住**全部**输出格（含已有残料的格）。
     *
     * <p>只锁空格（{@code lockAllEmpty}）不够：残料所在的格仍然对外报告可接纳空间，
     * 阵列会把活动仓的产物塞进这里 ⇒ 活动仓永远等不到自己的产物。
     *
     * <p><b>清空后覆盖，且不还原</b>（2026-11-07 用户定调）：让位时先把锁**全部清空**（含玩家锁）再统一
     * 锁死；结束后不还原。原因是「保留玩家锁」会留下漏口 —— 玩家锁住的格仍报告可接纳空间，
     * 阵列能把料从那里拿走。供应仓与接口仓同此口径，唯一区别是供应仓不参与「还原」这一步。
     */
    private void miae2$applyYieldLocks() {
        if (this.yieldLocksApplied) {
            return;
        }
        this.yieldLocksApplied = true;
        this.idleOutputsLocked = false;
        // 先**清空**所有锁（含玩家自己设的），再统一锁死。
        // 只用「补锁」不清旧锁是漏口：玩家锁住的格仍然对外报告「可接纳该物品」的空间，
        // 阵列就能从那里把料拿走（用户 2026-11-07：「否则可能会从接口的玩家锁定出去」）。
        this.unlockAllOutputs();
        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (!stack.isPlayerLocked()) {
                stack.togglePlayerLock();
            }
        }
        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (!stack.isPlayerLocked()) {
                stack.togglePlayerLock();
            }
        }
    }

    /** 释放让位锁：供应仓不区分「谁的锁」，直接全解。 */
    private void miae2$releaseYieldLocks() {
        if (!this.yieldLocksApplied) {
            return;
        }
        this.yieldLocksApplied = false;
        this.unlockAllOutputs();
    }

    public boolean miae2$anotherProviderActive() {
        if (this.level == null || this.providerSiblingPositions.isEmpty()) {
            return false;
        }
        for (BlockPos pos : this.providerSiblingPositions) {
            if (this.level.getBlockEntity(pos) instanceof MePatternProviderBlockEntity other
                    && other.miae2$hasActiveOrder()) {
                return true;
            }
        }
        return false;
    }

    /** 阵列内能源输入仓的位置（可能为空：阵列未成形 / 没放能源仓）。供感应卡重定向使用。 */
    public List<BlockPos> miae2$getEnergyInputHatchPositions() {
        return this.energyInputHatchPositions;
    }

    /** 根据宿主（控制器 / 阵列里的工作方块）自动命名（扩展版带「扩展」前缀）。 */
    private Component computeAutoName() {
        BlockEntity controller = this.findController();
        if (controller instanceof MachineBlockEntity machine) {
            ItemStack workBlock = findHostedWorkBlock(machine);
            if (!workBlock.isEmpty()) {
                Component workBlockName = workBlock.getHoverName();
                if (workBlock.has(DataComponents.CUSTOM_NAME)) {
                    return workBlockName; // 玩家给工作方块改过名：直接用那个名字
                }
                // 处理阵列：工作方块名 + 「处理阵列」（如「电力高炉处理阵列」）。
                // 终端里不再显示「…样板供应仓」这种长尾巴（2026-11-13 用户要求）。
                return workBlockName.copy().append(Component.translatable("text.mi_ae2_pattern_provider.array_suffix"));
            }
            // 普通多方块（电力高炉、蒸馏塔……）：直接用控制器名字（如「电力高炉」），不加后缀。
            return machine.getDisplayName();
        }
        // 没接控制器 / 控制器不是 MI 机器（理论上不会出现）：回落默认名
        return Component.translatable(this.extended
                ? "text.mi_ae2_pattern_provider.extended_hatch_name"
                : "text.mi_ae2_pattern_provider.hatch_name");
    }

    /** 多方块控制器（任何形态：普通多方块 / EI 处理阵列 / Overdrive 多方块处理阵列）。 */
    @Nullable
    /** 控制器方块实体的类名（null = 找不到控制器）；给「是否 Overdrive 阵列」之类的兼容判断用。 */
    public String miae2$controllerClassName() {
        var controller = this.findController();
        return controller == null ? null : controller.getClass().getName();
    }

    private BlockEntity findController() {
        if (this.controllerPos == null || this.level == null) {
            return null;
        }
        return this.level.getBlockEntity(this.controllerPos);
    }

    /**
     * 控制器里「正在运行的工作方块」；普通多方块（不跑工作方块）返回空。
     *
     * <p>靠 tesseract 的通用组件接口 {@link ComponentStackHolder} 探测，而不是 {@code instanceof}
     * 某个 mod 的阵列类：EI 的 {@code ProcessingArrayMachineComponent} 与 Industrialization
     * Overdrive 的 {@code MultiProcessingArrayMachineComponent} 都实现了它、且都注册在控制器的
     * {@code components} 里，所以<b>两种阵列都能认出来，且本 mod 不需要依赖它们之中任何一个</b>。
     *
     * <p>⚠️ 但「实现了这个接口」不等于「是工作方块」：tesseract 用 accessor mixin
     * （{@code net.swedz.tesseract.neoforge.compat.mi.mixin.accessor.UpgradeComponentAccessor} 等）
     * 把这个接口也混进了 MI 的 {@code UpgradeComponent} / {@code RedstoneControlComponent} /
     * {@code OverdriveComponent} / {@code CasingComponent}；而 tesseract 的多方块基类
     * {@code AbstractElectricMultipliedCraftingMultiblockBlockEntity} 在构造时按
     * {@code upgrades, redstoneControl, overdrive} 的顺序注册，<b>早于</b>阵列子类注册的
     * {@code machines}，偏偏 {@code ComponentStorage#getNullable(Class)} 只返回
     * 「按注册顺序第一个命中」——所以直接取它拿到的是<b>升级槽里的升级物品</b>，
     * 曾经把供应器命名成「中级升级处理阵列…样板供应仓」。这里改成遍历所有候选、只认机器方块物品。
     */
    @NotNull
    public static ItemStack findHostedWorkBlock(MachineBlockEntity controller) {
        List<ItemStack> candidates = new ArrayList<>();
        for (ComponentStackHolder holder : controller.components.getAll(ComponentStackHolder.class)) {
            candidates.add(holder.getStack());
        }
        return pickHostedWorkBlock(candidates);
    }

    /**
     * 从控制器的若干候选物品里挑出真正的工作方块（纯函数，方便自检直接喂数据）。
     *
     * <p>判据是「MI 的机器方块物品」：升级 / 红石模块 / 超频模块都是普通物品，外壳方块也不是
     * {@code MachineBlock}，全部被排除。一个都不匹配时返回空 —— 宁可回落到「普通多方块」分支
     * 显示控制器名，也不拿升级物品的名字去糊一个假阵列名。
     */
    @NotNull
    public static ItemStack pickHostedWorkBlock(List<ItemStack> candidates) {
        for (ItemStack stack : candidates) {
            if (isMachineBlockItem(stack)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** 是不是 MI 的机器方块物品（阵列能装的那种「工作方块」）。 */
    private static boolean isMachineBlockItem(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof MachineBlock;
    }

    // ---------- 样板 push/pull ----------

    /**
     * 把样板的输入（物品+流体）推进自身输入槽。返回是否全部推进成功。
     *
     * <p>⚠️ 这里**不再用** {@code PatternProviderTarget.get(...)} 让 AE2 去解析目标存储。那条路会：
     * <ol>
     *   <li>先问本方块有没有 {@code ME_STORAGE} 能力 —— 有的话目标直接变成「ME 网络本身」，
     *       材料插回网络、仓里永远是空的（按设计就是错的）；</li>
     *   <li>否则回退到 {@code StackWorldBehaviors} 的「外部容器」包装 —— 按<b>方块+面</b>解析出
     *       MI 的库存句柄，具体落到哪些槽取决于 MI 的槽位/面配置，**不可控**。</li>
     * </ol>
     * 实测（诊断日志，两种情况的 {@code ME_STORAGE} 都是"无"，即走的第 2 条）：读档前材料确实落进
     * 本仓 {@code itemInputs}（{@code 物品1/9}），读档后 125 次 push 之后<b>输入表与输出表全为 0</b>，
     * 而 Jade 显示材料就在仓里 —— 也就是说材料被插到了我们校验之外的地方，处理阵列读的却是
     * {@code itemInputs}，于是永远没料 → 「重进存档后发配正常但阵列不工作」。
     *
     * <p>所以改成<b>直接插进自己的输入表</b>：去处唯一、可控，且与"新放置"路径行为完全一致。
     * 单位方面 AE 液滴与 MI 的 mB 都是 1/1000 桶，数值可直接互换。
     */
    public boolean insertPatternInputs(KeyCounter[] inputHolder, IActionSource src) {
        if (this.level == null) {
            return false;
        }

        // 先模拟，确认所有输入都能被**完整**接纳（只接受一部分会造成静默丢料：
        // AE 认为已发配、我们只收下一半，剩下的既不在网络里也不在缓存里）
        for (KeyCounter counter : inputHolder) {
            for (it.unimi.dsi.fastutil.objects.Object2LongMap.Entry<AEKey> entry : counter) {
                long amount = entry.getLongValue();
                if (amount > 0L && this.miae2$insertOwnInput(entry.getKey(), amount, true) < amount) {
                    return false;
                }
            }
        }

        // 全部可接纳，实际推进
        boolean changed = false;
        for (KeyCounter counter : inputHolder) {
            for (it.unimi.dsi.fastutil.objects.Object2LongMap.Entry<AEKey> entry : counter) {
                long amount = entry.getLongValue();
                if (amount > 0L) {
                    this.miae2$insertOwnInput(entry.getKey(), amount, false);
                    changed = true;
                }
            }
        }

        // 通知 MI 这一层：内容变了。setKey/setAmount 只会触发 stack 自身的 ChangeListener，
        // 而 GUI/Jade 与存档看的是**方块实体**的「已修改 / 需同步」状态 —— 不标就会出现
        // 「阵列正常合成，但扳手 GUI 与 Jade 里看不到材料」。MI 自己的仓也是这么做的
        // （如 LargeTankHatch 改完调 setChanged()）。
        if (changed) {
            this.setChanged();
            this.miae2$syncThrottled();
        }
        return true;
    }

    /** 节流后的 sync：同一 tick 只发一次包（大批量发配时每 tick 多次 sync 会明显拖慢服务端）。 */
    private long miae2$lastSyncTick = Long.MIN_VALUE / 2;

    private void miae2$syncThrottled() {
        long now = this.level == null ? 0L : this.level.getGameTime();
        if (now - this.miae2$lastSyncTick < 5L) {
            return;
        }
        this.miae2$lastSyncTick = now;
        if (this.level != null && !this.level.isClientSide()) {
            this.sync();
        }
    }

    /** 往自身输入槽插一份 AE 键值；返回实际能插入的数量。不支持的键类型返回 0（→ push 被拒）。 */
    private long miae2$insertOwnInput(AEKey key, long amount, boolean simulate) {
        if (key instanceof AEItemKey itemKey) {
            // 必须带组件（itemKey.toStack(1)）：自定义配方的不可堆叠物品常靠组件区分（附魔/自定义数据）。
            // 若用裸 Item 建 ItemVariant，MI 拿这个无组件栈去测 Ingredient 会匹配失败，料就卡在仓里不动。
            ItemVariant variant = ItemVariant.of(itemKey.toStack(1));
            long remaining = amount;
            for (ConfigurableItemStack stack : this.itemInputs) {
                if (remaining <= 0L) {
                    break;
                }
                if (!stack.isEmpty() && !stack.getResource().equals(variant)) {
                    continue;
                }
                long toAdd = Math.min(remaining, stack.getRemainingCapacityFor(variant));
                if (toAdd <= 0L) {
                    continue;
                }
                if (!simulate) {
                    if (stack.isEmpty()) {
                        stack.setKey(variant);
                    }
                    stack.setAmount(stack.getAmount() + toAdd);
                }
                remaining -= toAdd;
            }
            return amount - remaining;
        }

        if (key instanceof AEFluidKey fluidKey) {
            FluidVariant variant = FluidVariant.of(fluidKey.toStack(1));
            long remaining = amount;
            for (ConfigurableFluidStack stack : this.fluidInputs) {
                if (remaining <= 0L) {
                    break;
                }
                if (!stack.isEmpty() && !stack.getResource().equals(variant)) {
                    continue;
                }
                // 流体槽的 getRemainingCapacityFor 是 protected，改用公开的 getRemainingSpace()
                long toAdd = Math.min(remaining, stack.getRemainingSpace());
                if (toAdd <= 0L) {
                    continue;
                }
                if (!simulate) {
                    if (stack.isEmpty()) {
                        stack.setKey(variant);
                    }
                    stack.setAmount(stack.getAmount() + toAdd);
                }
                remaining -= toAdd;
            }
            return amount - remaining;
        }

        return 0L; // 化学品等其它键类型本仓没有对应槽位
    }


    private static appeng.api.stacks.AEKey miae2$firstKey(KeyCounter counter) {
        for (var key : counter.keySet()) {
            if (counter.get(key) > 0) {
                return key;
            }
        }
        return null;
    }

    /** 把自身输出槽里的成品搬进 returnInv，由 PatternProviderLogic 的 doWork 回注网络。 */
    private void drainOutputsToReturnInv() {
        PatternProviderReturnInventory returnInv = this.logic.getReturnInv();
        IActionSource src = IActionSource.ofMachine(this);

        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (stack.isEmpty()) {
                continue;
            }
            AEItemKey key = AEItemKey.of(stack.getResource().getItem());
            long amount = stack.getAmount();
            long inserted = returnInv.insert(key, amount, Actionable.MODULATE, src);
            if (inserted > 0L) {
                stack.decrement(inserted);
            }
        }

        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (stack.isEmpty()) {
                continue;
            }
            AEFluidKey key = AEFluidKey.of(stack.getResource().getFluid());
            long amount = stack.getAmount();
            long inserted = returnInv.insert(key, amount, Actionable.MODULATE, src);
            if (inserted > 0L) {
                stack.decrement(inserted);
            }
        }
    }

    /**
     * 把输出格锁定为样板的产物、没用到的格锁为空（让处理阵列走确定性配方匹配）。
     *
     * <p><b>物品产物会「摊开」占满全部物品输出格</b>（当前 4 排 = 36 格），而不是只锁刚好装得下的那一格：
     * 处理阵列（tesseract 的
     * {@code MultipliedCrafterComponent#calculateItemOutputRecipeMultiplier}）是按「输出格一共还能装多少」
     * 二分反推并行倍率的，而它<b>真</b>插入时一格最多放 {@code ItemVariant.getMaxStackSize()} = 64
     * （{@code CrafterComponentHelper#putItemOutputs} 真插入分支用 {@code variant.getMaxStackSize() - amount}，
     * 与模拟分支的 {@code getRemainingCapacityFor()} 在普通容量下等价）。只锁一格 ⇒ 倍率被卡在
     * {@code 64 / 单次产量}；锁 N 格 ⇒ 上限抬到 {@code 64 * N / 单次产量}，而且模拟与真插入完全一致、不会丢产物。
     *
     * <p>流体不摊开：流体输出那一侧的倍率本来就是「对<b>所有</b>能装该流体的格子取最小」
     * （{@code calculateFluidOutputRecipeMultiplier} 里 {@code multiplier = min(...)}），而模拟与真插入用的
     * 都是同一个 {@code getRemainingSpace()} ⇒ 多锁几格既不会抬高上限（上限是单格容量），还可能被某个
     * 已经装了半格的槽拖低，所以一种流体只锁它需要的那一格。
     */
    public void lockOutputs(IPatternDetails patternDetails) {
        this.lockOutputs(patternDetails, 1L);
    }

    /** 按「批数」锁定输出格/储罐（合并发配后一次要吃多批材料）。 */
    public void lockOutputs(IPatternDetails patternDetails, long batches) {
        this.unlockAllOutputs();
        // 锁定必须按「真实产物」来：报给 AE 的列表可能摘掉了副产物，但机器照样会产出它们，
        // 不锁的话阵列算出的可行倍率是 0（容量/单次产量），机器根本不开工。
        IPatternDetails full = com.miae2.ae.MePatternProviderLogic.miae2$fullPattern(patternDetails);
        long factor = com.miae2.ae.MePatternProviderLogic.miae2$scalingFactor(patternDetails, full)
                * Math.max(1L, batches);
        this.miae2$lockItemOutputsSpread(full, factor);

        for (GenericStack output : full.getOutputs()) {
            if (output.what() instanceof AEFluidKey fluidKey) {
                AbstractConfigurableStack.playerLockNoOverride(fluidKey.getFluid(), output.amount() * factor, this.fluidOutputs);
            }
        }

        this.lockAllEmpty(this.itemOutputs);
        this.lockAllEmpty(this.fluidOutputs);
    }

    /**
     * 把物品产物摊到所有物品输出格上：每个产物保底占 1 格，剩下的格每次补给
     * <b>当前倍率上限最低</b>的那个产物（上限 = {@code 64 * 格数 / 单次产量}），把瓶颈抬平 ——
     * 一原材料出多种加工材料时，不会把所有格全给同一种产物。
     */
    private void miae2$lockItemOutputsSpread(IPatternDetails patternDetails, long factor) {
        Map<Item, Long> products = new LinkedHashMap<>();
        for (GenericStack output : patternDetails.getOutputs()) {
            if (output.what() instanceof AEItemKey itemKey) {
                products.merge(itemKey.getItem(), Math.max(1L, output.amount() * factor), Long::sum);
            }
        }
        if (products.isEmpty()) {
            return;
        }

        List<Item> items = new ArrayList<>(products.keySet());
        long[] amounts = new long[items.size()];
        for (int i = 0; i < amounts.length; i++) {
            amounts[i] = products.get(items.get(i));
        }
        int[] quota = spreadOutputQuotas(amounts, this.itemOutputs.size());

        for (int i = 0; i < quota.length; i++) {
            for (int n = 0; n < quota[i]; n++) {
                // requiredAmount 传 1：每调一次就恰好再锁一格（已经锁上的格不会再被选中），
                // 于是一种产物能占住多格，倍率上限随格数线性抬高。
                AbstractConfigurableStack.playerLockNoOverride(items.get(i), 1L, this.itemOutputs);
            }
        }
    }

    /**
     * 把 {@code slots} 个输出格分配给若干产物：每个产物保底 1 格，剩下的格每次补给
     * <b>当前倍率上限最低</b>的那个产物（单产物上限 = {@code 64 * 格数 / 单次产量}）。
     *
     * <p>这个「往最低处加水」的贪心会把各产物的上限抬平，最终格数近似<b>正比于单次产量</b>：
     * 单次产量 {@code 2 / 4 / 8}、36 格 ⇒ {@code 6 / 10 / 20} 格（天花板 160~192），<b>不会</b>退化成
     * 「每个产物 1 格、剩下的全给某一个」。阵列的可行倍率是
     * {@code min_i(64 * 格数_i / 产量_i)}，所以按产量成比例分配恰是这个 max-min 目标的最优解。
     *
     * @param amountsByProduct 各产物的单次产量（须都 &gt; 0）
     * @param slots            可用的输出格数
     * @return 与入参同序的格数分配；总和为 {@code min(slots, …)}~{@code slots}
     *         （产物种类数 &gt; slots 时，多出来的产物分不到格）
     */
    public static int[] spreadOutputQuotas(long[] amountsByProduct, int slots) {
        int count = amountsByProduct.length;
        int[] quota = new int[count];
        int assigned = 0;
        for (int i = 0; i < count && assigned < slots; i++, assigned++) {
            quota[i] = 1;
        }
        while (assigned < slots) {
            int best = -1;
            double lowestCeiling = Double.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                if (quota[i] == 0) {
                    continue;
                }
                double ceiling = 64.0D * quota[i] / amountsByProduct[i];
                if (ceiling < lowestCeiling) {
                    lowestCeiling = ceiling;
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            quota[best]++;
            assigned++;
        }
        return quota;
    }

    /** 诊断用：把 push 的输入量拼成 "id xN, ..." */
    private static String summarizeInputs(KeyCounter[] holders) {
        var sb = new StringBuilder();
        for (var holder : holders) {
            if (holder == null) {
                continue;
            }
            for (var key : holder.keySet()) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(key.getId()).append(" x").append(holder.get(key));
            }
        }
        return sb.toString();
    }

    /** 诊断用：当前输入槽里有什么 */
    private String miae2$summarizeInputSlots() {
        var sb = new StringBuilder();
        for (var slot : this.itemInputs) {
            if (slot.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(slot.getResource().getItem()).append(" x").append(slot.getAmount());
        }
        return sb.toString();
    }

    private void unlockAllOutputs() {
        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (stack.isPlayerLocked()) {
                stack.togglePlayerLock();
            }
        }
        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (stack.isPlayerLocked()) {
                stack.togglePlayerLock();
            }
        }
    }

    private static void lockAllEmpty(List<? extends AbstractConfigurableStack<?, ?>> stacks) {
        for (AbstractConfigurableStack<?, ?> stack : stacks) {
            if (stack.isEmpty() && !stack.isPlayerLocked()) {
                stack.togglePlayerLock();
            }
        }
    }

    /** 把尚未被阵列消耗的输入（仍在输入槽里的）导回 ME 网络。 */
    private void returnInputsToNetwork() {
        IGrid grid = this.logic.getGrid();
        if (grid == null) {
            return;
        }
        MEStorage networkInv = grid.getStorageService().getInventory();
        if (networkInv == null) {
            return;
        }
        IActionSource src = IActionSource.ofMachine(this);

        for (ConfigurableItemStack stack : this.itemInputs) {
            if (stack.isEmpty()) {
                continue;
            }
            // 退回网络同样保留组件，避免自定义物品被洗成裸物品
            AEItemKey key = AEItemKey.of(stack.getResource().toStack(1));
            long amount = stack.getAmount();
            long inserted = networkInv.insert(key, amount, Actionable.MODULATE, src);
            if (inserted > 0L) {
                stack.decrement(inserted);
            }
        }
        for (ConfigurableFluidStack stack : this.fluidInputs) {
            if (stack.isEmpty()) {
                continue;
            }
            AEFluidKey key = AEFluidKey.of(stack.getResource().toStack(1));
            long amount = stack.getAmount();
            long inserted = networkInv.insert(key, amount, Actionable.MODULATE, src);
            if (inserted > 0L) {
                stack.decrement(inserted);
            }
        }
    }

    /**
     * push 入口（供 MePatternProviderLogic 调用）：同一样板累计发配，<b>空闲时换样板</b>。
     *
     * <p>换样板只在「上一份真的做完」时放行 —— 三个条件任一不满足就先拒收（AE 下一 tick 会再试）：
     * <ul>
     *   <li>{@code isAnyCraftInFlight()}：阵列正握着这一份（输出格有机器锁）。这时候改锁，在途的那批产物
     *       会因为新锁不认它而被 {@code putItemOutputs} 静默销毁（见 {@code CHANGELOG} 里丢产物的那一版）；</li>
     *   <li>{@code hasAnyInput()}：仓里还压着上一份的材料，先让阵列吃完（也避免"锁着 A 却来了 B 的产物"）；</li>
     *   <li>{@code hasAnyOutput()}：产物还没搬回网络。现在重新上锁会跳过"有内容"的格 → 搬空后留下一堆
     *       <b>没锁的空输出格</b>，阵列的确定性配方匹配（{@code areAllOutputSlotsLocked}）就断了。</li>
     * </ul>
     *
     * <p>⚠️ 不能像以前那样"只要不是当前样板就拒收"：AE 的 CPU 做完第一步会<b>立刻</b>推下一步的样板，
     * 而那时本供应器还挂着上一步的 {@code activePattern}（清理要等"网格上一个忙的 CPU 都没有"，大合成中途
     * 永远不会满足）⇒ 第二份料永远推不进来，任务卡死在「输出格还锁着上一步的产物、输入格是空的」。<b>用户报的
     * 「单机器连续配方卡住」就是这个。</b>
     *
     * <p>下单前还有一道<b>输出格容量守卫</b>（顺序很重要）：先<b>核对</b>容量口径
     * （{@link #miae2$outputCapacityIsTruthful(IPatternDetails)}，纯查询），再把我们自己留下的"无上限"标志夹回来
     * （{@link #miae2$enforceSlotCapacityPolicy()}，幂等），最后才决定拒不拒收。口径不一致就整体拒收 ——
     * 不发配材料比"发了却被阵列静默销毁"好（AE 每 tick 重试 ⇒ 合成任务显示为一直等待；
     * 标志被夹回之后，下一 tick 的 push 就能过）。
     */
    public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
        // 限流：AE 有独立 tick 调度，一个游戏 tick 内可能发起几百上千次发配；
        // 每次都会触发机器侧记账/同步，是服务端卡顿的主因。这里只接受前 N 次，其余让它下一 tick 再来。
        long nowTick = this.level == null ? 0L : this.level.getGameTime();
        if (nowTick != this.miae2$pushTickStamp || this.miae2$cachedCheckPattern != patternDetails) {
            this.miae2$pushTickStamp = nowTick;
            this.miae2$pushesThisTick = 0;
            this.miae2$cachedCheckPattern = patternDetails;
            this.miae2$cachedMatched = this.isMatched();
            this.miae2$cachedBusyOrDirty = this.activePattern != patternDetails && this.miae2$machineIsBusyOrDirty();
            this.miae2$cachedCapacityTruthful = this.miae2$outputCapacityIsTruthful(patternDetails);
        }
        this.miae2$pushesThisTick++;
        // 没被任何多方块匹配上就不收料：可能是还没成形，也可能是「同一阵列放了多个供应仓 → 结构被判无效」。
        // 否则 AE 会把材料灌进一个永远不会被消耗的仓里，任务就一直挂着。
        if (!this.miae2$cachedMatched) {
            return false;
        }
        if (this.activePattern != null && this.activePattern != patternDetails
                && (this.miae2$isAnyCraftInFlight() || this.miae2$hasAnyInput() || this.miae2$hasAnyOutput())) {
            return false;
        }
        this.miae2$enforceSlotCapacityPolicy();
        if (!this.miae2$cachedCapacityTruthful) {
            return false;
        }
        // 「发料前先看机器状态」——**只在换样板时挡**（用户 2026-11-10 口径修正）：
        // 同一块样板的大量合成必须**连续发料**（1 出 1 的样板遇到大单会连发很多批），
        // 等机器「输出抽干 + 输入吃空」再发会让每批都串行，吞吐掉一大截。
        // 真正危险的是「不同样板的料混进同一台机器」，所以只在 activePattern 变了且机器还脏时拒绝。
        if (this.miae2$cachedBusyOrDirty) {
            return false;
        }
        if (!this.insertPatternInputs(inputHolder, IActionSource.ofMachine(this))) {
            return false;
        }
        boolean switched = this.activePattern != patternDetails;
        if (switched) {
            this.activePattern = patternDetails;
            this.idleOutputsLocked = false;
            // 切换后本 tick 内的缓存要立刻失效：否则同一 tick 里后续 push 会用到「切换前」算出的
            // 「机器还脏」的旧值，把这一 tick 剩下的发配全拒掉（只影响切换瞬间的吞吐）。
            this.miae2$cachedBusyOrDirty = false;
            this.lockOutputs(patternDetails);
            LOGGER.info("[样板切换] 输出格已按新样板上锁：{} @ {}", patternDetails.getOutputs(), this.getBlockPos());
        }
        return true;
    }

    /**
     * 发料前置检查：机器是否还在忙，或输出/输入还没清干净。
     *
     * <p>三条判据都很便宜，而且都是**可观测的本地状态**：
     * <ul>
     *   <li>输出格有**机器锁** ⇒ 阵列已经给某个配方预留了产物格，正在做；</li>
     *   <li>输出格**非空** ⇒ 上一批产物还没被抽回网络；</li>
     *   <li>输入格**非空** ⇒ 上一批发出去的料还没被吃完（换样板时混料最危险）。</li>
     * </ul>
     * 不满足就不发料，AE 会自己重试（终端显示「等待」），等机器空下来再发。
     */
    private boolean miae2$machineIsBusyOrDirty() {
        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (stack.isMachineLocked() || !stack.isEmpty()) {
                return true;
            }
        }
        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (stack.isMachineLocked() || !stack.isEmpty()) {
                return true;
            }
        }
        return this.miae2$hasAnyInput();
    }

    /**
     * 输出格容量守卫：核对「容量查询路径承诺的空间」是否大于「真插入能兑现的上限」。
     *
     * <p><b>为什么需要</b>：处理阵列的并行倍率是从<b>模拟</b>反推出来的。tesseract 的
     * {@code MultipliedCrafterComponent#calculateItemOutputRecipeMultiplier} 用
     * {@code MIStorage.insert(..., Actionable.SIMULATE)}（最终落到 MI 的
     * {@code ConfigurableItemStack#getRemainingCapacityFor}）二分「这些产物装得下吗」，而它<b>真插入</b>时
     * 走的是 {@code output.variant().getMaxStackSize() - amount}（见 {@code CrafterComponentHelper#putItemOutputs}
     * 的注释：「If putting the output, don't respect the adjusted capacity in case it was reduced during the
     * processing.」——上游<b>故意</b>让两条路径口径不同）。正常情况下没人会出事：MI 自己就把容量夹在物品最大
     * 堆叠数上（{@code getRemainingCapacityFor} 里就有 {@code Math.min(key.getMaxStackSize(), adjustedCapacity)}）
     * ⇒ 两条路径相等。<b>要分叉得同时满足两条</b>：容量查询路径看到的物品最大堆叠数被抬高（有人重定向了
     * {@code ItemVariant#getMaxStackSize()}）<b>且</b> {@code adjustedCapacity} 也被抬到真实堆叠数之上
     * —— 本仓曾经的「输出槽无上限」标志正是这个组合（{@code miae2$setUnbounded(true)} 同时写
     * {@code adjustedCapacity = MAX} 与那三个 {@code @Redirect}）。此时模拟虚高：阵列据此把并行倍率抬到
     * 机器数，装不下的产物被 {@code putItemOutputs} 原地丢弃（返回值没人看）⇒ AE 的 CPU 永远等不到足量产、
     * 任务永久挂起。所以除了自动回退，再加这道「拒收」守卫。
     *
     * <p><b>判据</b>（每个物品输出格 × 这一份样板的每个物品产物）：
     * <pre>
     * 模拟承诺上限 = getRemainingCapacityFor(probe) + getAmount()   // 走（可能被重定向的）容量查询路径
     * 真插入上限   = probe.getMaxStackSize()                          // 直接问 ItemVariant，这才是机器真正用的值
     * 模拟承诺上限 &gt; 真插入上限  ⇒  口径不一致  ⇒  拒绝发配材料
     * </pre>
     *
     * <p>注意这<b>不是</b>「产物数量 vs 槽位总数」的预测，而是唯一能自己验证的不变量：
     * <ul>
     *   <li>EI/IO 处理阵列的倍率本来就由空间反推（{@code canItemOutputsAllFit}）⇒ 预测必然一致，没有意义；</li>
     *   <li>真正<b>无视空间</b>的第三方并行仓（如 bingxing 的 8/64/256/512/2048 档）不走这条模拟，
     *       判它得反射它的方块实体，预测也拦不住；</li>
     *   <li>只按本仓的输出格数预测会<b>误拒</b>（多方块里还有别的输出仓/控制器槽位）⇒ 把本来能跑的整合包卡死。</li>
     * </ul>
     *
     * <p>本方法是<b>纯查询</b>（只动「告警去重」这一个布尔，不改槽位状态），所以冒烟自检可以放心直接调它；
     * 调用方 {@link #pushPattern} 会在拿到结果之后调 {@link #miae2$enforceSlotCapacityPolicy()} 把能修的修掉
     * （"口径不一致"这个状态本身<b>不会</b>被这个守卫修正）。
     *
     * <p>流体不查：{@code ConfigurableFluidStack.capacity} 是 long，模拟与真插入都用 {@code getRemainingSpace()}，
     * 没有这条不对称。
     *
     * @return {@code true} = 容量口径一致，可以按老规矩发配材料
     */
    public boolean miae2$outputCapacityIsTruthful(IPatternDetails patternDetails) {
        for (int slotIndex = 0; slotIndex < this.itemOutputs.size(); slotIndex++) {
            ConfigurableItemStack stack = this.itemOutputs.get(slotIndex);
            for (GenericStack output : patternDetails.getOutputs()) {
                if (!(output.what() instanceof AEItemKey itemKey)) {
                    continue;
                }
                ItemVariant probe = ItemVariant.of(itemKey.getItem());
                long remaining = stack.getRemainingCapacityFor(probe);
                if (remaining <= 0L) {
                    // 没空间是另一回事（格已满、或容量被调小过），不是口径分歧。
                    continue;
                }
                long promisedTotal = remaining + stack.getAmount();
                long deliverableTotal = probe.getMaxStackSize();
                if (promisedTotal > deliverableTotal) {
                    if (!this.capacityGuardWarned) {
                        this.capacityGuardWarned = true;
                        LOGGER.warn("[输出守卫] 拒绝发配材料 @ {} —— 第 {} 个输出格的容量查询路径比真插入多承诺了空间："
                                        + "模拟说能到 {} 个，真插入一趟最多 {} 个（探测物品 {}）。"
                                        + "继续发货会被阵列按虚高的上限抬并行倍率，装不下的产物被静默销毁。"
                                        + "请检查有没有别的 mod 改写了容量查询路径里的物品最大堆叠数。",
                                this.hasLevel() ? this.getBlockPos() : null, slotIndex, promisedTotal,
                                deliverableTotal, probe);
                    }
                    return false;
                }
            }
        }
        this.capacityGuardWarned = false;
        return true;
    }

    /** 输入槽（物品或流体）里还压着材料 —— 上一份还没被阵列吃完。 */
    private boolean miae2$hasAnyInput() {
        for (ConfigurableItemStack stack : this.itemInputs) {
            if (!stack.isEmpty()) {
                return true;
            }
        }
        for (ConfigurableFluidStack stack : this.fluidInputs) {
            if (!stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** 输出槽里还有没搬回网络的产物。 */
    private boolean miae2$hasAnyOutput() {
        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (!stack.isEmpty()) {
                return true;
            }
        }
        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (!stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 处理阵列是否正握着这一份（输出格上有<b>机器锁</b>）。
     *
     * <p>机器锁的生命周期（MI 的 {@code CrafterComponent} 与 tesseract 的
     * {@code AbstractModularCrafterComponent} 一致）：
     * 配方真的开工时 {@code tryStartRecipe} → {@code putOutputs(recipe, true, true)} 上锁；
     * 每 tick 只跑 {@code tickRecipe()}；配方完成时 {@code putOutputs(recipe, false, false)} +
     * {@code clearLocks()}（只清机器锁，玩家锁保留）。
     * 唯一会"空转上锁"的是结构重新匹配后的 {@code tryContinueRecipe()}（EI 的
     * {@code AbstractMultipliedCraftingMultiblockBlockEntity#tick} 只在 {@code TRYING_TO_RESUME} 状态调一次），
     * 那正是读档时确实有在途配方的情况，算在途是对的。
     */
    private boolean miae2$isAnyCraftInFlight() {
        for (ConfigurableItemStack stack : this.itemOutputs) {
            if (stack.isMachineLocked()) {
                return true;
            }
        }
        for (ConfigurableFluidStack stack : this.fluidOutputs) {
            if (stack.isMachineLocked()) {
                return true;
            }
        }
        return false;
    }


    /**
     * 每个 tick 检查：任务已结束（完成或被取消）时，回收残留材料并解锁输出格。
     *
     * <p>判据只看「**ME 网络是否还在请求本样板的产物**」，<b>不再</b>看输出槽的机器锁：
     * 机器锁（{@code isMachineLocked()}）可能一直挂着，会让清理条件永远为假 ——
     * 表现就是用户报的「合成中途取消后材料不回收、格子锁也不重置」。
     *
     * <p><b>⚠️ 还必须额外要求「网格上没有任何 CPU 在跑任务」</b>，否则会在**大合成中途误清**：
     * {@code ICraftingService.getRequestedAmount()}（{@code CraftingService.java:388}）返回的其实是
     * {@code job.waitingFor} —— 「已经推出去、还等着返回的**产物**」，而**不是**「这个任务还需不需要继续做」。
     * 机器在两次发配之间（上一批产物已回网、下一批材料还没推）它天然就是 0，40 tick 去抖挡不住。
     * 一旦误清：还在输入表里的材料被退回**通用网络存储**，而 AE 的 CPU 存储只收 {@code waitingFor} 里的键
     * （{@code CraftingCpuLogic.insert} 里 {@code waitingFor.extract(...) <= 0} 直接 return 0）—— 退回去
     * 的料 CPU 再也拿不回来；同时 {@code unlockAllOutputs()} 解掉输出格锁，阵列也不再走确定性配方匹配。
     * 症状就是「大合成做到一半（例如刚好一组的量）永久卡住、供应器空的、机器不动、材料明明够」。
     *
     * <p>「有没有活在跑」的正确判据是 {@code ICraftingCPU.isBusy()}（{@code CraftingCPUCluster.java:180}
     * → {@code craftingLogic.hasJob()}）—— 它只看任务在不在，与 waitingFor 无关。
     *
     * <p>连续 {@link #IDLE_CLEANUP_TICKS} tick 没有请求才动手，是为了避开两次 push 之间的瞬时空隙；
     * 也正因为有"还有请求就不动"这层门，读档时（AE 的任务还在排队）不会误清 —— 而上一版无条件解锁
     * 正是踩了这个坑。{@code activePattern == null} 时也能清理，用来收尾上个会话遗留的锁/残料。
     */
    private void updateActivePattern() {
        // ⚠️ activePattern 是瞬态字段（不进 NBT），**读档后必为 null**。此时绝不能当成"没有请求"，
        //    否则会把 AE 排队中、正在用的材料退回网络（AE 的合成队列是持久化的，读档后依然挂着）。
        //    所以没有 activePattern 时，改问"本供应器**任何**样板的产物还有没有被请求"。
        //
        // 多仓单活仲裁**必须排在最前面**（2026-11-07 修）：以前把它放在 requested / cpuBusy 之后，
        // 而「阵列里有订单」时 CPU 一定是忙的 ⇒ 让位分支永远走不到 ⇒ 另一个仓的输出没被锁，
        // 产物照旧落进去，活动仓等不到自己的产物就挂住。
        // 判据用 strictly「对方 push 过订单且还没收尾」（activePattern != null），
        // **不能**用对方的 isAnyPatternRequested() —— 两个仓装同一张样板时那两个都会为真，
        // 会互相认为对方在忙而双锁死。
        if (this.activePattern == null && this.miae2$anotherProviderHasPushedPattern()) {
            this.miae2$applyYieldLocks();
            this.idleTicks = 0;
            return;
        }
        this.miae2$releaseYieldLocks();

        // 本仓这一份**已交付完毕** ⇒ 立刻放掉 claim（不要求整单结束）。
        // 判据三合一：产物不再被请求 + 输入空（料已吃掉）+ 输出空（产物已回网）。
        // 这样 A 做完铜板后 B 能接金锭，不会再出现「A 等整单、B 等 A」的互等。
        if (this.activePattern != null
                && !this.isPatternRequested()
                && !this.miae2$hasAnyInput()
                && !this.miae2$hasAnyOutput()) {
            if (++this.claimIdleTicks >= CLAIM_RELEASE_TICKS) {
                this.claimIdleTicks = 0;
                this.activePattern = null;
                        this.unlockAllOutputs();
                this.setChanged();
                this.sync();
                LOGGER.info("[多仓单活] 本仓样板已交付完毕，释放 claim 让出阵列 @ {}", this.getBlockPos());
            }
            return;
        }
        this.claimIdleTicks = 0;

        boolean requested = this.activePattern != null
                ? this.isPatternRequested()
                : this.miae2$isAnyPatternRequested();
        if (requested) {
            this.idleTicks = 0; // 还有任务（含读档后恢复的任务），什么都不做
            return;
        }
        // 网格上还有 CPU 在跑任务（哪怕当前没有产物在途）→ 任务一定还没结束，绝不能回收/解锁。
        if (this.miae2$isAnyCpuBusy()) {
            this.idleTicks = 0;
            return;
        }
        if (++this.idleTicks < IDLE_CLEANUP_TICKS) {
            return;
        }
        this.idleTicks = 0;
        this.returnInputsToNetwork();
        this.activePattern = null;
        this.unlockAllOutputs();
        this.setChanged();
        this.sync(); // 让 GUI/Jade 立刻反映回收结果
        LOGGER.info("[任务回收] 网格上已无进行中的合成任务，回收本仓残留输入并解锁输出格 @ {}", this.getBlockPos());
    }

    /**
     * 网格上是否有任意一台合成 CPU 正握着任务。
     *
     * <p>用 {@code ICraftingCPU.isBusy()}（{@code craftingLogic.hasJob()}）而不是
     * {@code getRequestedAmount()}/{@code isRequesting()}：后两者都建立在 {@code job.waitingFor} 上，
     * 只在"有产物在途"时才为真，机器两次发配之间会假性归零（见 {@link #updateActivePattern()} 的说明）。
     */
    private boolean miae2$isAnyCpuBusy() {
        IGrid grid = this.logic.getGrid();
        if (grid == null) {
            return false;
        }
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            if (cpu.isBusy()) {
                return true;
            }
        }
        return false;
    }

    /** 本供应器上任意一张样板的产物是否仍被 ME 网络请求（读档后 activePattern 为空时用）。 */
    private boolean miae2$isAnyPatternRequested() {
        IGrid grid = this.logic.getGrid();
        if (grid == null) {
            return false;
        }
        for (IPatternDetails details : this.logic.getAvailablePatterns()) {
            for (GenericStack output : details.getOutputs()) {
                if (grid.getCraftingService().getRequestedAmount(output.what()) > 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 网格是否仍在请求本样板的产物（用于区分「正常排队」与「任务已取消」）。 */
    private boolean isPatternRequested() {
        IGrid grid = this.logic.getGrid();
        if (grid == null) {
            return false;
        }
        for (GenericStack output : this.activePattern.getOutputs()) {
            if (grid.getCraftingService().getRequestedAmount(output.what()) > 0L) {
                return true;
            }
        }
        return false;
    }

    // ---------- MI 仓接口 ----------

    @NotNull
    @Override
    public HatchType getHatchType() {
        return this.hatchType;
    }

    @Override
    public boolean upgradesToSteel() {
        return false;
    }

    @NotNull
    @Override
    public MIInventory getInventory() {
        return this.inventory;
    }

    @Override
    public void appendItemInputs(List<ConfigurableItemStack> list) {
        list.addAll(this.itemInputs);
    }

    /** 供 MePatternProviderLogic 实现原版阻挡模式的判据（本仓输入表里是否还存着料）。 */
    public List<ConfigurableItemStack> miae2$itemInputs() {
        return this.itemInputs;
    }

    /** 同上，流体侧。 */
    public List<ConfigurableFluidStack> miae2$fluidInputs() {
        return this.fluidInputs;
    }

    /** 网格节点是否在线（供悬浮提示显示「设备在线/离线」，与 AE2 自己的机器一致）。 */
    public boolean miae2$isNodeOnline() {
        var node = this.mainNode.getNode();
        return node != null && node.isActive();
    }

    @Override
    public void appendItemOutputs(List<ConfigurableItemStack> list) {
        list.addAll(this.itemOutputs);
    }

    @Override
    public void appendFluidInputs(List<ConfigurableFluidStack> list) {
        list.addAll(this.fluidInputs);
    }

    @Override
    public void appendFluidOutputs(List<ConfigurableFluidStack> list) {
        list.addAll(this.fluidOutputs);
    }

    // ---------- 工具 ----------

    private static int rowsOf(int slots) {
        return Math.max(1, (slots + 8) / 9);
    }

    /**
     * 四组槽位按行数算出的<b>最低 GUI 高度</b>，{@code ModHatches} 用它设 {@code backgroundHeight}。
     *
     * <p>做成公式而不是写死常数：写死 190 正好只够 4 行（1+1+1+1）。把物品输出加成 4 排后共 7 行 = 246，
     * 若不同步加高 GUI，最下面两行槽位会被玩家背包压住/画到界面外 —— 那种问题不会有任何报错，
     * 只会表现为「格子看不见」。上限是 MI 背景贴图高度 256（4 排 = 246 已经很接近，自检有断言把关）。
     */
    public static int requiredGuiHeight(int itemInSlots, int itemOutSlots, int fluidInSlots, int fluidOutSlots) {
        int rows = rowsOf(itemInSlots) + rowsOf(itemOutSlots) + rowsOf(fluidInSlots) + rowsOf(fluidOutSlots);
        return SLOT_FIRST_ROW_Y + SLOT_ROW_HEIGHT * rows + GUI_BOTTOM_MARGIN;
    }

    /**
     * 翻页界面的固定 GUI 高度（206，≤ 贴图上限 256）：
     * 首行 {@code 20} + 4 行槽位 {@code 72} + 翻页横条 {@code 20} + MI 背包标题/背包边距常量 {@code 94}。
     * 所有 5 页高度相同 ⇒ 翻页时下方玩家背包位置不变。
     */
    public static int pageGuiHeight() {
        return SLOT_FIRST_ROW_Y + SLOT_ROW_HEIGHT * PAGE_ROWS + PAGER_STRIP_HEIGHT + 94;
    }

    /** 输入槽：容量无上限（AE 会一次性把整批料推进来，见 {@link #insertPatternInputs}）。 */
    private static ConfigurableItemStack unboundedItemInputSlot() {
        ConfigurableItemStack stack = ConfigurableItemStack.standardInputSlot();
        ((IUnboundedItemAccessor) stack).miae2$setUnbounded(true);
        return stack;
    }

    /** 输出槽：<b>普通容量（64）</b>，绝不能设成无上限 —— 原因见 {@link #miae2$enforceSlotCapacityPolicy()}。 */
    private static ConfigurableItemStack itemOutputSlot() {
        return ConfigurableItemStack.standardOutputSlot();
    }

    /**
     * 强制槽位容量策略：<b>输入槽无上限、输出槽普通容量</b>。幂等，构造时与读档初始化时各调一次。
     *
     * <p><b>为什么输出槽绝不能无上限</b>（2026-10-04 修的真实 bug：大型合成永远卡在中途）：
     * <ol>
     *   <li>EI 的处理阵列会按「输出槽还装得下多少」反推**并行倍率**：
     *       {@code MultipliedCrafterComponent.calculateItemOutputRecipeMultiplier(...)} 用
     *       {@code canItemOutputsAllFit(recipe, multiplier)} 去模拟插入
     *       {@code output.amount() * multiplier} 个产物，落到
     *       {@code MIStorage.insert} → {@code stack.getRemainingCapacityFor(resource)}。
     *       我们的无上限槽让它永远返回「装得下」⇒ 倍率被一路抬到
     *       {@code min(可用输入数, 阵列机器数)}（原本会被输出空间卡住）。</li>
     *   <li>而**真插入**是 tesseract 的 {@code CrafterComponentHelper.putItemOutputs(...)}：真实路径下它算的是
     *       {@code output.variant().getMaxStackSize() - stack.getAmount()}（一格最多 64），
     *       **不是**容量感知的 {@code getRemainingCapacityFor}。我们其余输出格又被
     *       {@code lockAllEmpty} 玩家锁成 {@code Items.AIR}（{@code isValid} 对任何真实物品都是 false）⇒
     *       一次合成最多塞进 64 个产物。</li>
     *   <li>超出的部分只把返回值置 false，而调用方 {@code AbstractModularCrafterComponent.tickRecipe()}
     *       里是 {@code this.putOutputs(this.activeRecipe, false, false);} —— <b>根本不看返回值</b> ⇒
     *       <b>产物被静默销毁</b>。AE 的 CPU 于是永远等不到足量产（{@code waitingFor} 凑不齐），
     *       任务永久挂起；本仓因为「CPU 还在请求」而不清理 ⇒ {@code activePattern} 一直挂着、
     *       <b>输出格保持玩家锁、输入格已空、机器无料可做</b>（正是用户用扳手右击看到的那个状态）。</li>
     * </ol>
     * <p>改回普通容量后，EI 的倍率上限（≤ 64 / 每样板产物）与它自己的真插入上限完全一致，
     * 结构上不可能再销毁产物。输入槽必须保持无上限：{@link #insertPatternInputs} 要求「完整接纳，
     * 否则整体拒绝」，有上限会让大合成根本推不进来。
     *
     * <p>本方法是幂等的：构造时调一次保证新槽正确；读档初始化时再调一次作为安全带
     * （我们的槽对象每次读档都由构造函数新建、不会带着旧容量，但万一将来有哪条路径让 MI 读档后
     * 那批对象被采纳，这里会立刻纠正，而不是等玩家再撞一次「合成卡死」）。
     */
    private void miae2$enforceSlotCapacityPolicy() {
        for (ConfigurableItemStack stack : this.itemInputs) {
            ((IUnboundedItemAccessor) stack).miae2$setUnbounded(true);
        }
        for (ConfigurableItemStack stack : this.itemOutputs) {
            IUnboundedItemAccessor accessor = (IUnboundedItemAccessor) stack;
            if (accessor.miae2$isUnbounded()) {
                accessor.miae2$setUnbounded(false);
                LOGGER.warn("[槽位策略] 输出槽被纠正回普通容量 @ {} —— 它被标成了无上限，"
                        + "会让处理阵列算错并行倍率并静默销毁产物",
                        this.hasLevel() ? this.getBlockPos() : null);
            }
        }
    }

    /** 把 PatternProviderLogic 的 NBT 读写挂到 MI 的组件系统上（saveAdditional/loadAdditional 是 final）。 */
    private final class LogicComponent implements MachineComponent {
        @Override
        public void writeNbt(CompoundTag tag, Provider registries) {
            MePatternProviderBlockEntity.this.logic.writeToNBT(tag, registries);
        }

        @Override
        public void readNbt(CompoundTag tag, Provider registries, boolean isUpgradingMachine) {
            MePatternProviderBlockEntity.this.logic.readFromNBT(tag, registries);
        }
    }
}
