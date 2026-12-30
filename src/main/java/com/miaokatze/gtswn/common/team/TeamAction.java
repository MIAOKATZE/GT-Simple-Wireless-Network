// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
