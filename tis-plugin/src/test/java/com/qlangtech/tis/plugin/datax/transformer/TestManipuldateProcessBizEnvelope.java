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
import com.alibaba.citrus.turbine.impl.DefaultContext;
import com.alibaba.datax.common.element.ColumnAwareRecord;
import com.alibaba.fastjson.JSONObject;
import com.google.common.collect.Lists;
import com.qlangtech.tis.extension.TISExtension;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.datax.transformer.UDFDefinition.BasicUDFDesc;
import com.qlangtech.tis.util.AttrValMap;
import com.qlangtech.tis.util.IPluginContext;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 防漂移锚：{@link UDFDefinition#manipuldateProcess} 的 bizresult 必须是
 * {@code {item: DescribableJSON.getItemJson()}} 信封形态（与 GET 持久化路径
 * {@code RecordTransformerJSONSerializer} 逐键同形，literia 内嵌在 item 中）。
 * <p>
 * 背景（tis#504 伴生 bug）：曾用裸 POJO 形态 {@code setBizResult(c, this)}——fastjson 扁平
 * 序列化没有 vals 信封，前端弹窗保存回调 {@code createChildDescrible} 重建嵌套 describable
 * 字段时只读 {@code v.vals}，已保存的内层值在客户端模型中丢失，编辑弹窗回显时回落 dftVal
 * （valTransform 是 UDF 中第一个嵌套 describable 字段，该缺陷在其引入后暴露）。
 * <p>
 * 本测试用例断言三件事：{@code item.impl}=实现类全名、内层字段值在 {@code item.vals} 键下、
 * {@code item.literia} 为非空数组——任一退化即锚定失败。
 */
public class TestManipuldateProcessBizEnvelope {

    @Test
    public void testBizResultIsItemEnvelope() {
        SampleUDF udf = new SampleUDF();
        udf.from = "curr_date";

        IPluginContext pluginContext = Mockito.mock(IPluginContext.class);
        ArgumentCaptor<Object> bizCaptor = ArgumentCaptor.forClass(Object.class);
        Context context = new DefaultContext();

        udf.manipuldateProcess(pluginContext, null, Optional.of(context));

        Mockito.verify(pluginContext).setBizResult(Mockito.eq(context), bizCaptor.capture());
        Object biz = bizCaptor.getValue();
        assertTrue("bizresult 必须是 {item: ...} 信封 Map（裸 POJO 形态 = 回显丢失 bug 回归）",
                biz instanceof Map);
        Object itemObj = ((Map<?, ?>) biz).get("item");
        assertNotNull("biz.item 缺席，前端回调读 biz.item.vals 将拿到 undefined", itemObj);
        assertTrue("biz.item 必须是 JSONObject", itemObj instanceof JSONObject);
        JSONObject item = (JSONObject) itemObj;

        assertEquals("item.impl 必须为实现类全名", SampleUDF.class.getName(), item.getString("impl"));

        JSONObject vals = item.getJSONObject(AttrValMap.PLUGIN_EXTENSION_VALS);
        assertNotNull("item.vals 缺席：嵌套 describable 字段值会在前端 createChildDescrible 重建时丢失",
                vals);
        assertEquals("内层字段值必须落在 vals 信封内", "curr_date", vals.getString("from"));

        Object literia = item.get(PluginLiteria.KEY_LITERIA);
        assertTrue("item.literia 必须为数组（与 GET 路径 RecordTransformerJSONSerializer 同形）",
                literia instanceof List);
        assertEquals("literia 内容须来自 getLiteria()", 1, ((List<?>) literia).size());
    }

    /**
     * 测试用宿主 UDF：一个标量字段足够锚定信封形态；嵌套 describable 字段的 vals 递归
     * 已由 {@code TestDescribableJSON*} 系列覆盖
     */
    public static class SampleUDF extends UDFDefinition {

        @FormField(ordinal = 0, type = FormFieldType.INPUTTEXT, validate = {})
        public String from;

        @Override
        public List<OutputParameter> outParameters() {
            return Collections.emptyList();
        }

        @Override
        public List<InParamer> inParameters() {
            return Collections.emptyList();
        }

        @Override
        public void evaluate(ColumnAwareRecord record) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<UDFDesc> getLiteria() {
            return Lists.newArrayList(new UDFDesc("from", this.from));
        }

        @TISExtension
        public static class DftDescriptor extends BasicUDFDesc {

            @Override
            public EndType getTransformerEndType() {
                return EndType.Copy;
            }

            @Override
            public String getDisplayName() {
                return "Sample UDF(envelope anchor)";
            }
        }
    }
}
