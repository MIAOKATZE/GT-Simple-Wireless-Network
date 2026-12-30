// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.command;

import static org.junit.Assert.*;

import java.util.Collections;

import net.minecraft.command.WrongUsageException;

import org.junit.Test;

public class TeamCommandTest {

    @Test
    public void ordinaryPlayersCanDiscoverTeamWithoutBeingOfferedAdminOperations() {
        CommandGTSWNClient command = new CommandGTSWNClient();
        assertEquals(0, command.getRequiredPermissionLevel());
        assertTrue(
            command.getCommandUsage(null)
                .contains("/gtswn team"));
        assertEquals(Collections.singletonList("team"), command.addTabCompletionOptions(null, new String[] { "te" }));
        assertTrue(
            command.addTabCompletionOptions(null, new String[] { "team", "" })
                .isEmpty());
    }

    @Test(expected = WrongUsageException.class)
    public void rejectArgumentsBeforeOpeningOrForwardingCommands() {
        new CommandGTSWNClient().processCommand(null, new String[] { "TEAM", "safety" });
    }
}
