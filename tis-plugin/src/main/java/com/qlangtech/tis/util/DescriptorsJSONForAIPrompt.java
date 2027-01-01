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

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.qlangtech.tis.aiagent.llm.ITISJsonSchema;
import com.qlangtech.tis.aiagent.llm.TISJsonSchema;
import com.qlangtech.tis.aiagent.plan.DescribableImpl;
import com.qlangtech.tis.extension.AIPromptEnhance;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.MultiStepsSupportHost;
import com.qlangtech.tis.extension.MultiStepsSupportHostDescriptor;
import com.qlangtech.tis.extension.OneStepOfMultiSteps;
import com.qlangtech.tis.extension.SubFormFilter;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.manage.common.Option;
import com.qlangtech.tis.plugin.annotation.ValidateRule;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.qlangtech.tis.trigger.util.JsonUtil;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import static com.qlangtech.tis.aiagent.llm.TISJsonSchema.SCHEMA_VALUE_DEFAULT;
import static com.qlangtech.tis.extension.util.PluginExtraProps.KEY_CREATOR_HETERO;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_IMPL;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_VALS;

/**
 * 生成的json描述信息提供给大模型使用
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2025/9/16
 */
@SuppressWarnings("all")
public class DescriptorsJSONForAIPrompt<T extends Describable<T>> extends DescriptorsJSON<T,
        DescriptorsJSONForAIPrompt.AISchemaAttrVal> {

    public static final String MCP_TOOL_INSTALL_PLUGIN = "install_plugin";

    public static Pair<DescriptorsMeta, DescriptorsJSONForAIPrompt> desc(DescribableImpl pluginImpl) {
        return desc(pluginImpl, false);
    }

    /**
     * lean 模式：过滤 required 且有默认值的属性（LLM 无需决策，执行端取默认值；
     * 且避免 template 之类的大段默认值内容内联进 schema 撑爆产物）。
     *
     * <p>仅适用于"产物只喂 LLM 参考、实例经真实表单/UI 构建"的消费方（如 e2e schema 采集）。
     * <b>MCP/AI 向导等无头构建链路不可开启</b>——LLM structured output 不会主动应用 default，
     * {@link com.qlangtech.tis.extension.Descriptor#newInstance} 对缺失 required 键直接抛异常
     * （无 dftVal 物化兜底），过滤后 LLM 输出缺键会炸构建。
     *
     * @param leanDefaultedRequired true: 生成 schema 时跳过 required 且 dftVal 非空的属性
     */
    public static Pair<DescriptorsMeta, DescriptorsJSONForAIPrompt> desc(DescribableImpl pluginImpl
            , boolean leanDefaultedRequired) {
        DescriptorsJSONForAIPrompt aiPrompt =
                new DescriptorsJSONForAIPrompt(pluginImpl.getImplDesc(), pluginImpl, leanDefaultedRequired);
        return Pair.of(aiPrompt.getDescriptorsJSON(), aiPrompt);
    }

    /**
     * 进行过程中构建的组件依赖
     */
    private Map<Class<? extends Descriptor>, DescribableImpl> descFieldsRegister = Maps.newHashMap();
    private final BiConsumer<TISJsonSchema.Builder, Descriptor> afterPropertiesAdded;
    private final BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> addedPropertyProc;
    private final boolean leanDefaultedRequired;

    public static class AISchemaAttrVal extends AttrVal {
        private final String fieldKey;
        private final PropertyType propertyType;

        public AISchemaAttrVal(String fieldKey, PropertyType propertyType) {
            this.fieldKey = Objects.requireNonNull(fieldKey, "fieldKey can not be null");
            this.propertyType = Objects.requireNonNull(propertyType, "propertyType can not be null");
        }

        @Override
        public String getFieldKey() {
            return this.fieldKey;
        }

        public String getHelp() {

            @SuppressWarnings("unchecked") AIPromptEnhance promptEnhance =
                    (AIPromptEnhance) propertyType.fieldClazz.getAnnotation(AIPromptEnhance.class);
            String helpContent = null;
            if (propertyType.extraProp != null) {
                helpContent = propertyType.extraProp.getHelpContent();
            }
            if (promptEnhance != null) {
                return StringUtils.trimToEmpty(helpContent) + "\n" + promptEnhance.prompt();
            }
            return helpContent;
        }

        @Override
        public void put(String key, Object val) {

        }

        @Override
        public void putDescriptors(DescriptorsJSON des2Json) {
            //  DescriptorsMeta descriptorsJSON = des2Json.getDescriptorsJSON();
        }
    }

    public static class AISchemaDescriptorsMeta extends DescriptorsMeta {

        public final Map<String /* concrete plugin implement class */, Pair<TISJsonSchema, Descriptor>>
                descSchemaRegister = Maps.newHashMap();

        private final BiConsumer<TISJsonSchema.Builder, Descriptor> afterPropertiesAdded;
        /**
         * Boolean true:跳过AddedProperty后续处理
         */
        private final BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> addedPropertyProc;
        /**
         * lean 模式：过滤 required 且有默认值的属性，见
         * {@link DescriptorsJSONForAIPrompt#desc(DescribableImpl, boolean)}
         */
        private final boolean leanDefaultedRequired;

        public AISchemaDescriptorsMeta(boolean rootDesc,
                                       BiConsumer<TISJsonSchema.Builder, Descriptor> afterPropertiesAdded
                , BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> addedPropertyProc
        ) {
            this(rootDesc, afterPropertiesAdded, addedPropertyProc, false);
        }

        public AISchemaDescriptorsMeta(boolean rootDesc,
                                       BiConsumer<TISJsonSchema.Builder, Descriptor> afterPropertiesAdded
                , BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> addedPropertyProc
                , boolean leanDefaultedRequired
        ) {
            super(rootDesc);
            this.afterPropertiesAdded = Objects.requireNonNull(afterPropertiesAdded, "afterPropertiesAdded can not be"
                    + " null");
            this.addedPropertyProc = Objects.requireNonNull(addedPropertyProc, "addedPropertyProc can not be null");
            this.leanDefaultedRequired = leanDefaultedRequired;
        }

        @Override
        public Map<String, ITISJsonSchema> getPluginJsonSchema() {
            //  return super.getPluginJsonSchema();
            return this.descSchemaRegister.entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey,
                            (entry) -> entry.getValue().getKey()));
        }

        /**
         *
         * @param id       插件的实现类className值
         * @param descJson
         * @param desc
         */
        @Override
        public void addDesc(String id, JSONObject descJson, Object desc) {
            super.addDesc(id, descJson, desc);
            Descriptor descriptor = (Descriptor) desc;

            TISJsonSchema.Builder schemaBuilder //
                    = TISJsonSchema.Builder.create(descriptor.getDisplayName(), Optional.empty());
            schemaBuilder.addProperty(PLUGIN_EXTENSION_IMPL, TISJsonSchema.FieldType.String //
                            , "concrete plugin implement class") //
                    .setConst(descriptor.getId());


            if (descriptor instanceof MultiStepsSupportHostDescriptor<?> hostDesc) {
                // final MultiStepsSupportHostDescriptor<?> hostDesc = (MultiStepsSupportHostDescriptor<?>) descriptor;
                schemaBuilder.addObjectProperty(PLUGIN_EXTENSION_VALS, (valsBuilder) -> {
                    buildMultiStepsItemsProperty(valsBuilder, hostDesc);
                });
            } else {
                schemaBuilder.addObjectProperty(PLUGIN_EXTENSION_VALS, (inner) -> {
                    addProps2Builder(descriptor, descJson, inner, Objects.requireNonNull(this.addedPropertyProc,
                            "addedPropertyProc can not be null"), this.leanDefaultedRequired);
                });
            }

            afterPropertiesAdded.accept(schemaBuilder, descriptor);
            this.descSchemaRegister.put(id, Pair.of(schemaBuilder.build(), descriptor));
        }

        /**
         * 为 {@link MultiStepsSupportHost} 类型的宿主插件构造 vals.multiStepsSavedItems 属性。
         * 每个 step 的 BasicDesc 自身就是 {@link Descriptor}，对其单独跑一次 inner
         * {@link DescriptorsJSONForAIPrompt} 拿到 {impl, vals} 形态的 schema，再合成
         * <code>{ type:"array", items:{ oneOf:[stepSchema...] } }</code>，与
         * {@link OneStepOfMultiSteps#parseStepsPlugin} 期望的反序列化格式天然对齐。
         */
        private static void buildMultiStepsItemsProperty(TISJsonSchema.Builder valsBuilder,
                                                         MultiStepsSupportHostDescriptor<?> hostDesc) {
            // List<MultiSteps4OneStepCfg> stepCfgs = Lists.newArrayList();


            List<List<ITISJsonSchema>> stepCfgs = hostDesc.generateMultiStepsSchemaForAIPrompt();
            if (CollectionUtils.isEmpty(stepCfgs)) {
                throw new IllegalStateException("stepCfgs can not be empty");
            }
            if (stepCfgs.size() == 1) {
                // TISJsonSchema oneOfWrapper = buildOneOfArrayItemsSchema(stepCfgs.get(0));
                valsBuilder.addObjectProperty(MultiStepsSupportHost.KEY_MULTI_STEPS_SAVED_ITEMS, (inner) -> {
                    for (List<ITISJsonSchema> steps : stepCfgs) {
                        for (int i = 0; i < steps.size(); i++) {
                            inner.addObjectProperty(OneStepOfMultiSteps.stepsArray[i].name(), steps.get(i));
                        }
                        break;
                    }
                });
            } else if (stepCfgs.size() > 1) {
                /**
                 * <ul>
                 * <li>第一步选择lingker（RelationshipTypeSetter）relationshipType类型（int）会决定</li>
                 * <li>第二步 选择不同步的 插件执行</li>
                 * </ul>
                 */
                List<ITISJsonSchema> oneOfSchemaList = Lists.newArrayList();
                for (List<ITISJsonSchema> steps : stepCfgs) {
                    TISJsonSchema.Builder builder =
                            TISJsonSchema.Builder.create(MultiStepsSupportHost.KEY_MULTI_STEPS_SAVED_ITEMS,
                                    Optional.empty());
                    for (int i = 0; i < steps.size(); i++) {
                        builder.addObjectProperty(OneStepOfMultiSteps.stepsArray[i].name(), steps.get(i));
                    }
                    oneOfSchemaList.add(builder.build());
                }
                valsBuilder.addOneOfProperty(oneOfSchemaList);
            } else {
                throw new IllegalStateException("stepCfgs size is illegal:0");
            }


            // valsBuilder.addOneOfProperty();
        }

        //        private static class MultiSteps4OneStepCfg {
        //            private final OneStepOfMultiSteps.BasicDesc stepDesc;
        //            private final String polymorphismPropertyField;
        //            private final boolean containPolymorphismProperty;
        //
        //            private final List<ITISJsonSchema> _generatePluginSchema;
        //
        //            public MultiSteps4OneStepCfg(OneStepOfMultiSteps.BasicDesc stepDesc) {
        //                this.stepDesc = stepDesc;
        //                if (stepDesc.polymorphismPropertyName().isPresent()) {
        //                    containPolymorphismProperty = true;
        //                    polymorphismPropertyField = stepDesc.polymorphismPropertyName().get();
        //                } else {
        //                    containPolymorphismProperty = false;
        //                    polymorphismPropertyField = null;
        //                }
        //                this._generatePluginSchema = this.generatePluginSchema();
        //            }
        //
        //            public List<ITISJsonSchema> getPluginSchema() {
        //                return this._generatePluginSchema;
        //            }
        //
        //            private List<ITISJsonSchema> generatePluginSchema() {
        //                final List<ITISJsonSchema> schemas = Lists.newArrayList();
        //                if (!containPolymorphismProperty) {
        //                    DescriptorsJSONForAIPrompt<?> inner //
        //                            = new DescriptorsJSONForAIPrompt<>(Collections.singletonList(stepDesc), false);
        //                    DescriptorsMeta innerMeta = inner.getDescriptorsJSON();
        //                    schemas.add(innerMeta.getFirstPluginJsonSchema());
        //                } else {
        //                    PropertyType pp =
        //                            (PropertyType) Objects.requireNonNull(stepDesc.getPropertyType
        //                            (polymorphismPropertyField)
        //                                    , "polymorphismPropertyField:" + polymorphismPropertyField + " relevant "
        //                                            + "propertyType can not be null");
        //
        //                    List<Option> opts = pp.getEnumPropOptions();
        //                    if (CollectionUtils.isEmpty(opts)) {
        //                        throw new IllegalStateException("field:" + polymorphismPropertyField + " relevant
        //                        opts can "
        //                                + "not be empty");
        //                    }
        //                    for (Option opt : opts) {
        //                        DescriptorsJSONForAIPrompt<?> inner //
        //                                = new DescriptorsJSONForAIPrompt<>(Collections.singletonList(stepDesc), false,
        //                                (builder, descriptor) -> {
        //                                },
        //                                (attr, addedProp) -> {
        //
        //                                    if (StringUtils.equals(attr.getFieldKey(), polymorphismPropertyField)) {
        //                                        addedProp.setConst(opt.getValue());
        //                                        // skip
        //                                        return true;
        //                                    }
        //
        //                                    return false;
        //                                });
        //                        DescriptorsMeta innerMeta = inner.getDescriptorsJSON();
        //                        schemas.add(innerMeta.getFirstPluginJsonSchema());
        //                    }
        //                }
        //                return schemas;
        //            }
        //
        //
        //        }

        /**
         * 把 N 个 step schema 折成一个 <code>{oneOf:[...]}</code> 形式的 {@link TISJsonSchema}，
         * 喂给 {@link TISJsonSchema.AddedProperty#setItems(TISJsonSchema)}。
         */
        //        private static TISJsonSchema buildOneOfArrayItemsSchema(List<ITISJsonSchema> stepSchemas) {
        //            JSONObject root = new JSONObject();
        //            JSONObject schema = new JSONObject();
        //            JSONArray oneOf = new JSONArray();
        //            for (ITISJsonSchema s : stepSchemas) {
        //                oneOf.add(s.schema());
        //            }
        //            schema.put(TISJsonSchema.SCHEMA_ONE_OF, oneOf);
        //            root.put(TISJsonSchema.SCHEMA_NAME, "stepItem");
        //            return TISJsonSchema.create(root, schema, Collections.emptyList());
        //        }

        /**
         * @param descJson
         * @param inner
         * @see #createFormPropertyTypes  param is return from descJson
         */
        public static void addProps2Builder(Descriptor descriptor
                , JSONObject descJson, TISJsonSchema.Builder inner
                , BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> skipAddedPropertyProc
        ) {
            addProps2Builder(descriptor, descJson, inner, skipAddedPropertyProc, false);
        }

        /**
         * @param leanDefaultedRequired lean 模式：跳过 required 且 dftVal 非空的属性，
         *                              见 {@link DescriptorsJSONForAIPrompt#desc(DescribableImpl, boolean)}
         */
        public static void addProps2Builder(Descriptor descriptor
                , JSONObject descJson, TISJsonSchema.Builder inner
                , BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> skipAddedPropertyProc
                , boolean leanDefaultedRequired
        ) {
            final JSONArray attrs = Objects.requireNonNull(descJson.getJSONArray(KEY_SCHEMA_FIELDS_ATTRS),
                    KEY_SCHEMA_FIELDS_ATTRS + " relevant attrs can not be null");

            Map<String /*** fieldname*/, PluginExtraProps.FieldRefCreator> propsImplRefs =
                    descriptor.getPropsImplRefs();

            attrs.forEach((attr) -> {
                AISchemaAttrVal attrVal = (AISchemaAttrVal) attr;
                PropertyType pt = attrVal.propertyType;
                if (pt.isDescribable()) {
                    inner.addOneOfProperty(attrVal, pt.getApplicableDescriptors(), true);
                } else {
                    //  FormFieldType fieldType = pt.formField.type();
                    Validator[] validators = pt.formField.validate();
                    TISJsonSchema.FieldType schemaFieldType = pt.schemaFieldType();

                    // dftVal 求值上提（template 之类是懒加载方法引用，避免过滤判断与 setDefault 双重解析）
                    Object dft = pt.dftVal();
                    // lean 模式：required 且有默认值的属性不进 schema——LLM 无需决策，执行端取默认值；
                    // 无头构建链路（未做 dftVal 物化）不可开启，见 desc(pluginImpl,lean) javadoc
                    if (leanDefaultedRequired && pt.isInputRequired() && dft != null) {
                        return;
                    }

                    StringBuilder helpContent = new StringBuilder();
                    if (pt.extraProp != null) {
                        String placeholder =
                                Objects.requireNonNull(pt.extraProp,
                                        "extraProp can not be null,pt:" + pt.propertyName()).getPlaceholder();

                        if (StringUtils.isNotEmpty(pt.extraProp.getHelpContent())) {
                            helpContent.append(pt.extraProp.getHelpContent());
                        }
                        if (StringUtils.isNotEmpty(placeholder)) {
                            helpContent.append(!helpContent.isEmpty() ? "," : StringUtils.EMPTY).append("例子:").append(placeholder);
                        }
                    }

                    AIPromptEnhance promptEnhance = pt.f.getAnnotation(AIPromptEnhance.class);
                    if (promptEnhance != null) {
                        helpContent.append("\n").append(promptEnhance.prompt());
                    }
                    if (dft != null) {
                        // 但 Qwen 的 structured output 功能目前（截至 2026 年）并不会自动读取并应用 default 值。它只保证输出结构符合
                        // schema（字段存在、类型正确、enum/pattern 合规），但不会主动填充默认值。
                        // 所以需要在提示词中说明默认值
                        helpContent.append("\n `").append(SCHEMA_VALUE_DEFAULT).append("`:").append(JsonUtil.toString(dft));
                    } else {
                        PluginExtraProps.FieldRefCreator propRef = propsImplRefs.get(attrVal.getFieldKey());
                        // dft == null
                        if (propRef != null) {
                            List<Option> existOpts = propRef.getValOptions();
                            if (CollectionUtils.isNotEmpty(existOpts)) {
                                helpContent.append("\n属性值的可选项为：" + existOpts.stream().map((opt) -> "'" + opt.getValue() + "'").collect(Collectors.joining(",")))
                                        .append("，需要让用户确认选择一个作为本属性输入值，如果用户需要的属性不在以上可选值之中，");
                            }
                            helpContent.append("\n需要让用户先创建插件实例，以新建实例的主键值作为属性的输入值。实例可选类型如下:");
                            List<PluginExtraProps.CandidatePlugin> candidatePlugins = propRef.getCandidatePlugins();
                            int index = 1;
                            for (PluginExtraProps.CandidatePlugin candidate : candidatePlugins) {
                                Descriptor installedPluginDescriptor = candidate.getInstalledPluginDescriptor();
                                helpContent.append("\n").append(index++).append(". ").append(candidate.getDisplayName()).append(":").append(KEY_CREATOR_HETERO)
                                        .append("=").append(candidate.getHetero().identityValue());
                                if (installedPluginDescriptor == null) {
                                    helpContent.append(" TIS中还没有安装此插件，须先安装，")
                                            .append(KEY_DISPLAY_NAME).append("=").append(candidate.getDisplayName())
                                            .append(",").append(KEY_EXTEND_POINT).append("=")
                                            .append(candidate.getHetero().getExtensionPoint().getName()).append(","
                                                    + "请调用mcp tool:").append(MCP_TOOL_INSTALL_PLUGIN);
                                } else {
                                    helpContent.append(",").append(PLUGIN_EXTENSION_IMPL).append("=").append(installedPluginDescriptor.clazz.getName());
                                }
                            }
                        }
                    }


                    TISJsonSchema.AddedProperty addedProperty =  //
                            inner.addProperty(attrVal.fieldKey, schemaFieldType
                                    , helpContent.toString(), pt.isInputRequired());

                    if (skipAddedPropertyProc.apply(attrVal, addedProperty)) {
                        return;
                    }

                    // advance 字段默认折叠进「高级」分组——AI 生成产物若声明了它，运行期表单
                    // （e2e runner 等不展开高级分组的消费方）找不到可见控件填写。在 schema 描述里
                    // 显式标注，让 LLM 省略该字段走默认值（原型案例：DataXKafkaWriter.clientId
                    // advance=true，声明后 e2e run 在 step5 卡 15s 超时 0/3）。
                    if (attrVal.propertyType.advance()) {
                        addedProperty.addDescription("(高级字段:默认折叠在「高级」分组,勿声明,用平台默认值)");
                    }

                    if (dft != null) {
                        addedProperty.setDefault(dft);
                    }


                    List<Option> enumPropOptions = attrVal.propertyType.getEnumPropOptions(false);
                    if (CollectionUtils.isNotEmpty(enumPropOptions)) {
                        AtomicBoolean allValEqualLabel = new AtomicBoolean(true);
                        addedProperty.setValEnums(enumPropOptions.stream().map((opt) -> {
                            if (!StringUtils.equals(opt.getName(), String.valueOf(opt.getValue()))) {
                                allValEqualLabel.set(false);
                            }
                            return opt.getValue();
                        }).toArray(Object[]::new));

                        if (!allValEqualLabel.get()) {
                            int[] index = new int[1];
                            addedProperty.addDescription("枚举说明：" + enumPropOptions.stream().map((opt) -> {
                                return (++index[0]) + ".\"" + opt.getValue() + "\": " + opt.getName() + ((opt.comment() != null) ?
                                        "," + opt.comment().getContent() : StringUtils.EMPTY) //
                                        + (StringUtils.isNotEmpty(opt.description()) ? "," + opt.description() :
                                        StringUtils.EMPTY);
                            }).collect(Collectors.joining(",")));
                        }
                    }


                    allValidator:
                    for (Validator validator : validators) {
                        for (ValidateRule rule : validator.rules) {
                            if (rule.pattern != null) {
                                // JSON Schema 规范中 pattern 仅对 string 类型生效。非 string 字段
                                // （如 Boolean 属性误挂 Validator.identity，splitPk 即此例）输出 pattern
                                // 会产生自相矛盾的 schema，误导 AI 按字符串语义填充该字段值。
                                if (schemaFieldType == TISJsonSchema.FieldType.String) {
                                    addedProperty.setPattern(rule.pattern);
                                }
                                break allValidator;
                            }
                        }
                    }
                    //  });

                }
            });
        }
    }


    public DescriptorsJSONForAIPrompt(Descriptor<T> descriptor, DescribableImpl pluginImpl) {
        this(descriptor, pluginImpl, false);
    }

    public DescriptorsJSONForAIPrompt(Descriptor<T> descriptor, DescribableImpl pluginImpl
            , boolean leanDefaultedRequired) {
        super(descriptor);
        this.descFieldsRegister.put(descriptor.getClass(), pluginImpl);
        this.afterPropertiesAdded = ((builder, descriptor1) -> {
        });
        this.addedPropertyProc = (attrVal, addedProp) -> false;
        this.leanDefaultedRequired = leanDefaultedRequired;
    }

    public DescriptorsJSONForAIPrompt(Collection<Descriptor<T>> collection, boolean rootDesc) {
        this(collection, rootDesc, (builder, descriptor) -> {
        }, (attrVal, addedProp) -> false);
    }

    public DescriptorsJSONForAIPrompt(Collection<Descriptor<T>> collection, boolean rootDesc,
                                      BiConsumer<TISJsonSchema.Builder, Descriptor> afterPropertiesAdded
            , BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> addedPropertyProc
    ) {
        this(collection, rootDesc, afterPropertiesAdded, addedPropertyProc, false);
    }

    public DescriptorsJSONForAIPrompt(Collection<Descriptor<T>> collection, boolean rootDesc,
                                      BiConsumer<TISJsonSchema.Builder, Descriptor> afterPropertiesAdded
            , BiFunction<AttrVal, TISJsonSchema.AddedProperty, Boolean> addedPropertyProc
            , boolean leanDefaultedRequired
    ) {
        super(collection, rootDesc);
        this.afterPropertiesAdded = afterPropertiesAdded;
        this.addedPropertyProc = addedPropertyProc;
        this.leanDefaultedRequired = leanDefaultedRequired;
    }

    public Map<Class<? extends Descriptor>, DescribableImpl> getFieldDescRegister() {
        return this.descFieldsRegister;
    }

    @Override
    protected JSONObject processExtraProps(PropertyType propertyType, JSONObject extraProps) {
        return extraProps;
    }

    @Override
    protected Pair<JSONObject, Descriptor> //
    createFormPropertyTypes(Optional<SubFormFilter> subFormFilter, Descriptor<?> dd) {
        Pair<JSONObject, Descriptor> pair = createPluginFormPropertyTypes(dd, subFormFilter, true);
        return pair;
    }


    @Override
    protected DescriptorsMeta createDescriptorsMeta() {
        return new AISchemaDescriptorsMeta(this.rootDesc, this.afterPropertiesAdded
                , this.addedPropertyProc, this.leanDefaultedRequired);
    }

    @Override
    protected DescriptorsJSON<T, DescriptorsJSONForAIPrompt.AISchemaAttrVal> createInnerDescrible(List<?
            extends Descriptor> descriptors) {
        return new DescriptorsJSONForAIPrompt(descriptors, false);
    }

    @Override
    protected boolean propertyAccept(PropertyType val) {
        return true;
    }

    @Override
    protected AISchemaAttrVal createAttrVal(String key, PropertyType val) {
        //  attrVal;
        // fieldAnnot = val.getFormField();
        JSONObject attrVal = new JSONObject();
        attrVal.put("key", key);
        if (val.isDescribable()) {
            attrVal.put("describable", true);
        }
        if (val.isIdentity()) {
            // 是否是主键
            attrVal.put("pk", true);
        }

        attrVal.put("type", val.typeIdentity());
        if (val.isInputRequired()) {
            attrVal.put("required", true);
        }
        // return attrVal;
        return new AISchemaAttrVal(key, val);
    }

    @Override
    protected void setContainAdvanceField(JSONObject desJson, boolean containAdvanceField) {
        // 包含高级字段
        //  desJson.put("containAdvance", containAdvanceField);
    }

    @Override
    protected JSONObject getFieldExtraProps(PropertyType val) {
        PluginExtraProps.Props extraProp = val.extraProp;
        if (extraProp != null && extraProp.isAsynHelp()) {
            JSONObject props = new JSONObject(val.getExtraProps());
            props.put(Option.KEY_HELP, Objects.requireNonNull(extraProp.asynHelp(),
                    "asynHelp can " + "not" + " be null").getContentForAI().toString());
            return props;
        }
        return val.getExtraProps();
    }
}
