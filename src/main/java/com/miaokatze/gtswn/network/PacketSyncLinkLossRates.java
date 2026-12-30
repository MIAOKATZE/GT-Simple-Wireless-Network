// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import com.miaokatze.gtswn.common.util.LinkLossRates;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import io.netty.util.AttributeKey;

public final class PacketSyncLinkLossRates implements IMessage {

    // The attribute belongs to the actual connection, also during dimension changes and delayed packet delivery.
    public static final AttributeKey<LinkLossRates> CONNECTION_RATES = new AttributeKey<>("gtswn:linkLossRates");
    public LinkLossRates rates;

    public PacketSyncLinkLossRates() {}

    public PacketSyncLinkLossRates(LinkLossRates rates) {
        this.rates = rates;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeFloat(rates.uplink);
        buf.writeFloat(rates.downlink);
        buf.writeFloat(rates.secondaryUplink);
        buf.writeFloat(rates.secondaryDownlink);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        rates = null;
        if (buf.readableBytes() != 4 * Float.BYTES) return;
        LinkLossRates candidate = new LinkLossRates(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
        if (candidate.valid()) rates = candidate;
    }

    public static final class Handler implements IMessageHandler<PacketSyncLinkLossRates, IMessage> {

        @Override
        public IMessage onMessage(PacketSyncLinkLossRates message, MessageContext context) {
            if (context.side.isClient() && message.rates != null)
                GTSimpleWirelessNetwork.proxy.receiveLinkLossRates(message.rates, context.netHandler);
            return null;
        }
    }
}
