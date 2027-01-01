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

package com.qlangtech.tis.plugin.ds.manipulate;

import com.qlangtech.tis.datax.DataXName;
import com.qlangtech.tis.util.UploadPluginMeta;

import java.util.Objects;
import java.util.Optional;

/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2024-09-01 12:07
 **/
@SuppressWarnings("all")
public class ManipulateItemsProcessor {
    // private final IPluginItemsProcessor itemsProcessor;
    private final Optional<DataXName> originIdentityId;
    /**
     * 是否是更新还是添加操作
     */
    private final boolean updateProcess;
    private final boolean deleteProcess;
    private final UploadPluginMeta pluginMeta;

    public boolean isUpdateProcess() {
        return updateProcess;
    }

    public boolean isDeleteProcess() {
        return deleteProcess;
    }

    public ManipulateItemsProcessor(UploadPluginMeta pluginMeta, Optional<DataXName> originIdentityId
                                    // ,IPluginItemsProcessor itemsProcessor
            , boolean updateProcess, boolean deleteProcess) {
        // this.itemsProcessor = itemsProcessor;
        this.pluginMeta = Objects.requireNonNull(pluginMeta, "pluginMeta can not be null");
        this.updateProcess = updateProcess;
        this.deleteProcess = deleteProcess;
        this.originIdentityId = originIdentityId;
    }

    public UploadPluginMeta getPluginMeta() {
        return this.pluginMeta;
    }

    public Optional<DataXName> getOriginIdentityId() {
        return originIdentityId;
    }

//    public void save(Context context) {
//        itemsProcessor.save(context);
//    }
}
