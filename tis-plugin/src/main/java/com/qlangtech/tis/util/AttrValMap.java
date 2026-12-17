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
package com.qlangtech.tis.util;

import com.alibaba.citrus.turbine.Context;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.google.common.collect.Lists;
import com.qlangtech.tis.IPluginEnum;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.Descriptor.PostFormVals;
import com.qlangtech.tis.extension.PluginFormProperties;
import com.qlangtech.tis.extension.SubFormFilter;
import com.qlangtech.tis.extension.impl.PropValRewrite;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.lang.TisException;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.runtime.module.misc.FormVaildateType;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.util.impl.AttrVals;
import com.qlangtech.tis.util.impl.PluginEqualResult;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import static com.qlangtech.tis.extension.Descriptor.KEY_DESC_VAL;
import static com.qlangtech.tis.extension.Descriptor.KEY_primaryVal;

/**
 * 代表从前端页面中提交的表单plugin内容
 *
 * @author 百岁（baisui@qlangtech.com）
 * @date 2020/04/13
 */
@SuppressWarnings("all")
public class AttrValMap {

    public static final String PLUGIN_EXTENSION_IMPL = "impl";
    public static final String PLUGIN_EXTENSION_VALS = "vals";
    /**
     * 「附加载荷」的线格式键名：与 {@link #PLUGIN_EXTENSION_VALS} 同级、<b>只下发不回传</b>。
     * 载荷内容由 {@link DescribableJSON.AppendPayloadAttribute#createPayloadProps()} 提供。
     */
    public static final String PLUGIN_APPEND_VALS = "appendVals";

    private static final ThreadLocal<Descriptor> currentRootPluginValidator = new ThreadLocal<>();

    public static void setCurrentRootPluginValidator(Descriptor descriptor) {
        currentRootPluginValidator.set(Objects.requireNonNull(descriptor, "descriptor can not be null"));
    }

    public static Descriptor getCurrentRootPluginValidator() {
        return Objects.requireNonNull(currentRootPluginValidator.get(), "currentRootPluginValidator must be present");
    }

    public static void removeCurrentRootPluginValidator() {
        currentRootPluginValidator.remove();
    }

    private final AttrVals attrValMap;

    public final Descriptor descriptor;

    //private IControlMsgHandler msgHandler;
    private final Optional<SubFormFilter> subFormFilter;
    private final PropValRewrite propValRewrite;
    private final Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess;

    public static List<AttrValMap> describableAttrValMapList(JSONArray itemsArray,
                                                             Optional<SubFormFilter> subFormFilter) {
        return describableAttrValMapList(itemsArray, subFormFilter, PropValRewrite.dftRewrite());
    }

    public static List<AttrValMap> describableAttrValMapList(JSONArray itemsArray,
                                                             Optional<SubFormFilter> subFormFilter,
                                                             PropValRewrite propValRewrite) {
        List<AttrValMap> describableAttrValMapList = Lists.newArrayList();
        AttrValMap describableAttrValMap = null;
        JSONObject itemObj = null;
        for (int i = 0; i < itemsArray.size(); i++) {
            itemObj = itemsArray.getJSONObject(i);
            describableAttrValMap = parseDescribableMap(subFormFilter, itemObj, propValRewrite, Function.identity());
            describableAttrValMapList.add(describableAttrValMap);
        }
        return describableAttrValMapList;
    }

    public static AttrValMap parseDescribableMap(Optional<SubFormFilter> subFormFilter,
                                                 com.alibaba.fastjson.JSONObject jsonObject) {
        return parseDescribableMap(subFormFilter, jsonObject, ((propType, val) -> val), Function.identity());
    }

    public static AttrValMap parseDescribableMap(Optional<SubFormFilter> subFormFilter,
                                                 com.alibaba.fastjson.JSONObject jsonObject,
                                                 Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess) {
        return parseDescribableMap(subFormFilter, jsonObject, ((propType, val) -> val), propertyTypesProcess);
    }


    /**
     *
     * @param subFormFilter
     * @param jsonObject     确认需要 <Code>FlatJsonToTisConverter.#convert()转化过</Code>
     * @param propValRewrite
     * @return
     */
    public static AttrValMap parseDescribableMap(Optional<SubFormFilter> subFormFilter,
                                                 com.alibaba.fastjson.JSONObject jsonObject,
                                                 PropValRewrite propValRewrite, Function<PluginFormProperties,
                    PluginFormProperties> propertyTypesProcess) {
        String impl = Objects.requireNonNull(jsonObject, "jsonObject can not be null").getString(PLUGIN_EXTENSION_IMPL);
        Descriptor descriptor = TIS.get().getDescriptor(impl);
        if (descriptor == null) {
            throw new IllegalStateException("impl:" + impl + " can not find relevant ");
        }
        return parseDescribableMap(subFormFilter, jsonObject, descriptor, propValRewrite, propertyTypesProcess);
    }

    /**
     * 用调用方显式提供的 Descriptor 解析表单内容，跳过按 impl 去全局扩展表反查。
     * <p>
     * 适用于运行时动态生成、不在 Sezpoz 索引里的 descriptor（例如 Ontology Action 的
     * 扁平运行时表单 {@code ActionFormPreview}）。
     */
    public static AttrValMap parseDescribableMap(Optional<SubFormFilter> subFormFilter,
                                                 com.alibaba.fastjson.JSONObject jsonObject,
                                                 Descriptor descriptor,
                                                 PropValRewrite propValRewrite
            , Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess) {
        Objects.requireNonNull(jsonObject, "jsonObject can not be null");
        Objects.requireNonNull(descriptor, "descriptor can not be null");
        Object vals = jsonObject.get(PLUGIN_EXTENSION_VALS);
        AttrVals attrValMap = AttrVals.parseAttrValMap(vals);
        return new AttrValMap(attrValMap, subFormFilter, descriptor, propValRewrite,
                Objects.requireNonNull(propertyTypesProcess, "propertyTypesProcess can not be null"));
    }

    private AttrValMap(AttrVals attrValMap, Optional<SubFormFilter> subFormFilter, Descriptor descriptor,
                       PropValRewrite propValRewrite,
                       Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess) {
        this.attrValMap = attrValMap;
        this.descriptor = descriptor;
        //  this.msgHandler = msgHandler;
        this.subFormFilter = subFormFilter;
        this.propValRewrite = propValRewrite;
        this.propertyTypesProcess = propertyTypesProcess;
    }

    public boolean strictValidate(PartialSettedPluginContext msgHandler, Context ctx) {
        FormVaildateType verify = FormVaildateType.create(true);
        FormVaildateType validate = FormVaildateType.create(false);
        boolean validateFaild = false;
        try {
            if (!this.validate(msgHandler, ctx, verify, Optional.empty()).isValid() //
                    || !this.validate(msgHandler, ctx, validate, Optional.empty()).isValid()) {
                // error
                validateFaild = true;
            }
        } catch (Exception e) {
            validateFaild = true;
            TisException expt = null;
            if ((expt = ExceptionUtils.throwableOfType(e, TisException.class)) != null) {
                msgHandler.addErrorMessage(ctx, expt.getMessage());
            } else {
                throw new RuntimeException(e);
            }
        }
        return validateFaild;
    }

    /**
     * 取得主键键值
     *
     * @return
     */
    public final String getPrimaryFieldVal() {
        return String.valueOf(getPKVal());
    }

    public final boolean isPrimaryFieldEmpty() {

        Object val = getPKVal();
        return val == null || StringUtils.isEmpty(String.valueOf(val));
    }

    /**
     * 包含主键属性
     *
     * @return
     */
    public boolean containPKField() {
        return getIdField() != null;
    }

    private Object getPKVal() {

        PropertyType idField = getIdField();
        if (idField == null) {
            return null;
        }

        return this.getAttrVals().getPrimaryVal(idField.propertyName());
    }

    private PropertyType getIdField() {
        return
                Objects.requireNonNull(this.descriptor, "descriptor can not be null")
                        .getIdentityField(false);
    }

    /**
     * 用于在前端页面上渲染plugin实例的json
     *
     * @return
     */
    public JSONObject getPostJsonBody() {
        JSONObject body = new JSONObject();
        DescriptorsJSON.setDescInfo(this.descriptor, false, body);

        JSONObject vals = new JSONObject();
        this.attrValMap.vistAttrValMap((field, val) -> {
            convertFieldVal(vals, field, val);
        });
        body.put(PLUGIN_EXTENSION_VALS, vals);
        return body;
    }

    private void convertFieldVal(JSONObject vals, String field, JSON val) {
        if (val instanceof JSONObject) {
            JSONObject propVal = (JSONObject) val;
            if (propVal.containsKey(KEY_DESC_VAL)) {
                // 说明是describle类型的
                JSONObject pluginBody = propVal.getJSONObject(KEY_DESC_VAL);
                JSONObject pluginVals = new JSONObject();
                //"field:" + field + ",prop:" + PLUGIN_EXTENSION_VALS + " relevant val can not be null"
                JSONObject rawVals = (pluginBody.getJSONObject(PLUGIN_EXTENSION_VALS));
                if (rawVals != null) {
                    for (Map.Entry<String, Object> entry : rawVals.entrySet()) {
                        convertFieldVal(pluginVals, entry.getKey(), (JSON) entry.getValue());
                    }
                }
                pluginBody.put(PLUGIN_EXTENSION_VALS, pluginVals);
                vals.put(field, pluginBody);
            } else {
                vals.put(field, propVal.get(KEY_primaryVal));
            }
        } else {
            throw new IllegalStateException("illegal val type:" + val.getClass().getName());
        }
    }


    public Descriptor.PluginValidateResult validate(IControlMsgHandler msgHandler, Context context,
                                                    FormVaildateType verify, Optional<PostFormVals> parentFormVals) {
        return this.validate(msgHandler, context, Optional.empty(), verify, parentFormVals);
    }

    /**
     * 校验表单输入内容
     *
     * @param context
     * @param verify  是否进行业务逻辑校验
     * @return true：校验没有错误 false：校验有错误
     */
    public Descriptor.PluginValidateResult validate(IControlMsgHandler msgHandler, Context context,
                                                    Optional<PluginFormProperties> propertyTypes,
                                                    FormVaildateType verify, Optional<PostFormVals> parentFormVals) {
        return this.descriptor.verify(msgHandler, context, verify, attrValMap, propertyTypes, subFormFilter,
                this.propValRewrite, parentFormVals, propertyTypesProcess);
    }

    public Descriptor.PluginValidateResult validateWithScope(IControlMsgHandler msgHandler, Context context,
                                                             int pluginIndex, int itemIndex, FormVaildateType verify) {
        return validateWithScope(msgHandler, context, Optional.empty(), pluginIndex, itemIndex, verify);
    }

    /**
     * 带作用域的校验：设置当前 root plugin validator 以及本 item 在整体表单中的位置，
     * 使单条校验与批量表单提交的校验循环({@link com.qlangtech.tis.util.PluginItems#validate})
     * 保持一致的语义（错误信息能定位到具体 item）。
     * <p>
     * 调用结束后必然清理 ThreadLocal，不会把作用域泄漏给后续校验。
     *
     * @param pluginIndex 当前 plugin 在整体表单中的位置
     * @param itemIndex   当前 item 在 plugin 内的位置
     */
    public Descriptor.PluginValidateResult validateWithScope(IControlMsgHandler msgHandler, Context context,
                                                             Optional<PluginFormProperties> propertyTypes,
                                                             int pluginIndex, int itemIndex, FormVaildateType verify) {
        try {
            setCurrentRootPluginValidator(this.descriptor);
            Descriptor.PluginValidateResult.setValidateItemPos(context, pluginIndex, itemIndex);
            //
            Descriptor.PluginValidateResult validateResult =
                    this.validate(msgHandler, context, propertyTypes, verify, Optional.empty());
            if (validateResult.isValid()) {
                validateResult.setDescriptor(this.descriptor);
            }
            return validateResult;
        } finally {
            removeCurrentRootPluginValidator();
        }
    }

    public Descriptor.ParseDescribable createDescribable(IControlMsgHandler pluginContext, Context context) {
        return this.createDescribable(pluginContext, context, Optional.empty());
    }

    /**
     * 创建插件实例对象
     *
     * @return
     */
    public Descriptor.ParseDescribable createDescribable(IControlMsgHandler pluginContext, Context context,
                                                         Optional<PluginFormProperties> formProperties) {
        return this.descriptor.parseDescribable(pluginContext, context, this.attrValMap, (formProperties),
                this.subFormFilter, this.propValRewrite, Function.identity());
    }

    public int size() {
        return this.attrValMap.size();
    }

    public AttrVals getAttrVals() {
        return this.attrValMap;
    }

    /**
     * 在本封装属性值与既存插件实例之间做「等价复用」判定（自 {@code BasicStepExecutor#findExistPlugin} 迁入）。
     *
     * <p>判定为“相等”须同时满足以下两个条件：
     * <ol>
     *   <li><b>实现类型一致</b>：既存实例的 Java 类全限定名必须与本次提交实例的
     *       {@code descriptor.clazz} 完全相同（严格 {@link StringUtils#equals} 比对，
     *       不考虑继承关系，即子类实例不会被误判为父类配置的等价物）；</li>
     *   <li><b>属性内容一致</b>：通过 {@link AttrVals#isPluginEqual(Describable)} 逐字段比对——
     *       遍历 descriptor 上所有可用的表单属性（跳过 identity 主键字段），
     *       普通字段按字符串值比对；嵌套 Describable 字段则递归下钻继续比对，
     *       任一字段不等即整体判不等。比对明细可通过 {@link PluginEqualResult#printUnEqualStack()} 输出。</li>
     * </ol>
     *
     * <p>注意：identity 主键字段不参与相等性判定，也就是说即使新提交实例的名称与既存实例不同，
     * 只要类型与其余属性值完全一致，仍会被判定为可复用。
     *
     * @param candidatePlugin 待创建插件对应的候选描述（含扩展点类型、hetero 枚举、目标插件描述等元信息）
     * @param existOpts       当前系统中已存在的同扩展点实例的标识列表（如既存的所有数据源实例名），
     *                        作为比对遍历的候选集
     * @param <OPTION>        既存实例标识元素的类型，须实现 {@link IdentityName}
     * @return 比对命中的既存实例（供调用方取其 identityValue 复用）；没有任何既存实例与提交内容一致时返回
     * {@link Optional#empty()}，由调用方走正常的新建持久化流程
     * @throws Exception 加载既存插件实例（{@link IPluginEnum#findPlugin}）过程中可能抛出的异常
     */
    public <OPTION extends IdentityName> Optional<Describable> findExistPlugin(
            PluginExtraProps.CandidatePlugin candidatePlugin, List<OPTION> existOpts) throws Exception {
        // 遍历已经存在的所有实例
        IPluginEnum hetero = candidatePlugin.getHetero();
        for (IdentityName option : existOpts) {
            // 按标识逐个加载已落盘的插件实例，加载失败/不存在时返回 null 则跳过
            Describable plugin = (Describable) hetero.findPlugin(candidatePlugin, option);
            if (plugin == null) {
                continue;
            }
            // plugin 是否和 pluginVals 相等？
            // 第一道闸：实现类必须严格同类（全限定名相同），不同子类实现之间不可互相替代
            if (!StringUtils.equals(plugin.getClass().getName(), this.descriptor.clazz.getName())) {
                continue;
            }
            // 第二道闸：逐字段属性值比对（跳过 identity 字段，嵌套 Describable 递归比对）
            PluginEqualResult equalResult = this.getAttrVals().isPluginEqual(plugin);
            if (equalResult.isEqual()) {
                if (!(plugin instanceof IdentityName)) {
                    throw new IllegalStateException("plugin:" + plugin.getClass().getName()
                            + " must be type of " + IdentityName.class.getSimpleName());
                }
                return Optional.of(plugin);
            }
            // equalResult.printUnEqualStack();
        }

        return Optional.empty();
    }

    /**
     * @author: 百岁（baisui@qlangtech.com）
     * @create: 2022-08-12 21:54
     **/
    public interface IAttrVals {

        public static IAttrVals rootForm(Map<String, JSONObject> sform) {
            return new IAttrVals() {
                @Override
                public Map<String, JSONObject> asRootFormVals() {
                    return sform;
                }

                @Override
                public int size() {
                    return sform.size();
                }
            };
        }

        default Map<String, JSONObject> asRootFormVals() {
            throw new UnsupportedOperationException();
        }

        default Map<String, JSONArray> asSubFormDetails() {
            throw new UnsupportedOperationException();
        }

        int size();
    }
}
