package com.miae2.guide;

import com.miae2.MiAe2PatternProvider;
import guideme.Guide;
import guideme.Guides;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 本 mod 的指南章节信息 —— 正文直接放在 MI 指南书的内容目录 {@code mi_guidebook/} 下，
 * <b>不再单独注册本 mod 的 Guide 或手册物品</b>。
 *
 * <p>为什么：MI 自带的指南书（{@code modern_industrialization:book}，folder = {@code mi_guidebook}）会用
 * GuideME 的「跨命名空间同目录合并」机制把 {@code assets/mi_ae2_pattern_provider/mi_guidebook/} 下的页面
 * 直接收进它自己的侧栏（与 Industrialization Overdrive 的做法一致，且 MI 自己的 Guide 已经挂了
 * {@code MultiblockShapeCompiler}，多方块预览照常渲染）。另做一本独立手册只会和 MI 手册重复。
 *
 * <p>页面 id 按「命名空间 + 相对 mi_guidebook 的路径」生成 ⇒ 我们的页面 id 是
 * {@code mi_ae2_pattern_provider:index.md} 等（在自己命名空间下，不会与 MI 自身的 {@code index.md} 撞 id）。
 */
public final class MiAe2Guide {

    /** 本 mod 在 MI 指南书侧栏的根页面 id（index.md）。 */
    public static final ResourceLocation INDEX_PAGE = MiAe2PatternProvider.id("index.md");

    /** MI 指南书的内容目录名（{@code MIGuide} 用 {@code folder("mi_guidebook")} 注册）。 */
    public static final String MI_GUIDE_FOLDER = "mi_guidebook";

    /** MI 的指南书；MI 缺席或内容目录改名时返回 null。 */
    @Nullable
    public static Guide miBook() {
        for (Guide guide : Guides.getAll()) {
            if (MI_GUIDE_FOLDER.equals(guide.getContentRootFolder())) {
                return guide;
            }
        }
        return null;
    }

    private MiAe2Guide() {
    }
}
