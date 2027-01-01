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
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.google.common.collect.Lists;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.plugin.manipulate.ManipulatePluginCacheRegister;
import com.qlangtech.tis.datax.StoreResourceType;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.TISExtension;
import com.qlangtech.tis.plugin.IHomePageEntryContributor;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.KeyedPluginStore;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.qlangtech.tis.plugin.ontology.chatbi.ChatBIService;
import com.qlangtech.tis.util.HeteroEnum;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.Selectable;
import com.qlangtech.tis.util.UploadPluginMeta;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.qlangtech.tis.plugin.ontology.OntologyObjectType.KEY_OBJECT_TYPE;

/**
 * 本体
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/4/14
 */
@SuppressWarnings("all")
public abstract class OntologyDomain implements Describable<OntologyDomain>, IdentityName,
        IPluginStore.BeforePluginSaved {

    private static final Logger logger = LoggerFactory.getLogger(OntologyDomain.class);

    public static final String KEY_SHARED_PROPERTIES = "shared-property";

    public static final String KEY_WORKSHOP = "workshop";
    public static final String NAME_ONTOLOGY_DOMAIN = "ontology";
    public static final String FIELD_NAME = "name";
    public static final String FIELD_ONTOLOGY_ACTION_NAME = "ontology-action-name";

    public long updateTime;

    @TISExtension
    public static final HeteroEnum<OntologyDomain> ONTOLOGY_DOMAIN = new HeteroEnum<>(//
            OntologyDomain.class, //
            StoreResourceType.Ontology.getType(), // },
            "本体域", Selectable.Single, false) {
        @SuppressWarnings("all")
        @Override
        public IPluginStore getPluginStore(IPluginContext pluginContext, UploadPluginMeta pluginMeta) {
            String ontology = pluginMeta.getExtraParam(NAME_ONTOLOGY_DOMAIN);
            if (StringUtils.isEmpty(ontology)) {
                throw new IllegalStateException("param ontology can not be empty");
            }
            KeyedPluginStore.Key key = getStoreKey(ontology);
            return TIS.getPluginStore(key);
        }
    };

    public static Pair<OntologyDomain, IPluginStore<OntologyDomain>> load(String domain) {
        return load(domain, true);
    }

    public static Pair<OntologyDomain, IPluginStore<OntologyDomain>> load(String domain, boolean validateNull) {
        IPluginStore<OntologyDomain> domainStore = getOntologyDomainPluginStore(domain);
        if (validateNull) {
            Objects.requireNonNull(domainStore.getPlugin(), "domain:" + domain + " relevant instance can "
                    + "not be null");
        }
        return Pair.of(domainStore.getPlugin(), domainStore);
    }

    private static IPluginStore<OntologyDomain> getOntologyDomainPluginStore(String domain) {
        if (StringUtils.isEmpty(domain)) {
            throw new IllegalArgumentException("param doamin can not be null");
        }
        IPluginStore<OntologyDomain> domainStore
                = ONTOLOGY_DOMAIN.getPluginStore(null,
                UploadPluginMeta.create(ONTOLOGY_DOMAIN).putExtraParams(NAME_ONTOLOGY_DOMAIN, domain));
        return domainStore;
    }

    public static Collection<OntologyDomainManipulate> getDomainManiplidateList(final String ontologyName) {

        ManipulatePluginCacheRegister.TemplateManipulateStore<OntologyDomainManipulate> manipulateStore =
                OntologyDomainManipulate.getManipulateStore(ontologyName, false);
        ChatBIService chatBI = null;
        return manipulateStore.getManipulates();
    }

    /**
     * 收集全部本体域 manipulate 插件实例贡献的首页入口项（{@link IHomePageEntryContributor}）。
     *
     * <p>消费端是 {@code UserAction#doGetUserInfo}：入口项随 get_user_info 的 bizresult
     * （键 {@code homePageEntries}）一并下发，前端首页不必再为入口列表单独发一次 REST 请求。
     *
     * <p>防御语义：单个域的存储损坏、单个实例贡献失败都只 warn 后跳过，整体异常收敛为
     * 空列表 —— 该方法挂在登录后的首屏引导请求上，绝不能让它把首屏打挂。
     */
    public static List<JSONObject> collectHomePageEntries() {
        List<JSONObject> entries = new ArrayList<>();
        List<OntologyDomain> domains;
        try {
            domains = getDoaminListWithoutStore();
        } catch (RuntimeException e) {
            logger.warn("list ontology domains failed, home page entries fallback to empty", e);
            return entries;
        }
        for (OntologyDomain domain : domains) {
            try {
                for (OntologyDomainManipulate manipulate : getDomainManiplidateList(domain.name)) {
                    if (manipulate instanceof IHomePageEntryContributor contributor) {
                        IHomePageEntryContributor.Entry entry = contributor.toHomePageEntry(domain.name);
                        if (entry != null) {
                            entries.add(entry.toJSON());
                        }
                    }
                }
            } catch (RuntimeException e) {
                logger.warn("collect home page entries of domain:{} failed, skip it", domain.name, e);
            }
        }
        return entries;
    }


    private static KeyedPluginStore.Key getStoreKey(String ontologyName) {
        //        KeyedPluginStore.Key key = new KeyedPluginStore.Key(ONTOLOGY_DOMAIN.getIdentity(), ontologyName
        //                , ONTOLOGY_DOMAIN.extensionPoint);
        //        return key;
        return getStoreKey(ontologyName, ONTOLOGY_DOMAIN.extensionPoint);
    }

    public static KeyedPluginStore.Key getStoreKey(String ontologyName, Class<? extends Describable> extensionPoint) {
        KeyedPluginStore.Key key = new KeyedPluginStore.Key(ONTOLOGY_DOMAIN.getIdentity(), ontologyName,
                extensionPoint);
        return key;
    }

    public static List<OntologyDomain> getDoaminListWithoutStore() {
        return getDoaminList().stream().map(Pair::getKey).toList();
    }

    public static List<Pair<OntologyDomain, IPluginStore<OntologyDomain>>> getDoaminList() {
        File ontologyRoot = new File(TIS.pluginCfgRoot, OntologyDomain.ONTOLOGY_DOMAIN.getIdentity());

        List<Pair<OntologyDomain, IPluginStore<OntologyDomain>>> ontologyList = new ArrayList<>();

        if (ontologyRoot.exists()) {
            for (File ontology : Objects.requireNonNull(ontologyRoot.listFiles())) {
                if (ontology.isDirectory()) {
                    Pair<OntologyDomain, IPluginStore<OntologyDomain>> load = OntologyDomain.load(ontology.getName());
                    ontologyList.add(load);
                }
            }
        }
        return ontologyList;
    }

    /**
     * 获取某个domain下的Object type集合
     */
    public static List<OntologyObjectType> getObjectTypes(String ontologyDomain) {
        if (StringUtils.isEmpty(ontologyDomain)) {
            throw new IllegalArgumentException("param ontologyDomain can not be null");
        }
        File objectTypeDir = getObjectTypeDir(ontologyDomain);
        List<OntologyObjectType> objTypes = Lists.newArrayList();
        for (String ds : Objects.requireNonNull(objectTypeDir.list())) {
            File dsDir = new File(objectTypeDir, ds);
        }
        return objTypes;
    }

    public static File getOntologyDomainDir(String ontologyName) {
        return (getStoreKey(ontologyName).getStoreXmlFile().getFile().getParentFile());
    }

    public static File getObjectTypeDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), KEY_OBJECT_TYPE);
    }


    public static File getLinkTypeDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), OntologyLinker.KEY_LINK_TYPES);
    }

    public static File getValueTypeDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), OntologyValueType.KEY_VALUE_TYPE);
    }

    public static File getSharedPropsDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), KEY_SHARED_PROPERTIES);
    }

    public static File getGlossaryDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), OntologyGlossary.KEY_GLOSSARY);
    }

    public static File getActionDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), "action-type");
    }

    public static File getFunctionDir(String ontologyName) {
        return new File(getOntologyDomainDir(ontologyName), "function");
    }

    @FormField(identity = true, ordinal = 0, validate = {Validator.require, Validator.identity_strict})
    public String name;

    @FormField(ordinal = 1, type = FormFieldType.ENUM, validate = {Validator.require})
    public boolean defaultDomain;

    @Override
    public String identityValue() {
        return this.name;
    }

    @Override
    public void beforeSaved(IPluginContext pluginContext, Optional<Context> context) {
        this.updateTime = System.currentTimeMillis();
        if (this.defaultDomain) {
            List<Pair<OntologyDomain, IPluginStore<OntologyDomain>>> doaminList = getDoaminList();
            for (Pair<OntologyDomain, IPluginStore<OntologyDomain>> pair : doaminList) {
                OntologyDomain old = pair.getKey();
                if (!StringUtils.equals(this.name, old.name) && old.defaultDomain) {
                    old.defaultDomain = false;
                    pair.getValue().setPlugins(null, Optional.empty(),
                            Collections.singletonList(new Descriptor.ParseDescribable<>(old)));
                }
            }
        }
    }

    public OntologyDomainPojo convertPojo() {
        return new OntologyDomainPojo(this.name, new Date(this.updateTime), this.defaultDomain);
    }


    public static class OntologyDomainPojo implements IdentityName {
        private final String name;
        private final Date updateTime;
        private final boolean defaultDomain;

        public OntologyDomainPojo(String name, Date date, boolean defaultDomain) {
            this.name = name;
            this.updateTime = date;
            this.defaultDomain = defaultDomain;
        }

        @Override
        public String identityValue() {
            return this.name;
        }

        /**
         * 取得manipuldate 插件 元数据信息
         *
         * @return
         */
        public JSONArray getManipulateMetas() {
            ManipulatePluginCacheRegister.TemplateManipulateStore<OntologyDomainManipulate> manipulateStore =
                    OntologyDomainManipulate.getManipulateStore(this.name, false);
            Collection<OntologyDomainManipulate> manipulates = manipulateStore.getManipulates();
            if (CollectionUtils.isEmpty(manipulates)) {
                return null;
            }
            return Descriptor.getManipulateMetas(false, manipulates);
        }

        public String getName() {
            return this.name;
        }

        public Date getUpdateTime() {
            return this.updateTime;
        }

        public boolean isDefaultDomain() {
            return this.defaultDomain;
        }
    }
}