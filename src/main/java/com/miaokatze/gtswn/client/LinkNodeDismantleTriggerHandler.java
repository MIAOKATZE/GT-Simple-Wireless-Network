// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import net.minecraft.client.Minecraft;

import org.lwjgl.input.Keyboard;

import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketAltDismantleMarker;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.GregTechAPI;
import gregtech.api.util.GTUtility;

/** Alt+扳手左键拆机标记触发处理器（v1.8.23，持续标记版）。 */
public class LinkNodeDismantleTriggerHandler {

    /** 持续标记重发间隔（client tick）：服务端 TTL 20t 的 1/4，留足刷新裕量 */
    private static final int SEND_INTERVAL_TICKS = 5;

    /**
     * 距上次发包的 client tick 计数。节流基准选本地 int 计数器：每 END phase 自增、
     * 发包清零、封顶 {@link #SEND_INTERVAL_TICKS}——Alt 未按住时计数停在顶值，再次
     * 按住的第一 tick 即发包，无需等待预热。
     */
    private int ticksSinceLastSend = SEND_INTERVAL_TICKS;

    /**
     * ClientTickEvent(END) 持续标记：Alt 按住 + 无 GUI + 手持 GT 扳手期间，每
     * {@link #SEND_INTERVAL_TICKS} tick 重发一次标记包（不取消任何事件，挖掘照常）。
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 节流计数（封顶自增：见字段 javadoc）
        if (ticksSinceLastSend < SEND_INTERVAL_TICKS) {
            ticksSinceLastSend++;
        }
        Minecraft mc = Minecraft.getMinecraft();
        // 无玩家/无 GUI 守卫：主菜单与任何打开的 GUI 期间不判定（见类 javadoc【无 GUI 守卫含义】）
        if (mc.thePlayer == null || mc.currentScreen != null) {
            return;
        }
        // Alt 按住（左 Alt=56 / 右 Alt=184 任一）
        if (!Keyboard.isKeyDown(Keyboard.KEY_LMENU) && !Keyboard.isKeyDown(Keyboard.KEY_RMENU)) {
            return;
        }
        // 仅手持 GT 扳手时触发（服务端 BreakEvent 消费侧同款判定）
        if (!GTUtility.isStackInList(mc.thePlayer.inventory.getCurrentItem(), GregTechAPI.sWrenchList)) {
            return;
        }
        // 节流：距上次发送 ≥5 client tick 才重发（持续标记的刷新频率）
        if (ticksSinceLastSend < SEND_INTERVAL_TICKS) {
            return;
        }
        ticksSinceLastSend = 0;
        // 发送 Alt 拆机标记（disc 14）：只携带修饰键意图，左键挖掘照常进行
        GTSWNPacketHandler.NETWORK.sendToServer(new PacketAltDismantleMarker());
    }
}
