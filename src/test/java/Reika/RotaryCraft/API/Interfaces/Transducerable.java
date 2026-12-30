// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package Reika.RotaryCraft.API.Interfaces;

import java.util.ArrayList;

import net.minecraft.world.World;

/** Test-only optional API method shape required by AE2's untransformed RotaryCraft ancestor. */
public interface Transducerable {

    ArrayList<String> getMessages(World world, int x, int y, int z, int side);
}
