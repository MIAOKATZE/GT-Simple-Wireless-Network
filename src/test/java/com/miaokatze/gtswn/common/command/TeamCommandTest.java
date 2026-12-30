// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
