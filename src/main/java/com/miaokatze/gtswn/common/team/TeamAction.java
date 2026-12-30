// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.team;

import java.util.UUID;

/** The actor always comes from the connection. Root and revision are optimistic preconditions. */
public final class TeamAction {

    public final TeamOp op;
    public final UUID root, target;
    public final long revision;
    public final String name;
    public final int[] icon;

    public TeamAction(TeamOp op, UUID root, long revision, UUID target, String name, int[] icon) {
        this.op = op;
        this.root = root;
        this.revision = revision;
        this.target = target;
        this.name = name;
        this.icon = icon;
    }
}
