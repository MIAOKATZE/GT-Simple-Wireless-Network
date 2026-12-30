// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine.widgets;

import java.util.function.IntSupplier;

import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.miaokatze.gtswn.common.util.FormatUtil;

/** 支持科学计数法显示的文本输入框 */
public class ScientificTextFieldWidget extends TextFieldWidget {

    /** 显示模式供给器：0=常规计数，1=科学计数（与机器 displayMode 字段同步） */
    private IntSupplier displayModeSupplier = () -> 0;

    /** 设置显示模式供给器 */
    public ScientificTextFieldWidget displayMode(IntSupplier supplier) {
        this.displayModeSupplier = supplier;
        return this;
    }

    /** 失焦回调：父类先解析文本并同步到 LongSyncValue（ stringValue 为纯整数字符串）， */
    @Override
    public void onRemoveFocus(ModularGuiContext context) {
        // 父类行为：应用 validator 解析文本（EvalEx 支持 1E6 / 1.5E5 / 1500000 等格式），
        // 将 stringValue 设置为纯整数字符串（如 "1500000"），由 LongSyncValue 同步
        super.onRemoveFocus(context);

        // 失焦后，若处于科学计数法模式，将显示文本重新格式化为科学计数法
        if (displayModeSupplier.getAsInt() == 1) {
            reformatDisplayToScientific();
        }
    }

    /** 每帧更新：父类会在失焦时将 stringValue（"1500000"）同步到显示文本， */
    @Override
    public void onUpdate() {
        // 父类行为：失焦时将 stringValue 同步到显示文本
        super.onUpdate();

        // 失焦状态下，若处于科学计数法模式，将显示文本重格式化为科学计数法
        // 覆盖父类 onUpdate 设置的纯整数字符串
        if (!isFocused() && displayModeSupplier.getAsInt() == 1) {
            reformatDisplayToScientific();
        }
    }

    /**
     * 将当前显示文本（纯整数字符串）重新格式化为科学计数法
     * <p>
     * 解析失败时保持原文本不动（避免破坏父类已设置的值）。
     */
    private void reformatDisplayToScientific() {
        String plainText = getText();
        if (plainText == null || plainText.isEmpty()) return;
        try {
            long value = Long.parseLong(plainText);
            String scientific = FormatUtil.formatEditableScientific(value);
            if (!plainText.equals(scientific)) {
                setText(scientific);
            }
        } catch (NumberFormatException ignored) {
            // 解析失败时保持原文本（可能正在过渡或为空）
        }
    }
}
