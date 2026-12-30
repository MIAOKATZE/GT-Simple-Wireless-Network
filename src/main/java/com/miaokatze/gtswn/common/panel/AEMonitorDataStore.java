// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.util.SavedDataUtil;

/** AE 监视数据集存储（每世界一份，perWorldStorage 落盘）。 */
public class AEMonitorDataStore extends AbstractDataSetStore<AEMonitorDataSet> {

    private static final String DATA_NAME = "gtswn_ae_monitor_data";

    public AEMonitorDataStore(String name) {
        super(name);
    }

    public static AEMonitorDataStore get(World world) {
        return SavedDataUtil.loadOrCreate(world, DATA_NAME, AEMonitorDataStore.class, AEMonitorDataStore::new);
    }

    @Override
    protected AEMonitorDataSet createDataSet() {
        return new AEMonitorDataSet();
    }

    @Override
    protected void readDataSet(AEMonitorDataSet dataSet, NBTTagCompound data) {
        dataSet.readFromNBT(data);
    }

    @Override
    protected NBTTagCompound writeDataSet(AEMonitorDataSet dataSet) {
        return dataSet.toNBT();
    }

    /** 仅查询不创建：返回指定坐标 key 的数据集，不存在则返回 null（v1.5.15 新增）。 */
    @Override
    public AEMonitorDataSet getIfPresent(String coordinateKey) {
        return super.getIfPresent(coordinateKey);
    }

    /**
     * 移除指定坐标 key 的数据集，方块破坏时调用以释放内存并避免脏数据残留。
     *
     * @param coordinateKey 信息屏方块的坐标字符串（{@code dimensionId:x:y:z}）
     */
    public void remove(String coordinateKey) {
        removeEntry(coordinateKey);
    }
}
