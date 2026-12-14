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
package com.qlangtech.tis.extension.impl;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.trigger.util.UnCacheString;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.PartialSettedPluginContext;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * {@link EnumFieldMode#assertDftValShape} 默认值形态断言（fail-fast）：
 * {@code enumMode=multiple} 字段的 dftVal 必须 List 形态（List/JSONArray/UnCacheString），
 * 标量模式字段不接受 List 形态——形态错位的默认值必须在描述符构建/插件加载期抛出，
 * 而不是透传到前端多选下拉后才炸出 {@code listOfSelectedValue.filter is not a function}
 * 这类难定位的类型错误（OnPaimonPartition.markDoneAction 曾踩此坑）。
 * <p>
 * 同时覆盖 {@link PropertyType#setDefaultVal} 白名单放开 List/JSONArray 后的行为，
 * 与挂点 B（{@code buildPropertyTypes} 内 json 字面量 dftVal 的断言）的集成路径。
 * 注意 {@code getEnumFieldMode()} 的结果在首次调用后被缓存在实例上，因此每个用例都须用独立实例。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/14
 */
public class TestEnumFieldModeDftValAssert {

    private static final String FIELD_DESC = "default val of owner class:com.foo.Plugin with field:markDone";

    @Before
    public void setUp() throws Exception {
        PartialSettedPluginContext context = new PartialSettedPluginContext();
        context.setLoginUser(() -> "admin");
        IPluginContext.setPluginContext(context);
    }

    // ---------------- assertDftValShape 全分支 ----------------

    @Test
    public void testMultipleAcceptList() {
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.MULTIPLE, Arrays.asList("success-file"));
    }

    @Test
    public void testMultipleAcceptJsonArray() {
        JSONArray arr = new JSONArray();
        arr.add("success-file");
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.MULTIPLE, arr);
    }

    /** groovy 惰性求值占位：真实形态序列化期由 enumDftValProcess 把关，此处一律放行 */
    @Test
    public void testMultipleAndDefaultAcceptUnCacheString() {
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.MULTIPLE
                , new UnCacheString(() -> Arrays.asList("success-file")));
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.DEFAULT, new UnCacheString(() -> "x"));
    }

    @Test
    public void testMultipleRejectScalar() {
        assertThrows(FIELD_DESC, EnumFieldMode.MULTIPLE, "success-file",
                "must be type of java.util.List");
    }

    @Test
    public void testNullDftValAndNullModeAlwaysPass() {
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.MULTIPLE, null);
        EnumFieldMode.assertDftValShape(FIELD_DESC, null, "any");
        EnumFieldMode.assertDftValShape(FIELD_DESC, null, Arrays.asList("any"));
    }

    @Test
    public void testDefaultAcceptScalar() {
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.DEFAULT, "off");
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.DEFAULT, Boolean.TRUE);
        EnumFieldMode.assertDftValShape(FIELD_DESC, EnumFieldMode.FLATTED_SINGLE_CHOICE, 5);
    }

    @Test
    public void testDefaultRejectList() {
        assertThrows(FIELD_DESC, EnumFieldMode.DEFAULT, Arrays.asList("a"),
                "must be scalar");
        JSONArray arr = new JSONArray();
        arr.add("a");
        assertThrows(FIELD_DESC, EnumFieldMode.DEFAULT, arr, "must be scalar");
    }

    private static void assertThrows(String fieldDesc, EnumFieldMode mode, Object dftVal, String msgContains) {
        try {
            EnumFieldMode.assertDftValShape(fieldDesc, mode, dftVal);
            fail("expect IllegalStateException for mode:" + mode + ",dftVal:" + dftVal);
        } catch (IllegalStateException e) {
            assertTrue("expect message contains:" + msgContains + ",but now:" + e.getMessage()
                    , e.getMessage().contains(msgContains));
        }
    }

    // ---------------- PropertyType.setDefaultVal 白名单 ----------------

    @Test
    public void testSetDefaultValAdmitList() {
        JSONObject props = new JSONObject();
        PropertyType.setDefaultVal(Arrays.asList("success-file"), props);
        Object stored = props.get(PluginExtraProps.KEY_DFTVAL_PROP);
        assertTrue("expect List stored,but now:" + stored, stored instanceof List);
    }

    @Test
    public void testSetDefaultValKeepRejectNonWhitelist() {
        JSONObject props = new JSONObject();
        try {
            PropertyType.setDefaultVal(new JSONObject(), props);
            fail("expect IllegalStateException for arbitrary JSONObject default val");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("default value must be type of"));
        }
    }

    // ---------------- 挂点 B：buildPropertyTypes 内 json 字面量 dftVal 断言 ----------------

    /** multiple 字段配 json 标量 dftVal → 构建期立即抛出（OnPaimonPartition.markDoneAction 事故场景） */
    @Test
    public void testBuildPropertyTypesMultipleScalarDftValThrows() {
        try {
            PropertyType.buildPropertyTypes(Optional.empty(), DftShapeMultiBadFixture.class);
            fail("expect IllegalStateException when multiple enum field has scalar json dftVal");
        } catch (RuntimeException e) {
            // buildPropertyTypes 统一包一层 parse desc:xxx，断言在 cause 上
            IllegalStateException ise = assertIseCause(e);
            assertTrue("expect message mentions field,now:" + ise.getMessage()
                    , ise.getMessage().contains("multiVals"));
            assertTrue(ise.getMessage().contains("must be type of java.util.List"));
        }
    }

    /** 单选字段配 json 数组 dftVal → 抛出（List 形态仅保留给 multiple） */
    @Test
    public void testBuildPropertyTypesSingleListDftValThrows() {
        try {
            PropertyType.buildPropertyTypes(Optional.empty(), DftShapeSingleBadFixture.class);
            fail("expect IllegalStateException when scalar enum field has List json dftVal");
        } catch (RuntimeException e) {
            IllegalStateException ise = assertIseCause(e);
            assertTrue("expect message mentions field,now:" + ise.getMessage()
                    , ise.getMessage().contains("singleVal"));
            assertTrue(ise.getMessage().contains("must be scalar"));
        }
    }

    private static IllegalStateException assertIseCause(Throwable e) {
        // buildPropertyTypes 有多层包装（parse desc:xxx → field:xxx of targetClass:xxx），沿 cause 链找 ISE
        Throwable cur = e;
        while (cur != null) {
            if (cur instanceof IllegalStateException) {
                return (IllegalStateException) cur;
            }
            cur = cur.getCause();
        }
        fail("expect IllegalStateException in cause chain,but now:" + e);
        return null; // unreachable
    }

    /** multiple+数组、单选+标量 → 合法组合照常通过，且数组 dftVal 原样落 props */
    @Test
    public void testBuildPropertyTypesLegalShapesPass() {
        Map<String, com.qlangtech.tis.extension.IPropertyType> propsTypes
                = PropertyType.buildPropertyTypes(Optional.empty(), DftShapeOkFixture.class);

        PropertyType multi = (PropertyType) propsTypes.get("multiVals");
        assertNotNull(multi);
        assertSame(EnumFieldMode.MULTIPLE, multi.getEnumFieldMode());
        Object dftVal = multi.extraProp.getDftVal();
        assertTrue("expect JSONArray dftVal,but now:" + dftVal, dftVal instanceof JSONArray);
        assertEquals("success-file", ((JSONArray) dftVal).getString(0));

        PropertyType single = (PropertyType) propsTypes.get("singleVal");
        assertNotNull(single);
        assertEquals("off", single.extraProp.getDftVal());
    }
}
