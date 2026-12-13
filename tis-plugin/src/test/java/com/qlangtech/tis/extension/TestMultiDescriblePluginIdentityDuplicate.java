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
package com.qlangtech.tis.extension;

import com.alibaba.citrus.turbine.Context;
import com.alibaba.citrus.turbine.impl.DefaultContext;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.datax.DataXName;
import com.qlangtech.tis.datax.job.SSEEventWriter;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.runtime.module.misc.FormVaildateType;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.util.AttrValMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.qlangtech.tis.extension.Descriptor.KEY_DESC_VAL;
import static com.qlangtech.tis.extension.Descriptor.KEY_primaryVal;
import static com.qlangtech.tis.extension.TestMultiDescriblePluginZeroRows.HostProbe;
import static com.qlangtech.tis.extension.TestMultiDescriblePluginZeroRows.NestItem;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_IMPL;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_VALS;

import static org.junit.Assert.*;
import org.junit.Test;

/**
 * {@link Descriptor#isValid} MULTI_DESCRIBLE_PLUGIN 分支「跨行 identity 主键查重」的回归测试。
 *
 * <h3>背景</h3>
 * type-13 字段的行在 wire 格式里以行 identity 值作为 {@code vals} object 的 key，JSON 语法
 * 保证了 key 唯一 —— <b>UI 正常操作不可能把重复行送到服务端</b>（前端模型
 * {@code vals[pk.primary] = item}，重复在插入点即被行提交时的校验拦截，见
 * tis-console {@code MultiDescriblePluginPropertyComponent} 的
 * {@code multiDescribleParentIds} 通道）。但 wire 的 map key 与行 identity 值的
 * <b>一致性</b>此前无人校验：绕过前端的请求（API 直调、脚本）可以构造
 * {@code {"k1":{...baisui...},"k2":{...baisui...}}} 两行同主键直达 isValid，
 * 落库成重复主键的行。本查重是那道兜底闸。
 *
 * <h3>钉住的契约</h3>
 * <ol>
 *   <li>map key 互异但 identity 值相同的行：校验不过，错误定位到<b>重复的后续行</b>
 *       （{@code field[1].identity字段}），文案携带 {@code 名称重复:<值>}；</li>
 *   <li>identity 值互异的行照常通过（实例读入全部行）——查重不误伤合法多行；</li>
 *   <li>首次出现的主键行不被标记（只有后续重复行报错）。</li>
 * </ol>
 *
 * <p>断言走 {@code CapturingMsgHandler#fieldErrors} 而非 {@code isValid()}：
 * 该测试 handler 不向 context 写错误（生产环境的 {@code DefaultFieldErrorHandler} 才写），
 * {@code context.hasErrors() → isValid false} 的中断接线属生产 handler 行为，本查重
 * 的契约单元是「错误是否以正确的键与文案回挂到正确的行」。
 *
 * <p><b>运行要求</b>：需要 {@code --add-opens}（TIS 扩展扫描），tis-solr 根 pom 的
 * {@code tis.test.argLine} 已内置。
 */
public class TestMultiDescriblePluginIdentityDuplicate {

    private static final String KEY_HOST_REQUIRED = "hostRequired";
    private static final String KEY_REQUIRED_ITEMS = "requiredItems";

    /**
     * 核心回归：两行 map key 互异（k1/k2）但 identity 值相同 → 重复的后续行（下标 1）
     * 必须以 {@code requiredItems[1].itemField} 定位、以「名称重复:<值>」报错。
     */
    @Test
    public void testCrossRowDuplicateIdentityFlaggedOnLaterRow() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, multiDescribleRows("baisui", "baisui"));

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));
        attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        assertEquals("应恰好产生一条字段错误（仅后续重复行），实际：" + msgHandler.fieldErrors,
                1, msgHandler.fieldErrors.size());
        CapturingFieldError err = msgHandler.fieldErrors.get(0);
        assertTrue("错误应定位到重复的后续行 requiredItems[1]，实际：" + err.field,
                err.field.contains(KEY_REQUIRED_ITEMS + "[1]")
                        && err.field.contains("itemField"));
        assertTrue("文案应携带统一重复文案与主键值，实际：" + err.msg,
                err.msg.contains(IdentityName.MSG_ERROR_NAME_DUPLICATE) && err.msg.contains("baisui"));
    }

    /**
     * 三行两两同值（a/a/b）：只有下标 1 被标记（首行不标，后续重复行各标一次）。
     */
    @Test
    public void testOnlySubsequentDuplicateRowsFlagged() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, multiDescribleRows("a", "a", "b"));

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));
        attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        assertEquals("三行两两同值应只标一条（首个 a 不标，b 不冲突），实际：" + msgHandler.fieldErrors,
                1, msgHandler.fieldErrors.size());
        assertTrue("被标的应是下标 1 的重复行，实际：" + msgHandler.fieldErrors.get(0).field,
                msgHandler.fieldErrors.get(0).field.contains(KEY_REQUIRED_ITEMS + "[1]"));
    }

    /**
     * identity 值互异的行不得被查重误伤：校验无字段错误，实例读入全部行。
     */
    @Test
    public void testDistinctIdentityRowsPassThrough() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, multiDescribleRows("baisui", "bai2"));

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));
        attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        assertFalse("互异主键的多行不得被查重误伤：" + msgHandler.fieldErrors, msgHandler.hasFieldError());

        HostProbe instance = (HostProbe) attrValMap.createDescribable(msgHandler, context).getInstance();
        assertNotNull(instance.requiredItems);
        assertEquals("互异主键的两行都应读入实例", 2, instance.requiredItems.size());
    }

    // ===================================================================
    //  fixtures & helpers（复用 TestMultiDescriblePluginZeroRows 的 HostProbe/NestItem）
    // ===================================================================

    private static JSONObject postContent(JSONObject vals) {
        JSONObject post = new JSONObject();
        post.put(PLUGIN_EXTENSION_IMPL, HostProbe.class.getName());
        post.put(PLUGIN_EXTENSION_VALS, vals);
        return post;
    }

    private static JSONObject primaryVal(Object value) {
        JSONObject item = new JSONObject();
        item.put(KEY_primaryVal, value);
        return item;
    }

    /**
     * type-13 字段提交线格式：{@code {descVal:{vals:{k<i>:{impl,vals}}}}}。
     * map key 用 {@code k0/k1/...} 与行 identity 解耦 —— 正是绕过前端的请求的形态
     * （前端模型里 key 恒等于行 identity 值）。
     */
    private static JSONObject multiDescribleRows(String... identityVals) {
        JSONObject innerVals = new JSONObject();
        int i = 0;
        for (String idVal : identityVals) {
            JSONObject itemVals = new JSONObject();
            itemVals.put("itemField", primaryVal(idVal));
            JSONObject item = new JSONObject();
            item.put(PLUGIN_EXTENSION_IMPL, NestItem.class.getName());
            item.put(PLUGIN_EXTENSION_VALS, itemVals);
            innerVals.put("k" + (i++), item);
        }
        JSONObject descVal = new JSONObject();
        descVal.put(PLUGIN_EXTENSION_VALS, innerVals);
        JSONObject fieldVal = new JSONObject();
        fieldVal.put(KEY_DESC_VAL, descVal);
        return fieldVal;
    }

    private record CapturingFieldError(String field, String msg) {
    }

    /**
     * 只记字段级错误的最小 handler（用法同 {@code TestMultiDescriblePluginZeroRows}，
     * 不向 context 写错误 —— 见类 javadoc 对断言口径的说明）。
     */
    private static class CapturingMsgHandler implements IControlMsgHandler {
        final List<CapturingFieldError> fieldErrors = new ArrayList<>();

        @Override
        public void addFieldError(Context context, String fieldName, String msg, Object... params) {
            this.fieldErrors.add(new CapturingFieldError(fieldName, msg));
        }

        boolean hasFieldError() {
            return !fieldErrors.isEmpty();
        }

        @Override
        public boolean validateBizLogic(BizLogic logicType, Context context, String fieldName, String value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public BasicPipelineValidator getPipelineValidator(BizLogic logicType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SSEEventWriter getEventStreamWriter() {
            throw new UnsupportedOperationException();
        }

        @Override
        public DataXName getCollectionName() {
            return null;
        }

        @Override
        public void errorsPageShow(Context context) {
        }

        @Override
        public void addActionMessage(Context context, String msg) {
        }

        @Override
        public void setBizResult(Context context, Object result, boolean overwriteable) {
        }

        @Override
        public void addErrorMessage(Context context, String msg) {
        }
    }
}
