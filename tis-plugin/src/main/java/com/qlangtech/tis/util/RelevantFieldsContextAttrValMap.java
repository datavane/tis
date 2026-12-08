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
import com.alibaba.fastjson.JSONObject;
import com.google.common.collect.Lists;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.IPropertyType;
import com.qlangtech.tis.extension.PluginFormProperties;
import com.qlangtech.tis.extension.impl.AdapterPluginFormProperties;
import com.qlangtech.tis.extension.impl.AdapterPropertyType;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.plugin.MultiDescribleElementSetSelector;
import com.qlangtech.tis.runtime.module.misc.FormVaildateType;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/18
 */
@SuppressWarnings("all")
public interface RelevantFieldsContextAttrValMap<T extends Describable> {

    /**
     * 为「值变更管道({@link com.qlangtech.tis.extension.ValueChangePipe})级联取值」场景创建校验与实例化上下文。
     * <p>
     * 前端做级联取值时提交上来的是插件完整表单的<b>一个子集</b>（例如在 MULTI_DESCRIBLE_PLUGIN 表格中点击某列，
     * 只会带上与该列相关的若干属性）。若拿整张表单的属性集去校验，会因为「表单中其它尚未填写的必填属性」而误报错误。
     * 因此这里把插件的属性集裁剪成只含<b>与本次级联相关的字段</b>：相关字段由调用方通过
     * <code>relevantFieldKeysCreator</code> 依据 descriptor 自行计算，
     * 典型实现为 <code>descriptor.getValueChangeFromFieldKeys(toFieldKey)</code>，即全部指向 toFieldKey 的 from 字段。
     * <p>
     * <b>契约</b>：<code>relevantFieldKeysCreator</code> 返回的集合被<b>按引用</b>用作属性集的过滤依据
     * （见 {@link AdapterPluginFormProperties#getKVTuples()} 的懒求值实现），本方法<b>不做任何防御性拷贝</b>。
     * 所以调用方可以一直持有该集合，在 {@link RelevantFieldsContextAttrValMap#validate()} 之后、
     * {@link RelevantFieldsContextAttrValMap#createDescribable()} 之前继续往里追加字段——典型场景是级联的
     * 目标字段本身：校验时它还没有值不能参与校验，但创建实例时必须带上它，否则实例上取不到该属性值。
     * <p>
     * <b>注意</b>：若日后把这里改成先拷贝一份返回集合，调用方的上述追加会<b>静默失效</b>（级联实例取不到目标字段值且不报错）。
     *
     * @param paramGetter              用于收集错误信息与回写业务结果
     * @param context                  校验错误信息与业务结果的承载上下文
     * @param postContent              已由调用方从请求体中取出的插件表单内容（嵌套描述符需调用方自行定位到对应层级）
     * @param relevantFieldKeysCreator 依据 descriptor 计算「相关字段」的创建器，descriptor 由本次解析结果的 impl 决定；
     *                                 返回的集合需由调用方持有，以便在 validate() 之后再追加字段
     * @see AttrValMap#parseDescribableMap(Optional, JSONObject)
     */
    static <T extends Describable> RelevantFieldsContextAttrValMap<T> createRelevantFieldsContext(
            IControlMsgHandler paramGetter, Context context, JSONObject postContent,
            RelevantFieldsContextAttrValMap.RelevantFieldKeys relevantFieldKeysCreator) {
        final AttrValMap valMap = AttrValMap.parseDescribableMap(Optional.empty(), postContent);
        // 哪些字段算「相关」交由调用方决定，本方法只负责据此裁剪属性集
        // apply() 会把校验阶段的字段记进 relevantFieldKeys（fieldValRequired=true），返回的只是该阶段的快照；
        // 实例化阶段调用方还会通过 addToFieldNewInstanceRelevantKeys() 往同一个 list 里追加（fieldValRequired=false）。
        // 所以这里必须持有 list 本身而不是 apply() 的返回值，否则阶段二追加的字段会静默失效。
        relevantFieldKeysCreator.apply(valMap.descriptor);
        final List<RelevantFieldKey> relevantFieldKeys = relevantFieldKeysCreator.relevantFieldKeys;
        final Optional<PluginFormProperties> propertyTypes =
                Optional.of(new AdapterPluginFormProperties(valMap.descriptor.getPluginFormPropertyTypes()) {
                    @Override
                    public Set<Map.Entry<String, IPropertyType>> getKVTuples() {
                        // getKVTuples() 是懒求值的（每次调用才委托 target 做一次过滤），
                        // 所以调用方在 validate() 之后往 relevantFieldKeys 里追加的字段，对 createDescribable() 一样可见
                        return super.getKVTuples().stream() //
                                .filter((e) -> relevantFieldKeys.stream()
                                        .anyMatch((key) -> key.fieldKey.equals(e.getKey())))
                                .<Map.Entry<String, IPropertyType>>map((e) -> {
                                    RelevantFieldKey key = relevantFieldKeys.stream()
                                            .filter((k) -> k.fieldKey.equals(e.getKey())).findFirst().orElseThrow();
                                    if (key.fieldValRequired || !e.getValue().isInputRequired()) {
                                        return e;
                                    }
                                    // 实例化阶段追加的字段语义是「有就带上，没有也不报错」，这里把必填校验放宽。
                                    // 不能写 e.setValue(...)：RootFormProperties.getKVTuples() 交出来的是
                                    // 不可变 map 的 entrySet，setValue 会抛 UnsupportedOperationException；
                                    // 包装类也必须继承 PropertyType：Descriptor.isValid / buildPluginInstance
                                    // 都会把它强转成 PropertyType，只实现 IPropertyType 必然 ClassCastException。
                                    return Map.entry(e.getKey()
                                            , new NonRequiredPropertyType((PropertyType) e.getValue()));
                                })
                                .collect(Collectors.toSet());
                    }
                });

        return new RelevantFieldsContextAttrValMap<T>() {
            public Descriptor.PluginValidateResult validate() {
                // 走带作用域的校验，保证错误信息能定位到具体 item
                Descriptor.PluginValidateResult validate = valMap.validateWithScope(paramGetter, context,
                        propertyTypes, 0, 0,
                        FormVaildateType.STRICT);
                return validate;
            }

            public Descriptor.ParseDescribable<T> createDescribable() {
                Descriptor.ParseDescribable<T> describable = valMap.createDescribable(paramGetter, context,
                        propertyTypes);
                return describable;
            }
        };
    }

    /**
     * 校验「相关字段」（以及事后追加的字段）的取值，错误信息能定位到具体 item
     *
     * @see #createRelevantFieldsContext(IControlMsgHandler, Context, JSONObject, RelevantFieldKeys)
     */
    public Descriptor.PluginValidateResult validate();

    /**
     * 创建插件实例，只读取「相关字段」（以及事后追加的字段）
     *
     * @see #createRelevantFieldsContext(IControlMsgHandler, Context, JSONObject, RelevantFieldKeys)
     */
    public Descriptor.ParseDescribable<T> createDescribable();

    public default T createPluginInstance() {
        return createDescribable().getInstance();
    }


    /**
     * 「实例化阶段追加、有就带上、缺了不报错」的宽松属性包装：{@link #isInputRequired()} 恒 false。
     *
     * <p>嵌套 Describable 子表单在解析时会经 {@link #getDescribablePropertyTypesProcess()}
     * （消费点 {@code Descriptor#isValid} / {@code Descriptor#buildPluginInstance}）整集套用本类，
     * 因此放宽语义递归到任意嵌套深度——嵌套表单里的必填属性同样不参与校验。
     *
     * <p>包装类必须继承 {@link PropertyType} 而不是只实现 IPropertyType：
     * isValid / buildPluginInstance 遍历属性集时会做 {@code (PropertyType) entry.getValue()} 强转；
     * entry 也不能原地 setValue（底层可能是不可变 entrySet），所以用 {@code Map.entry} 重新组装。
     *
     * @see AdapterPropertyType
     */
    class NonRequiredPropertyType extends AdapterPropertyType {

        NonRequiredPropertyType(PropertyType target) {
            super(target);
        }

        @Override
        public boolean isInputRequired() {
            return false;
        }

        @Override
        public Function<PluginFormProperties, PluginFormProperties> getDescribablePropertyTypesProcess() {
            return (formProps) -> new AdapterPluginFormProperties(formProps) {
                @Override
                public Set<Map.Entry<String, IPropertyType>> getKVTuples() {
                    return super.getKVTuples().stream() //
                            .<Map.Entry<String, IPropertyType>>map((e) -> Map.entry(e.getKey(),
                                    new NonRequiredPropertyType((PropertyType) e.getValue())))
                            .collect(Collectors.toSet());
                }
            };
        }
    }


    public static class RelevantFieldKey {
        private final String fieldKey;
        private final boolean fieldValRequired;

        public RelevantFieldKey(String fieldKey, boolean fieldValRequired) {
            this.fieldKey = fieldKey;
            this.fieldValRequired = fieldValRequired;
        }

        public String getFieldKey() {
            return fieldKey;
        }

        /**
         * true：校验阶段收集的字段（值必须存在）；false：实例化阶段追加的字段（有就带上，没有也不报错）。
         */
        public boolean isFieldValRequired() {
            return fieldValRequired;
        }

        @Override
        public String toString() {
            return fieldKey + (fieldValRequired ? "(required)" : "(optional)");
        }
    }

    /**
     * 相关字段键管理器，用于在可枚举集合模式下构建字段白名单。
     *
     * <p>当用户点击"添加"按钮打开 {@link MultiDescribleElementSetSelector} 时，
     * 需要先对宿主表单进行部分校验（而非全量校验），只校验那些与候选集合生成逻辑相关的字段。
     * 本类负责收集这些"相关字段"的键名，供 {@link RelevantFieldsContextAttrValMap} 使用。
     *
     * <h3>两阶段字段收集</h3>
     * <ol>
     *   <li><b>校验阶段</b>（{@code apply()}）：收集与目标字段有级联关系的字段
     *       → 通过 {@link #toFieldValiateRelevantKeysCreator} 实现，默认调用
     *       {@code descriptor.getValueChangeFromFieldKeys(toPropertyKey)} 获取级联主字段
     *   <li><b>实例化阶段</b>（{@code addToFieldNewInstanceRelevantKeys()}）：追加目标字段本身
     *       → 通过 {@link #toFieldNewInstanceRelevantKeysCreator} 实现，默认返回 {@code [toPropertyKey]}
     * </ol>
     *
     * <h3>为什么分两阶段？</h3>
     * <pre>
     * 假设宿主表单有字段 A、B、C，其中 B 依赖 A（A 改变时 B 的候选项会刷新），目标字段是 C：
     *   1. 校验时：需要校验 A、B（影响候选集合的生成）
     *   2. 实例化时：需要读取 A、B、C（C 用作 getEnumableCandidateSet 的参数）
     * 分两次调用是因为校验在前、实例化在后，且校验失败则不继续。
     * </pre>
     *
     * <h3>使用示例</h3>
     * <pre>{@code
     * // 在 httpProcess 中：
     * RelevantFieldKeys relevantFieldKeysCreator = createRelevantFieldKeysCreator("parameters");
     * RelevantFieldsContextAttrValMap<?> relevantFieldsContext =
     *     RelevantFieldsContextAttrValMap.createRelevantFieldsContext(paramGetter, context, postContent, relevantFieldKeysCreator);
     * // 此时 relevantFieldKeys 可能包含: ["actionType"]（级联主字段）
     *
     * if (!relevantFieldsContext.validate().isValid()) {
     *     return;  // 只校验相关字段，不涉及无关的必填项
     * }
     *
     * relevantFieldKeysCreator.addToFieldNewInstanceRelevantKeys();
     * // 此时 relevantFieldKeys 变成: ["actionType", "parameters"]
     *
     * ParseDescribable<?> describable = relevantFieldsContext.createDescribable();
     * // 实例化时会读取 actionType 和 parameters 的值
     * }</pre>
     *
     * @see RelevantFieldsContextAttrValMap
     * @see #httpProcess
     */
    class RelevantFieldKeys implements Function<Descriptor, List<String>> {
        /**
         * 累积的相关字段键列表，会被 {@link RelevantFieldsContextAttrValMap#createRelevantFieldsContext} 作为白名单使用。
         */
        public final List<RelevantFieldKey> relevantFieldKeys = Lists.newArrayList();// public：白名单是跨工程契约（ObjectTableWidget/ObjectListWidget 的回归测试要逐键断言），// 且 javadoc 本就要求调用方「持有 list 本身」—— 收回可见性只会把契约变成黑盒。
        /**
         * 目标字段的 key（即 {@code MULTI_DESCRIBLE_PLUGIN} 字段在宿主类中的属性名）。
         */
        final String toPropertyKey;

        public RelevantFieldKeys(String toPropertyKey) {
            this.toPropertyKey = toPropertyKey;
        }

        /**
         * 第一阶段：收集校验阶段需要的字段（级联主字段等）。
         *
         * @param descriptor 宿主插件的 Descriptor
         * @return 收集到的字段键列表
         */
        @Override
        public final List<String> apply(Descriptor descriptor) {
            List<String> fieldValiateRelevantKeys = toFieldValiateRelevantKeysCreator(descriptor);
            relevantFieldKeys.addAll(fieldValiateRelevantKeys.stream().map((fieldKey) -> new RelevantFieldKey(fieldKey, true)).toList());
            return fieldValiateRelevantKeys;
        }

        /**
         * 子类可覆盖以定制校验阶段的字段白名单。
         * 默认实现：查询与 {@code toPropertyKey} 有级联关系的主字段。
         *
         * @param descriptor 宿主插件的 Descriptor
         * @return 需要在校验阶段读取的字段键列表
         */
        protected List<String> toFieldValiateRelevantKeysCreator(
                Descriptor descriptor) {
            return descriptor.getValueChangeFromFieldKeys(toPropertyKey);
        }

        /**
         * 第二阶段：追加实例化阶段需要的字段（通常是目标字段本身）。
         * 必须在 {@code validate()} 成功后、{@code createDescribable()} 之前调用。
         */
        public final RelevantFieldKeys addToFieldNewInstanceRelevantKeys() {
            this.relevantFieldKeys.addAll(toFieldNewInstanceRelevantKeysCreator().stream().map((fieldKey) -> {
                // 第二阶段使用的加入的key ，是用于创建plugin，用于显示已经选的items，不要求必须输入，有就创建，没有也没有关系
                return new RelevantFieldKey(fieldKey, false);
            }).toList());
            return this;
        }

        /**
         * 子类可覆盖以定制实例化阶段追加的字段。
         * 默认实现：返回目标字段本身。
         *
         * @return 需要在实例化阶段追加的字段键列表
         */
        protected List<String> toFieldNewInstanceRelevantKeysCreator() {
            return Lists.newArrayList(this.toPropertyKey);
        }
    }
}
