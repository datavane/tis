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
import com.qlangtech.tis.extension.impl.RootFormProperties;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.ValidatorCommons;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.qlangtech.tis.runtime.module.misc.FormVaildateType;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.util.AttrValMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.qlangtech.tis.extension.Descriptor.KEY_DESC_VAL;
import static com.qlangtech.tis.extension.Descriptor.KEY_primaryVal;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_IMPL;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_VALS;

import static org.junit.Assert.*;
import org.junit.Test;

/**
 * MULTI_DESCRIBLE_PLUGIN（type-13）字段「0 行」提交/回显语义的回归测试。
 *
 * <h3>背景（一次真实故障）</h3>
 * 可选 type-13 字段（如 {@code InputTextWidget.validators}）在实例值为 null 时，GET 回显
 * 曾整键缺席（{@code RootFormProperties#getInstancePropsJson} 对 {@code o==null} 直接
 * {@code continue}）→ 前端表单模型里没有该键 → 用户提交默认表单时整个字段缺席；
 * POST 校验侧 {@code Descriptor#isValid} 对 {@code valJ==null} 兜底成空 {@code JSONObject}
 * 后无条件进入 {@code getSelectedMultiNestDescriblePlugin}，该方法对 {@code descVal}
 * 缺失直接抛 {@code IllegalStateException("prop:descVal,attr:...can not be null,host json：{}")}
 * —— 合法的「0 行」被当成形态错误，用户什么都不填也会炸。
 * <p>
 * 而建实例路径 {@code Descriptor#buildPluginInstance} 对同样的空值早有
 * {@code valJ.isEmpty() → continue} 守卫（字段缺席 = 交还字段初始化器）。校验路径必须同口径。
 *
 * <h3>钉住的契约</h3>
 * <ol>
 *   <li><b>POST 侧</b>：type-13 字段键缺席 / 显式空 {@code {}} / 空 {@code vals} 映射，
 *       三种「0 行」线格式都必须通过校验（非必填）或走 {@code Validator.require}
 *       报<b>字段级错误</b>（必填），绝不抛 {@code IllegalStateException}；</li>
 *   <li><b>形态错语义保留</b>：非空值但缺 {@code descVal} 仍保持抛错口径
 *       （「给了值但形态错」≠「0 行」，与 {@code buildPluginInstance} 注释一致）；</li>
 *   <li><b>GET 侧</b>：null 值的 type-13 字段必须物化成空数组下发，键不得缺席
 *       （回显线格式对称，前端才有该字段的状态可回填）。</li>
 * </ol>
 *
 * <p><b>运行要求</b>：需要 {@code --add-opens java.base/java.lang=ALL-UNNAMED}
 * （TIS 扩展扫描 {@code ClassLoaderReflectionToolkit}），tis-solr 根 pom 的
 * {@code tis.test.argLine} 已内置，与工程里其它扫 descriptor 的用例一致。
 */
public class TestMultiDescriblePluginZeroRows {

    private static final String KEY_HOST_REQUIRED = "hostRequired";
    private static final String KEY_OPTIONAL_ITEMS = "optionalItems";
    private static final String KEY_REQUIRED_ITEMS = "requiredItems";

    // ===================================================================
    //  POST 侧：三种「0 行」线格式
    // ===================================================================

    /**
     * 核心回归：可选 type-13 字段<b>整个键缺席</b>（用户没配任何校验器的默认表单场景）。
     * <p>
     * 修复前这里抛 {@code IllegalStateException: prop:descVal,attr:optionalItems,can not be
     * null,host json：{}}（空 host json 正是 {@code isValid} 对缺键的兜底产物）。
     */
    @Test
    public void testAbsentOptionalType13FieldPassesValidation() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        // 只提交必填普通字段和一条合法的 requiredItems，optionalItems 不提交
        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, oneValidItem());

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));

        Descriptor.PluginValidateResult result;
        try {
            result = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);
        } catch (IllegalStateException e) {
            fail("可选 type-13 字段键缺席 = 合法「0 行」，不得抛 IllegalStateException，实际：" + e.getMessage());
            return;
        }
        assertTrue("可选字段缺席必须通过校验：" + msgHandler.fieldErrors, result.isValid());
        assertFalse("不应产生任何字段级错误", msgHandler.hasFieldError());

        HostProbe instance = (HostProbe) attrValMap.createDescribable(msgHandler, context).getInstance();
        assertNull("「0 行」语义下字段应交还初始化器（保持 null），与 buildPluginInstance 同口径",
                instance.optionalItems);
    }

    /**
     * 键在、值是显式空对象 {@code {}} —— 前端对未填写 type-13 字段的另一种提交形态。
     */
    @Test
    public void testEmptyObjectSubmissionPassesValidation() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, oneValidItem());
        vals.put(KEY_OPTIONAL_ITEMS, new JSONObject());

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));

        Descriptor.PluginValidateResult result;
        try {
            result = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);
        } catch (IllegalStateException e) {
            fail("显式空对象 = 「0 行」，不得抛 IllegalStateException，实际：" + e.getMessage());
            return;
        }
        assertTrue("显式空对象必须通过校验：" + msgHandler.fieldErrors, result.isValid());
    }

    /**
     * 键在、形态完整但 {@code vals} 映射为空：{@code {descVal:{vals:{}}}}。
     * <p>
     * 这条走的还是 {@code getSelectedMultiNestDescriblePlugin} 本体（valJ 非空，不触发空短路），
     * 钉住「完整线格式的 0 行」在方法内部同样平安落地（空 map → 空子项列表）。
     */
    @Test
    public void testCompleteWireWithEmptyValsMapPassesValidation() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, oneValidItem());
        // {descVal:{vals:{}}} —— 字段层级 vals 映射为空（无任何子项）
        vals.put(KEY_OPTIONAL_ITEMS, emptyItemsWire());

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));

        Descriptor.PluginValidateResult result;
        try {
            result = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);
        } catch (IllegalStateException e) {
            fail("vals 空映射的完整线格式 = 「0 行」，不得抛 IllegalStateException，实际：" + e.getMessage());
            return;
        }
        assertTrue("完整线格式空 vals 必须通过校验：" + msgHandler.fieldErrors, result.isValid());
    }

    // ===================================================================
    //  必填 type-13 字段的 0 行：报字段错误，不抛异常
    // ===================================================================

    /**
     * 必填 type-13 字段 0 行（显式空对象）必须校验不过，且错误<b>定位到字段本身</b>、
     * 使用统一缺值文案 —— 而不是炸 {@code IllegalStateException}。
     * <p>
     * 空短路后 {@code nextPlugins} 保持空列表，{@code isInputRequired() && size<1}
     * 的 require 检查原样生效，这是「守卫不得放宽必填语义」的锚点。
     */
    @Test
    public void testRequiredType13ZeroRowsFailsWithFieldError() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, new JSONObject());

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));

        Descriptor.PluginValidateResult result;
        try {
            result = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);
        } catch (IllegalStateException e) {
            fail("必填 type-13 字段 0 行必须走 require 校验器报字段错误，而不是抛异常，实际：" + e.getMessage());
            return;
        }
        assertFalse("必填 type-13 字段 0 行必须校验不过", result.isValid());
        FieldErr err = msgHandler.firstFieldError(KEY_REQUIRED_ITEMS);
        assertNotNull("错误应定位到 " + KEY_REQUIRED_ITEMS + " 字段，实际：" + msgHandler.fieldErrors, err);
        assertEquals("缺值提示应使用统一文案", ValidatorCommons.MSG_EMPTY_INPUT_ERROR, err.msg);
    }

    // ===================================================================
    //  形态错语义保留
    // ===================================================================

    /**
     * 反向锚点：给了值（非空对象）但缺 {@code descVal} —— 这不是「0 行」而是形态错误，
     * 必须保持 {@code getSelectedMultiNestDescriblePlugin} 的抛错口径。
     * <p>
     * 若这条因「顺手把抛错改成静默跳过」而挂掉，说明空守卫被扩成了无条件吞错，
     * 真正的线格式 bug 会从此静默。
     */
    @Test
    public void testMalformedType13ValueStillThrows() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        // 非空、但不是 {descVal:...} 形态
        JSONObject malformed = new JSONObject();
        malformed.put("whatever", primaryVal("x"));
        vals.put(KEY_OPTIONAL_ITEMS, malformed);

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));
        try {
            attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);
            fail("非空但缺 descVal 的 type-13 值属形态错误，必须保持抛错口径");
        } catch (IllegalStateException expected) {
            assertTrue("异常信息应指明 prop:" + KEY_DESC_VAL + "，实际：" + expected.getMessage(),
                    expected.getMessage().contains(KEY_DESC_VAL));
        }
    }

    // ===================================================================
    //  happy path：有值时不回归
    // ===================================================================

    /**
     * 有值路径不得被空短路误伤：一条合法子项 → 校验通过，实例读入该子项。
     */
    @Test
    public void testPopulatedType13FieldRoundTrip() {
        CapturingMsgHandler msgHandler = new CapturingMsgHandler();
        Context context = new DefaultContext();

        JSONObject itemVals = new JSONObject();
        itemVals.put("itemField", primaryVal("regex-x"));
        JSONObject vals = new JSONObject();
        vals.put(KEY_HOST_REQUIRED, primaryVal("host-value"));
        vals.put(KEY_REQUIRED_ITEMS, oneValidItem());
        vals.put(KEY_OPTIONAL_ITEMS, multiDescribleVal(itemVals));

        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent(vals));

        Descriptor.PluginValidateResult result;
        try {
            result = attrValMap.validateWithScope(msgHandler, context, 0, 0, FormVaildateType.FIRST_VALIDATE);
        } catch (IllegalStateException e) {
            fail("有值的 type-13 字段必须照常校验，不得抛异常，实际：" + e.getMessage());
            return;
        }
        assertTrue("合法子项必须通过校验：" + msgHandler.fieldErrors, result.isValid());
        assertFalse(msgHandler.hasFieldError());

        HostProbe instance = (HostProbe) attrValMap.createDescribable(msgHandler, context).getInstance();
        assertNotNull("有值时必须读入子项列表", instance.optionalItems);
        assertEquals(1, instance.optionalItems.size());
        assertEquals("子项内部字段照常取值", "regex-x", instance.optionalItems.get(0).itemField);
    }

    // ===================================================================
    //  GET 侧：null 值物化成空数组（键不得缺席）
    // ===================================================================

    /**
     * {@code RootFormProperties#getInstancePropsJson}：type-13 字段值为 null 时必须把键
     * 物化成空数组下发。键缺席会让前端表单模型没有该字段状态，提交时整个字段缺席
     * —— 正是本次故障的上游诱因。
     */
    @Test
    public void testNullType13FieldValueSerializedAsEmptyArray() throws Exception {
        HostProbe instance = new HostProbe();
        instance.hostRequired = "host-value";
        // optionalItems / requiredItems 保持 null —— 旧实现整键缺席

        RootFormProperties props = (RootFormProperties) instance.getDescriptor().getPluginFormPropertyTypes();
        JSONObject vals = (JSONObject) props.getInstancePropsJson(instance, Collections.emptyList());

        assertTrue("type-13 字段值为 null 也必须把键物化进回显 JSON，实际 keys：" + vals.keySet(),
                vals.containsKey(KEY_OPTIONAL_ITEMS));
        Object optional = vals.get(KEY_OPTIONAL_ITEMS);
        assertTrue("null 值的 type-13 字段应物化为 JSONArray，实际：" + optional,
                optional instanceof JSONArray);
        assertEquals("物化的空数组不应有元素", 0, ((JSONArray) optional).size());

        // 必填 type-13 字段同样受益（用户尚未填写时回显空行列表）
        assertTrue("必填 type-13 字段 null 值同样要物化键：" + vals.keySet(),
                vals.containsKey(KEY_REQUIRED_ITEMS));
        assertEquals(0, vals.getJSONArray(KEY_REQUIRED_ITEMS).size());
    }

    /**
     * 有值路径的回显不得被改动误伤：一条子项 → 数组含一个元素。
     */
    @Test
    public void testPopulatedType13FieldValueSerializedAsItems() throws Exception {
        HostProbe instance = new HostProbe();
        instance.hostRequired = "host-value";
        NestItem item = new NestItem();
        item.itemField = "regex-x";
        instance.optionalItems = List.of(item);

        RootFormProperties props = (RootFormProperties) instance.getDescriptor().getPluginFormPropertyTypes();
        JSONObject vals = (JSONObject) props.getInstancePropsJson(instance, Collections.emptyList());

        JSONArray arr = vals.getJSONArray(KEY_OPTIONAL_ITEMS);
        assertNotNull("有值 type-13 字段照常下发数组：" + vals.keySet(), arr);
        assertEquals("有值时数组应含全部子项", 1, arr.size());
    }

    // ===================================================================
    //  fixtures & helpers
    // ===================================================================

    /**
     * type-13 子项：内含一个必填字段，供子项级校验走通。
     * <p>
     * type-13 元素类必须实现 {@link IPluginStore.MultiDescribleElement}（含 {@link IdentityName}），
     * 否则 {@code PropertyType} 构造期即抛 {@code IllegalStateException}（见
     * {@code PropertyType#createFieldListElementClazz}），与 {@code UserInputWidgetTypeValidator} 一致。
     */
    public static class NestItem implements Describable<NestItem>, IPluginStore.MultiDescribleElement {
        @FormField(ordinal = 0, type = FormFieldType.INPUTTEXT, validate = {Validator.require}, identity = true)
        public String itemField;

        @Override
        public String identityValue() {
            return this.itemField;
        }

        @TISExtension
        public static class DftDescriptor extends Descriptor<NestItem> {
        }
    }

    /**
     * 宿主探针：一个必填普通字段 + 可选/必填各一条 type-13 字段。
     *
     * <p>descriptor 写成静态内嵌类，是为了让 {@link Descriptor} 能按「外层类」推导出
     * {@code clazz}（{@code AttrValMap.parseDescribableMap} 按 impl 反查 descriptor 的前提）。
     */
    public static class HostProbe implements Describable<HostProbe> {
        @FormField(ordinal = 0, type = FormFieldType.INPUTTEXT, validate = {Validator.require})
        public String hostRequired;

        /** 可选 type-13 字段：对应 InputTextWidget.validators 的真实场景 */
        @FormField(ordinal = 1, desClazz = NestItem.class, type = FormFieldType.MULTI_DESCRIBLE_PLUGIN, validate = {})
        public List<NestItem> optionalItems;

        /** 必填 type-13 字段：0 行时必须报字段错误而不是抛异常 */
        @FormField(ordinal = 2, desClazz = NestItem.class, type = FormFieldType.MULTI_DESCRIBLE_PLUGIN
                , validate = {Validator.require})
        public List<NestItem> requiredItems;

        @TISExtension
        public static class DftDescriptor extends Descriptor<HostProbe> {
        }
    }

    /**
     * 根表单提交线格式：{@code {impl, vals:{k:{_primaryVal:v}}}}。
     */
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
     * 提交一条合法子项（itemField 有值）的线格式 —— 给必填 type-13 字段用，
     * 让「整表单其余部分齐备」，隔离出被测可选字段的契约。
     */
    private static JSONObject oneValidItem() {
        JSONObject itemVals = new JSONObject();
        itemVals.put("itemField", primaryVal("preset-rule"));
        return multiDescribleVal(itemVals);
    }

    /**
     * type-13 字段提交线格式：{@code {descVal:{vals:{<key>:{impl,vals}}}}}，
     * 映射键只是子项的 identity（{@code getSelectedMultiNestDescriblePlugin} 只读值不读键）。
     *
     * @param itemVals 子项 {@code vals}
     */
    private static JSONObject multiDescribleVal(JSONObject itemVals) {
        JSONObject item = new JSONObject();
        item.put(PLUGIN_EXTENSION_IMPL, NestItem.class.getName());
        item.put(PLUGIN_EXTENSION_VALS, itemVals);

        JSONObject innerVals = new JSONObject();
        innerVals.put(NestItem.class.getName(), item);

        JSONObject descVal = new JSONObject();
        descVal.put(PLUGIN_EXTENSION_VALS, innerVals);
        JSONObject fieldVal = new JSONObject();
        fieldVal.put(KEY_DESC_VAL, descVal);
        return fieldVal;
    }

    /**
     * 完整线格式的「0 行」：{@code {descVal:{vals:{}}}} —— 字段层级 vals 映射为空，无任何子项。
     */
    private static JSONObject emptyItemsWire() {
        JSONObject descVal = new JSONObject();
        descVal.put(PLUGIN_EXTENSION_VALS, new JSONObject());
        JSONObject fieldVal = new JSONObject();
        fieldVal.put(KEY_DESC_VAL, descVal);
        return fieldVal;
    }

    private record FieldErr(String field, String msg) {
    }

    /**
     * 只记字段级错误的最小 handler（用法同 {@code TestRelevantFieldsContextAttrValMap}）。
     */
    private static class CapturingMsgHandler implements IControlMsgHandler {
        final List<FieldErr> fieldErrors = new ArrayList<>();

        @Override
        public void addFieldError(Context context, String fieldName, String msg, Object... params) {
            this.fieldErrors.add(new FieldErr(fieldName, msg));
        }

        boolean hasFieldError() {
            return !fieldErrors.isEmpty();
        }

        /**
         * 按名字匹配而非整串相等：错误键可能是带下标的路径（如 {@code field[0].x}）。
         */
        FieldErr firstFieldError(String fieldName) {
            return fieldErrors.stream()
                    .filter((e) -> e.field.equals(fieldName) || e.field.startsWith(fieldName + "["))
                    .findFirst().orElse(null);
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
