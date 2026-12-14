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
import com.qlangtech.tis.extension.DescriptorUseableShortComment;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.plugin.IEndTypeGetter;
import com.qlangtech.tis.plugin.IEndTypeGetter.EndType;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.trigger.util.UnCacheString;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 枚举字段的取值模式。被插件的枚举型字段当作字段类型使用（如 {@code EnumFieldMode showStyle}），
 * 因此本身也是一个「前端可选值」的枚举。
 * <p>
 * 实现 {@link DescriptorUseableShortComment} 与 {@link IEndTypeGetter} 的目的就在于此：
 * {@code PropertyType} 把枚举常量反射成前端选项时，会检查常量是否实现了这两个接口，
 * 据此给选项带上中文说明（{@code help}）与图标。不实现的话选项里就只有常量名，用户看不出
 * 「multiple」和「default」差在哪。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2023/8/31
 */
@SuppressWarnings("all")
public enum EnumFieldMode implements DescriptorUseableShortComment, IEndTypeGetter {
    MULTIPLE("multiple", (dftVal, fieldDesc) -> {
        if (!isValOfOptionList(dftVal, fieldDesc)) {
            throw new IllegalStateException(fieldDesc + " val " + dftVal.getClass() + " " + "must be " + "type" + " " + "of " + List.class.getName());
        }
        return ((List) dftVal).stream().map((val) -> (val instanceof IdentityName) ?
                ((IdentityName) val).identityValue() : val).collect(Collectors.toList());
    }, EndType.CheckSquare, "多选，字段值以列表形式保存") //
    , DEFAULT("default", (dftVal, fieldDesc) -> {
        if (isValOfOptionList(dftVal, fieldDesc)) {
            // 如果是List类型，则只需要将list的第一个option的值赋值给它就行
            dftVal = getFirstVal(dftVal);
        }
        if (dftVal != null && !(dftVal instanceof String || dftVal instanceof Boolean)) {
            throw new IllegalStateException(fieldDesc + " ,default " + "val:" + dftVal + " " + " must" + " be " +
                    "type of String or Boolean ,but now is " + dftVal.getClass());
        }
        return dftVal;
    }, EndType.DownSquare, "下拉框单选，字段值以字符串形式保存")//
    , FLOW("flow", DEFAULT.enumDftValProcess
            , EndType.LayoutGrid, "使用流动平铺的方式显示单选项") //
    , MODEL_ASSIST("model_assist", DEFAULT.enumDftValProcess
            , EndType.More, "在模式对话框中选择输入项")
    // 平铺单选
    , FLATTED_SINGLE_CHOICE("flat_single_choice", DEFAULT.enumDftValProcess
            , EndType.Appstore, "选项平铺展开，单选，字段值以字符串形式保存");;
    public final String val;
    public static final String KEY_ENUM_MODE = "enumMode";
    public static final String KEY_BOOLEAN_MODE = "bool_mode";
    /**
     * 选项图标。取值必须是一个可渲染的 nzType（合法范围见 {@link EndType} 里那段说明），
     * 写错不会报错，只会静默渲染成空图标。
     */
    private final EndType endType;
    /**
     * 选项的一句话说明，最终落在选项 JSON 的 help 上，显示在下拉框里。
     */
    private final String shortComment;
    private final BiFunction<Object/**inputVal*/, String /**field desc**/, Object/**output Val*/> enumDftValProcess;

    private static EnumFieldMode parse(String val) {
        for (EnumFieldMode mode : EnumFieldMode.values()) {
            if (mode.val.equals(val)) {
                return mode;
            }
        }
        return EnumFieldMode.DEFAULT;
    }

    private EnumFieldMode(String val, BiFunction<Object, String, Object> enumDftValProcess,
                          EndType endType, String shortComment) {
        this.val = val;
        this.enumDftValProcess = enumDftValProcess;
        this.endType = Objects.requireNonNull(endType, "endType can not be null");
        this.shortComment = Objects.requireNonNull(shortComment, "shortComment can not be null");
    }

    @Override
    public EndType getEndType() {
        return this.endType;
    }

    @Override
    public String shortComment() {
        return this.shortComment;
    }

    static EnumFieldMode parseEnumFieldMode(PluginExtraProps.Props extraProp) {
        return parse(extraProp != null ? extraProp.getProps().getString(KEY_ENUM_MODE) : null);
    }

    /**
     * 处理 field 的默认值，需要保证返回的multi类型时候需要返回的默认值是List类型，‘default’则要返回的是String类型
     *
     * @param targetClass
     * @param formField
     * @return
     */
    public Function<Object, Object> createDefaultValProcess(Class<?> targetClass, Field formField) {
        String fieldDesc =
                "default val of owner class:" + targetClass.getName() + " with " + "field:" + formField.getName();
        return (dftVal) -> {
            if (dftVal == null) {
                throw new IllegalStateException(fieldDesc + " can not be null");
            }
            return this.enumDftValProcess.apply(dftVal, fieldDesc);
        };
    }

    /**
     * 校验字段默认值形态与 {@link EnumFieldMode} 一致（fail-fast）：形态错位的 dftVal（最典型的是
     * {@code enumMode=multiple} 字段配了标量默认值）会在描述符构建/插件加载期立即抛出，而不是透传到
     * 前端多选下拉后才炸出难定位的类型错误。
     * <p>
     * List 形态 = {@link List} / {@link JSONArray}（json 字面量数组）；{@link UnCacheString} 是 groovy
     * 惰性求值占位（如 {@code xxx:uncache_true}），其真实形态在序列化期由各模式的
     * {@code enumDftValProcess} 把关（MULTIPLE 分支已有 List 断言），此处一律放行。
     *
     * @param fieldDesc 字段描述（含 owner class 与 field 名），拼法对齐 {@link #createDefaultValProcess}
     * @param mode      字段的枚举模式，非枚举字段传 null（直接放行）
     * @param dftVal    待校验的默认值，null 放行（无默认值是合法状态）
     */
    public static void assertDftValShape(String fieldDesc, EnumFieldMode mode, Object dftVal) {
        if (mode == null || dftVal == null) {
            return;
        }
        final boolean listShaped = (dftVal instanceof List) || (dftVal instanceof JSONArray)
                || (dftVal instanceof UnCacheString);
        if (mode == MULTIPLE) {
            if (!listShaped) {
                throw new IllegalStateException(fieldDesc + " val " + dftVal.getClass()
                        + " must be type of " + List.class.getName() + ",for enumMode:" + MULTIPLE.val);
            }
        } else if (dftVal instanceof List || dftVal instanceof JSONArray) {
            // 标量模式的字段不接受 List 形态默认值（List 仅保留给 enumMode:multiple）
            throw new IllegalStateException(fieldDesc + " default val must be scalar,but now is "
                    + dftVal.getClass() + ",List shape is only for enumMode:" + MULTIPLE.val);
        }
    }

    private static boolean isValOfOptionList(Object val, String fieldDesc) {
        Class valClass = val.getClass();
        if (List.class.isAssignableFrom(valClass)) {
            for (Object o : ((List) val)) {

                if (!((o.getClass() == String.class) || (IdentityName.class.isAssignableFrom(o.getClass())))) {
                    throw new IllegalStateException(fieldDesc + ",opt" + " " + "element " + o.getClass() + " " +
                            "must be type of " + String.class.getSimpleName() + " or " + IdentityName.class.getSimpleName());
                }
                //                if (!(o.getClass() == String.class)) {
                //                    throw new IllegalStateException(fieldDesc + ",opt" + " " + "element " + o
                //                    .getClass() + " " +
                //                            "must be type of " + String.class);
                //                }
            }
            return true;
        }
        return false;
    }

    private static Object getFirstVal(Object val) {
        for (Object vv : (List<?>) val) {
            return String.valueOf(vv);
        }
        return null;
    }
}
