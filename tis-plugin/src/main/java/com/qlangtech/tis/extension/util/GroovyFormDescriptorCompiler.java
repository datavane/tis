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
package com.qlangtech.tis.extension.util;

import com.qlangtech.tis.extension.Descriptor;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.extension.util.PluginExtraProps;

import java.util.Map;
import java.util.Objects;

/**
 * 「groovy 源码 + 字段描述 JSON」→ {@link Descriptor} 实例的框架级编译助手。
 *
 * <p>两个步骤：
 * <ol>
 *   <li>{@link #compile}：编译 groovy 源码并反射取出嵌套的 {@code Desc} descriptor 实例
 *       （生成类不在 Sezpoz 扩展索引里，靠 {@link GroovyShellUtil} 的类缓存装载）；</li>
 *   <li>{@link #injectExtraProps}：把「字段名 → 字段 extra-props（label/help/enum/…）」
 *       的描述 JSON 回灌进 {@link Descriptor#fieldExtraDescs}，从而合并进
 *       {@code PropertyType.extraProp}（{@code buildPropertyTypes} 落地）。</li>
 * </ol>
 *
 * <p>原为 ontology 插件 {@code ActionFormDescriptorBuilder} 的私有实现，因「执行期按 impl
 * 反查动态表单 Descriptor」（{@code IDynamicDescriptorResolver} 消费方）需要同一套还原
 * 逻辑，下沉到核心层共用。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/27
 * @see GroovyShellUtil
 * @see com.qlangtech.tis.extension.IDynamicDescriptorResolver
 */
public class GroovyFormDescriptorCompiler {

    private GroovyFormDescriptorCompiler() {
    }

    /**
     * 编译 groovy 源码并反射取出嵌套的 {@code Desc} descriptor 实例。
     *
     * @param fqcn         生成类的完整类名（源码中的 {@code package} + 类名必须与此一致）
     * @param groovySource groovy 源码
     * @return descriptor 实例
     */
    public static Descriptor<?> compile(String fqcn, String groovySource) {
        // loadMyClass 的首参是源码单元名（与类路径无关），loadClass(pkg, className) 才拼 FQCN
        String pkg = pkgOf(fqcn);
        String simpleName = fqcn.substring(fqcn.lastIndexOf('.') + 1);
        GroovyShellUtil.loadMyClass(simpleName, groovySource);
        Class<?> groovyClass = GroovyShellUtil.loadClass(pkg, simpleName);
        for (Class<?> nested : groovyClass.getDeclaredClasses()) {
            if (Descriptor.class.isAssignableFrom(nested)) {
                try {
                    return (Descriptor<?>) nested.getDeclaredConstructor().newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("can not instantiate nested descriptor:" + nested.getName(), e);
                }
            }
        }
        throw new IllegalStateException("nested descriptor not found in:" + groovyClass.getName());
    }

    /**
     * 把描述 JSON 回灌进 {@code fieldExtraDescs}，从而合并进最终序列化结果。
     *
     * <p>与 {@code PluginExtraProps#parseExtraProps} 的内层循环同构：每个字段的原始
     * JSONObject 原样包成 {@link PluginExtraProps.Props}，所有 key（label/dftVal/help/enum/…）
     * 原样保留 —— 后续在 json 里新增 key 无需改这里。
     * 刻意不走 addFieldDescriptor：它只挑 dftVal/label/disabled/readonly/enum 这几个 key，
     * 会丢弃其余属性。
     */
    public static void injectExtraProps(Descriptor<?> descriptor, String extraPropsJson) {
        Objects.requireNonNull(descriptor, "descriptor can not be null");
        JSONObject root = JSONObject.parseObject(extraPropsJson);
        for (Map.Entry<String, Object> entry : root.entrySet()) {
            descriptor.fieldExtraDescs.put(entry.getKey(),
                    new PluginExtraProps.Props((JSONObject) entry.getValue()));
        }
    }

    /**
     * 从完整类名中截取包名段。
     */
    private static String pkgOf(String className) {
        int lastDot = className.lastIndexOf('.');
        if (lastDot < 0) {
            throw new IllegalArgumentException("className must be qualified:" + className);
        }
        return className.substring(0, lastDot);
    }
}
