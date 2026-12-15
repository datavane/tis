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

package com.qlangtech.tis.plugin.datax.transformer;

import com.alibaba.citrus.turbine.Context;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson2.annotation.JSONField;
import com.google.common.collect.Maps;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.plugin.IPluginStore.AfterPluginSaved;
import com.qlangtech.tis.plugin.IPluginStore.ManipuldateProcessor;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.datax.transformer.impl.ExistTargetCoumn;
import com.qlangtech.tis.plugin.datax.transformer.impl.VirtualTargetColumn;
import com.qlangtech.tis.util.DescribableJSON;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.UploadPluginMeta;

import java.io.Serializable;
import java.util.Map;
import java.util.Optional;

/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2024-06-09 13:43
 * @see com.qlangtech.tis.plugin.datax.transformer.impl.VirtualTargetColumn
 * @see com.qlangtech.tis.plugin.datax.transformer.impl.ExistTargetCoumn
 * @see
 **/
public abstract class TargetColumn implements Describable<TargetColumn>, ManipuldateProcessor, PluginLiteriaDesc, IdentityName, Serializable {

    /**
     * 创建目标列
     *
     * @param virtual
     * @param colName
     * @return
     */
    public static TargetColumn create(boolean virtual, String colName) {
        if (virtual) {
            VirtualTargetColumn virtualTargetColumn = new VirtualTargetColumn();
            virtualTargetColumn.name = colName;
            return virtualTargetColumn;
        } else {
            ExistTargetCoumn existTargetCoumn = new ExistTargetCoumn();
            existTargetCoumn.name = colName;
            return existTargetCoumn;
        }
    }

    /**
     * 是否是虚拟列（通过原表记录值计算之后新增加的列）
     *
     * @return
     */
    public abstract boolean isVirtual();

    public abstract String getName();

    @JSONField(serialize = false)
    @Override
    public Class<?> getDescribleClass() {
        return IdentityName.super.getDescribleClass();
    }

    @Override
    public final String getImpl() {
        return this.getClass().getName();
    }

    @Override
    public void manipuldateProcess(IPluginContext pluginContext, UploadPluginMeta pluginMeta,Optional<Context> context) {
        try {
            // 直接传输到前端UI上
            Context c = context.orElseThrow(() -> new IllegalStateException("context must be present"));

            // 必须以 {item: getItemJson()} 信封形态回传（与 UDFDefinition.manipuldateProcess 同口径，
            // literia 内嵌在 item 中）：裸 POJO 扁平序列化没有 vals 信封，前端弹窗保存回调
            // createChildDescrible 重建嵌套结构时只读 v.vals，会丢已保存的内层值（tis#504 伴生 bug）。
            JSONObject item = new DescribableJSON(this).getItemJson();
            item.put(PluginLiteria.KEY_LITERIA, this.getLiteria());
            Map<String, Object> biz = Maps.newHashMap();
            biz.put("item", item);
            pluginContext.setBizResult(c, biz);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @JSONField(serialize = false)
    @Override
    public final Descriptor<TargetColumn> getDescriptor() {
        return Describable.super.getDescriptor();
    }
}
