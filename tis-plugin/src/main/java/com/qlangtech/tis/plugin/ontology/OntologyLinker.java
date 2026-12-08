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
package com.qlangtech.tis.plugin.ontology;

import com.alibaba.citrus.turbine.Context;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.MultiStepsSupportHost;
import com.qlangtech.tis.extension.OneStepOfMultiSteps;
import com.qlangtech.tis.plugin.IEndTypeGetter;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.qlangtech.tis.plugin.ontology.impl.OntologyPluginMeta;
import com.qlangtech.tis.plugin.ontology.impl.linker.IRelationshipTypeSetter;
import com.qlangtech.tis.plugin.ontology.impl.linker.LinkResources;
import com.qlangtech.tis.plugin.ontology.impl.linker.RelationshipType;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.UploadPluginMeta;
import org.apache.commons.lang3.StringUtils;

import java.util.Collections;
import java.util.Objects;
import java.util.Optional;

import static com.qlangtech.tis.plugin.ontology.OntologyValueType.KEY_START_PERSISTENCE;

/**
 * 本体对象连接器
 * <a href="https://www.palantir.com/docs/foundry/object-link-types/create-link-type/">...</a>
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/4/14
 */
public abstract class OntologyLinker extends Ontology implements IdentityName, MultiStepsSupportHost,
        IPluginStore.ManipuldateProcessor, IPluginStore.BeforePluginSaved {

    public static final String KEY_LINK_TYPES = "link-types";

    protected OneStepOfMultiSteps[] stepsPlugin;
    @FormField(identity = true, ordinal = 0, validate = {Validator.require})
    public String useless;

    /**
     * 创建期固化的 identity，首次落盘时写入（创建路径在 {@link #manipuldateProcess}、
     * 修改路径在 {@link #beforeSavedHook}），此后不再变化。
     *
     * <p>背景：派生名 {@code left_join_right}（{@link LinkResources#getLinkIdentityName()}）
     * 会随 left/right 配置的编辑而漂移，而落盘文件名是创建时固化的 store key——曾导致用户
     * 置换 left/right 后 identity 隐式改名，所有按名加载路径（下拉候选
     * {@code LinkActionType.getLinkTypeOpts}、{@link #load}、Action 的 {@code linkTypeReference}）
     * 都按漂移后的新名字找文件，最终在 {@code BaiscAssistStoreGetter.load} 的
     * {@code requireNonNull(getPlugin())} 处 NPE 断链。
     *
     * <p>存量实例该字段为空：{@link #identityValue()} 回退走派生名，行为与历史版本一致；
     * 首次修改保存时即被固化，之后 left/right 再怎么改 identity 都不漂移。
     */
    private String identityName;

    public static OntologyLinker load(String ontologyName, String linkerIdName) {
        if (StringUtils.isEmpty(ontologyName)) {
            throw new IllegalArgumentException("param ontologyName can not be null");
        }
        if (StringUtils.isEmpty(linkerIdName)) {
            throw new IllegalArgumentException("param linkerIdName can not be null");
        }
        return OntologyEnum.Linker.load(OntologyPluginMeta.create(OntologyEnum.Linker, ontologyName).setPluginIdVal(linkerIdName));
    }


    public JSONObject serializeJSON() {
        JSONObject obj = new JSONObject();
        obj.put("name", this.identityValue());
        obj.put("type", this.getLinkTypeEnd().getVal());
        obj.put(Ontology.KEY_CREATE_TIME, this.getCreate());
        return obj;
    }

    public IEndTypeGetter.EndType getLinkTypeEnd() {
        return getRelationTypeSetterStep().getRelationshipType().getEndType();
    }

    public boolean isConnectMatch(OntologyPluginMeta meta) {

        // OntologyPluginMeta meta = OntologyPluginMeta.createPluginMeta(pluginContext.getContext());
        LinkResources.ObjectLinkerPair links = getLinkResourcesStep().getLinks();
        return links.isConnectMatch(meta);


    }

    public LinkResources getLinkResourcesStep() {
        if (stepsPlugin.length != 2) {
            throw new IllegalStateException("stepsPlugin.length:" + stepsPlugin.length + " length must 2");
        }
        return (LinkResources) stepsPlugin[1];
    }

    /**
     *
     * @return
     */
    public OntologyObjectType getTargetLinkerEnd(OntologyPluginMeta meta) {
        LinkResources.ObjectLinkerPair links = getLinkResourcesStep().getLinks();
        return links.getOtherEnd(meta);
    }

    /**
     * 取得join节点的object_type
     *
     * @param meta
     * @return
     * @see RelationshipType#BackingObjectType  只有这种类型的joiner 才会返回内容
     */
    public abstract Optional<OntologyObjectType> getJoinerObjectType(OntologyPluginMeta meta);


    private IRelationshipTypeSetter getRelationTypeSetterStep() {
        if (stepsPlugin.length != 2) {
            throw new IllegalStateException("stepsPlugin.length:" + stepsPlugin.length + " length must 2");
        }
        return (IRelationshipTypeSetter) stepsPlugin[0];
    }

    @Override
    public String identityValue() {
        // 固化值优先；存量实例（identityName 为空）回退派生名，行为与历史版本一致
        if (StringUtils.isNotBlank(this.identityName)) {
            return this.identityName;
        }
        for (OneStepOfMultiSteps step : getMultiStepsSavedItems()) {
            if (step instanceof LinkResources linkResources) {
                return linkResources.getLinkIdentityName().identityValue();
            }
        }
        throw new IllegalStateException("have not find any LinkResources");
    }

    /**
     * 首次落盘时固化 identity（幂等：已固化则 no-op）。
     *
     * <p>固化值取「本次保存的 store key」而非派生名：创建路径两者相等；修改路径
     * store key 是老文件名——即使本次保存改变了 left/right，也不会把 identity
     * 固化成漂移后的新名，保证 identity 恒与落盘文件名对齐。
     */
    private void freezeIdentityName(String storeKey) {
        if (StringUtils.isBlank(this.identityName) && StringUtils.isNotBlank(storeKey)) {
            this.identityName = storeKey;
        }
    }

    @Override
    protected void beforeSavedHook(IPluginContext pluginContext, Optional<Context> context) {
        if (context == null || !context.isPresent()) {
            // 取不到请求上下文（如单测直调）则不固化，identityValue 继续回退派生名，
            // 下次真实落盘时再固化
            return;
        }
        UploadPluginMeta reqMeta = UploadPluginMeta.createPluginMeta(context.get(), false);
        if (reqMeta == null) {
            return;
        }
        freezeIdentityName(reqMeta.getExtraParam(IdentityName.PLUGIN_IDENTITY_NAME));
    }

    @Override
    public void setSteps(OneStepOfMultiSteps[] stepsPlugin) {
        this.stepsPlugin = Objects.requireNonNull(stepsPlugin, "stepsPlugin can not be null");
    }

    @Override
    public OneStepOfMultiSteps[] getMultiStepsSavedItems() {
        return this.stepsPlugin;
    }


    @Override
    public void manipuldateProcess(IPluginContext pluginContext, UploadPluginMeta pluginMeta,
                                   Optional<Context> context) {
        // 创建路径：此时 identityValue() 即派生名，与下方写入的 store key 同源，先固化——
        // 此后 left/right 再怎么编辑，identity（连同落盘文件名）都不漂移
        freezeIdentityName(this.identityValue());
        // 进行持久化
        IPluginStore<OntologyLinker> valTypeStore =
                OntologyEnum.Linker.getPluginStore(
                        OntologyPluginMeta.createPluginMeta( //
                                pluginMeta.putExtraParams(KEY_START_PERSISTENCE, Boolean.TRUE.toString())
                                        .putExtraParams(IdentityName.PLUGIN_IDENTITY_NAME,
                                                Objects.requireNonNull(this.identityValue(), "id can not be null")))).unsaveCast();

        //        = ONTOLOGY_VALUE_TYPE.getPluginStore(pluginContext,
        //                pluginMeta.putExtraParams(KEY_START_PERSISTENCE,
        //                                Boolean.TRUE.toString())
        //                        .putExtraParams(IdentityName.PLUGIN_IDENTITY_NAME,
        //                                this.getMeta().name));

        valTypeStore.setPlugins(pluginContext, context,
                Collections.singletonList(new Descriptor.ParseDescribable<>(this)));
    }


}
