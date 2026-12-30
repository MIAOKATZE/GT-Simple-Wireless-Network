// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.assembly.nativeintegration;

import java.util.UUID;

/** A physical input position. Materials remain owned by the implementing hatch. */
public interface OrderedAssemblyMember {

    UUID orderedMemberId();

    NativeAssemblyBinding orderedAssemblyBinding();

    void orderedAssemblyStructureChecked(NativeAssemblySession session, boolean formed);
}
