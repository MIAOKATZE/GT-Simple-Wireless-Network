// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.render.TextureFactory;

public final class WirelessLinkDynamoTextures {

    private static final ITexture FRONT = TextureFactory
        .of(Textures.BlockIcons.custom("gtswn", "wireless_link_dynamo_front"));

    private WirelessLinkDynamoTextures() {}

    /** Queue the animated sprite while GT registers machine block icons. */
    public static void init() {}

    public static ITexture[] front(ITexture casing) {
        return new ITexture[] { casing, FRONT };
    }
}
