package com.deltanexus.system.tool;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * 配置辅助物品的统一文案入口（W12）。
 *
 * <p>项目约定新文案走语言键（{@code zh_cn.json} / {@code en_us.json}）；工具棒新增的键
 * <b>由 Lead 统一补语言文件</b>，本类在键尚未补齐时用内置中文兜底
 * （{@link Component#translatableWithFallback}），保证界面永远不会出现裸键名。</p>
 *
 * <p>所有方法都返回带颜色的组件；{@code fallback} 里的 {@code %s} 与 {@code args} 一一对应。</p>
 */
public final class ToolText {

    private ToolText() {
    }

    /**
     * 取翻译组件，缺键时回退到内置文本。
     *
     * @param key      语言键（不可为 null）
     * @param fallback 缺键时的兜底文本（可含 {@code %s} 占位符）
     * @param args     占位符参数
     * @return 未着色的组件
     */
    public static MutableComponent raw(String key, String fallback, Object... args) {
        return Component.translatableWithFallback(key, fallback, args);
    }

    /** @return 绿色（成功） */
    public static MutableComponent ok(String key, String fallback, Object... args) {
        return raw(key, fallback, args).withStyle(ChatFormatting.GREEN);
    }

    /** @return 黄色（需要下一步操作） */
    public static MutableComponent step(String key, String fallback, Object... args) {
        return raw(key, fallback, args).withStyle(ChatFormatting.YELLOW);
    }

    /** @return 红色（失败） */
    public static MutableComponent fail(String key, String fallback, Object... args) {
        return raw(key, fallback, args).withStyle(ChatFormatting.RED);
    }

    /** @return 灰色（纯信息） */
    public static MutableComponent info(String key, String fallback, Object... args) {
        return raw(key, fallback, args).withStyle(ChatFormatting.GRAY);
    }

    /** @return 金色（数值/价值） */
    public static MutableComponent value(String key, String fallback, Object... args) {
        return raw(key, fallback, args).withStyle(ChatFormatting.GOLD);
    }
}
