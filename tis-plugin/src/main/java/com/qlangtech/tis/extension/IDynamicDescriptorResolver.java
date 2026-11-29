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

/**
 * 供不在 Sezpoz 扩展索引中的动态生成插件类（如 Groovy 编译的运行时表单
 * {@code ActionFormDescriptorBuilder} 产物）反查 {@link Descriptor} 的扩展点。
 *
 * <p>{@link TIS#getDescriptor(String)} 按扩展索引遍历，动态类永远查不到；查不到时
 * （候选为 null 前）会逐个询问本扩展点的实现，实现方按 impl 特征自行判断是否接管：
 * 接管则返回还原出的 Descriptor，不接管返回 null（TIS 继续原有 requireNonNull 报错路径）。
 *
 * <p>实现方注意：{@code resolve} 内不得再调用 {@link TIS#getDescriptor(String)}（自递归）。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/27
 * @see TIS#getDescriptor(String)
 */
public interface IDynamicDescriptorResolver {

    /**
     * 按 impl（{@link Descriptor#getId()} 即 FQCN）反查动态生成的插件 Descriptor。
     *
     * @param impl 插件实现类全限定名
     * @return 接管则返回还原出的 Descriptor；不归本 resolver 管或还原失败返回 null
     */
    Descriptor resolve(String impl);
}
