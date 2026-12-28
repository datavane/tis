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
package com.qlangtech.tis.manage;

import com.alibaba.citrus.turbine.Context;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.annotation.Public;
import com.qlangtech.tis.datax.DataXName;
import com.qlangtech.tis.datax.impl.DataxReader;
import com.qlangtech.tis.datax.impl.DataxWriter;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Describable.IRefreshable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.KeyedPluginStore;
import com.qlangtech.tis.plugin.PluginStore;
import com.qlangtech.tis.datax.StoreResourceType;
import com.qlangtech.tis.dao.ICommonDAOContext;
import com.qlangtech.tis.plugin.StoreResourceTypeGetter;
import com.qlangtech.tis.plugin.datax.transformer.RecordTransformerRules;
import com.qlangtech.tis.manage.common.Config;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.workflow.pojo.WorkFlowBuildHistoryCriteria;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang.StringUtils;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Optional;

/**
 * 索引实例Srouce， 支持单表、dataflow
 *
 * @author 百岁（baisui@qlangtech.com）
 * @date 2021-03-31 11:16
 */
@Public
public interface IAppSource extends Describable<IAppSource>, StoreResourceTypeGetter, IdentityName {

    static KeyedPluginStore<IAppSource> getPluginStore(IPluginContext context, String appName) {
        return getPluginStore(context, StoreResourceType.DataApp, appName);
    }

    static KeyedPluginStore<IAppSource> getPluginStore(
            IPluginContext context, StoreResourceType resType, String appName) {
        return (KeyedPluginStore<IAppSource>) TIS.appSourcePluginStore.get(createAppSourceKey(context, resType, appName));
    }

    static KeyedPluginStore.AppKey createAppSourceKey(IPluginContext context, String appName) {
        return new KeyedPluginStore.AppKey(context, StoreResourceType.DataApp, appName, IAppSource.class);
    }

    static KeyedPluginStore.AppKey createAppSourceKey(IPluginContext context, StoreResourceType resType, String appName) {
        if (StringUtils.isEmpty(appName)) {
            throw new IllegalArgumentException("param appName can not be empty");
        }
        return new KeyedPluginStore.AppKey(context, resType, appName, IAppSource.class);
    }

    static void cleanPluginStoreCache(IPluginContext context, DataXName appName) {
        TIS.appSourcePluginStore.clear(createAppSourceKey(context, appName.getType(), appName.getPipelineName()));
    }

    static void cleanAppSourcePluginStoreCache(IPluginContext context, DataXName appName) {
        IAppSource.cleanPluginStoreCache(context, appName);
        DataxReader.cleanPluginStoreCache(context, false, appName.getPipelineName());
        DataxWriter.cleanPluginStoreCache(context, appName);
        RecordTransformerRules.cleanPluginStoreCache(context, appName);
    }

    /**
     * 删除数据管道的全部相关资源（一次事务性删除单元）
     * <pre>
     * 1. 增量配置脚本目录、DataX 配置目录移入 .trash 垃圾箱
     * 2. 删除构建历史、application 数据库记录
     * 3. 清理插件 store 缓存
     * 4. 删除成功后清空垃圾箱；任何一步失败则将垃圾箱中目录还原到原位置并抛出异常
     * </pre>
     * 前置校验（例如增量实例是否存续，参见
     * {@link com.qlangtech.tis.plugin.incr.IncrStreamFactory#assertNoActiveInstance}）
     * 由调用方自行把握。
     * <p>
     * 目录拼接方式参考 com.qlangtech.tis.manage.common.incr.StreamContextConstant
     * （该类在 tis-sql-parser 模块中，本模块未依赖，故就地复刻目录常量）
     *
     * @param pluginContext
     * @param daoContext
     * @param pipelineName
     * @param appId
     * @see com.qlangtech.tis.coredefine.module.action.DataxAction#doDeleteDatax
     */
    static void deletePipelineResources(IPluginContext pluginContext, ICommonDAOContext daoContext,
                                        String pipelineName, Integer appId) throws IOException {
        boolean deleteSuccess = false;
        File scriptRootDir = null;
        File scriptDirTrash = null;
        File dataXDir = null;
        File dataXDirTrash = null;
        try {
            final String DIR_STREAMS_SCRIPT = "streamscript";
            final String KEY_DIR_TRASH_NAME = ".trash";
            // 增量配置脚本目录移入垃圾箱
            File metaCfgDir = Config.getMetaCfgDir();
            scriptRootDir = new File(metaCfgDir, DIR_STREAMS_SCRIPT + "/" + pipelineName);
            scriptDirTrash = new File(metaCfgDir, DIR_STREAMS_SCRIPT + "/" + KEY_DIR_TRASH_NAME + "/" + pipelineName);
            if (scriptRootDir.exists()) {
                FileUtils.moveDirectory(scriptRootDir, scriptDirTrash);
            }

            // DataX配置目录移入垃圾箱
            KeyedPluginStore<IAppSource> appSource = getPluginStore(pluginContext, pipelineName);
            dataXDir = appSource.getTargetFile().getFile().getParentFile();
            dataXDirTrash = new File(dataXDir.getParentFile(), KEY_DIR_TRASH_NAME + "/" + pipelineName);
            if (dataXDir.exists()) {
                FileUtils.moveDirectory(dataXDir, dataXDirTrash);
            }

            // 删除构建历史记录
            WorkFlowBuildHistoryCriteria historyCriteria = new WorkFlowBuildHistoryCriteria();
            historyCriteria.createCriteria().andAppIdEqualTo(appId);
            daoContext.getWorkflowDAOFacade().getWorkFlowBuildHistoryDAO().deleteByExample(historyCriteria);

            // 删除管道数据库记录
            daoContext.getApplicationDAO().deleteByPrimaryKey(appId);

            // 清理插件 store 缓存
            cleanAppSourcePluginStoreCache(pluginContext, DataXName.createDataXPipeline(pipelineName));
            deleteSuccess = true;
        } finally {
            if (deleteSuccess) {
                if (scriptDirTrash != null) {
                    FileUtils.deleteDirectory(scriptDirTrash);
                }
                if (dataXDirTrash != null) {
                    FileUtils.deleteDirectory(dataXDirTrash);
                }
            } else {
                // 从垃圾箱恢复 恢复配置文件
                restoreDirFromTrash(scriptDirTrash, scriptRootDir);
                restoreDirFromTrash(dataXDirTrash, dataXDir);
            }
        }
    }

    private static void restoreDirFromTrash(File trashDir, File originDir) throws IOException {
        if (trashDir != null && trashDir.exists() && originDir != null && !originDir.exists()) {
            FileUtils.moveDirectory(trashDir, originDir);
        }
    }

    static Optional<IAppSource> loadNullable(IPluginContext context, DataXName appName) {
        return loadNullable(context, appName.getType(), appName.getPipelineName());
    }

    static Optional<IAppSource> loadNullable(
            IPluginContext context, StoreResourceType resType, String appName) {
        KeyedPluginStore<IAppSource> pluginStore = getPluginStore(context, resType, appName);
        IAppSource appSource = pluginStore.getPlugin();
        return Optional.ofNullable(appSource);
    }

    static IAppSource load(String appName) {
        return load(null, DataXName.createDataXPipeline(appName));
    }


    /**
     * save
     *
     * @param appname
     * @param appSource
     */
    static void save(IPluginContext pluginContext, String appname, IAppSource appSource) {
        KeyedPluginStore<IAppSource> pluginStore = getPluginStore(pluginContext, appname);
        Optional<Context> context = Optional.empty();
        pluginStore.setPlugins(pluginContext, context, Collections.singletonList(new Descriptor.ParseDescribable(appSource)));
    }


    /**
     * load
     *
     * @param appName
     * @return
     */
    static <T extends IAppSource> T load(IPluginContext pluginContext, DataXName appName) {
        Optional<IAppSource> iAppSource = loadNullable(pluginContext, appName);
        if (!iAppSource.isPresent()) {
            throw new IllegalStateException("appName:" + appName + " relevant appSource can not be null");
        }
        return (T) iAppSource.get();
    }

    default Descriptor<IAppSource> getDescriptor() {
        return TIS.get().getDescriptor(this.getClass());
    }

//    default DataXName getDataXName() {
//        return new DataXName(this.identityValue(), this.getResType());
//    }

    /**
     * 拷贝一份新的实例
     *
     * @param newIdentityVal
     */
    default void copy(String newIdentityVal) {
        throw new UnsupportedOperationException();
    }

    /**
     * DefaultDataXProcessor中需要调用PluginStore 的writeLastModifyTimeStamp()，在客户主动更新了create table DDL之后,所以需要事先将pluginStore实例注入
     *
     * @param pluginStore
     */
    void setPluginStore(PluginStore<IAppSource> pluginStore);
}

