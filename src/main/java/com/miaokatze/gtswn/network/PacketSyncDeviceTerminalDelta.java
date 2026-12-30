// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.util.UUID;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Compact pages never overwrite the legacy discriminator or layout. All identity fields are server assigned. */
public final class PacketSyncDeviceTerminalDelta implements IMessage {

    public static final int FULL = 0, DELTA = 1, KEEPALIVE = 2, REVOKED = 3;
    public static final int MAX_PAGE_BYTES = 256 * 1024;
    public static final int HEADER_BYTES = 66, PAGED_HEADER_BYTES = 70;
    public static final int MAX_PAGED_ENTRIES = 65536, MAX_PAGED_PAGES = 512;
    private int wireVersion = 1;
    private UUID terminalId, session;
    private long epoch, baseVersion, version;
    private int kind, pageIndex, pageTotal, entryTotal;
    private byte[] payload = new byte[0];

    public PacketSyncDeviceTerminalDelta() {}

    public PacketSyncDeviceTerminalDelta(UUID terminalId, UUID session, long epoch, long baseVersion, long version,
        int kind, int pageIndex, int pageTotal, int entryTotal, byte[] payload) {
        this(terminalId, session, epoch, baseVersion, version, kind, pageIndex, pageTotal, entryTotal, payload, 1);
    }

    public PacketSyncDeviceTerminalDelta(UUID terminalId, UUID session, long epoch, long baseVersion, long version,
        int kind, int pageIndex, int pageTotal, int entryTotal, byte[] payload, int wireVersion) {
        this.wireVersion = wireVersion;
        this.terminalId = terminalId;
        this.session = session;
        this.epoch = epoch;
        this.baseVersion = baseVersion;
        this.version = version;
        this.kind = kind;
        this.pageIndex = pageIndex;
        this.pageTotal = pageTotal;
        this.entryTotal = entryTotal;
        this.payload = payload.clone();
        if (!valid()) throw new IllegalArgumentException("Invalid compact device page");
    }

    private boolean valid() {
        return (wireVersion == 1 || wireVersion == 2) && terminalId != null
            && session != null
            && epoch > 0
            && baseVersion >= -1
            && version >= 0
            && kind >= FULL
            && kind <= REVOKED
            && pageTotal >= 1
            && pageTotal <= (wireVersion == 2 ? MAX_PAGED_PAGES : 8)
            && entryTotal >= 0
            && entryTotal <= (wireVersion == 2 ? MAX_PAGED_ENTRIES : 1024)
            && pageIndex >= 0
            && pageIndex < pageTotal
            && pageTotal == Math.max(1, (entryTotal + 127) / 128)
            && payload.length <= MAX_PAGE_BYTES
            && (kind < KEEPALIVE || payload.length == 0)
            && (kind != DELTA || baseVersion >= 0)
            && (kind >= KEEPALIVE || baseVersion < version)
            && (kind != KEEPALIVE || baseVersion == version && pageIndex == 0)
            && (kind != REVOKED || baseVersion == -1 && version == 0 && entryTotal == 0);
    }

    @Override
    public void toBytes(ByteBuf out) {
        out.writeByte(wireVersion);
        out.writeByte(kind);
        out.writeLong(terminalId.getMostSignificantBits());
        out.writeLong(terminalId.getLeastSignificantBits());
        out.writeLong(session.getMostSignificantBits());
        out.writeLong(session.getLeastSignificantBits());
        out.writeLong(epoch);
        out.writeLong(baseVersion);
        out.writeLong(version);
        if (wireVersion == 2) {
            out.writeShort(pageIndex);
            out.writeShort(pageTotal);
            out.writeInt(entryTotal);
        } else {
            out.writeByte(pageIndex);
            out.writeByte(pageTotal);
            out.writeShort(entryTotal);
        }
        out.writeInt(payload.length);
        out.writeBytes(payload);
    }

    @Override
    public void fromBytes(ByteBuf in) {
        terminalId = null;
        payload = new byte[0];
        try {
            if (in.readableBytes() < HEADER_BYTES) return;
            wireVersion = in.readUnsignedByte();
            if (wireVersion != 1 && wireVersion != 2 || wireVersion == 2 && in.readableBytes() < PAGED_HEADER_BYTES - 1)
                return;
            kind = in.readUnsignedByte();
            UUID terminal = new UUID(in.readLong(), in.readLong());
            session = new UUID(in.readLong(), in.readLong());
            epoch = in.readLong();
            baseVersion = in.readLong();
            version = in.readLong();
            pageIndex = wireVersion == 2 ? in.readUnsignedShort() : in.readUnsignedByte();
            pageTotal = wireVersion == 2 ? in.readUnsignedShort() : in.readUnsignedByte();
            entryTotal = wireVersion == 2 ? in.readInt() : in.readUnsignedShort();
            int length = in.readInt();
            if (length < 0 || length > MAX_PAGE_BYTES || length != in.readableBytes()) return;
            payload = new byte[length];
            in.readBytes(payload);
            terminalId = terminal;
            if (!valid()) terminalId = null;
        } catch (RuntimeException malformed) {
            terminalId = null;
            payload = new byte[0];
        }
    }

    public int encodedBytes() {
        return (wireVersion == 2 ? PAGED_HEADER_BYTES : HEADER_BYTES) + payload.length;
    }

    public int getWireVersion() {
        return wireVersion;
    }

    public UUID getTerminalId() {
        return terminalId;
    }

    public UUID getSession() {
        return session;
    }

    public long getEpoch() {
        return epoch;
    }

    public long getBaseVersion() {
        return baseVersion;
    }

    public long getVersion() {
        return version;
    }

    public int getKind() {
        return kind;
    }

    public int getPageIndex() {
        return pageIndex;
    }

    public int getPageTotal() {
        return pageTotal;
    }

    public int getEntryTotal() {
        return entryTotal;
    }

    public byte[] getPayload() {
        return payload.clone();
    }

    public static final class Handler implements IMessageHandler<PacketSyncDeviceTerminalDelta, IMessage> {

        @Override
        public IMessage onMessage(PacketSyncDeviceTerminalDelta msg, MessageContext context) {
            if (!context.side.isServer() && msg.terminalId != null)
                GTSimpleWirelessNetwork.proxy.handleSyncDeviceTerminalDelta(msg);
            return null;
        }
    }
}
