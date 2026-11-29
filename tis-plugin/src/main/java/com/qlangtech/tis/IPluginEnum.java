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

package com.qlangtech.tis;

import com.google.common.collect.Maps;
import com.qlangtech.tis.datax.DataXName;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.manage.common.Option;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.PluginStore;
import com.qlangtech.tis.util.AttrValMap;
import com.qlangtech.tis.util.HeteroEnum;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.Selectable;
import com.qlangtech.tis.util.UploadPluginMeta;
import org.apache.commons.lang3.tuple.Pair;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2021-09-29 14:59
 * @see com.qlangtech.tis.util.HeteroEnum impl
 **/
public interface IPluginEnum<T extends Describable<T>> extends IdentityName {
    static final Map<HeteroEnum, Function<Descriptor, List<Option>>> existItemsGetter = Maps.newHashMap();

    static void registeExistItemsGettor(HeteroEnum hetero, Function<Descriptor, List<Option>> itemsGetter) {
        existItemsGetter.put(hetero, itemsGetter);
    }

    public Class<T> getExtensionPoint();

    public String getIdentity();

    @Override
    default String identityValue() {
        return getIdentity();
    }

    public String getCaption();

    public Selectable getSelectable();

    public <T> List<T> getPlugins(IPluginContext pluginContext, UploadPluginMeta pluginMeta);


    default <T> T findPlugin(PluginExtraProps.CandidatePlugin candidatePlugin, IdentityName identity) {
        throw new UnsupportedOperationException("hetero:"
                + this.getExtensionPoint().getSimpleName()
                + "is not support for findPlugin with param id:" + identity.identityValue());
    }

    /**
     * 保存期钩子：仅由 {@code PluginItems.getStore()} 在保存插件实例时调用，
     * 用于决定"落盘到哪个 store"。
     *
     * <p>与 {@link #getPluginStore(IPluginContext, UploadPluginMeta)} 的区别：
     * <ul>
     *     <li>本方法独有输入 {@code dlist} —— 本次提交的待保存实例列表。只有保存请求
     *     才带实例，实例里的 {@link IdentityName#identityValue()} 即落盘寻址所需的
     *     pluginId，读请求里没有它，因此需要本钩子先把 id 补进 pluginMeta
     *     （如 {@code OntologyPluginMeta.setPluginIdVal()}）再委托
     *     {@link #getPluginStore(IPluginContext, UploadPluginMeta)} 解析 store。</li>
     *     <li>返回 {@code Optional.empty()} 表示不接管，由调用方走默认分支
     *     （如 APP_SOURCE / DATASOURCE 的特判逻辑）。</li>
     * </ul>
     *
     * @return 保存目标 store；empty 则回落到调用方的默认寻址逻辑
     */
    public default Optional<IPluginStore<T>> pluginStore( //
            IPluginContext pluginContext, UploadPluginMeta pluginMeta, List<Descriptor.ParseDescribable<?>> dlist) {
        return Optional.empty();
    }

    /**
     * 通用 store 解析器：读侧（加载、列表、findPlugin）与写侧兜底都经由本方法定位 store。
     *
     * <p>与 {@link #pluginStore(IPluginContext, UploadPluginMeta, List)} 的区别：
     * <ul>
     *     <li>本方法只接触 {@code pluginMeta}，不接触实例列表 —— 读路径没有实例可看；
     *     "从提交实例中提取 identity 并补进 meta" 这类保存期工作不属于这里。</li>
     *     <li>本方法是抽象方法必须实现；{@code pluginStore} 是可选钩子，缺省 empty。
     *     保存钩子最终也应委托本方法收口 store 的实际定位。</li>
     * </ul>
     *
     * @return 按 pluginMeta（及可选 extraParam，如 workshop 模块名）定位到的 store，不可为 null
     */
    public IPluginStore getPluginStore(IPluginContext pluginContext, UploadPluginMeta pluginMeta);

    public <T extends Describable<T>> List<Descriptor<T>> descriptors(UploadPluginMeta.TargetDesc targetDesc,
                                                                      List<T> items, boolean justGetItemRelevant);

    public <T extends Describable<T>> List<Descriptor<T>> descriptors();

    public boolean isIdentityUnique();

    public boolean isAppNameAware();

    /**
     * 例如DataSource实例，需要找已经存在的实例列表
     *
     * @param pluginDesc
     * @return
     */
    default List<Option> getExistItems(Descriptor<T> pluginDesc) {
        return Objects.requireNonNull(existItemsGetter.get(this),
                this.getIdentity() + "(" + this.getExtensionPoint().getSimpleName() + ")" + " relevant "
                        + "existItemsGetter can not be null,please invoke registeExistItemsGettor").apply(pluginDesc);
    }

    /**
     * 创建记录的token
     *
     * @param hostPluginId
     * @param valMap
     * @return
     */
    default Pair<DataXName, UploadPluginMeta> createPKToken(Optional<String> hostPluginId, AttrValMap valMap) {
        // IdentityName.create(valMap.getPrimaryFieldVal())
        throw new UnsupportedOperationException(this.getIdentity() + "," + this.getExtensionPoint().getName());
    }
}
