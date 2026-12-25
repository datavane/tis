/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.qlangtech.tis.plugin;

import com.google.common.collect.Sets;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.common.utils.Assert;
import com.qlangtech.tis.coredefine.module.action.TargetResName;
import com.qlangtech.tis.datax.DataXName;
import com.qlangtech.tis.datax.IDataxProcessor;
import com.qlangtech.tis.datax.StoreResourceType;
import com.qlangtech.tis.datax.impl.DataxProcessor;
import com.qlangtech.tis.datax.impl.DataxReader;
import com.qlangtech.tis.manage.common.CenterResource;
import com.qlangtech.tis.manage.common.Config;
import com.qlangtech.tis.plugin.datax.transformer.RecordTransformerRules;
import com.qlangtech.tis.plugin.incr.TISSinkFactory;
import com.qlangtech.tis.plugin.license.TISLicense;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.PluginMeta;
import com.qlangtech.tis.util.RobustReflectionConverter2;
import edu.emory.mathcs.backport.java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.Before;
/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2022-04-05 07:04
 **/
public class TestPluginAndCfgsSnapshot {
    TargetResName datax = new TargetResName("hudi");

    @Before public void setUp() throws Exception {
        // super.setUp();
        CenterResource.setNotFetchFromCenterRepository();
    }

    @Test
    public void testCreateDataBatchJobManifestCfgAttrs() throws Exception {
        String appName = "mysql";
        // String appName = "mysql_hudi";
        // String appName = "mysql_doris3";
        Manifest manifest = PluginAndCfgsSnapshot.createDataBatchJobManifestCfgAttrs( //
                new TargetResName(appName));
        Assert.assertNotNull(manifest);
    }


    @Test
    public void testCreateFlinkIncrJobManifestCfgAttrs() throws Exception {
        String appName = "mysql_doris3";
        DataxReader dataxReader = DataxReader.load(null, appName);
        Assert.assertNotNull(dataxReader.getSelectedTabs());

        Assert.assertNotNull(dataxReader);

        Manifest manifest = PluginAndCfgsSnapshot.createFlinkIncrJobManifestCfgAttrs(
                new TargetResName(appName), 20220919155519463l);
        Assert.assertNotNull(manifest);
        // manifest.toString()

        Attributes pluginMetas = manifest.getEntries().get(Config.KEY_PLUGIN_METAS);
        String metas = pluginMetas.getValue(Config.KEY_PLUGIN_METAS);
        System.out.println(metas);
    }


    @Test
    public void testGetLocalPluginAndCfgsSnapshot() {

        PluginMeta flinkPluginMeta
                = new PluginMeta(TISSinkFactory.KEY_PLUGIN_TPI_CHILD_PATH + datax.getName()
                , Config.getMetaProps().getVersion(), Optional.empty(), null);
        PluginAndCfgsSnapshot snapshot = PluginAndCfgsSnapshot.getWorkerPluginAndCfgsSnapshot(StoreResourceType.DataApp, datax, Collections.singleton(flinkPluginMeta));
        Assert.assertNotNull(snapshot);

        Assert.assertEquals(datax.getName(), snapshot.getAppName().getName());

        Set<String> addedPlugins = Sets.newHashSet();
        Set<PluginMeta> pluginMetas = snapshot.pluginMetas;
        for (PluginMeta meta : pluginMetas) {

            if (!meta.getPluginName().startsWith(TISSinkFactory.KEY_PLUGIN_TPI_CHILD_PATH)) {
                Assert.assertTrue("meta(" + meta.toString() + ").getLastModifyTimeStamp:" + meta.getLastModifyTimeStamp() + " must large than 1"
                        , meta.getLastModifyTimeStamp() > 0);
            }

            System.out.println(meta.toString());
            if (!addedPlugins.add(meta.getPluginName())) {
                Assert.fail("plugin:" + meta.getPluginName() + " has been add twice");
            }
        }

        Manifest manifest = new Manifest();

        snapshot.attachPluginCfgSnapshot2Manifest(manifest);
        Attributes metas = manifest.getAttributes(Config.KEY_PLUGIN_METAS);
        // KeyedPluginStore.PluginMetas.KEY_PLUGIN_META
        String metaVal = metas.getValue(new Attributes.Name(Config.KEY_PLUGIN_METAS));
        System.out.println("------------------------");
        System.out.println(metaVal);

        snapshot.getPluginNames();

        PluginAndCfgsSnapshot sn = PluginAndCfgsSnapshot.deserializePluginAndCfgsSnapshot(datax, StoreResourceType.DataApp, manifest);
        assertNotNull(sn);
    }

    @Test
    public void testShallBeUpdateTpis() {
        PluginMeta flinkPluginMeta
                = new PluginMeta(TISSinkFactory.KEY_PLUGIN_TPI_CHILD_PATH + datax.getName()
                , Config.getMetaProps().getVersion(), Optional.empty());
        PluginAndCfgsSnapshot remote = PluginAndCfgsSnapshot.getWorkerPluginAndCfgsSnapshot(StoreResourceType.DataApp, datax, Collections.singleton(flinkPluginMeta));
        Assert.assertNotNull(remote);

        Config.setTestDataDir();
        TIS.clean();

        PluginAndCfgsSnapshot local = PluginAndCfgsSnapshot.getWorkerPluginAndCfgsSnapshot(StoreResourceType.DataApp, datax, Collections.singleton(flinkPluginMeta));
        Assert.assertNotNull(local);

//        Set<XStream2.PluginMeta> pluginMetas = remote.shallBeUpdateTpis(local);
//        Assert.assertTrue(CollectionUtils.isNotEmpty(pluginMetas));
    }

    /**
     * 离线节点（console 进程内嵌 DAG / 自包含 dataDir 的执行器）不执行在线同步：
     * remote 快照即使声明了本地缺失的插件也直接跳过——不发起任何中心仓库请求，
     * 也不会触发「none of plugins need to be synchronized has been downloaded successfully」防呆
     */
    @Test
    public void testSynchronizTpisAndConfsSkipWhenOffline() throws Exception {
        // @Before 已设离线态（notFetchFromCenterRepository=true）
        PluginAndCfgsSnapshot remote = new PluginAndCfgsSnapshot(datax, StoreResourceType.DataApp
                , java.util.Collections.emptyMap(), new IPluginMetasInfo() {
            @Override
            public Set<PluginMeta> getMetas() {
                // 模拟 console 本地目录未安装的插件（在线运行时该场景会被防呆拦截）
                return Sets.newHashSet(new PluginMeta("tis-ds-mysql-v5-plugin", "5.2.0-SNAPSHOT"
                        , Optional.empty(), 1L));
            }
        }, 1L, null);
        PluginAndCfgsSnapshot local = new PluginAndCfgsSnapshot(datax, StoreResourceType.DataApp
                , java.util.Collections.emptyMap(), new IPluginMetasInfo() {
        }, 0L, null);

        // 离线门禁：直接跳过，同步全程零网络请求
        remote.synchronizTpisAndConfs(local, Optional.empty());
    }

}
