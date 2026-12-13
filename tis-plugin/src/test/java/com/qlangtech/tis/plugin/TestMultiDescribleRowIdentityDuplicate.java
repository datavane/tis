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

import com.alibaba.citrus.turbine.Context;
import com.alibaba.citrus.turbine.impl.DefaultContext;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.datax.DataXName;
import com.qlangtech.tis.datax.job.SSEEventWriter;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.manage.common.TestChildWithUserInputId;
import com.qlangtech.tis.runtime.module.misc.FormVaildateType;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.util.AttrValMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.qlangtech.tis.extension.Descriptor.KEY_primaryVal;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_IMPL;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_VALS;

import static org.junit.Assert.*;
import org.junit.Test;

/**
 * type-13 开放集合「添加行」行提交时主键查重的回归测试（两层覆盖）：
 *
 * <ol>
 *   <li>{@link MultiDescribleElementSetSelector#validateRowIdentityUnique} 助手直测；</li>
 *   <li>{@code MultiDescribleElementDescriptor#validateAll} 覆写链集成 —— fixture 直接用
 *       {@link TestChildWithUserInputId}（真实开放集合元素，其 DftDescriptor.validateAll 调
 *       super → 基类覆写全通）。行对话框保存走 {@code validateWithScope(0,0,FIRST_VALIDATE)}，
 *       {@code validatePostFormVals} 在 isValid 通过后调 validateAll（this = 当前行元素
 *       descriptor），validateAll 经 {@code msgHandler.getString} 读 URL 参数
 *       {@code multiDescribleParentIds}（前端 addMultiChildPlugin 在 opt==null 时注入），
 *       行主键取 {@code postFormVals.getField(identityField.displayName)}（fieldVals 在
 *       isValid 单值分支已填充）。</li>
 * </ol>
 *
 * <h3>钉住的契约</h3>
 * <ul>
 *   <li>行主键命中清单 → 向该行 identity 字段回挂「名称重复:&lt;值&gt;」，且
 *       {@code PluginValidateResult.isValid()} 为 false（validateAll 的 false 经
 *       validatePostFormVals 返回值链路传递，不依赖 context.hasErrors）；</li>
 *   <li>主键不命中 / marker 缺席（宿主整表校验、API 直调形态）→ 放行；</li>
 *   <li>主键为空 → 查重跳过（由 require 校验器管，报缺值文案而非名称重复）。</li>
 * </ul>
 *
 * <p>行弹窗红字回显由 production handler（DefaultFieldErrorHandler 写 context →
 * errorfields → 前端 {@code Item.processErrorField} 按 {@code item.vals[fieldName]} 匹配）
 * 完成，测试 handler 只记录字段错误（同 {@code TestMultiDescriblePluginZeroRows} 口径）。
 */
public class TestMultiDescribleRowIdentityDuplicate {

    private static final String IDENTITY_FIELD = "username";

    // ===================================================================
    //  第一层：validateRowIdentityUnique 助手直测
    // ===================================================================

    @Test
    public void testHelperFlagsDuplicateAndBlocks() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler(null);
        Context context = new DefaultContext();
        PropertyType identityField = elementDescriptor().getIdentityField();

        JSONArray parentIds = parentIds("baisui");
        boolean pass = MultiDescribleElementSetSelector.validateRowIdentityUnique(
                msgHandler, context, identityField, "baisui", parentIds);

        assertFalse("命中重复必须返回 false（阻断）", pass);
        assertEquals(1, msgHandler.fieldErrors.size());
        assertEquals("错误应回挂到 identity 字段本身（行弹窗按 item.vals[fieldName] 匹配红字）",
                IDENTITY_FIELD, msgHandler.fieldErrors.get(0).field);
        assertEquals(IdentityName.MSG_ERROR_NAME_DUPLICATE + ":baisui", msgHandler.fieldErrors.get(0).msg);
    }

    @Test
    public void testHelperPassesDistinctValue() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler(null);
        Context context = new DefaultContext();
        PropertyType identityField = elementDescriptor().getIdentityField();

        boolean pass = MultiDescribleElementSetSelector.validateRowIdentityUnique(
                msgHandler, context, identityField, "bai2", parentIds("baisui"));

        assertTrue("不重复必须放行", pass);
        assertFalse(msgHandler.hasFieldError());
    }

    // ===================================================================
    //  第二层：validateAll 覆写链集成（行对话框保存的真实路径）
    // ===================================================================

    /**
     * 核心回归：行对话框保存（validateWithScope FIRST_VALIDATE）→ validateAll 读 marker
     * 查重 → 主键重复时校验不过且错误定位到 username 字段。
     */
    @Test
    public void testValidateAllFlagsDuplicateIdentityOnRowSubmit() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler(parentIdsJson("baisui"));
        Context context = new DefaultContext();

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), rowPostContent("baisui"));
        Descriptor.PluginValidateResult result
                = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        assertFalse("主键重复时行校验必须不过（validateAll false 经返回值链路传递）", result.isValid());
        assertEquals(1, msgHandler.fieldErrors.size());
        assertEquals(IDENTITY_FIELD, msgHandler.fieldErrors.get(0).field);
        assertEquals(IdentityName.MSG_ERROR_NAME_DUPLICATE + ":baisui", msgHandler.fieldErrors.get(0).msg);
    }

    /**
     * 主键不命中：正常放行（宿主表单随后接管，行被插入）。
     */
    @Test
    public void testValidateAllPassesDistinctIdentity() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler(parentIdsJson("baisui"));
        Context context = new DefaultContext();

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), rowPostContent("bai2"));
        Descriptor.PluginValidateResult result
                = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        assertTrue("不重复的行必须放行：" + msgHandler.fieldErrors, result.isValid());
        assertFalse(msgHandler.hasFieldError());
    }

    /**
     * marker 缺席（getString 返回 null）= 非行添加流程：宿主整表校验 / API 直调经过
     * validateAll 时必须短路放行，跨行查重由 isValid 分支兜底（另一个测试类）。
     */
    @Test
    public void testValidateAllSkipsWhenMarkerAbsent() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler(null);
        Context context = new DefaultContext();

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), rowPostContent("baisui"));
        Descriptor.PluginValidateResult result
                = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        assertTrue("marker 缺席必须短路放行：" + msgHandler.fieldErrors, result.isValid());
        assertFalse(msgHandler.hasFieldError());
    }

    /**
     * 主键为空：查重跳过，错误来自 require 校验器（缺值文案），不得是名称重复。
     */
    @Test
    public void testValidateAllSkipsEmptyIdentityLeavingItToRequire() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler(parentIdsJson("baisui"));
        Context context = new DefaultContext();

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), rowPostContent(""));
        attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);

        for (CapturingFieldError err : msgHandler.fieldErrors) {
            assertFalse("空主键只能报必填缺值，不得报名称重复：" + msgHandler.fieldErrors,
                    err.msg.contains(IdentityName.MSG_ERROR_NAME_DUPLICATE));
        }
    }

    // ===================================================================
    //  fixtures & helpers
    // ===================================================================

    private static Descriptor elementDescriptor() {
        return new TestChildWithUserInputId.DftDescriptor();
    }

    private static JSONArray parentIds(String... vals) {
        JSONArray arr = new JSONArray();
        for (String v : vals) {
            arr.add(v);
        }
        return arr;
    }

    private static String parentIdsJson(String... vals) {
        return parentIds(vals).toJSONString();
    }

    /**
     * 行对象提交线格式：{@code {impl, vals:{username, age}}}（age 必填，补齐以隔离被测契约）。
     */
    private static JSONObject rowPostContent(String username) {
        JSONObject itemVals = new JSONObject();
        itemVals.put(IDENTITY_FIELD, primaryVal(username));
        itemVals.put("age", primaryVal(1));

        JSONObject post = new JSONObject();
        post.put(PLUGIN_EXTENSION_IMPL, TestChildWithUserInputId.class.getName());
        post.put(PLUGIN_EXTENSION_VALS, itemVals);
        return post;
    }

    private static JSONObject primaryVal(Object value) {
        JSONObject item = new JSONObject();
        item.put(KEY_primaryVal, value);
        return item;
    }

    private record CapturingFieldError(String field, String msg) {
    }

    /**
     * 只记字段级错误的最小 handler；{@code markerJson} 模拟行添加请求的
     * {@code multiDescribleParentIds} URL 参数（null = 参数缺席，getString 走生产口径返回 null）。
     */
    private static class CapturingMsgHandler implements IControlMsgHandler {
        final List<CapturingFieldError> fieldErrors = new ArrayList<>();
        private final String markerJson;

        CapturingMsgHandler(String markerJson) {
            this.markerJson = markerJson;
        }

        @Override
        public String getString(String key) {
            return this.markerJson;
        }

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
