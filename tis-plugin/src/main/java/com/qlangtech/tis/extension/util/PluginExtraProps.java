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

import com.alibaba.citrus.turbine.Context;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.annotation.JSONField;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.qlangtech.tis.IPluginEnum;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.ElementPluginDesc;
import com.qlangtech.tis.extension.IPropertyType;
import com.qlangtech.tis.extension.impl.IOUtils;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.extension.util.AbstractPropAssist.MarkdownHelperContent;
import com.qlangtech.tis.manage.common.Option;
import com.qlangtech.tis.manage.common.TisUTF8;
import com.qlangtech.tis.plugin.IEndTypeGetter;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.annotation.TextAreaContentMode;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.trigger.util.UnCacheString;
import com.qlangtech.tis.util.DescriptorsJSON;
import com.qlangtech.tis.util.HeteroEnum;
import com.qlangtech.tis.util.UploadPluginMeta;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.io.LineIterator;
import org.apache.commons.lang.ClassUtils;
import org.apache.commons.lang.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.qlangtech.tis.manage.common.Option.KEY_END_TYPE;
import static com.qlangtech.tis.util.HeteroEnum.DATASOURCE;
import static com.qlangtech.tis.util.UploadPluginMeta.KEY_APPEND;
import static com.qlangtech.tis.util.UploadPluginMeta.KEY_EXTRA_PARAM;

/**
 * load extra prop desc like 'lable' and so on
 *
 * @author 百岁（baisui@qlangtech.com）
 * @date 2020/04/13
 */
@SuppressWarnings("all")
public class PluginExtraProps extends HashMap<String, PluginExtraProps.Props> {

    private static final Logger logger = LoggerFactory.getLogger(PluginExtraProps.class);

    public static final String KEY_DFTVAL_PROP = "dftVal";
    public static final String KEY_READONLY = "readonly";
    public static final String KEY_PLACEHOLDER_PROP = "placeholder";
    /**
     * for: FormFieldType.DateTime
     */
    public static final String KEY_DATETIME_FORMAT = "dateTimeFormat";
    public static final String KEY_DISABLE = "disable";
    public static final String KEY_CREATOR = "creator";
    public static final String KEY_PLUGIN = "plugin";
    public static final String KEY_CREATOR_HETERO = "hetero";
    public static final String KEY_DESC_NAME = "descName";
    /**
     * creator 配置中是否保留底部「管理」入口，缺省 {@code true}
     */
    public static final String KEY_ENABLE_MANAGE = "enableManage";

    public static final String KEY_ROUTER_LINK = "routerLink";
    // 枚举过滤器,只对底层Describle类型的enum起效
    public static final String KEY_ENUM_FILTER = "subDescEnumFilter";
    /**
     * <pre>
     *  export enum RouterAssistType {
     *   hyperlink = 'hyperlink',
     *   dbQuickManager = 'dbQuickManager',
     *   paramCfg = 'paramCfg'
     * }
     * </pre>
     */
    public static final String KEY_CREATOR_ASSIST_TYPE = "assistType";

    public enum RouterAssistType {
        hyperlink("hyperlink"), dbQuickManager("dbQuickManager"), paramCfg("paramCfg");
        private final String token;

        public static RouterAssistType parse(String token) {
            if (StringUtils.isEmpty(token)) {
                throw new IllegalArgumentException("param '" + KEY_CREATOR_ASSIST_TYPE + "' can not be empty");
            }
            for (RouterAssistType assistType : RouterAssistType.values()) {
                if (assistType.token.equals(token)) {
                    return assistType;
                }
            }
            throw new IllegalStateException("illegal routerAssistType:" + token);
        }

        private RouterAssistType(String token) {
            this.token = token;
        }
    }


    private static Optional<PluginExtraProps> parseExtraProps(Class<?> pluginClazz) {
        return parseExtraProps(pluginClazz, Optional.empty());
    }

    public static Optional<PluginExtraProps> parseExtraProps(Class<?> pluginClazz, Optional<Field> subFormField) {
        String subformFieldName = StringUtils.EMPTY;
        if (subFormField.isPresent()) {
            subformFieldName = "." + subFormField.get().getName();
        }

        final String mdRes = pluginClazz.getSimpleName() + subformFieldName + ".md";
        // 简单配置资源
        final String shortMdRes = pluginClazz.getSimpleName() + subformFieldName + "-short.md";
        final Map<String, AsynPropHelp> asynPropHelps = Maps.newHashMap();
        createAsynPropHelps(pluginClazz, mdRes, (fieldKey, propHelp) -> {
            if (asynPropHelps.put(fieldKey, new AsynPropHelp(propHelp)) != null) {
                throw new IllegalStateException("field:" + fieldKey + " relevant propHelp can not be add twice");
            }
        });

        createAsynPropHelps(pluginClazz, shortMdRes, (fieldKey, propHelp) -> {
            AsynPropHelp asynHelp = asynPropHelps.get(fieldKey);
            if (asynHelp == null) {
                throw new IllegalStateException("field:" + fieldKey + " relevant propHelp can not be null,must " +
                        "contain field in " + mdRes + " ahead, class:" + pluginClazz.getName());
            }
            asynHelp.setAbstracted(propHelp);
        });

        final String resourceName = pluginClazz.getSimpleName() + subformFieldName + ".json";
        try {
            try (InputStream i = pluginClazz.getResourceAsStream(resourceName)) {
                if (i == null) {
                    return Optional.empty();
                }
                JSONObject o = JSON.parseObject(i, TisUTF8.get(), JSONObject.class);
                PluginExtraProps props = new PluginExtraProps();
                Props pps = null;
                for (String propKey : o.keySet()) {


                    pps = new Props(o.getJSONObject(propKey));


                    //                    pps.getRefCreator().ifPresent((creator) -> {
                    //                        Props.validate(creator, propKey, pluginClazz, resourceName, false);
                    //                    });


                    AsynPropHelp asynHelp = null;
                    if ((asynHelp = asynPropHelps.get(propKey)) != null) {
                        pps.tagAsynHelp(new MarkdownHelperContent(asynHelp));
                    }
                    props.put(propKey, pps);
                }
                return Optional.of(props);
            }
        } catch (Exception e) {
            throw new RuntimeException("resourceName:" + resourceName, e);
        }


    }

    private static void createAsynPropHelps(Class<?> pluginClazz, String mdRes,
                                            BiConsumer<String, StringBuffer> asynPropHelps) {
        IOUtils.loadResourceFromClasspath(pluginClazz, mdRes, false, (input) -> {
            LineIterator lines = org.apache.commons.io.IOUtils.lineIterator(input, TisUTF8.get());
            String line = null;
            StringBuffer propHelp = null;
            int indexOf;
            boolean firstLine = false;
            while (lines.hasNext()) {
                line = lines.nextLine();

                if ((indexOf = StringUtils.indexOf(line, "##")) > -1) {
                    propHelp = new StringBuffer();
                    String fieldKey = StringUtils.trimToNull(StringUtils.substring(line, indexOf + 2));
                    firstLine = true;
                    asynPropHelps.accept(fieldKey, propHelp);
                } else {
                    Objects.requireNonNull(propHelp, "propHelp can not be null,file:" + mdRes);
                    if (!firstLine) {
                        propHelp.append("\n");
                    }
                    propHelp.append(line);
                    firstLine = false;
                }
            }
            return null;
        });
    }

    public static Optional<PluginExtraProps> load(Class<?> clazz) {
        return load(Optional.empty(), clazz);
    }


    /**
     * field form extran descriptor
     *
     * @param
     * @return
     * @throws IOException
     */
    public static Optional<PluginExtraProps> load(Optional<ElementPluginDesc> desc, Class<?> clazz) {


        PluginExtraProps ep = visitAncestorsClass(clazz, (c, extraProps, finalChild) -> {
            Optional<PluginExtraProps> nxtExtraProps = parseExtraProps(c);
            if (nxtExtraProps.isPresent()) {
                if (extraProps == null) {
                    extraProps = nxtExtraProps.get();
                } else {
                    extraProps.mergeProps(nxtExtraProps.get());
                }
            }
            if (finalChild && extraProps != null) {
                extraProps.forEach((k, prop) -> {
                    //  prop.setFieldRefCreateor();
                });
            }
            return extraProps;
        });


        if (ep != null) {
            String resourceName = clazz.getSimpleName() + ".json";
            for (Map.Entry<String, PluginExtraProps.Props> entry : ep.entrySet()) {
                Optional<FieldRefCreator> refCreator = entry.getValue().getRefCreator();
                refCreator.ifPresent((createor) -> {
                    PluginExtraProps.Props.validate(createor, entry.getKey(), clazz, resourceName, true);
                });

            }

        }
        PluginExtraProps e = null;
        if (desc.isPresent() && MapUtils.isNotEmpty(e = desc.get().getFieldExtraDescs())) {
            if (ep != null) {
                ep.mergeProps(e, desc);
            } else {
                ep = e;
            }
        }

        return Optional.ofNullable(ep);
    }

    public static <T> T visitAncestorsClass(Class<?> clazz, IClassVisitor<T> clazzVisitor) {
        List allSuperclasses = Lists.newArrayList(clazz);
        allSuperclasses.addAll(ClassUtils.getAllSuperclasses(clazz));
        T extraProps = null;
        Class targetClass = null;
        for (int i = allSuperclasses.size() - 2; i >= 0; i--) {
            targetClass = (Class) allSuperclasses.get(i);
            extraProps = clazzVisitor.process(targetClass, extraProps, i == 0);
        }
        return extraProps;
    }


    public interface IClassVisitor<T> {
        /**
         *
         * @param clazz
         * @param extraProps
         * @param finalChild 是否是最后一个子类
         * @return
         */
        T process(Class<?> clazz, T extraProps, boolean finalChild);
    }

    //    private static JSONObject validate(JSONObject props, String propKey, Class<?> pluginClazz, String
    //    resourceName,
    //                                       boolean finalValidate) {
    //        String errDesc = createErrorMsg(propKey, pluginClazz, resourceName);
    //        Object creator = props.get(KEY_CREATOR);
    //        if (creator != null) {
    //            if (!(creator instanceof JSONObject)) {
    //                throw new IllegalStateException("prop creator must be type of JSONObject:" + errDesc);
    //            }
    //            if (finalValidate) {
    //                JSONObject creatorJ = (JSONObject) creator;
    //
    //                //  Objects.requireNonNull(creatorJ.get(KEY_ROUTER_LINK), errDesc);
    //                Objects.requireNonNull(creatorJ.get(KEY_LABEL), errDesc);
    //                JSONObject pmeta = null;
    //                JSONArray plugins = creatorJ.getJSONArray(KEY_PLUGIN);
    //                boolean assistTypeEmpty = StringUtils.isEmpty(creatorJ.getString(KEY_CREATOR_ASSIST_TYPE));
    //                if (plugins != null) {
    //                    for (int i = 0; i < plugins.size(); i++) {
    //                        pmeta = plugins.getJSONObject(i);
    //                        if (StringUtils.isBlank(pmeta.getString(KEY_CREATOR_HETERO))
    //                                || StringUtils.isBlank(pmeta.getString(KEY_DESC_NAME))
    //                            // 由于插件中参数不一定是必须的，所以先把以下校验去掉： "extraParam": "append_true"
    //                            //        || StringUtils.isBlank(pmeta.getString("extraParam"))
    //                        ) {
    //                            throw new IllegalStateException("pmeta is illegal:" + pmeta.toJSONString() + "," +
    //                                    "pluginClazz:" + pluginClazz.getName() + ",errDesc:" + errDesc);
    //                        }
    //                        /**
    //                         * 如果assitType 为空，则查看plugin 的KEY_CREATOR_HETERO 如果为 ‘params-cfg’ 则默认ASSIST_TYPE类型为
    //                         RouterAssistType.paramCfg
    //                         */
    //                        if (assistTypeEmpty) {
    //                            String hetero = pmeta.getString(KEY_CREATOR_HETERO);
    //                            if (StringUtils.isNotEmpty(hetero)) {
    //                                if (!DATASOURCE.identity.equals(hetero)) {
    //                                    creatorJ.put(KEY_CREATOR_ASSIST_TYPE, RouterAssistType.paramCfg.token);
    //                                    assistTypeEmpty = false;
    //                                }
    //                            }
    //                        }
    //                    }
    //                }
    //
    //                if (assistTypeEmpty && StringUtils.isNotEmpty(creatorJ.getString(KEY_ROUTER_LINK))) {
    //                    creatorJ.put(KEY_CREATOR_ASSIST_TYPE, RouterAssistType.hyperlink.token);
    //                }
    //
    //                /**
    //                 * 校验assistType
    //                 */
    //                try {
    //                    RouterAssistType.parse(creatorJ.getString(KEY_CREATOR_ASSIST_TYPE));
    //                } catch (Exception e) {
    //                    throw new RuntimeException(errDesc, e);
    //                }
    //            }
    //        }
    //        return props;
    //    }

    private static String createErrorMsg(String propKey, Class<?> pluginClazz, String resourceName) {
        return String.format("propKey:%s,package:%s,propKey:%s", propKey, pluginClazz.getPackage().getName(),
                resourceName);
    }


    public PluginExtraProps() {
    }


    public Props getProp(String key) {

        PluginExtraProps.Props props
                = this.computeIfAbsent(key, (_key) -> new PluginExtraProps.Props(new JSONObject()));
        return props;
        //        Props props = this.get(key);
        //        if (props == null) {
        //            return null;
        //        } else {
        //            return props;
        //        }

    }

    public void mergeProps(PluginExtraProps props) {
        this.mergeProps(props, Optional.empty());
    }

    public void mergeProps(PluginExtraProps props, Optional<ElementPluginDesc> desc) {
        if (props == null) {
            throw new IllegalArgumentException("param props can not be null");
        }
        Props p = null;

        AtomicReference<Map<String, IPropertyType>> ppRef = new AtomicReference<>();
        for (Map.Entry<String, PluginExtraProps.Props> entry : props.entrySet()) {
            p = this.get(entry.getKey());
            if (p != null) {
                p.merge(entry.getValue());
            } else {
                if (desc.isPresent()) {
                    ElementPluginDesc elmtDesc = desc.get();


                    Map<String, IPropertyType> pp = ppRef.updateAndGet((pre) -> {
                        return (pre == null) ? PropertyType.buildPropertyTypes(Optional.empty(),
                                elmtDesc.getElementDesc().clazz) : pre;
                    });
                    if (!pp.containsKey(entry.getKey())) {
                        throw new IllegalStateException("prop key:" + entry.getKey() + " relevant prop must exist , " + "exist props keys:" + pp.keySet().stream().collect(Collectors.joining(",")));
                    }
                }
                this.put(entry.getKey(), entry.getValue());
            }
        }
    }

    public interface IPostSelectedItemsGetter {
        List<FormFieldType.SelectedItem> apply(
                PropertyType attrDesc, IControlMsgHandler msgHandler, Context context, JSONObject eprops);
    }

    public static class FieldRefConfig {
        private final Optional<FieldRefCreator> creator;
        /**
         * 目标条目list
         */
        private final Supplier<List<? extends IdentityName>> targetItems;

        public FieldRefConfig(FieldRefCreator creator, Supplier<List<? extends IdentityName>> targetItems) {
            this.creator = Optional.ofNullable(creator);
            this.targetItems = targetItems;
        }

        /**
         * creator 惰性构建的配置：descriptor 构造期（单测直接 new descriptor、插件扫描期）
         * 不触发 creatorGetter 里的 TIS 描述符扫描等重逻辑；首次 {@link #getCreator()}
         * （表单元数据下发，运行期，TIS 必已就绪）才构建
         *
         * @param creatorGetter creator 构建逻辑，不能为 null（构建结果可以为 null，按无 creator 处理）
         * @param targetItems   选项 supplier，与 {@link #FieldRefConfig(FieldRefCreator, Supplier)} 一致惰性求值
         */
        public static FieldRefConfig lazy(Supplier<FieldRefCreator> creatorGetter,
                                          Supplier<List<? extends IdentityName>> targetItems) {
            return new FieldRefConfig(null, targetItems) {
                private volatile Optional<FieldRefCreator> creatorRef;

                @Override
                public Optional<FieldRefCreator> getCreator() {
                    Optional<FieldRefCreator> result = this.creatorRef;
                    if (result == null) {
                        synchronized (this) {
                            if ((result = this.creatorRef) == null) {
                                this.creatorRef = result = Optional.ofNullable(creatorGetter.get());
                            }
                        }
                    }
                    return result;
                }
            };
        }

        public List<? extends IdentityName> getSelectOpts() {
            return targetItems.get();
        }

        public Optional<FieldRefCreator> getCreator() {
            return this.creator;
        }
    }


    public static class FieldRefCreator {
        String label;
        RouterAssistType assistType = null;

        public boolean isEnableManage() {
            return this.enableManage;
        }

        public FieldRefCreator disableEnableManage() {
            this.enableManage = false;
            return this;
        }

        /**
         * 是否支持点击manage（管理）功能
         */
        private boolean enableManage = true;


        /**
         * 下拉列表选项
         */
        private Supplier<List<Option>> selectableOpts = Collections::emptyList;

        private Supplier<Object> dftValGetter = () -> null;

        List<CandidatePlugin> candidatePlugins = Lists.newArrayList();

        public FieldRefCreator() {
        }

        public String getLabel() {
            return label;
        }

        public List<Option> getValOptions() {
            return this.selectableOpts.get();
        }

        public void setSelectableOpts(Supplier<List<Option>> selectableOpts) {
            this.selectableOpts = selectableOpts;
        }

        public List<CandidatePlugin> getCandidatePlugins() {
            return this.candidatePlugins;
        }

        public void addCandidatePlugin(CandidatePlugin candidate) {
            this.candidatePlugins.add(candidate);
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public Object getDftValue() {
            return dftValGetter.get();
        }

        public void setDftValGetter(Supplier<Object> dftValGetter) {
            this.dftValGetter = dftValGetter;
        }

        public RouterAssistType getAssistType() {
            return assistType;
        }

        public void setAssistType(RouterAssistType assistType) {
            this.assistType = assistType;
        }
    }

    public static class CandidatePlugin {
        protected static final String KEY_DISABLE_PLUGIN_INSTALL = "disablePluginInstall";
        protected static final String KEY_INSTALLED = "installed";
        private final String displayName;
        private String description;

        // private String targetPluginCategory;
        private final String hetero;
        private final Optional<String> targetItemDesc;
        private final boolean append;

        /**
         * 对应 {@link  UploadPluginMeta} 中的参数
         */
        private Optional<String> extraParam = Optional.empty();
        /**
         * 可以为空
         */
        private Optional<Descriptor> descriptor;

        public CandidatePlugin(String displayName, Optional<String> targetItemDesc, String hetero) {
            this(displayName, targetItemDesc, hetero, true);
        }

        public void setExtraParam(String param) {
            this.extraParam = Optional.of(param);
        }

        /**
         *
         * @param displayName
         * @param targetItemDesc
         * @param hetero
         * @param append         操作插件是否在追加模式
         */
        public CandidatePlugin(String displayName, Optional<String> targetItemDesc, String hetero, boolean append) {
            if (StringUtils.isEmpty(displayName)) {
                throw new IllegalArgumentException("displayName can not be empty");
            }
            this.displayName = displayName;
            // this.description = displayName;
            this.targetItemDesc = Objects.requireNonNull(targetItemDesc, "targetItemDesc can not be null");
            //  this.targetPluginCategory = StringUtils.defaultIfEmpty(targetPluginCategory, displayName);
            this.hetero = hetero;
            this.append = append;
        }

        public void setExtraProps(Optional<IEndTypeGetter.EndType> endType, JSONObject option) {
            option.put(KEY_DISABLE_PLUGIN_INSTALL, false);
            option.put("extendpoint", this.getHetero().getExtensionPoint().getName());
            endType.ifPresent((et) -> {
                option.put(KEY_END_TYPE, et.getVal());
            });
            option.put(KEY_INSTALLED, this.getInstalledPluginDescriptor() != null);
            Descriptor<?> installedDesc = this.getInstalledPluginDescriptor();
            if (installedDesc != null) {
                option.put("version", installedDesc.getId());
            }
        }

        public String getDescription() {
            return this.description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        /**
         * 将当前候选插件序列化为 plugin meta JSONObject，
         * 与 {@link Props#createFieldRefCreateor(JSONObject)} 中的 json 反序列化逻辑互为逆过程
         *
         * @see #serializeCandidatePlugins(List)
         */
        public JSONObject serializeToMeta() {
            JSONObject pmeta = new JSONObject();
            this.extraParam.ifPresent((param) -> {
                pmeta.put(KEY_EXTRA_PARAM, param);
            });
            pmeta.put(KEY_DESC_NAME, this.getDisplayName());
            pmeta.put(UploadPluginMeta.KEY_TARGET_PLUGIN_DESC, this.getTargetItemDesc());
            pmeta.put(KEY_CREATOR_HETERO, this.getHetero().getIdentity());
            pmeta.put(KEY_APPEND, this.isAppend());
            Descriptor installedDesc = this.getInstalledPluginDescriptor();
            if (installedDesc instanceof IEndTypeGetter endTypeGetter) {
                pmeta.put(KEY_END_TYPE, endTypeGetter.getEndType().getVal());
            }
            return pmeta;
        }

        /**
         * 将 {@link CandidatePlugin} 列表序列化为 plugin meta JSONArray，
         * 以便 {@link Props#createFieldRefCreateor(JSONObject)} 对其执行统一的 json 转换逻辑
         *
         * @param candidates
         * @return
         * @see #serializeToMeta()
         */
        public static JSONArray serializeCandidatePlugins(List<?> candidates) {
            JSONArray result = new JSONArray();
            for (Object item : candidates) {
                if (item instanceof CandidatePlugin candidate) {
                    result.add(candidate.serializeToMeta());
                }
            }
            return result;
        }

        public static JSONArray convertOptionsArray(Optional<IEndTypeGetter.EndType> endType,
                                                    List<CandidatePlugin> candidatePlugins) {
            JSONArray optionsArray = new JSONArray();
            for (int i = 0; i < candidatePlugins.size(); i++) {
                CandidatePlugin candidate = candidatePlugins.get(i);
                JSONObject option = new JSONObject();
                option.put("index", i);
                option.put("name", candidate.getDisplayName());
                option.put("description", candidate.getDescription());

                candidate.setExtraProps(endType, option);
                optionsArray.add(option);
            }
            return optionsArray;
        }

        //        private static void setExtraProps(Optional<IEndTypeGetter.EndType> endType, JSONObject option,
        //        CandidatePlugin candidate) {
        //            option.put("extendpoint", candidate.getHetero().getExtensionPoint().getName());
        //            endType.ifPresent((et) -> {
        //                option.put("endType", et.getVal());
        //            });
        //            option.put("installed", candidate.getInstalledPluginDescriptor() != null);
        //            Descriptor<?> installedDesc = candidate.getInstalledPluginDescriptor();
        //            if (installedDesc != null) {
        //                option.put("version", installedDesc.getId());
        //            }
        //        }

        public void validate(String errDesc, Class<?> pluginClazz) {
            if (StringUtils.isBlank(this.hetero) || StringUtils.isBlank(this.displayName)
                // 由于插件中参数不一定是必须的，所以先把以下校验去掉： "extraParam": "append_true"
                //        || StringUtils.isBlank(pmeta.getString("extraParam"))
            ) {
                throw new IllegalStateException("pmeta is illegal,hetero:" + this.hetero + ",displayName:" + this.displayName + "," + "pluginClazz:" + pluginClazz.getName() + ",errDesc:" + errDesc);
            }
        }

        //        public void setDescriptor(Descriptor descriptor) {
        //            this.descriptor = descriptor;
        //        }


        public String getTargetItemDesc() {
            return this.targetItemDesc.orElse(this.getDisplayName());
        }

        public String getDisplayName() {
            return this.displayName;
        }

        public boolean isAppend() {
            return append;
        }

        /**
         * 根据existOpts中可选项，选择最大的后缀+1，生成最新主键
         *
         * @param existOpts
         * @return
         */
        public <T extends IdentityName> IdentityName createNewPrimaryFieldValue(List<T> existOpts) {
            //            String descName = StringUtils.lowerCase(this.getDisplayName());
            //            Pattern pattern = Pattern.compile(descName + "-?(\\d+)");
            //            Matcher matcher = null;
            //            int maxSufix = 1;
            //            for (IdentityName opt : existOpts) {
            //                matcher = pattern.matcher(StringUtils.lowerCase(opt.identityValue()));
            //                if (matcher.matches()) {
            //                    int curr;
            //                    if ((curr = Integer.valueOf(matcher.group(1))) >= maxSufix) {
            //                        maxSufix = curr + 1;
            //                    }
            //                }
            //            }
            //            return descName + "-" + maxSufix;
            return IdentityName.createNewPrimaryFieldValue(this.getDisplayName(), existOpts);
        }

        public Descriptor getInstalledPluginDescriptor() {
            return this.getInstalledPluginDescriptor(false);
        }

        public Descriptor getInstalledPluginDescriptor(boolean useFresh) {
            if (useFresh || descriptor == null) {
                IPluginEnum hetero = this.getHetero();
                List<Descriptor> descriptors = hetero.descriptors();
                for (Descriptor d : descriptors) {
                    if (this.getDisplayName().equals(d.getDisplayName())) {
                        descriptor = Optional.of(d);
                        return d;
                    }
                }
                descriptor = Optional.empty();
            }

            return descriptor.orElse(null);
        }

        //        public void setDisplayName(String displayName) {
        //            this.displayName = displayName;
        //        }

        public IPluginEnum getHetero() {
            return HeteroEnum.of(this.hetero);
        }

        @Override
        public String toString() {
            return "displayName='" + displayName + '\'' + ", hetero='" + hetero + '\'';
        }
    }


    public static class Props {
        public static final String KEY_VALIDATOR = "validators";
        public static final String KEY_VIEW_TYPE = "viewtype";
        public static final String KEY_ASYNC_HELP = "asyncHelp";
        /**
         * {@link #setDescFilter} 约定的过滤方法名，宿主类上必须存在同名的 public static 方法
         */
        private static final String KEY_DESC_FILTER_METHOD = "descFilter";
        private final JSONObject props;
        private MarkdownHelperContent asynHelp;

        private Optional<FieldRefCreator> _fieldRefCreateor;

        public Props(JSONObject props) {
            this.props = props;
        }

        /**
         * 为本字段注入嵌套 Describable 候选过滤脚本（{@link #KEY_ENUM_FILTER} /
         * {@code subDescEnumFilter}），消费方 {@code PropertyType.applicableDescriptors(boolean)}
         * 在表单元数据构建期编译执行。
         *
         * <p>调用约定：{@code host} 上必须存在名为 {@code descFilter} 的 public static 方法
         * （反射校验，且校验实参/形参对齐），{@code param} 依次作为额外实参编进 Groovy 脚本
         * （{@code .class} 字面量或枚举常量字面量）。
         * 生成的脚本形如：
         * <pre>
         * return com.qlangtech.tis.plugin.xxx.HostClass.descFilter(desc, com.xxx.FooDesc.class, com.xxx.BarDesc.class);
         * </pre>
         * 其中 {@code desc} 是 Groovy 模板注入的候选 descriptor 列表形参（固定名）。
         *
         * @param host  descFilter 静态方法所在类（FQCN 会写进脚本）
         * @param param 传给 descFilter 的附加实参：{@link Class} 字面量或枚举常量
         * @return this（链式调用，典型用法 {@code getProp(key).setDescFilter(...)}）
         */
        public Props setDescFilter(Class<?> host, Object... param) {
            return setDescFilter(host, KEY_DESC_FILTER_METHOD, param);
        }

        /**
         * {@link #setDescFilter(Class, Object...)} 的显式过滤方法名变体：过滤方法名
         * 不叫 {@code descFilter}（如 {@code VariableDefinitionConfig#applicableDefinitions}）
         * 时使用。其余约定与默认形态完全一致。
         *
         * @param host       过滤静态方法所在类（FQCN 会写进脚本）
         * @param methodName 过滤方法名（public static）
         * @param param      传给过滤方法的附加实参：{@link Class} 字面量或枚举常量
         */
        public Props setDescFilter(Class<?> host, String methodName, Object... param) {
            // 反射校验：过滤方法名固定，不存在或实参形参对不上直接抛异常（fail-fast，不等到表单渲染期）
            List<Method> candidates = Arrays.stream(host.getMethods()) //
                    .filter((m) -> methodName.equals(m.getName()) && Modifier.isStatic(m.getModifiers())) //
                    .collect(Collectors.toList());
            if (candidates.isEmpty()) {
                throw new IllegalStateException("host class:" + host.getName() //
                        + " has no public static method named '" + methodName //
                        + "', pls define it first");
            }

            // 实参→脚本字面量：Class → FQCN.class；枚举常量 → EnumClass.CONSTANT；其余不支持
            List<String> literals = new ArrayList<>(param.length);
            for (Object p : param) {
                literals.add(toScriptLiteral(p));
            }

            // 参数对齐校验：desc 恒为第 0 形参（候选列表，Groovy 模板注入），其余形参按序吃实参；
            // 全都不匹配即抛
            matchDescFilterMethod(host, methodName, param, candidates);

            // 生成脚本：return <hostFQCN>.<methodName>(desc, <param1>...);
            StringBuilder script = new StringBuilder("return ").append(host.getName()) //
                    .append(".").append(methodName).append("(desc") //
                    .append(literals.stream().map((l) -> ", " + l).collect(Collectors.joining())) //
                    .append(");");
            this.props.put(PluginExtraProps.KEY_ENUM_FILTER, script.toString());
            return this;
        }

        /**
         * 在候选方法中找「实参能对上形参」的那个：第 0 形参是框架下发的候选列表
         * {@code desc}（Groovy 模板注入），其余形参按序吃实参，varargs 形参按组件类型放宽。
         * 无任何匹配即抛 {@link IllegalStateException}（fail-fast，不等到表单渲染期
         * Groovy 执行才炸）。
         */
        private Method matchDescFilterMethod(Class<?> host, String methodName //
                , Object[] args, List<Method> candidates) {

            List<String> mismatchReasons = Lists.newArrayList();
            for (Method m : candidates) {
                Class<?>[] ptypes = m.getParameterTypes();
                boolean isVarargs = m.isVarArgs();
                int fixedCount = isVarargs ? ptypes.length - 1 : ptypes.length;

                if (!isVarargs && args.length != (fixedCount - 1)) {
                    mismatchReasons.add(m + " : expect " + (fixedCount - 1) + " args but got " + args.length);
                    continue;
                }
                if (isVarargs && args.length < (fixedCount - 1)) {
                    mismatchReasons.add(m + " : expect at least " + (fixedCount - 1) + " args but got " + args.length);
                    continue;
                }

                boolean allMatch = true;
                java.lang.reflect.Type[] genericPtypes = m.getGenericParameterTypes();
                for (int i = 0; i < args.length; i++) {
                    // 第 i 个实参对应第 i+1 个形参（第 0 个形参是候选列表 desc）；varargs 区间取组件类型
                    int paramIdx = i + 1;
                    boolean isVarargSlot = isVarargs && paramIdx >= (ptypes.length - 1);
                    Class<?> ptype = isVarargSlot ? ptypes[ptypes.length - 1].getComponentType() : ptypes[paramIdx];
                    java.lang.reflect.Type genericPtype = isVarargSlot //
                            ? genericPtypes[ptypes.length - 1] : genericPtypes[paramIdx];
                    Object arg = args[i];
                    if (!isArgAssignable(ptype, genericPtype, arg)) {
                        allMatch = false;
                        mismatchReasons.add(m + " : arg[" + i + "] (" //
                                + argLiteralOf(arg) //
                                + ") can not assign to parameter type:" + ptype.getName());
                        break;
                    }
                }
                if (allMatch) {
                    return m;
                }
            }
            throw new IllegalStateException("no public static method '" + methodName + "' of host:" + host.getName() //
                    + " matches given args(" + args.length + "):" //
                    + Arrays.stream(args).map((a) -> a == null ? "null" : a.getClass().getName()) //
                    .collect(Collectors.joining(", ")) //
                    + " , mismatch details:" + String.join("; ", mismatchReasons));
        }

        /**
         * 实参类型 → 形参类型的可赋值判定。
         *
         * <p>{@link Class} 字面量实参（要编进 Groovy 当 {@code X.class} 用的）的
         * 「运行时类型」是它所代表的类本身而非 {@code java.lang.Class}，因此当形参的
         * 泛型上界（如 varargs {@code Class<? extends Descriptor>}）存在且是
         * {@code Class} 族时，按上界校验 {@code ((Class) arg)} 的赋值关系；
         * 否则退回原始类型判定（枚举常量看其运行时类，其他对象看 {@code getClass()}）。
         */
        private static boolean isArgAssignable(Class<?> ptype, java.lang.reflect.Type genericType, Object arg) {
            Objects.requireNonNull(arg, "descFilter param can not be null");
            if (arg instanceof Class && ptype == Class.class) {
                Class<?> argClazz = (Class<?>) arg;
                Class<?> bound = resolveGenericBound(genericType);
                return (bound != null) ? bound.isAssignableFrom(argClazz) : true;
            }
            Class<?> argType = (arg instanceof Class) ? (Class<?>) arg : arg.getClass();
            return ptype.isAssignableFrom(argType);
        }

        /**
         * 取泛型形参的上界实参类型：{@code Class<? extends Descriptor>} → {@code Descriptor}；
         * 非参数化类型（含 varargs 数组壳）或无上界（{@code Class<?>}）返回 null。
         */
        private static Class<?> resolveGenericBound(java.lang.reflect.Type genericType) {
            java.lang.reflect.Type t = genericType;
            if (t instanceof java.lang.reflect.ParameterizedType pt) {
                return null; // 形参本身已参数化（罕见），交给原始类型判定
            }
            if (t instanceof java.lang.reflect.GenericArrayType gat) {
                t = gat.getGenericComponentType();
            }
            if (t instanceof java.lang.reflect.ParameterizedType pt2) {
                java.lang.reflect.Type[] args = pt2.getActualTypeArguments();
                for (java.lang.reflect.Type a : args) {
                    if (a instanceof Class<?> bound && bound != Object.class) {
                        return bound;
                    }
                }
            }
            return null;
        }

        /**
         * 报错信息里的实参展示：Class 实参显示类名（与脚本字面量一致），
         * 枚举常量显示 {@code EnumClass.CONSTANT}，其他显示运行时类名。
         */
        private static String argLiteralOf(Object arg) {
            if (arg instanceof Class) {
                return ((Class<?>) arg).getName();
            }
            if (arg instanceof Enum) {
                Enum<?> e = (Enum<?>) arg;
                return e.getDeclaringClass().getName() + "." + e.name();
            }
            return arg.getClass().getName();
        }

        /**
         * 实参 → Groovy 脚本字面量：{@link Class} → {@code FQCN.class}；
         * 枚举常量 → {@code EnumClass.CONSTANT}；其余类型编不出有意义的字面量，直接拒绝。
         */
        private static String toScriptLiteral(Object arg) {
            Objects.requireNonNull(arg, "descFilter param can not be null");
            if (arg instanceof Class) {
                return ((Class<?>) arg).getName() + ".class";
            }
            if (arg instanceof Enum) {
                Enum<?> e = (Enum<?>) arg;
                return e.getDeclaringClass().getName() + "." + e.name();
            }
            throw new IllegalStateException("descFilter param type:" + arg.getClass().getName() //
                    + " unsupported, only Class literal or Enum constant accepted");
        }

        public static FieldRefCreator createFieldRefCreateor(JSONObject props) {
            FieldRefCreator createor = null;
            Object creator = props.get(KEY_CREATOR);
            if (creator != null) {
                if (!(creator instanceof JSONObject)) {
                    throw new IllegalStateException("prop creator must be type of JSONObject,but is " + creator.getClass());
                }
                createor = new FieldRefCreator();

                JSONObject creatorJ = (JSONObject) creator;
                createor.setLabel(creatorJ.getString(Option.KEY_LABEL));
                if (creatorJ.containsKey(KEY_ENABLE_MANAGE)) {
                    createor.enableManage = creatorJ.getBooleanValue(KEY_ENABLE_MANAGE);
                }
                //  Objects.requireNonNull(creatorJ.get(KEY_ROUTER_LINK), errDesc);
                // Objects.requireNonNull(creatorJ.get(KEY_LABEL), errDesc);
                JSONObject pmeta = null;
                JSONArray plugins = null;

                Object pobject = creatorJ.get(KEY_PLUGIN);
                if (pobject instanceof String pluginScript) {
                    Object evalResult = GroovyShellEvaluate.scriptEval(pluginScript);
                    if (evalResult instanceof List) {
                        // LLMProvider.useable() 等方法直接返回 CandidatePlugin 列表，
                        // 序列化回 json 之后走下方统一转换
                        creatorJ.put(KEY_PLUGIN, CandidatePlugin.serializeCandidatePlugins((List<?>) evalResult));
                    } else {
                        plugins = (JSONArray) evalResult;
                        creatorJ.put(KEY_PLUGIN, plugins);
                    }
                } else {
                    plugins = creatorJ.getJSONArray(KEY_PLUGIN);
                }

                boolean assistTypeEmpty = StringUtils.isEmpty(creatorJ.getString(KEY_CREATOR_ASSIST_TYPE));
                if (plugins != null) {
                    for (int i = 0; i < plugins.size(); i++) {
                        pmeta = plugins.getJSONObject(i);

                        /**
                         * 如果assitType 为空，则查看plugin 的KEY_CREATOR_HETERO 如果为 ‘params-cfg’ 则默认ASSIST_TYPE类型为
                         * RouterAssistType.paramCfg
                         */
                        if (assistTypeEmpty) {
                            String hetero = pmeta.getString(KEY_CREATOR_HETERO);
                            if (StringUtils.isNotEmpty(hetero)) {
                                if (!DATASOURCE.identity.equals(hetero)) {
                                    creatorJ.put(KEY_CREATOR_ASSIST_TYPE, RouterAssistType.paramCfg.token);
                                    assistTypeEmpty = false;
                                }
                            }
                        }

                        Boolean append = pmeta.getBoolean(KEY_APPEND);
                        createor.addCandidatePlugin(new CandidatePlugin( //
                                pmeta.getString(KEY_DESC_NAME)//
                                , Optional.ofNullable(pmeta.getString(UploadPluginMeta.KEY_TARGET_PLUGIN_DESC))//
                                , pmeta.getString(KEY_CREATOR_HETERO), append != null ? append : Boolean.TRUE));
                    }
                }

                if (assistTypeEmpty && StringUtils.isNotEmpty(creatorJ.getString(KEY_ROUTER_LINK))) {
                    creatorJ.put(KEY_CREATOR_ASSIST_TYPE, RouterAssistType.hyperlink.token);
                }

                createor.setAssistType(RouterAssistType.parse(
                        StringUtils.defaultString(
                                creatorJ.getString(KEY_CREATOR_ASSIST_TYPE)
                                , RouterAssistType.paramCfg.token)));

                createor.setSelectableOpts(() -> {
                    JSONArray enums = props.getJSONArray(Descriptor.KEY_ENUM_PROP);
                    JSONObject option = null;
                    if (CollectionUtils.isEmpty(enums)) {
                        return Collections.emptyList();
                    }
                    List<Option> opts = Lists.newArrayList();
                    for (int idx = 0; idx < enums.size(); idx++) {
                        option = enums.getJSONObject(idx);
                        opts.add(Option.create(option));
                    }
                    return opts;
                });

                if (props.containsKey(KEY_DFTVAL_PROP)) {
                    createor.setDftValGetter(() -> {
                        return props.get(KEY_DFTVAL_PROP);
                    });
                }

            }
            return createor;
        }

        public static void validate(FieldRefCreator creatorJ, String propKey, Class<?> pluginClazz,
                                    String resourceName, boolean finalValidate) {
            String errDesc = createErrorMsg(propKey, pluginClazz, resourceName);

            if (finalValidate) {
                Objects.requireNonNull(creatorJ.getLabel(), errDesc);
                // JSONObject pmeta = null;
                List<CandidatePlugin> plugins = creatorJ.getCandidatePlugins();//.getJSONArray(KEY_PLUGIN);
                for (CandidatePlugin plugin : plugins) {
                    plugin.validate(errDesc, pluginClazz);
                }

                Objects.requireNonNull(creatorJ.getAssistType(), errDesc);
            }

        }

        /**
         * 解析creator部分
         * <pre>
         * "eprops": {
         * 	"help": "描述：Hadoop hdfs文件系统namenode节点地址。格式：hdfs://ip:端口；例如：hdfs://127.0.0.1:9000",
         * 	"creator": {
         *  	"plugin": [{
         * 			"hetero": "fs",
         * 			"descName": "HDFS"
         *        },
         *       {
         * 			"hetero": "fs",
         * 	    	"descName": "Aliyun-Jindo-HDFS"
         *      }
         * 	],
         * 	"label": "管理",
         * 	"assistType": "paramCfg"
         *  }
         * }
         *
         * </pre>
         *
         * @return
         */
        @JSONField(serialize = false)
        public Optional<FieldRefCreator> getRefCreator() {

            if (this._fieldRefCreateor == null) {
                this._fieldRefCreateor = Optional.ofNullable(createFieldRefCreateor(this.props));
            }
            return this._fieldRefCreateor;
        }

        public void setRefCreateor(Optional<FieldRefCreator> creator) {
            this._fieldRefCreateor = creator;
            creator.ifPresent((c) -> {
                // 按照 createFieldRefCreateor() 过程反向设置 this.props
                JSONObject creatorJ = new JSONObject();
                if (StringUtils.isNotEmpty(c.getLabel())) {
                    creatorJ.put(Option.KEY_LABEL, c.getLabel());
                }
                creatorJ.put(KEY_ENABLE_MANAGE, c.isEnableManage());
                creatorJ.put(KEY_PLUGIN, new com.alibaba.fastjson.JSONArray());
                if (CollectionUtils.isNotEmpty(c.getCandidatePlugins())) {
                    creatorJ.put(KEY_PLUGIN, CandidatePlugin.serializeCandidatePlugins(c.getCandidatePlugins()));
                }
                if (c.getAssistType() != null) {
                    creatorJ.put(KEY_CREATOR_ASSIST_TYPE, c.getAssistType().token);
                }
                this.props.put(KEY_CREATOR, creatorJ);

                Object dftVal = c.getDftValue();
                if (dftVal != null) {
                    this.props.put(KEY_DFTVAL_PROP, dftVal);
                }
            });
        }

        public Props setTextareaStyle(TextAreaContentMode mode, int rows) {
            if (rows < 1) {
                throw new IllegalArgumentException("param rows can not small than 1");
            }
            Objects.requireNonNull(mode, "mode can not be null")
                    .setStyle(this.getProps(), rows);
            return this;
        }

        @JSONField(serialize = false)
        public String getAsynHelp() {
            if (this.asynHelp == null) {
                return null;
            }
            return this.asynHelp.getContent().toString();
        }

        @JSONField(serialize = false)
        public MarkdownHelperContent asynHelp() {
            return this.asynHelp;
        }

        @JSONField(serialize = false)
        public String getLable() {
            return (String) props.get("label");
        }

        @JSONField(serialize = false)
        public String getHelpUrl() {
            return (String) props.get("helpUrl");
        }

        @JSONField(serialize = false)
        public String getHelpContent() {
            Object help = props.get(Option.KEY_HELP);
            if (help instanceof UnCacheString) {
                Object resolved = ((UnCacheString<?>) help).getValue();
                return resolved == null ? null : String.valueOf(resolved);
            }
            return (String) help;
        }

        @JSONField(serialize = false)
        public List<ValidatorCfg> getExtraValidators() {
            Object v = props.get(KEY_VALIDATOR);
            if (v == null) {
                return Collections.emptyList();
            }
            if (v instanceof String) {
                return Collections.singletonList(ValidatorCfg.parse((String) v));
            }
            if (v instanceof JSONArray) {
                List<ValidatorCfg> result = Lists.newArrayList();
                for (Object validator : (JSONArray) v) {
                    result.add(ValidatorCfg.parse(String.valueOf(validator)));
                }
                return result;
            }
            throw new IllegalStateException("validate:" + v);
        }

        public static class ValidatorCfg {
            public final Validator validator;
            public final boolean disable;

            private static ValidatorCfg parse(String token) {
                String[] split = StringUtils.split(token, ":");
                if (split.length == 1) {
                    return new ValidatorCfg(Validator.parse(String.valueOf(split[0])));
                } else if (split.length == 2) {
                    return new ValidatorCfg(Validator.parse(String.valueOf(split[0])),
                            KEY_DISABLE.equalsIgnoreCase(split[1]));
                }

                throw new IllegalStateException("in validate token:" + token);
            }

            public ValidatorCfg(Validator validator) {
                this(validator, false);
            }

            public ValidatorCfg(Validator validator, boolean disable) {
                this.validator = validator;
                this.disable = disable;
            }
        }

        public boolean isAdvance() {
            return props.getBooleanValue(DescriptorsJSON.KEY_ADVANCE);
        }

        private SimpleDateFormat dateFormat;

        @JSONField(serialize = false)
        public SimpleDateFormat getDateTimeFormat() {
            if (dateFormat == null) {
                Object p = props.get(KEY_DATETIME_FORMAT);
                if (p != null) {
                    dateFormat = new SimpleDateFormat(String.valueOf(p));
                } else {
                    throw new IllegalStateException("key:" + KEY_DATETIME_FORMAT + " can not be null");
                }
            }
            return dateFormat;
        }

        @JSONField(serialize = false)
        public String getPlaceholder() {
            Object p = props.get(KEY_PLACEHOLDER_PROP);
            if (p != null) {
                return String.valueOf(p);
            }
            return null;
            // return (String) props.get(KEY_PLACEHOLDER_PROP);
        }

        @JSONField(serialize = false)
        public Object getDftVal() {
            Object o = props.get(KEY_DFTVAL_PROP);
            return o == null ? null : o;
        }

        /**
         * 标记帮助内容从服务端异步获取
         */
        public void tagAsynHelp(MarkdownHelperContent asynHelp) {
            props.put(KEY_ASYNC_HELP, true);
            props.remove(Option.KEY_HELP);
            this.asynHelp = asynHelp;
        }

        public boolean isAsynHelp() {
            return props.getBooleanValue(KEY_ASYNC_HELP);
        }

        public boolean getBoolean(String key) {
            return this.props.getBooleanValue(key);
        }

        public JSONObject getProps() {
            return this.props;
        }

        public void merge(Props p) {
            jsonMerge(props, p.props);
            if (p.isAsynHelp()) {
                MarkdownHelperContent tpl = this.asynHelp;
                this.asynHelp = new MarkdownHelperContent(p.asynHelp);
                if (tpl != null) {
                    this.asynHelp = this.asynHelp.append(tpl);
                }
            }
        }

        private static final Pattern PATTERN_PARENT = Pattern.compile("(.+?)\\-parent");

        private void jsonMerge(JSONObject to, JSONObject from) {

            final Map<String, JSONObject> parentMap = Maps.newHashMap();
            Set<String> removeKeys = Sets.newHashSet();
            to.forEach((key, val) -> {
                Matcher matcher = PATTERN_PARENT.matcher(key);
                if (!matcher.matches()) {
                    return;
                }
                removeKeys.add(key);
                String parentKey = matcher.group(1);
                if (!(val instanceof JSONObject)) {
                    throw new IllegalStateException("key:" + key + " relevant val must be 'JSONObject'");
                }
                parentMap.put(parentKey, (JSONObject) val);
            });
            removeKeys.forEach((removeKey) -> {
                to.remove(removeKey);
            });

            from.forEach((key, val) -> {


                if (val instanceof JSONObject) {
                    Object toProp = to.get(key);
                    if (toProp != null && toProp instanceof JSONObject) {
                        jsonMerge((JSONObject) toProp, (JSONObject) val);
                    } else {
                        to.put(key, val);
                    }
                } else if (val instanceof JSONArray) {
                    JSONArray arys = (JSONArray) val;
                    JSONObject pval = parentMap.get(key);
                    if (pval != null) {
                        JSONArray narys = new JSONArray();
                        JSONObject o = null;
                        for (int i = 0; i < arys.size(); i++) {
                            o = (JSONObject) pval.clone();
                            jsonMerge(o, arys.getJSONObject(i));
                            narys.add(o);
                        }
                        arys = narys;
                    }
                    to.put(key, arys);
                } else {
                    to.put(key, val);
                }
            });
        }
    }

    /**
     * 属性markdown格式的帮助信息
     */
    public static class AsynPropHelp {
        private final StringBuffer detailed;
        private StringBuffer abstracted;

        public static AsynPropHelp create(String detailed) {
            return new AsynPropHelp(new StringBuffer(detailed));
        }

        public AsynPropHelp(StringBuffer detailed) {
            this.detailed = Objects.requireNonNull(detailed, "detailed can not be null");
        }

        public String getDetailed() {
            return detailed.toString();
        }

        public StringBuffer getAbstracted() {
            return this.abstracted;
        }

        public void setAbstracted(StringBuffer abstracted) {
            this.abstracted = abstracted;
        }
    }

}
