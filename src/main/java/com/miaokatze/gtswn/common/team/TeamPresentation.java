// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.team;

import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

import net.minecraft.entity.player.EntityPlayerMP;

/** Optional host policy. Presentation never changes GT account IDs, saved names or roster membership. */
public final class TeamPresentation {

    private static BiPredicate<EntityPlayerMP, EntityPlayerMP> visible = (viewer, subject) -> true;
    private static BiFunction<UUID, String, String> display = (id, raw) -> raw;

    private TeamPresentation() {}

    public static void install(BiPredicate<EntityPlayerMP, EntityPlayerMP> visibility,
        BiFunction<UUID, String, String> names) {
        visible = visibility;
        display = names;
    }

    static boolean visible(EntityPlayerMP viewer, EntityPlayerMP subject) {
        return visible.test(viewer, subject);
    }

    public static String display(UUID id, String raw) {
        return id == null ? raw : display.apply(id, raw);
    }
}
