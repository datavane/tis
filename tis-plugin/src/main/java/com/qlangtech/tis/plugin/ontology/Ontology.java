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
import com.alibaba.fastjson.annotation.JSONField;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.DescriptorUseableShortComment;
import com.qlangtech.tis.extension.MultiStepsSupportHost;
import com.qlangtech.tis.extension.OneStepOfMultiSteps;
import com.qlangtech.tis.extension.TISExtension;
import com.qlangtech.tis.extension.impl.XmlFile;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.plugin.IEndTypeGetter;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.ds.DBIdentity;
import com.qlangtech.tis.plugin.datax.transformer.PluginLiteria;
import com.qlangtech.tis.plugin.ontology.impl.OntologyPluginMeta;
import com.qlangtech.tis.plugin.ontology.impl.storegetter.BaiscAssistStoreGetter;
import com.qlangtech.tis.plugin.ontology.impl.storegetter.IAssistStoreGetter;
import com.qlangtech.tis.util.HeteroEnum;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.Selectable;
import com.qlangtech.tis.util.UploadPluginMeta;
import org.apache.commons.io.FileUtils;
import static com.qlangtech.tis.plugin.ontology.OntologyDomain.NAME_ONTOLOGY_DOMAIN;
import org.apache.commons.lang.StringUtils;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * TIS 本体
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/4/25
 */
@SuppressWarnings("all")
public abstract class Ontology implements Describable<Ontology>, IdentityName, IPluginStore.BeforePluginSaved,
        PluginLiteria {
    public static final String KEY_ONTOLOGY = "ontology-type";
    public static final String KEY_CREATE_TIME = "createTime";
    public static final String KEY_DESCRIPTION = "description";
    public static final String KEY_TYPE = "type";
    public static final String KEY_ONTOLOGY_WORKSHOP_VARIABLE = "workshop_variable";

    /**
     * 创建或者修改时间
     */
    private long create;
    @TISExtension
    public static final HeteroEnum<Ontology> ONTOLOGY = new HeteroEnum<>(//
            Ontology.class, //
            "ontology", // },
            "本体", Selectable.Single, false) {
        @SuppressWarnings("all")
        @Override
        public IPluginStore<Ontology> getPluginStore(IPluginContext pluginContext,
                                                     UploadPluginMeta meta) {
            OntologyPluginMeta pluginMeta = OntologyPluginMeta.createPluginMeta(meta);
            OntologyEnum ontologyEnum = pluginMeta.getOntologyType();
            return ontologyEnum.getPluginStore(pluginMeta);
        }
    };

    public OntologyEnum ontologyType() {
        return ((BasicDesc) this.getDescriptor()).getOntologyType();
    }

    public IEndTypeGetter.EndType getEndType() {
        return this.ontologyType().endType;
    }

    /**
     * 删除一个ontology object type
     *
     * @param domain
     * @param objTypeName
     */
    public static void delete(OntologyEnum ontologyEnum, String domain, IdentityName objTypeName) {


        File storeFile = new File(
                ontologyEnum.getAssistRootDir(domain),
                objTypeName.identityValue() + XmlFile.KEY_XML_DOT_EXTENSION);
        try {
            FileUtils.forceDelete(storeFile);
        } catch (IOException e) {
            throw new RuntimeException("delete objectType file:" + storeFile.getAbsolutePath(), e);
        }
    }

    public static List<OntologyLinker> loadAllLinkers(String ontologyName) {
        if (org.apache.commons.lang3.StringUtils.isEmpty(ontologyName)) {
            throw new IllegalArgumentException("param ontologyName can not be null");
        }
        return OntologyEnum.Linker.loadAll(OntologyPluginMeta.create(OntologyEnum.Linker, ontologyName));
    }

    public static List<OntologyGlossary> loadAllGlossary(String ontologyName) {

        return OntologyEnum.Glossary.loadAll(OntologyPluginMeta.create(Ontology.OntologyEnum.Glossary, ontologyName));
    }

    public static List<OntologySharedProperty> loadAllSharedProperties(String ontologyDomainName) {
        return loadAllSharedProperties(OntologyPluginMeta.create(OntologyEnum.SharedProperty, ontologyDomainName));
    }

    /**
     * 加载某一个本体域中的Object Type
     *
     * @param meta
     * @return
     */
    public static List<OntologySharedProperty> loadAllSharedProperties(OntologyPluginMeta meta) {
        return OntologyEnum.SharedProperty.loadAll(meta);
        // throw new NotImplementedException();
        // return Collections.emptyList();
    }

    public static OntologyObjectType loadObjectTypeDetail(String ontologyName, String objType) {
        return OntologyEnum.ObjectType.load(OntologyPluginMeta.create(OntologyEnum.ObjectType, ontologyName).setPluginIdVal(objType));
    }

    /**
     * 加载某一个本体域中的Object Type
     *
     * @param ontologyName
     * @return
     */
    public static List<OntologyValueType> loadAllValueTypes(String ontologyName) {
        if (StringUtils.isEmpty(ontologyName)) {
            throw new IllegalArgumentException("param ontologyName can not be empty");
        }
        return OntologyEnum.ValueType.loadAll(OntologyPluginMeta.create(OntologyEnum.ValueType, ontologyName));
        //  return objectTypes;
    }

    /**
     * 加载某一个本体域中的所有 Actions
     *
     * @param ontologyName 本体域名称
     * @return Actions 列表
     */
    public static List<OntologyAction> loadAllActions(String ontologyName) {
        if (StringUtils.isEmpty(ontologyName)) {
            throw new IllegalArgumentException("param ontologyName can not be empty");
        }
        return OntologyEnum.Action.loadAll(OntologyPluginMeta.create(OntologyEnum.Action, ontologyName));
    }

    /**
     * 加载某一个 Action 的详细信息
     *
     * @param ontologyName 本体域名称
     * @param actionName   Action 名称
     * @return Action 详情
     */
    public static OntologyAction loadActionDetail(String ontologyName, String actionName) {
        if (StringUtils.isEmpty(ontologyName)) {
            throw new IllegalArgumentException("param ontologyName can not be empty");
        }
        if (StringUtils.isEmpty(actionName)) {
            throw new IllegalArgumentException("param actionName can not be empty");
        }
        return OntologyEnum.Action.load(OntologyPluginMeta.create(OntologyEnum.Action, ontologyName).setPluginIdVal(actionName));
    }

    /**
     * 加载某一个本体域中的所有 Functions
     *
     * @param ontologyName 本体域名称
     * @return Functions 列表
     */
    public static List<OntologyFunction> loadAllFunctions(String ontologyName) {
        if (StringUtils.isEmpty(ontologyName)) {
            throw new IllegalArgumentException("param ontologyName can not be empty");
        }
        return OntologyEnum.Function.loadAll(OntologyPluginMeta.create(OntologyEnum.Function, ontologyName));
    }

    /**
     * 加载某一个 Function 的详细信息
     *
     * @param ontologyName 本体域名称
     * @param functionName Function 名称
     * @return Function 详情
     */
    public static OntologyFunction loadFunctionDetail(String ontologyName, String functionName) {
        return OntologyEnum.Function.load(OntologyPluginMeta.create(OntologyEnum.Function, ontologyName).setPluginIdVal(functionName));
    }

    /**
     * 构建本体资源「新增」creator（候选唯一，displayName 由调用方以描述符常量显式指定，
     * 如 {@code DefaultOntologyValueType.DefaultDesc#KEY_DISPLAY_NAME_VALUE_TYPE}），点击后由前端
     * creator-router 打开对应本体资源的创建向导。candidate 的 extraParam 将目标存储锁定为
     * <b>当前本体域</b>的该资源类型（{@code ontology_<domain>,ontology-type_<typeIdentity>,create_true}），
     * 与前端 {@code createOntologyTypeMeta(...)} 的拼装口径一致。
     *
     * <p>candidate 的 hetero 指向 {@link #ONTOLOGY}（identity {@code ontology}），
     * 服务端经 {@code HeteroEnum.of} 反查后由 {@code ONTOLOGY#getPluginStore} 依据
     * extraParam 中的 ontology-type 路由到对应插件存储。
     *
     * @param ontologyEnum     目标本体资源类型（如 ValueType / SharedProperty / ObjectType）
     * @param entryDisplayName 创建入口显示名，取对应描述符的 displayName 常量
     */
    public static PluginExtraProps.FieldRefCreator createOntologyEntryCreator(
            OntologyEnum ontologyEnum, String entryDisplayName) {
        Objects.requireNonNull(ontologyEnum, "param ontologyEnum can not be null");
        if (StringUtils.isEmpty(entryDisplayName)) {
            throw new IllegalArgumentException("param entryDisplayName can not be empty");
        }
        OntologyPluginMeta meta = OntologyPluginMeta.createPluginMeta();
        String domain = meta.getDomain();
        if (StringUtils.isEmpty(domain)) {
            throw new IllegalStateException("param domain can not be empty");
        }
        PluginExtraProps.FieldRefCreator creator = new PluginExtraProps.FieldRefCreator();
        creator.setAssistType(PluginExtraProps.RouterAssistType.paramCfg);
        // 候选专用 meta 单独构建：createPluginMeta() 返回的是当前请求 context 共享实例，
        // 不能直接在其上追加键，否则会污染本次表单请求上下文
        String extraParams = UploadPluginMeta.create(ONTOLOGY) //
                .putExtraParams(NAME_ONTOLOGY_DOMAIN, domain) //
                .putExtraParams(KEY_ONTOLOGY, ontologyEnum.getTypeIdentity()) //
                .putExtraParams(DBIdentity.KEY_CREATE, Boolean.TRUE.toString()) //
                .serialExtraParams();
        PluginExtraProps.CandidatePlugin candidate = new PluginExtraProps.CandidatePlugin(//
                entryDisplayName //
                , Optional.empty(), ONTOLOGY.identity, false);
        candidate.setExtraParam(extraParams);
        creator.addCandidatePlugin(candidate);
        return creator.disableEnableManage();
    }

    // ================================================================
    //  Neo4j 图谱统计（由 tis-ontology-plugin 运行时注册）
    // ================================================================

    /**
     * 各类节点/关系数量及最后同步时间。
     */
    public record OntologyGraphStats(
            long objectTypeCount,
            long propertyCount,
            long linkerCount,
            long glossaryCount,
            long sharedPropertyCount,
            long valueTypeCount,
            long lastSyncAt   // Neo4j timestamp() 毫秒，0 表示无数据
    ) {
    }

    @FunctionalInterface
    public interface GraphStatsProvider {
        OntologyGraphStats getStats(String domain);
    }

    private static volatile GraphStatsProvider _graphStatsProvider;

    /**
     * tis-ontology-plugin 初始化时注册（在 OntologyNeo4jSyncService.getInstance() 中调用）。
     */
    public static void registerGraphStatsProvider(GraphStatsProvider p) {
        _graphStatsProvider = p;
    }

    /**
     * 查询 domain 下的 Neo4j 统计；Neo4j 未启动时返回 empty。
     */
    public static Optional<OntologyGraphStats> queryGraphStats(String domain) {
        OntologyDomainManipulate.getManipulateStore(domain, false) //
                .getManipulates().forEach(OntologyDomainManipulate::initialize);
        return Optional.of(Objects.requireNonNull(_graphStatsProvider, "_graphStatsProvider can not be null").getStats(domain));
    }

    // ================================================================

    public enum OntologyEnum {

        ObjectType(OntologyObjectType.KEY_OBJECT_TYPE //
                , IEndTypeGetter.EndType.OntologyObjectType,
                new BaiscAssistStoreGetter<OntologyObjectType>() {
                    @Override
                    public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                        return OntologyDomain.getObjectTypeDir(ontologyName);
                        //  return objectTypeDir;
                    }


                }),
        ValueType(OntologyValueType.KEY_VALUE_TYPE //
                ,
                IEndTypeGetter.EndType.OntologyValueType
                , new BaiscAssistStoreGetter<OntologyValueType>() {
            @Override
            public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                return OntologyDomain.getValueTypeDir(ontologyName);
            }
        }),
        Linker(OntologyLinker.KEY_LINK_TYPES //
                , IEndTypeGetter.EndType.OntologyLink
                , new BaiscAssistStoreGetter<OntologyLinker>() {
            @Override
            public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                return OntologyDomain.getLinkTypeDir(ontologyName);
            }
        }),
        SharedProperty(OntologySharedProperty.KEY_SHARED_PROPERTY,
                IEndTypeGetter.EndType.Shared,
                new BaiscAssistStoreGetter<OntologySharedProperty>() {
                    @Override
                    public IPluginStore<OntologySharedProperty> getPluginStore(OntologyPluginMeta pluginMeta,
                                                                               Optional<String> subModule) {
                        return super.getPluginStore(pluginMeta.setPersistence(), subModule);
                    }

                    @Override
                    public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                        return OntologyDomain.getSharedPropsDir(ontologyName);
                    }
                }),
        Glossary(OntologyGlossary.KEY_GLOSSARY
                , IEndTypeGetter.EndType.OntologyGlossary
                , new BaiscAssistStoreGetter<OntologyGlossary>() {
            @Override
            public IPluginStore<OntologyGlossary> getPluginStore(OntologyPluginMeta pluginMeta,
                                                                 Optional<String> subModule) {
                return super.getPluginStore(pluginMeta.setPersistence(), subModule);
            }

            @Override
            public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                return OntologyDomain.getGlossaryDir(ontologyName);
            }
        }),
        Action(OntologyAction.KEY_ACTION_TYPE
                , IEndTypeGetter.EndType.OntologyAction
                , new BaiscAssistStoreGetter<OntologyAction>() {
            @Override
            public IPluginStore<OntologyAction> getPluginStore(OntologyPluginMeta pluginMeta,
                                                               Optional<String> subModule) {
                return super.getPluginStore(pluginMeta.setPersistence(), subModule);
            }

            @Override
            public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                return subModule.map((module) -> {
                    return new File(OntologyDomain.getActionDir(ontologyName), module);
                }).orElseGet(() -> {
                    return OntologyDomain.getActionDir(ontologyName);
                });


            }
        }),
        Function(OntologyFunction.KEY_FUNCTION
                , IEndTypeGetter.EndType.OntologyFunction
                , new BaiscAssistStoreGetter<OntologyFunction>() {
            @Override
            public IPluginStore<OntologyFunction> getPluginStore(OntologyPluginMeta pluginMeta,
                                                                 Optional<String> subModule) {
                return super.getPluginStore(pluginMeta.setPersistence(), subModule);
            }

            @Override
            public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                return OntologyDomain.getFunctionDir(ontologyName);
            }
        }),
        Unknown("unknown"
                , IEndTypeGetter.EndType.Blank
                , new BaiscAssistStoreGetter<Describable<?>>() {
            @Override
            public IPluginStore<Describable<?>> getPluginStore(OntologyPluginMeta pluginMeta,
                                                               Optional<String> subModule) {
                return (IPluginStore<Describable<?>>) IPluginStore.noSaveStore(pluginMeta.getDelegate());
            }

            @Override
            public File getAssistRootDir(String ontologyName, Optional<String> subModule) {
                throw new UnsupportedOperationException();
            }
        });

        public final static Set<OntologyEnum> ontologyEnumsSet = Set.of(OntologyEnum.values());

        public final String typeIdentity;
        public final IAssistStoreGetter<?> storeKeyGetter;
        public final IEndTypeGetter.EndType endType;

        public static OntologyEnum parse(IEndTypeGetter.EndType endType) {
            for (OntologyEnum e : OntologyEnum.values()) {
                if (e.endType == endType) {
                    return e;
                }
            }
            throw new IllegalStateException("endType:" + endType + " is illegal");
        }

        private OntologyEnum(String typeIdentity, IEndTypeGetter.EndType endType,
                             IAssistStoreGetter<?> storeKeyGetter) {
            this.typeIdentity = typeIdentity;
            this.storeKeyGetter = storeKeyGetter;
            this.endType = endType;
        }

        public File getAssistRootDir(String ontologyName) {
            if (StringUtils.isEmpty(ontologyName)) {
                throw new IllegalArgumentException("param ontologyName can not be null");
            }
            return storeKeyGetter.getAssistRootDir(ontologyName);
        }

        public String getTypeIdentity() {
            return typeIdentity;
        }

        @SuppressWarnings("all")
        public IPluginStore<Ontology> getPluginStore(OntologyPluginMeta meta) {
            return (IPluginStore<Ontology>) this.storeKeyGetter.getPluginStore(meta, Optional.empty());
        }

        /**
         * 保存本体资源
         *
         * @param pluginContext
         * @param ontologyDomain
         * @param ontologyObj
         */
        public void save(IPluginContext pluginContext, String ontologyDomain, Ontology ontologyObj) {
            OntologyPluginMeta pluginMeta = OntologyPluginMeta.create(this, ontologyDomain);
            pluginMeta.setPluginIdVal(ontologyObj.identityValue()).setPersistence();

            IPluginStore<Ontology> valTypeStore = this.getPluginStore(pluginMeta);

            //        = ONTOLOGY_VALUE_TYPE.getPluginStore(pluginContext,
            //                pluginMeta.putExtraParams(KEY_START_PERSISTENCE,
            //                                Boolean.TRUE.toString())
            //                        .putExtraParams(IdentityName.PLUGIN_IDENTITY_NAME,
            //                                this.getMeta().name));

            valTypeStore.setPlugins(pluginContext, Optional.of(pluginContext.getContext()),
                    Collections.singletonList(new Descriptor.ParseDescribable<>(ontologyObj)));
        }

        @SuppressWarnings("all")
        public <T extends Ontology> List<T> loadAll(OntologyPluginMeta meta) {
            return (List<T>) this.storeKeyGetter.loadAll(meta.getDomain());
        }

        /**
         * 加载详细
         *
         * @param meta
         * @param <T>
         * @return
         */
        @SuppressWarnings("all")
        public <T extends Ontology> T load(OntologyPluginMeta meta) {
            if (StringUtils.isEmpty(meta.getPluginIdVal())) {
                throw new IllegalArgumentException("meta.getPluginIdVal() can not be empty");
            }
            return (T) this.storeKeyGetter.load(meta.getDomain(), meta.getPluginIdVal());
        }

    }

    @Override
    public final void beforeSaved(IPluginContext pluginContext, Optional<Context> context) {
        this.create = System.currentTimeMillis();
        // 保存前子类钩子先于级联执行（如 OntologyLinker 在首次落盘时固化 identity）
        this.beforeSavedHook(pluginContext, context);
        // KeyedPluginStore.setPlugins 只对顶层 plugin 实例回调 beforeSaved，嵌套在多步 step
        // 内部的子插件（如 ObjectTypeProfile.binding）永远收不到该回调 —— 在此对
        // MultiStepsSupportHost 的每个 step 做一层浅扫级联，让嵌套插件的保存前断言真正通电。
        if (this instanceof MultiStepsSupportHost host) {
            OneStepOfMultiSteps[] steps = host.getMultiStepsSavedItems();
            if (steps != null) {
                for (OneStepOfMultiSteps step : steps) {
                    cascadeBeforeSaved(step, pluginContext, context);
                }
            }
        }
    }

    /**
     * 保存前子类钩子。{@link #beforeSaved} 是 final 的模板方法（锁定 create 时间戳与
     * steps 级联这两项职责不被子类绕过），子类需要在保存前插入自身逻辑时覆盖此方法。
     */
    protected void beforeSavedHook(IPluginContext pluginContext, Optional<Context> context) {

    }

    /**
     * 对 {@code node} 自身及其<b>一层</b>实例字段（含 {@link Collection} 与数组元素）级联
     * {@link IPluginStore.BeforePluginSaved#beforeSaved}。
     *
     * <p>刻意不递归：再往深走就要面对引用环，而且现有 step 的子插件（如
     * {@code ObjectTypeProfile.binding}）都停在第一层；一层浅扫已覆盖全部真实场景。
     */
    private static void cascadeBeforeSaved(Object node, IPluginContext pluginContext, Optional<Context> context) {
        if (node == null) {
            return;
        }
        if (node instanceof IPluginStore.BeforePluginSaved saved) {
            saved.beforeSaved(pluginContext, context);
        }
        for (Field field : node.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                continue;
            }
            Object fieldVal;
            try {
                field.setAccessible(true);
                fieldVal = field.get(node);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("cascade beforeSaved visit field:" + field
                        + " of:" + node.getClass().getName() + " failed", e);
            }
            if (fieldVal instanceof IPluginStore.BeforePluginSaved saved) {
                saved.beforeSaved(pluginContext, context);
            } else if (fieldVal instanceof Collection<?> fieldVals) {
                for (Object item : fieldVals) {
                    if (item instanceof IPluginStore.BeforePluginSaved itemSaved) {
                        itemSaved.beforeSaved(pluginContext, context);
                    }
                }
            } else if (fieldVal != null && fieldVal.getClass().isArray()) {
                int length = Array.getLength(fieldVal);
                for (int i = 0; i < length; i++) {
                    Object item = Array.get(fieldVal, i);
                    if (item instanceof IPluginStore.BeforePluginSaved itemSaved) {
                        itemSaved.beforeSaved(pluginContext, context);
                    }
                }
            }
        }
    }

    public long getCreate() {
        return this.create;
    }

    //    @SuppressWarnings("all")
    //    public <T extends Ontology> T setCreate(long create) {
    //        this.create = create;
    //        return (T) this;
    //    }
    @JSONField(serialize = false)
    @Override
    public Descriptor<Ontology> getDescriptor() {
        Descriptor<Ontology> desc = Objects.requireNonNull(Describable.super.getDescriptor(),
                this.getClass().getName() + " relevant desc can not be null");
        if (!(desc instanceof BasicDesc)) {
            throw new IllegalStateException("desc:" + desc.getClass().getName() + " must type of " + BasicDesc.class.getName());
        }
        return desc;
    }

    public static abstract class BasicDesc extends Descriptor<Ontology> implements IEndTypeGetter,
            DescriptorUseableShortComment {
        public BasicDesc() {
            super();
        }

        @Override
        public final Map<String, Object> getExtractProps() {
            Map<String, Object> eprops = super.getExtractProps();
            eprops.put(KEY_ONTOLOGY, getOntologyType().getTypeIdentity());
            return eprops;
        }

        @Override
        public final EndType getEndType() {
            return getOntologyType().endType;
        }

        public abstract OntologyEnum getOntologyType();
    }

}