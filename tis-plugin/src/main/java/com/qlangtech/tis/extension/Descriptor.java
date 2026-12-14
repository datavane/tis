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

import com.alibaba.citrus.turbine.Context;
import com.alibaba.citrus.turbine.impl.DefaultContext;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.async.message.client.consumer.impl.MQListenerFactory;
import com.qlangtech.tis.config.ParamsConfig;
import com.qlangtech.tis.datax.IDataxProcessor;
import com.qlangtech.tis.datax.IManipulateStatus;
import com.qlangtech.tis.datax.impl.DataxReader.BaseDataxReaderDescriptor;
import com.qlangtech.tis.datax.impl.DataxWriter;
import com.qlangtech.tis.datax.impl.DataxWriter.BaseDataxWriterDescriptor;
import com.qlangtech.tis.extension.impl.AdapterPluginFormProperties;
import com.qlangtech.tis.extension.impl.BaseSubFormProperties;
import com.qlangtech.tis.extension.impl.EnumFieldMode;
import com.qlangtech.tis.extension.impl.MultiStepsHostPluginFormProperties;
import com.qlangtech.tis.extension.impl.PropValRewrite;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.extension.impl.RootFormProperties;
import com.qlangtech.tis.extension.impl.SuFormProperties;
import com.qlangtech.tis.extension.impl.XmlFile;
import com.qlangtech.tis.extension.util.AbstractPropAssist.MarkdownHelperContent;
import com.qlangtech.tis.extension.util.OverwriteProps;
import com.qlangtech.tis.extension.util.PluginExtraProps;
import com.qlangtech.tis.lang.PayloadLink;
import com.qlangtech.tis.manage.common.Config;
import com.qlangtech.tis.manage.common.Option;
import com.qlangtech.tis.plugin.IEndTypeGetter;
import com.qlangtech.tis.plugin.IEndTypeGetter.EndType;
import com.qlangtech.tis.plugin.IEndTypeGetter.EndTypeCategory;
import com.qlangtech.tis.plugin.IEndTypeGetter.IEndType;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.IdentityDesc;
import com.qlangtech.tis.plugin.IdentityName;
import com.qlangtech.tis.plugin.ValidatorCommons;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.annotation.InputValueValidator;
import com.qlangtech.tis.plugin.annotation.SubForm;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.qlangtech.tis.plugin.ds.CMeta;
import com.qlangtech.tis.plugin.ds.DataSourceFactory;
import com.qlangtech.tis.plugin.ds.ElementCreatorFactory;
import com.qlangtech.tis.plugin.ds.IMultiElement;
import com.qlangtech.tis.plugin.ds.ISelectedTab;
import com.qlangtech.tis.plugin.incr.TISSinkFactory;
import com.qlangtech.tis.runtime.module.misc.FormVaildateType;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.runtime.module.misc.IFieldErrorHandler;
import com.qlangtech.tis.runtime.module.misc.impl.BasicDelegateMsgHandler;
import com.qlangtech.tis.runtime.module.misc.impl.DefaultFieldErrorHandler;
import com.qlangtech.tis.trigger.util.JsonUtil;
import com.qlangtech.tis.util.AttrValMap;
import com.qlangtech.tis.util.DescribableJSON;
import com.qlangtech.tis.util.DescriptorsJSON;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.ISelectOptionsGetter;
import com.qlangtech.tis.util.PluginMeta;
import com.qlangtech.tis.util.impl.AttrVals;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang.ClassUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.jvnet.tiger_types.Types;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.qlangtech.tis.extension.ValueChangePipe.createMapperKey;
import static com.qlangtech.tis.runtime.module.misc.impl.DefaultFieldErrorHandler.KEY_VALIDATE_ITEM_INDEX;
import static com.qlangtech.tis.runtime.module.misc.impl.DefaultFieldErrorHandler.KEY_VALIDATE_PLUGIN_INDEX;
import static com.qlangtech.tis.runtime.module.misc.impl.DefaultFieldErrorHandler.popFieldStack;
import static com.qlangtech.tis.runtime.module.misc.impl.DefaultFieldErrorHandler.pushFieldStack;
import static com.qlangtech.tis.util.AttrValMap.PLUGIN_EXTENSION_IMPL;

/**
 * @author 百岁（baisui@qlangtech.com）
 * @date 2020/04/13
 * @see DescriptorUseableShortComment
 * @see IEndTypeGetter
 */
@SuppressWarnings("all")
public abstract class Descriptor<T extends Describable> implements Saveable, ISelectOptionsGetter {

    public static final String SWITCH_OFF = "off";
    public static final String SWITCH_ON = "on";
    public static final String SWITCH_DEFAULT = "default";
    /**
     * 自定义
     */
    public static final String SWITCH_CUSTOMIZE = "customize";

    public static final String KEY_ENUM_PROP = "enum";
    /**
     * 是否允许用户输入「选项列表里没有」的值（默认关闭）。
     * 打开后：在搜索框里输入的内容会作为一条「新增」选项排在下拉最前面，
     * 点击或回车即选中，字段值就是用户输入的文本。
     * <p>
     * 对 nzMode='default'（单选）与 nzMode='multiple'（多选）均生效，服务端不校验
     * 提交值是否在候选列表内；自定义候选合法与否由插件侧自行把关（如分区键须包含在主键中）。
     */
    public static final String KEY_ENUM_EXTERNAL_PROPERTY_ALLOW_CUSTOMIZE_INPUT = "allow_custom_input";

    public static final String KEY_primaryVal = "_primaryVal";
    public static final String KEY_DESC_VAL = "descVal";

    public static final String KEY_OPTIONS = "options";

    public static final String KEY_EPROPS = "eprops";

    public static final String KEY_VALIDATE_METHOD_PREFIX = "validate";
    private static final Pattern validateMethodPattern = Pattern.compile(KEY_VALIDATE_METHOD_PREFIX + "(.+?)");
    private static final Pattern PATTERN_DISPLAY_NAME = Pattern.compile("(\\s+)(\\w)");
    /**
     * The class being described by this descriptor.
     */
    public final transient Class<? extends T> clazz;
    public transient boolean overWriteValidateMethod;

    private transient volatile Map<String, IPropertyType> propertyTypes, globalPropertyTypes;
    /**
     * Identity prop of one plugin the plugin must implement the IdentityName interface
     */
    private transient volatile PropertyType identityProp = null;

    private final transient Map<String, Method> validateMethodMap;

    /**
     * this.identityProp
     *
     * @param clazz Pass in {@link #self()} to have the descriptor describe itself,
     *              (this hack is needed since derived types can't call "getClass()" to refer to itself.
     */
    protected Descriptor(Class<? extends T> clazz) {
        if (clazz == self())
            clazz = (Class) getClass();
        this.clazz = clazz;
        this.validateMethodMap = this.createValidateMap();
    }

    /**
     * 将from端属性拷贝到target端
     *
     * @param taget
     * @param from
     */
    public void assign(T taget, T from) {

        try {
            Descriptor<T> descriptor = this;
            Map<String, /*** fieldname*/IPropertyType> props = descriptor.getPropertyTypes();
            PropertyType prop = null;
            for (Map.Entry<String, /*** fieldname*/IPropertyType> entry : props.entrySet()) {
                prop = (PropertyType) entry.getValue();
                if (!prop.isIdentity()) {
                    prop.f.set(taget, prop.f.get(from));
                }
            }
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * AI Agent 使用场景中使用协助输入的场景
     *
     * @return 默认查看 BasicStepExecutor.validateAttrValMap() 方法的使用方式
     */
    public Optional<DescribableJSON<ParamsConfig>> getAIAssistSupport() {
        return Optional.empty();
    }

    /**
     * 插件的帮助文档路径（https://www.tis.pub/下的）
     *
     * @return
     */
    public String helpPath() {
        return null;
    }

    public void cleanPropertyTypes() {
        this.propertyTypes = null;
    }

    /**
     * Infers the type of the corresponding {@link Describable} from the outer class.
     * This version works when you follow the common convention, where a descriptor
     * is written as the static nested class of the describable class.
     *
     * @since 1.278
     */
    protected Descriptor() {
        this.clazz = (Class<T>) getClass().getEnclosingClass();
        if (clazz == null)
            throw new AssertionError(getClass() + " doesn't have an outer class. Use the constructor that takes the " + "Class object explicitly.");
        // detect an type error
        Type bt = Types.getBaseClass(getClass(), Descriptor.class);
        if (bt instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) bt;
            // this 't' is the closest approximation of T of Descriptor<T>.
            Class t = Types.erasure(pt.getActualTypeArguments()[0]);
            if (!t.isAssignableFrom(clazz))
                throw new AssertionError("Outer class " + clazz + " of " + getClass() + " is not assignable to " + t + ". Perhaps wrong outer class?");
        }
        // this prevents a bug like http://www.nabble.com/Creating-a-new-parameter-Type-%3A-Masked-Parameter-td24786554.html
        try {
            Method getd = clazz.getMethod("getDescriptor");
            if (!getd.getReturnType().isAssignableFrom(getClass())) {
                throw new AssertionError(getClass() + " must be assignable to " + getd.getReturnType());
            }
        } catch (NoSuchMethodException e) {
            throw new AssertionError(getClass() + " is missing getDescriptor method.");
        }
        // this.getClass()
        this.initializeValidateMethod();

        this.validateMethodMap = this.createValidateMap();
    }

    private void initializeValidateMethod() {
        List<Class> allSuperclasses = Lists.newArrayList(this.getClass());
        allSuperclasses.addAll(ClassUtils.getAllSuperclasses(this.getClass()));
        for (Class clazz : allSuperclasses) {
            if (clazz == Descriptor.class) {
                break;
            }
            try {
                Method validateMethod = clazz.getDeclaredMethod(FormVaildateType.VERIFY.getToken(),
                        IControlMsgHandler.class, Context.class, PostFormVals.class);
                this.overWriteValidateMethod = true;//(validateMethod.getDeclaringClass() != Descriptor.class);
                break;
            } catch (NoSuchMethodException e) {
                //throw new AssertionError(this.getClass() + " is missing validate method.");
            }
        }
    }

    /**
     * 提供给AI使用，获取每个插件中引用（s）类型的插件
     *
     * @return
     */
    public Map<String /*** fieldname*/, PluginExtraProps.FieldRefCreator> getPropsImplRefs() {
        Map<String, PluginExtraProps.FieldRefCreator> result = Maps.newHashMap();

        for (Map.Entry<String, /*** fieldname*/IPropertyType> entry : this.getPropertyTypes().entrySet()) {
            if (!(entry.getValue() instanceof PropertyType)) {
                continue;
            }
            final PropertyType pt = (PropertyType) entry.getValue();
            Optional<PluginExtraProps.FieldRefCreator> refCreator = pt.getRefCreator();
            Objects.requireNonNull(refCreator,
                    "field:" + entry.getKey() + " of plugin:" + this.clazz.getName() + " " + "relevant refCreator " + "can" + " not be null");
            refCreator.ifPresent((creator) -> {
                // List<Option> selectableOpts =  creator.getSelectableOpts();
                //JSONObject extraProps = pt.getExtraProps();
                //                switch (pt.formField.type()) {
                //                    case ENUM: {
                //                        //  extraProps.getJSONArray();
                //                        break;
                //                    }
                //                    case SELECTABLE: {
                //
                //                        break;
                //                    }
                //                    default:
                //                        throw new IllegalStateException();
                //                }
                //  List<Option> valOptions = null;

                result.put(entry.getKey(), creator);

                //                List<PluginExtraProps.CandidatePlugin> candidatePlugins = creator
                //                .getCandidatePlugins();
                //                for (PluginExtraProps.CandidatePlugin candidatePlugin : candidatePlugins) {
                //                   // candidatePlugin.
                //                }
                //  result.put(entry.getKey(), );
            });
        }
        return result;
    }


    //    public static class PropsImplRefs {
    //        private final List<PluginExtraProps.CandidatePlugin> candidatePlugins;
    //        private final List<Option> valOptions;
    //
    //        public PropsImplRefs(List<PluginExtraProps.CandidatePlugin> candidatePlugins, List<Option> valOptions) {
    //            this.candidatePlugins = candidatePlugins;
    //            this.valOptions = valOptions;
    //        }
    //
    //        public List<PluginExtraProps.CandidatePlugin> getCandidatePlugins() {
    //            return candidatePlugins;
    //        }
    //
    //        public List<Option> getValOptions() {
    //            return valOptions;
    //        }
    //    }

    private HelpPath _helpPath;

    public Map<String, Object> getExtractProps() {
        return this.getExtractProps(false);
    }

    /**
     * Get extract props for client UI initialize
     *
     * @return
     */
    @SuppressWarnings("all")
    public Map<String, Object> getExtractProps(boolean forAIPromote) {
        final Map<String, Object> props = new HashMap<>();


        if (this instanceof IEndTypeGetter endGetter) {
            appendProps(endGetter.getEndType(), (props));
        }
        if (this instanceof DescriptorUseableShortComment shortComment) {
            props.put("shortComment", shortComment.shortComment());
        }
        if (this instanceof IDescribableManipulate descManipuldate) {
            // IDescribableManipulate descManipuldate = ((IDescribableManipulate) this);
            Map<String, Object> manipulate = new HashMap<>();
            manipulate.put("extendPoint", Objects.requireNonNull(descManipuldate.getManipulateExtendPoint()).getName());

            Optional<IPluginStore> manipulateStore = descManipuldate.getManipulateStore();
            manipulateStore.ifPresent((man) -> {
                List<Describable> plugins = man.getPlugins();
                JSONArray storeManipuldate = getManipulateMetas(forAIPromote, plugins);
                manipulate.put("stored", storeManipuldate);
            });
            props.put("manipulate", manipulate);
        }
        if (this instanceof IDescribableManipulate.IManipulateStorable manipulateStorable) {
            boolean isManipulateStorable = (manipulateStorable).isManipulateStorable();
            props.put("manipulateStorable", isManipulateStorable);
            if (isManipulateStorable) {
                if (!IdentityDesc.class.isAssignableFrom(this.clazz)) {
                    throw new IllegalStateException("as the desc:" + this.getClass().getName() + " is "
                            + "manipulateStorable, the " + this.clazz.getName() + " must be type of " + IdentityDesc.class);
                }
            }
        }
        if (_helpPath == null) {
            if (forAIPromote) {
                this._helpPath = HelpPath.NULL_PATH;
            } else {
                String helpPath = this.helpPath();
                this._helpPath = HelpPath.create(helpPath);
                if (StringUtils.isEmpty(helpPath)) {
                    if (this instanceof IEndTypeGetter) {
                        EndType endType = Objects.requireNonNull(((IEndTypeGetter) this).getEndType(),
                                "endType can " + "not be null");
                        if (endType.category == EndTypeCategory.Assist) {
                            helpPath =
                                    "docs/integrations/assist/" + endType.name() + "/#" + this.getDisplayNameAsAnchor();
                        } else if (endType.category == EndTypeCategory.Data) {
                            String anchor = null;
                            if (this instanceof DataSourceFactory.BaseDataSourceFactoryDescriptor || this instanceof ParamsConfig.BasicParamsConfigDescriptor) {
                                anchor = "数据源配置";
                            } else if (this instanceof BaseDataxReaderDescriptor) {
                                anchor = "批量读";
                            } else if (this instanceof BaseDataxWriterDescriptor) {
                                anchor = "批量写";
                            } else if (this instanceof MQListenerFactory.BaseDescriptor) {
                                anchor = "实时读";
                            } else if (this instanceof TISSinkFactory.BaseSinkFunctionDescriptor) {
                                anchor = "实时写";
                            }
                            helpPath = "docs/integrations/data/" + endType.name() + "/#" + anchor;
                        } else if (endType.category == EndTypeCategory.Transformer) {
                            helpPath =
                                    "docs/integrations/transformer/" + endType.name() + "/#" + this.getDisplayNameAsAnchor();
                        }
                        this._helpPath = new HelpPath(helpPath);
                    }
                }
            }

        }

        if (!_helpPath.isNull()) {
            props.put("helpPath", this._helpPath.getPath());
        }
        return props;
    }

    public static JSONArray getManipulateMetas(boolean forAIPromote, Collection<? extends Describable> plugins) {
        IdentityName id = null;
        Descriptor desc = null;
        JSONArray storeManipuldate = new JSONArray();
        // JSONObject eprops = null;
        try {
            for (Describable plugin : plugins) {
                storeManipuldate.add(getManipulateMeta(forAIPromote, plugin));
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return storeManipuldate;
    }

    public static JSONObject getManipulateMeta(boolean forAIPromote, Describable plugin) {
        if (!(plugin instanceof IdentityName)) {
            throw new IllegalStateException("plugin must be a IdentityName:" + ToStringBuilder.reflectionToString(plugin));
        }
        Descriptor desc = Objects.requireNonNull(plugin.getDescriptor(), "desc can not be null");
        JSONObject eprops = new JSONObject();
        IdentityName id = (IdentityName) plugin;
        eprops.put(IdentityName.PLUGIN_IDENTITY_NAME, id.identityValue());
        eprops.put("descMeta",
                DescriptorsJSON.createPluginFormPropertyTypes(desc, Optional.empty(), forAIPromote).getLeft());
        if (plugin instanceof IManipulateStatus status) {
            // IManipulateStatus status = (IManipulateStatus) plugin;
            eprops.put("stateSummary", status.manipulateStatusSummary());
            List<PayloadLink> managerPaths = status.manipulateManagerPath();
            if (!managerPaths.isEmpty()) {
                eprops.put("managers", managerPaths);
            }
        }
        return eprops;
    }


    private Map<String, Object> appendProps(IEndType endType, Map<String, Object> eprops) {
        eprops.put(Option.KEY_END_TYPE, endType.getVal());
        eprops.put(EndType.KEY_SUPPORT_ICON, endType.getIcon() != null);
        Optional<String> desc = endType.getDesc();
        desc.ifPresent((d) -> {
            eprops.put(EndType.KEY_END_TYPE_DESC, d);
        });
        return eprops;
    }

    private Map<String, Method> createValidateMap() {
        ImmutableMap.Builder<String, Method> mapBuilder = new ImmutableMap.Builder<>();
        // validate${fieldName}
        // System.out.println(this.getClass().getName());
        Method[] validateMethods = this.getClass().getMethods();

        Matcher methodMatcher = null;
        String fieldName = null;
        for (Method validateMethod : validateMethods) {
            // System.out.println(validateMethod.getName());
            methodMatcher = validateMethodPattern.matcher(validateMethod.getName());
            if (methodMatcher.matches()) {
                fieldName = StringUtils.uncapitalize(methodMatcher.group(1));
                //KEY_VALIDATE_METHOD_PREFIX
                if (StringUtils.isNotBlank(fieldName)) {
                    // 针对某一个字段进行校验
                    Parameter[] parameters = validateMethod.getParameters();
                    if (parameters.length == 4) {
                        if (// key
                                parameters[0].getType() == IFieldErrorHandler.class && parameters[1].getType() == Context.class && // value
                                        parameters[2].getType() == String.class && parameters[3].getType() == String.class) {
                            if (validateMethod.getReturnType() != Boolean.TYPE) {
                                throw new IllegalStateException("method:" + validateMethod.getName() + " return type "
                                        + "shall be type of boolean");
                            }
                            mapBuilder.put(fieldName, validateMethod);
                            // validateMethodMap.put(fieldName, validateMethod);
                        }
                    }
                }

            }
        }
        return mapBuilder.build();
    }


    /**
     * Obtains the property type of the given field of {@link #clazz}
     */
    public IPropertyType getPropertyType(String field) {
        return getPropertyTypes().get(field);
    }

    /**
     * Saves the configuration info to the disk.
     */
    public synchronized void save() {
        try {
            getConfigFile().write(this, Collections.emptySet());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Loads the data from the disk into this object.
     *
     * <p>
     * The constructor of the derived class must call this method.
     * (If we do that in the base class, the derived class won't
     * get a chance to set default values.)
     */
    public synchronized void load() {
        XmlFile file = getConfigFile();
        if (!file.exists())
            return;
        try {
            file.unmarshal(this);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    protected XmlFile getConfigFile() {
        // return new XmlFile(new File(TIS.get().getRootDir(), getId() + ".xml"));
        return getConfigFile(this.getId());
    }


    public static String getPluginFileName(String pluginId) {
        return pluginId + XmlFile.KEY_XML_DOT_EXTENSION;
    }

    public static XmlFile getConfigFile(String pluginId) {
        return getConfigFile(pluginId, false);
    }

    public static XmlFile getConfigFile(String pluginId, boolean metaCfgDir) {
        String pluginFileName = getPluginFileName(pluginId);
        return new XmlFile(new File(metaCfgDir ? Config.getMetaCfgDir() : TIS.pluginCfgRoot, pluginFileName),
                pluginFileName);
    }

    public static File getFile(String pluginId, boolean metaCfgDir) {
        String pluginFileName = getPluginFileName(pluginId);
        return new File(metaCfgDir ? Config.getMetaCfgDir() : TIS.pluginCfgRoot, pluginFileName);
    }

    public PluginFormProperties getSubPluginFormPropertyTypes(String subFieldName) {
        IPropertyType propertyType = getPropertyTypes().get(subFieldName);
        if (propertyType == null) {
            throw new IllegalStateException(this.clazz.getName() + "'s prop subField:"
                    + subFieldName + " relevant " + "prop can not be null,exist prop keys:"
                    + getPropertyTypes().keySet().stream().collect(Collectors.joining(",")));
        }
        if (!(propertyType instanceof SuFormProperties)) {
            throw new IllegalStateException("subFieldName:" + subFieldName + " prop must be "
                    + SuFormProperties.class.getSimpleName() + "but now is :" + propertyType.getClass().getName());
        }
        return (SuFormProperties) propertyType;
    }

    public List<PluginFormProperties> getSubPluginFormPropertyTypes() {
        return getPropertyTypes().values().stream() //
                .filter((pp) -> pp instanceof SuFormProperties)//
                .map((pp) -> (SuFormProperties) pp).collect(Collectors.toList());
    }

    public Set<String> getPropertyFields() {
        return getPropertyTypes().keySet();
    }

    public PluginFormProperties getPluginFormPropertyTypes() {
        return getPluginFormPropertyTypes(Optional.empty());
    }

    public PluginFormProperties getPluginFormPropertyTypes(Optional<SubFormFilter> subFormFilter) {

        SubFormFilter filter = null;
        SuFormProperties subPluginFormPropertyTypes;
        if (subFormFilter.isPresent()) {
            filter = subFormFilter.get();

            if (!filter.match(this)) {
                /**
                 *保存子表单聚合内容
                 * 提交表单的时候子表单是 {idfieldName1:{key1:val1,key2:val2},idfieldName2:{key1:val1,key2:val2}} 这样的格式
                 */
                Descriptor parentDesc = filter.getTargetDescriptor();

                SuFormProperties subProps =
                        (SuFormProperties) parentDesc.getSubPluginFormPropertyTypes(filter.subFieldName);

                //  return subProps;

                Objects.requireNonNull(subProps, "prop:" + filter.subFieldName + " relevant subProps can not be null ");

                subPluginFormPropertyTypes =
                        SuFormProperties.copy(PropertyType.toPropertyTypes(PropertyType.filterFieldProp(
                                        this.getPropertyTypes(true, ElementPluginDesc.create(this)))),
                                this.clazz, this, subProps);

                return subPluginFormPropertyTypes.overWriteInstClazz(this.clazz);
            } else {
                subPluginFormPropertyTypes = (SuFormProperties) getSubPluginFormPropertyTypes(filter.subFieldName);

                try {
                    // 类似Hudi的Writer需要覆盖Reader的subFieldName的在Reader的表设置表单中需要设置Hudi相关的属性

                    Descriptor writerDescriptor = IDataxProcessor.getWriterDescriptor(filter.uploadPluginMeta);//
                    // dataxWriter.getClass();
                    if (writerDescriptor != null && writerDescriptor instanceof DataxWriter.IRewriteSuFormProperties) {
                        subPluginFormPropertyTypes =
                                Objects.requireNonNull(((DataxWriter.IRewriteSuFormProperties) writerDescriptor) //
                                                .overwriteSubPluginFormPropertyType(subPluginFormPropertyTypes) //
                                        , "result can not be null " + PluginFormProperties.class.getSimpleName());
                    }

                } catch (Exception e) {
                    throw new RuntimeException(e);
                }

                if (filter.subformDetailView) {
                    final String subformDetailId = filter.subformDetailId;
                    final SuFormProperties _subPluginFormPropertyTypes = subPluginFormPropertyTypes;
                    return new AdapterPluginFormProperties(subPluginFormPropertyTypes) {


                        @Override
                        public JSON getInstancePropsJson(Object instance, List<Describable<?>> parent) {
                            // 明细里的插件是 instance（宿主插件）的子级，祖先链要接上宿主，
                            // 否则这一层之后的 DescribableJSON.parent 会从空开始
                            List<Describable<?>> detailParent =
                                    DescribableJSON.appendParent(parent, (Describable) instance);
                            Collection<IdentityName> subFormPropVal =
                                    _subPluginFormPropertyTypes.getSubFormPropVal(instance);
                            for (IdentityName subProp : subFormPropVal) {
                                if (StringUtils.equals(subformDetailId, subProp.identityValue())) {
                                    return _subPluginFormPropertyTypes.convertRootFormProps()
                                            .getInstancePropsJson(subProp, detailParent);
                                }
                            }

                            ISelectedTab subDetailed = _subPluginFormPropertyTypes.newSubDetailed();
                            _subPluginFormPropertyTypes.pkPropertyType.setVal(subDetailed, subformDetailId);
                            return _subPluginFormPropertyTypes.convertRootFormProps()
                                    .getInstancePropsJson(subDetailed, detailParent);
                        }
                    };

                } else {
                    return subPluginFormPropertyTypes;
                }
            }
        }

        if (this instanceof MultiStepsSupportHostDescriptor) {
            return new MultiStepsHostPluginFormProperties(this);
        }

        return new RootFormProperties(this, PropertyType.filterFieldProp(getPropertyTypes()));
    }

    public Map<String, /*** fieldname*/IPropertyType> getPropertyTypes() {
        return this.getPropertyTypes(true);
    }

    public Map<String, /*** fieldname*/IPropertyType> getPropertyTypes(boolean useCache) {
        return getPropertyTypes(useCache, ElementPluginDesc.create(this));
    }

    private Map<String, /*** fieldname*/IPropertyType> getPropertyTypes(boolean useCache,
                                                                        Optional<ElementPluginDesc> descriptor) {
        if (!useCache || propertyTypes == null) {

            Map<String, IPropertyType> tmpPropertyTypes =
                    Collections.unmodifiableMap(PropertyType.buildPropertyTypes(descriptor, clazz));


            tmpPropertyTypes.forEach((key, pp) -> {
                if (pp instanceof PropertyType property) {
                    // 进行校验
                    property.getMultiSubPluginSwitchModel();
                }
            });

            List<PropertyType> identityFields = tmpPropertyTypes.values().stream().filter((p) -> {
                return (p instanceof PropertyType) && ((PropertyType) p).isIdentity();
            }).map((p) -> {
                PropertyType property = (PropertyType) p;
                return property;
            }).collect(Collectors.toList());
            if (IdentityName.class.isAssignableFrom(this.clazz)) {
                if (identityFields.size() != 1) {
                    throw new IllegalStateException("class:" + this.clazz + " is type of " + IdentityName.class //
                            + " ,size:" + identityFields.size() + " must sign no more than one col:" //
                            + identityFields.stream().map((c) -> c.displayName).collect(Collectors.joining(",")));
                }
                this.identityProp = identityFields.get(0);
            } else {
                if (identityFields.size() > 0) {
                    throw new IllegalStateException("class:" + this.clazz + " is not type of " + IdentityName.class //
                            + " but more than one identity col:" + identityFields.stream().map((c) -> c.displayName).collect(Collectors.joining(",")));
                }
            }
            if (!useCache) {
                propertyTypes = null;
                return tmpPropertyTypes;
            }
            propertyTypes = tmpPropertyTypes;
        }
        return propertyTypes;
    }


    /**
     * 校验客户端提交的表单
     *
     * @param msgHandler
     * @param context
     * @param verify     是否进行业务逻辑校验，例如数据库是否能正常连接成功
     * @param formData
     * @return
     */
    public final PluginValidateResult verify(IControlMsgHandler msgHandler, Context context //
            , FormVaildateType verify //
            , AttrVals formData //
            , Optional<PluginFormProperties> pTypes //
            , Optional<SubFormFilter> subFormFilter//
            , PropValRewrite propValRewrite//
            , Optional<PostFormVals> parentFormVals
            , Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess) {
        if (parentFormVals == null) {
            throw new IllegalArgumentException("param parentFormVals can not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("param contenxt can not be null");
        }
        if (msgHandler == null) {
            throw new IllegalArgumentException("param msgHandler can not be null");
        }
        if (msgHandler == null) {
            throw new IllegalArgumentException("formData msgHandler can not be null");
        }
        if (propertyTypesProcess == null) {
            throw new IllegalArgumentException("propertyTypesProcess can not be null");
        }
        try {
            PluginFormProperties propertyTypes = propertyTypesProcess.apply(getPropertyTypes(pTypes, subFormFilter));

            return propertyTypes.accept(new PluginFormProperties.IVisitor() {

                @Override
                public PluginValidateResult visitMultiStepsHost(MultiStepsHostPluginFormProperties props) {
                    PostFormVals postFormVals = new PostFormVals(Descriptor.this, props, subFormFilter, msgHandler,
                            context, formData);
                    PluginValidateResult validateResult = new PluginValidateResult(postFormVals,
                            (Integer) context.get(DefaultFieldErrorHandler.KEY_VALIDATE_PLUGIN_INDEX),
                            (Integer) context.get(DefaultFieldErrorHandler.KEY_VALIDATE_ITEM_INDEX));
                    validateResult.valid = true;
                    validateResult.setDescriptor(Descriptor.this);
                    return validateResult;
                }

                @Override
                public PluginValidateResult visit(RootFormProperties props) {

                    PostFormVals postFormVals = new PostFormVals(Descriptor.this, props, subFormFilter, msgHandler,
                            context, formData);

                    PluginValidateResult validateResult = new PluginValidateResult(postFormVals,
                            (Integer) context.get(DefaultFieldErrorHandler.KEY_VALIDATE_PLUGIN_INDEX),
                            (Integer) context.get(DefaultFieldErrorHandler.KEY_VALIDATE_ITEM_INDEX));

                    boolean valid = validatePostFormVals(parentFormVals, postFormVals, Optional.empty());
                    validateResult.valid = valid;
                    validateResult.setDescriptor(Descriptor.this);
                    return validateResult;
                }

                private boolean validatePostFormVals(Optional<PostFormVals> parentFormVals, PostFormVals postFormVals
                        , Optional<SubFormFilter> subFormFilter) {

                    if (verify == FormVaildateType.SECOND_VALIDATE) {
                        if (!secondVerify(msgHandler, context, postFormVals,
                                parentFormVals.orElseThrow(() -> new IllegalStateException("parentFormVals must be " + "present")))) {
                            return false;
                        }
                    }


                    boolean valid = isValid(msgHandler, context, verify, subFormFilter, propertyTypes, postFormVals,
                            propValRewrite, parentFormVals);

                    if (verify == FormVaildateType.STRICT) {
                        if (valid) {
                            if (!verify(msgHandler, context, postFormVals) //
                                    || !validateSubformByParent(subFormFilter, postFormVals)) {
                                valid = false;
                            }
                        }
                        if (valid) {
                            if (!validateAll(msgHandler, context, postFormVals)//
                                    || !validateSubformByParent(subFormFilter, postFormVals)) {
                                valid = false;
                            }
                        }
                        if (valid) {
                            return isValid(msgHandler, context, FormVaildateType.SECOND_VALIDATE, subFormFilter,
                                    propertyTypes, postFormVals, propValRewrite, Optional.of(postFormVals));
                        }
                    } else {
                        if (valid && verify == FormVaildateType.VERIFY) {
                            if (!verify(msgHandler, context, postFormVals) //
                                    || !validateSubformByParent(subFormFilter, postFormVals)) {
                                valid = false;
                            }
                        }
                        if (valid && verify == FormVaildateType.FIRST_VALIDATE) {
                            if (!validateAll(msgHandler, context, postFormVals)//
                                    || !validateSubformByParent(subFormFilter, postFormVals)) {
                                valid = false;
                            }
                        }
                        if (valid && verify == FormVaildateType.VERIFY) {
                            return isValid(msgHandler, context, FormVaildateType.SECOND_VALIDATE, subFormFilter,
                                    propertyTypes, postFormVals, propValRewrite, Optional.of(postFormVals));
                        }
                    }


                    return valid;
                }


                private boolean validateSubformByParent(Optional<SubFormFilter> subFormFilter,
                                                        PostFormVals postFormVals) {
                    if (subFormFilter.isPresent()) {
                        Descriptor parentDesc = subFormFilter.get().getTargetDescriptor();
                        if (parentDesc instanceof SubForm.ISubFormItemValidate) {
                            return ((SubForm.ISubFormItemValidate) parentDesc).validateSubForm( //
                                    msgHandler, context, postFormVals.newInstance());
                        }
                    }

                    return true;
                }

                @Override
                public PluginValidateResult visit(BaseSubFormProperties props) {
                    PluginValidateResult validateResult = null;
                    if (!subFormFilter.isPresent()) {
                        throw new IllegalStateException("subFormFilter must be present");
                    }
                    SubFormFilter filter = subFormFilter.get();
                    if (filter.subformDetailView) {

                        // 校验的时候子表单是{key1:val1,key2:val2} 的格式
                        PostFormVals formVals = new PostFormVals(Descriptor.this, props, subFormFilter, msgHandler,
                                context, formData);
                        // boolean valid = isValid(msgHandler, context, verify, subFormFilter, propertyTypes, formVals);
                        boolean valid = validatePostFormVals(parentFormVals, formVals, subFormFilter);
                        if (!valid) {
                            validateResult = new PluginValidateResult(formVals,
                                    (Integer) context.get(DefaultFieldErrorHandler.KEY_VALIDATE_PLUGIN_INDEX),
                                    (Integer) context.get(DefaultFieldErrorHandler.KEY_VALIDATE_ITEM_INDEX));
                            validateResult.valid = false;
                            return validateResult;
                        }
                    } else {

                        if (props.atLeastOne() && (formData.size() < 1)) {
                            // 是否至少要选一个以上的校验
                            msgHandler.addErrorMessage(context, "请至少选择一个");
                            validateResult = new PluginValidateResult(null, 0, 0);
                            validateResult.valid = false;
                            return validateResult;
                        }

                        if (Descriptor.this instanceof SubForm.ISubFormItemValidate) {
                            assert (subFormFilter.isPresent());
                            if (!((SubForm.ISubFormItemValidate) Descriptor.this).validateSubFormItems(msgHandler,
                                    context, props, subFormFilter.get(), formData)) {
                                validateResult = new PluginValidateResult(null, 0, 0);
                                validateResult.valid = false;
                                return validateResult;
                            }
                        }

                        // 提交表单的时候子表单是 {idfieldName1:{key1:val1,key2:val2},idfieldName2:{key1:val1,key2:val2}} 这样的格式
                        SubDetailedPluginValidateResult subDetailedValidateResult =
                                new SubDetailedPluginValidateResult();
                        props.visitAllSubDetailed(context, formData,
                                new SuFormProperties.ISubDetailedProcess<PluginValidateResult>() {
                                    @Override
                                    public PluginValidateResult process(String subFormId, AttrValMap sform) {
                                        PluginValidateResult vResult = sform.validate(msgHandler, context,
                                                Optional.of(props.convertRootFormProps()), verify, parentFormVals);
                                        // if (!vResult.isValid()) {

                                        subDetailedValidateResult.addSubDetailVaildateResult(subFormId, vResult);

                                        //                                            return vResult;
                                        //                                        }
                                        return (PluginValidateResult) null;
                                    }
                                });

                        if (!subDetailedValidateResult.isValid()) {
                            return subDetailedValidateResult;
                        }

                        //                        if (validateResult != null) {
                        //                            return validateResult;
                        //                        }
                    }


                    validateResult = new PluginValidateResult(null, 0, 0);
                    validateResult.valid = true;
                    return validateResult;
                }
            });
        } finally {
            // IRepositoryTargetFile.TARGET_FILE_CONTEXT.remove();
        }
    }

    /**
     * 声明一条字段联动管道。
     * <p>
     * 同一个 fromField 被多次声明时（例如分处两段构造代码，或父/子 Descriptor 各写一段）
     * 会把 toField 合并到同一条 pipe 上，而不是静默覆盖前一次的 toField 与 render。
     */
    protected ValueChangePipe valueChangePipe(String fromField, String... toField) {
        String key = createMapperKey(fromField);
        ValueChangePipe pipe = this.valueChangePipes.get(key);
        if (pipe == null) {
            pipe = new ValueChangePipe(fromField, toField);
            this.valueChangePipes.put(key, pipe);
        } else {
            pipe.addToFields(toField);
        }
        return pipe;
    }

    private static class SubDetailedPluginValidateResult extends PluginValidateResult {
        Map<String, PluginValidateResult> detailedValidateResult = Maps.newHashMap();

        public SubDetailedPluginValidateResult() {
            super(null, 0, 0);
        }

        public void addSubDetailVaildateResult(String subFormId, PluginValidateResult vResult) {
            this.detailedValidateResult.put(subFormId, vResult);
        }

        @Override
        public boolean isValid() {
            if (this.valid != null) {
                return this.valid;
            }
            for (Map.Entry<String, PluginValidateResult> entry : detailedValidateResult.entrySet()) {
                if (!entry.getValue().isValid()) {
                    return this.valid = false;
                }
            }
            return this.valid = true;
        }
    }


    private boolean isValid(IControlMsgHandler msgHandler, Context context, FormVaildateType validateType,
                            Optional<SubFormFilter> subFormFilter, PluginFormProperties propertyTypes,
                            PostFormVals postFormVals, PropValRewrite propValRewrite,
                            Optional<PostFormVals> parentFormVals) {

        Objects.requireNonNull(postFormVals, "postFormVals can not be null");
        Map<String, JSONObject> formData = postFormVals.rawFormData.asRootFormVals();
        boolean valid = true;

        PropertyType attrDesc;
        JSONObject valJ;
        String impl;
        String attrVal;
        for (Map.Entry<String, IPropertyType> entry : propertyTypes.getKVTuples()) {
            final String attr = entry.getKey();
            attrDesc = (PropertyType) entry.getValue();
            valJ = formData.get(attr);
            if (valJ == null && attrDesc.isInputRequired()) {
                addFieldRequiredError(msgHandler, context, attr);
                valid = false;
                continue;
            }
            if (valJ == null) {
                valJ = new JSONObject();
            }
            if (attrDesc.isDescribable()) {
                JSONObject descVal = valJ.getJSONObject(KEY_DESC_VAL);
                impl = PropertyType.getPluginImpl(valJ);
                //   Objects.requireNonNull(descVal, "prop:" + KEY_DESC_VAL + " json:" + JsonUtil.toString(valJ)
                //   ).getString(AttrValMap.PLUGIN_EXTENSION_IMPL);
                if (StringUtils.isBlank(impl)) {
                    if (attrDesc.isInputRequired()) {
                        addFieldRequiredError(msgHandler, context, attr);
                        valid = false;
                    }
                    continue;
                }

                AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), descVal,
                        attrDesc.getDescribablePropertyTypesProcess());
                pushFieldStack(context, attr, 0);
                try {
                    if (!attrValMap.validate(msgHandler, context, validateType, parentFormVals).isValid()) {
                        valid = false;
                        continue;
                    }
                } finally {
                    popFieldStack(context);
                }
            } else if (validateType != FormVaildateType.SECOND_VALIDATE) {

                if (attrDesc.formField.type() == FormFieldType.MULTI_DESCRIBLE_PLUGIN) {

                    List<? extends Describable> nextPlugins = Collections.emptyList();
                    //pushFieldStack(context, attr, 0);
                    if (!valJ.isEmpty()) {
                        // 键缺席/空值（valJ==null 已在上面统一兜底成空 JSONObject）= 合法「0 行」语义：
                        // 与 buildPluginInstance 中同型守卫同口径短路，不进 getSelectedMultiNestDescriblePlugin
                        // ——该方法对 descVal 缺失是抛错口径（「给了值但形态错」的信号），两者必须区分。
                        // 短路后 nextPlugins 保持空列表，下方 isInputRequired() 检查原样兜住必填场景。
                        try {
                            final AtomicInteger index = new AtomicInteger();
                            // 跨行主键查重的已见主键集：wire 的 vals map key 唯一性由 JSON 语法保证，
                            // 但 map key 与行 identity 值的一致性无人校验，同主键行可经手工构造请求
                            // （API 直调宿主表单）直达这里。UI 正常添加路径不会触达本查重——重复行
                            // 在前端插入点已被行提交时的校验拦截（MultiDescribleParentIds 通道）。
                            final Map<String, Integer> rowIdentityIndex = new HashMap<>();
                            nextPlugins = getSelectedMultiNestDescriblePlugin(msgHandler,
                                    context
                                    , attrDesc, valJ, (valMap) -> {

                                        try {
                                            BasicDelegateMsgHandler msgHandle = new BasicDelegateMsgHandler(msgHandler) {
                                                @Override
                                                public void addFieldError(Context context, String fieldName, String msg,
                                                                          Object... params) {
                                                    super.addFieldError(context
                                                            , IFieldErrorHandler.joinField(attr,
                                                                    Collections.singletonList(index.get()), fieldName)
                                                            , msg, params);
                                                }
                                            };

                                            boolean rowValid = valMap.validate(msgHandle, context, validateType, parentFormVals).isValid();
                                            if (rowValid && valMap.containPKField() && !valMap.isPrimaryFieldEmpty()) {
                                                // 行间 identity 主键查重：错误经上方 joinField wrapper 定位到
                                                // attr[行号].identity 字段；重复只标记后续出现的行（首次出现行
                                                // 的校验已出栈），文案携带主键值足以定位
                                                String pkVal = valMap.getPrimaryFieldVal();
                                                if (rowIdentityIndex.put(pkVal, index.get()) != null) {
                                                    msgHandle.addFieldError(context
                                                            , valMap.descriptor.getIdentityField(false).propertyName()
                                                            , IdentityName.MSG_ERROR_NAME_DUPLICATE + ":" + pkVal);
                                                    rowValid = false;
                                                }
                                            }
                                            return rowValid;
                                        } finally {
                                            index.incrementAndGet();
                                        }
                                    });

                            if (context.hasErrors()) {
                                return false;
                            }
                        } finally {
                            //  popFieldStack(context);
                        }
                    }

                    if (attrDesc.isInputRequired() && nextPlugins.size() < 1) {
                        // 没有选中
                        InputValueValidator[] validators = attrDesc.getValidator();
                        for (InputValueValidator v : validators) {
                            if (v == Validator.require) {
                                if (!v.validate(msgHandler, context, attr, StringUtils.EMPTY)) {
                                    return false;
                                }
                            }
                        }
                    }


                } else if (attrDesc.typeIdentity() == FormFieldType.MULTI_SELECTABLE.getIdentity()) {
                    List<FormFieldType.SelectedItem> selectedItems = getSelectedMultiItems(msgHandler, context,
                            attrDesc, valJ);
                    if (context.hasErrors()) {
                        return false;
                    }
                    if (selectedItems.size() < 1) {
                        // 没有选中
                        InputValueValidator[] validators = attrDesc.getValidator();
                        for (InputValueValidator v : validators) {
                            if (v == Validator.require) {
                                v.validate(msgHandler, context, attr, StringUtils.EMPTY);
                            }
                        }
                    } else if (this instanceof FormFieldType.IMultiSelectValidator multiSelectValidator) {
                        //                        FormFieldType.IMultiSelectValidator multiSelectValidator =
                        //                                (FormFieldType.IMultiSelectValidator) this;
                        if (!multiSelectValidator.validate(msgHandler, subFormFilter, context, attr, selectedItems)) {
                            valid = false;
                            break;
                        }
                    }
                } else {
                    // single value
                    // 「有值」的判定必须与 buildPluginInstance 的同名判定保持一致（containsKey + isNotBlank）：
                    // 前端对未填字段可能提交 {"_primaryVal": null}（键在值空），若只判 containsKey 会把 null
                    // 一路传进 validators（Validator.require 对 null 恒 false，被放宽的非必填字段会因此误报），
                    // MULTIPLE 枚举模式更会因 getJSONArray 返回 null 直接 NPE。
                    // 键在值空视同缺值：必填走统一的 addFieldRequiredError（文案与 require 校验器一致），
                    // 非必填与键缺席一致直接跳过。
                    boolean containVal = valJ.containsKey(KEY_primaryVal)
                            && StringUtils.isNotBlank(valJ.getString(KEY_primaryVal));

                    if (!containVal && attrDesc.isInputRequired()) {
                        addFieldRequiredError(msgHandler, context, attr);
                        valid = false;
                        continue;
                    }

                    if (containVal) {
                        EnumFieldMode m = null;
                        // 如果是多选列组件
                        if ((m = attrDesc.getEnumFieldMode()) != null && m == EnumFieldMode.MULTIPLE) {
                            JSONArray multiSelected = valJ.getJSONArray(KEY_primaryVal);
                            if (attrDesc.isInputRequired() && multiSelected.size() < 1) {
                                addFieldRequiredError(msgHandler, context, attr);
                                valid = false;
                                continue;
                            }
                        }
                    }

                    if (containVal) {
                        attrVal = (String) propValRewrite.rewrite(attrDesc, valJ.getString(KEY_primaryVal));
                        postFormVals.fieldVals.put(attr, attrVal);

                        InputValueValidator[] validators = attrDesc.getValidator();
                        for (InputValueValidator v : validators) {
                            if (!v.validate(msgHandler, context, attr, attrVal)) {
                                valid = false;
                                break;
                            }
                        }
                        try {
                            Method validateMethod = this.validateMethodMap.get(attr);
                            if (validateMethod != null && StringUtils.isNotEmpty(attrVal)) {
                                if (!(boolean) validateMethod.invoke(this, msgHandler, context, attr, attrVal)) {
                                    valid = false;
                                }
                            }
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }
                }
            }
        }// end for
        return valid;
    }

    /**
     *
     * @param msgHandler
     * @param context
     * @param attrDesc
     * @param valJ
     * @param childValidator 执行校验逻辑
     * @return
     */
    private List<Describable> getSelectedMultiNestDescriblePlugin(
            IControlMsgHandler msgHandler, Context context, PropertyType attrDesc,
            JSONObject valJ, Function<AttrValMap, Boolean> childValidator) {
        JSONObject desc = valJ.getJSONObject(KEY_DESC_VAL);
        if (desc == null) {
            throw new IllegalStateException("prop:" + KEY_DESC_VAL + ",attr:" + attrDesc.propertyName()
                    + ",can not be null,host json：" + JsonUtil.toString(valJ, true));
        }
        JSONObject mulit = desc.getJSONObject(AttrValMap.PLUGIN_EXTENSION_VALS);
        JSONArray childItems = new JSONArray();
        for (Map.Entry<String, Object> entry : mulit.entrySet()) {
            childItems.add((JSONObject) entry.getValue());
        }
        List<Describable> result = Lists.newArrayList();
        List<AttrValMap> attrVals = AttrValMap.describableAttrValMapList(childItems, Optional.empty());
        for (AttrValMap valMap : attrVals) {

            if (childValidator.apply(valMap)) {
                // 校验没有错误
                Object instance = valMap.createDescribable(msgHandler, context).getInstance();
                result.add((Describable) instance);
            }

        }
        return result;
    }

    private List<FormFieldType.SelectedItem> getSelectedMultiItems(IControlMsgHandler msgHandler, Context context,
                                                                   PropertyType attrDesc, JSONObject valJ) {

        // 多选类型的 multi select
        JSONObject eprops = valJ.getJSONObject(ElementCreatorFactory.PROPERTY_EXTERNAL_PROPERTIES);
        if (eprops == null) {
            throw new IllegalStateException("property '_eprops' of " + attrDesc.propertyName() + ",from " + attrDesc.f.getDeclaringClass().getName() + "   can "
                    + "not be null");
        }

        // enums 格式例子：`com/qlangtech/tis/extension/form-prop-enum-example.json`
        return attrDesc.multiSelectablePropProcess((viewType) -> {
            return viewType.getPostSelectedItems(attrDesc, msgHandler, context, eprops);
        });
    }

    public static class PluginValidateResult {
        private final PostFormVals itemForm;
        public Boolean valid;
        private Descriptor descriptor;

        // 标注当前 item表单在整个大表单中的位置
        private final Integer validatePluginIndex;
        private final Integer validatePluginItemIndex;

        public PluginValidateResult(PostFormVals itemForm, Integer validatePluginIndex,
                                    Integer validatePluginItemIndex) {
            this.itemForm = itemForm;
            if (validatePluginIndex == null) {
                throw new IllegalArgumentException("param validatePluginIndex can not be null");
            }
            if (validatePluginItemIndex == null) {
                throw new IllegalArgumentException("param validatePluginItemIndex can not be null");
            }
            this.validatePluginIndex = validatePluginIndex;
            this.validatePluginItemIndex = validatePluginItemIndex;
        }

        public void setDescriptor(Descriptor descriptor) {
            this.descriptor = descriptor;
        }

        public static void setValidateItemPos(Context context, Integer pluginIndex, Integer itemIndex) {
            Objects.requireNonNull(context, "context can not be null")
                    .put(KEY_VALIDATE_PLUGIN_INDEX, (pluginIndex));
            context.put(KEY_VALIDATE_ITEM_INDEX, (itemIndex));
        }

        public void addIdentityFieldValueDuplicateError(IControlMsgHandler handler, Context context) {
            setValidateItemPos(context, validatePluginIndex, validatePluginItemIndex);
            handler.addFieldError(context, descriptor.getIdentityField().displayName,
                    IdentityName.MSG_ERROR_NAME_DUPLICATE);
        }

        public String getIdentityFieldValue() {
            if (descriptor == null) {
                throw new IllegalStateException("descriptor can not be null");
            }
            return itemForm.getField(descriptor.getIdentityField().displayName);
        }

        public PostFormVals getItemForm() {
            return this.itemForm;
        }

        public <T extends Describable> T newInstance() {
            if (this.descriptor == null) {
                throw new IllegalStateException("descriptor can not be null");
            }
            Describable describable = this.itemForm.newInstance();
            return (T) describable;
        }

        public boolean isValid() {
            return Boolean.TRUE.equals(valid);
        }


    }

    /**
     * 校验整体表单,表单提交不进行校验
     *
     * @param msgHandler
     * @param context
     * @param postFormVals
     * @return true 代表没有错误
     */
    protected boolean verify(IControlMsgHandler msgHandler, Context context, PostFormVals postFormVals) {
        return true;
    }

    /**
     * 当本 插件内嵌在其他插件内部，会执行。之前会保证父插件已经通过校验的
     *
     * @param msgHandler
     * @param context
     * @param postFormVals
     * @param parentPostFormVals
     * @return
     */
    public boolean secondVerify(IControlMsgHandler msgHandler, Context context, PostFormVals postFormVals,
                                PostFormVals parentPostFormVals) {
        return true;
    }

    /**
     * 校验整体表单,需要进行校验
     *
     * @param msgHandler
     * @param context
     * @param postFormVals
     * @return true 代表没有错误
     */
    protected boolean validateAll(IControlMsgHandler msgHandler, Context context, PostFormVals postFormVals) {
        return true;
    }

    /**
     * 用户自定义属性的校验模版
     *
     * @param msgHandler
     * @param context
     * @param fieldName
     * @param value
     * @return
     */
    public boolean validateCustomerField( //
                                          IFieldErrorHandler msgHandler, Context context, String fieldName,
                                          String value) {
        return true;
    }

    private void addFieldRequiredError(IFieldErrorHandler msgHandler, Context context, String attrKey) {
        msgHandler.addFieldError(context, attrKey, ValidatorCommons.MSG_EMPTY_INPUT_ERROR);
    }


    public ParseDescribable<Describable> newInstance(IControlMsgHandler pluginContext, Context context, //
                                                     FormData formData //
    ) {
        return newInstance(pluginContext, context, formData
                , Optional.empty(), (propType, val) -> val,
                Function.identity());
    }


    public ParseDescribable<Describable> newInstance(String appName, //
                                                     FormData formData //
    ) {
        return newInstance(IControlMsgHandler.namedContext(appName), new DefaultContext(), formData, Optional.empty()
                , (propType, val) -> val, Function.identity());
    }

    public static class FormData extends AttrVals {
        // final HashMap<String, JSONObject> body = Maps.newHashMap();

        public FormData() {
            super(Maps.newHashMap());
        }

        public FormData(String key, String val) {
            this();
            this.addProp(key, val);
        }


        public JSONObject addProp(String key, String val) {
            JSONObject o = new JSONObject();
            o.put(Descriptor.KEY_primaryVal, val);
            this.attrValMap.put(key, o);
            return o;
        }

        public JSONObject addSubForm(String key, String formImpl, FormData form) {
            JSONObject o = new JSONObject();
            JSONObject vals = new JSONObject();
            if (StringUtils.isEmpty(formImpl)) {
                throw new IllegalArgumentException("parm formImpl can not empty");
            }
            vals.put(AttrValMap.PLUGIN_EXTENSION_VALS, form.asRootFormVals());
            vals.put(PLUGIN_EXTENSION_IMPL, formImpl);

            o.put(KEY_DESC_VAL, vals);
            // attrValMap.put(key, new JSONArray(Collections.singletonList(o)));
            attrValMap.put(key, o);
            return o;
        }
    }

    public ParseDescribable<Describable> newInstance(IControlMsgHandler pluginContext, Context context, //
                                                     AttrValMap.IAttrVals formData, //
                                                     Optional<SubFormFilter> subFormFilter,
                                                     PropValRewrite propValRewrite //
            , Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess) {
        try {
            return parseDescribable(pluginContext, context, formData, Optional.empty(), subFormFilter, propValRewrite,
                    propertyTypesProcess);
        } catch (Exception e) {
            throw new RuntimeException("class:" + this.clazz.getName(), e);
        }
    }


    public ParseDescribable<Describable> parseDescribable(IControlMsgHandler pluginContext, Context context,
                                                          AttrValMap.IAttrVals keyValMap,
                                                          Optional<PluginFormProperties> pTypes,
                                                          Optional<SubFormFilter> subFormFilter,
                                                          PropValRewrite propValRewrite,
                                                          Function<PluginFormProperties, PluginFormProperties> propertyTypesProcess) {

        final PluginFormProperties propertyTypes = propertyTypesProcess.apply(getPropertyTypes(pTypes, subFormFilter));

        return propertyTypes.accept(new PluginFormProperties.IVisitor() {
            @Override
            public ParseDescribable<Describable> visitMultiStepsHost(MultiStepsHostPluginFormProperties props) {
                try {
                    ParseDescribable<Describable> result = new ParseDescribable<>(clazz.newInstance());
                    Map<String, JSONObject> stepsForm = null;
                    if (keyValMap instanceof AttrVals vals) {
                        JSONArray steps = vals.getAttr(MultiStepsSupportHost.KEY_MULTI_STEPS_SAVED_ITEMS,
                                JSONArray.class);
                        if (steps != null) {
                            // 前端TableTransformerComponent组件中有使用到 JoinerSetMatchConditionAndCols 多步骤保存组件，提交到服务端会使用这种方式保存
                            stepsForm = Maps.newHashMap();
                            for (int i = 0; i < steps.size(); i++) {
                                stepsForm.put(OneStepOfMultiSteps.stepsArray[i].name(), steps.getJSONObject(i));
                            }
                        } else {
                            stepsForm = keyValMap.asRootFormVals();
                        }
                    } else {
                        throw new IllegalStateException("keyValMap must be type of " + AttrVals.class.getSimpleName() //
                                + " but now is " + keyValMap.getClass().getSimpleName());
                    }

                    JSONArray multiStepsSavedItems = new JSONArray();
                    for (int i = 0; i < OneStepOfMultiSteps.stepsArray.length; i++) {
                        OneStepOfMultiSteps.Step step = OneStepOfMultiSteps.stepsArray[i];
                        JSONObject stepForm = stepsForm.get(step.name());
                        if (stepForm == null) {
                            break;
                        }
                        multiStepsSavedItems.add(stepForm);
                    }
                    // Map<String, JSONArray> subFormDetails = keyValMap.asSubFormDetails();
                    // JSONArray multiStepsSavedItems = subFormDetails.get(KEY_MULTI_STEPS_SAVED_ITEMS);
                    if (CollectionUtils.isEmpty(multiStepsSavedItems)) {
                        throw new IllegalStateException("multiStepsSavedItems can not be empty,stepsForm.size:"
                                + stepsForm.size() + ",keys:" + String.join(",", stepsForm.keySet()));
                    }
                    OneStepOfMultiSteps[] multiSteps = OneStepOfMultiSteps.parseStepsPlugin(pluginContext, context,
                            multiStepsSavedItems);
                    MultiStepsSupportHost hostPlugin = (MultiStepsSupportHost) result.getInstance();
                    hostPlugin.setSteps(multiSteps);
                    return result;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public ParseDescribable<Describable> visit(RootFormProperties props) {
                return createPluginInstance();
            }

            private ParseDescribable<Describable> createPluginInstance() {
                try {
                    ParseDescribable<Describable> result = new ParseDescribable<>(clazz.newInstance());
                    Descriptor.this.buildPluginInstance(pluginContext, context, keyValMap.asRootFormVals(), result,
                            propertyTypes, propValRewrite);
                    return result;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            private Describable setParentPluginClass(ParseDescribable<Describable> r) {
                Describable plugin = r.getInstance();
                return plugin;
            }

            @Override
            public ParseDescribable<Describable> visit(BaseSubFormProperties props) {

                if (!subFormFilter.isPresent()) {
                    throw new IllegalStateException("subFormFilter must be present");
                }
                SubFormFilter filter = subFormFilter.get();
                if (filter.subformDetailView) {
                    return new ParseDescribable<>(setParentPluginClass(createPluginInstance()));
                } else {
                    try {
                        // 子表单聚合提交，多个selected tab 一起提交进行保存
                        //Descriptor targetDescriptor = filter.getTargetDescriptor();


                        // 保存子form detail list
                        List<Describable> subDetailedList = Lists.newArrayList();
                        props.visitAllSubDetailed(null, keyValMap, new SuFormProperties.ISubDetailedProcess<Void>() {
                            public Void process(String subFormId, AttrValMap attrVals) {

                                ParseDescribable<Describable> r = attrVals.createDescribable(pluginContext, context,
                                        Optional.of(props.convertRootFormProps()));
                                Describable plugin = setParentPluginClass(r);
                                subDetailedList.add(plugin);
                                return null;
                            }
                        });
                        return new ParseDescribable<>(subDetailedList);

                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
            }
        });
    }

    /**
     * Descriptor 自定义 HTTP 处理入口，由 PluginAction.doDescriptionProcess() 路由调用。
     * <p>
     * 这是 TIS 插件系统的"SPI HTTP 路由"机制：前端通过 POST 请求
     * <pre>
     *   /coredefine/corenodemanage.ajax
     *     ?event_submit_do_description_process=y
     *     &amp;action=plugin_action
     *     &amp;impl=com.qlangtech.tis.plugin.XxxDescriptor$DftDesc
     * </pre>
     * PluginAction 根据 {@code impl} 参数通过 {@code TIS.get().getDescriptor(impl)}
     * 查找已注册的 Descriptor 实例，然后调用本方法。
     * <p>
     * 子类覆盖此方法可实现任意的服务端业务逻辑，常见用途包括：
     * <ul>
     *   <li>CRUD 操作（创建/读取/更新/删除某个实体，通过 {@code type} 参数分派）</li>
     *   <li>与 LLM/外部系统交互并返回结构化结果</li>
     *   <li>执行需要服务端上下文（登录用户、数据库、文件系统）的复杂操作</li>
     * </ul>
     * 请求参数通过 {@code paramGetter.getString("key")} 读取。
     * 响应通过 {@code pluginContext.setBizResult(context, jsonObject)} 设置，
     * 前端收到 {@code response.bizresult}。
     * 错误信息通过 {@code pluginContext.addErrorMessage(context, message)} 设置。
     * <p>
     * 默认实现抛出 {@link UnsupportedOperationException}，子类须按需覆盖。
     *
     * @param paramGetter   请求参数读取器，用于获取 HTTP 请求中的参数（如 {@code paramGetter.getString("type")}）
     * @param pluginContext 插件上下文，提供登录用户、setBizResult/错误消息等运行时能力
     * @param context       Turbine 运行时上下文
     * @throws Exception 业务异常，由调用方统一处理
     * @see com.qlangtech.tis.coredefine.module.action.PluginAction#doDescriptionProcess(Context)
     * @see com.qlangtech.tis.plugin.ontology.workshop.desc.WorkshopModuleOperationDesc#httpProcess(IControlMsgHandler, IPluginContext, Context)
     * @see com.qlangtech.tis.plugin.ontology.impl.infer.BasicInfterExecuteDesc#httpProcess(IControlMsgHandler, IPluginContext, Context)
     */
    public void httpProcess(IControlMsgHandler paramGetter, IPluginContext pluginContext, Context context) throws Exception {
        throw new UnsupportedOperationException(this.getClass().getName());
    }

    private PluginFormProperties getPropertyTypes(Optional<PluginFormProperties> pTypes,
                                                  Optional<SubFormFilter> subFormFilter) {
        return pTypes.map((pp) -> {
            return (Descriptor.this == pp.getDescriptor()) ? pp : null;
        }).orElseGet(() -> {
            return this.getPluginFormPropertyTypes(subFormFilter);
        });
    }

    private <TARGET extends Describable<TARGET>> TARGET buildPluginInstance(IControlMsgHandler pluginContext,
                                                                            Context context //
            , Map<String, JSONObject> keyValMap //
            , ParseDescribable<TARGET> result, PluginFormProperties propertyTypes, PropValRewrite propValRewrite) {
        TARGET describable = result.getInstance();
        String attr;
        PropertyType attrDesc;
        JSONObject valJ;
        String impl;
        Descriptor descriptor;
        Object attrVal;
        fieldCreate:
        for (Map.Entry<String, IPropertyType> entry : propertyTypes.getKVTuples()) {
            attr = entry.getKey();
            attrDesc = (PropertyType) entry.getValue();
            valJ = keyValMap.get(attr);

            if (valJ == null && attrDesc.isInputRequired()) {
                throw new IllegalStateException("prop:" + attr + " can not be empty,desc :" + this.clazz.getSimpleName());
            }
            if (valJ == null) {
                valJ = new JSONObject();
            }
            if (attrDesc.isDescribable()) {
                JSONObject descVal = valJ.getJSONObject(KEY_DESC_VAL);
                if (descVal == null) {
                    // 必填语义没有落地：缺失 descVal 时非必填（含实例化阶段被放宽的）字段应跳过、
                    // 字段保持 null，而不是炸 requireNonNull；必填字段保持报错（原文案）。
                    if (attrDesc.isInputRequired()) {
                        throw new IllegalStateException("key:" + KEY_DESC_VAL + " relevant instant can not be null");
                    } else {
                        continue fieldCreate;
                    }
                }
                impl = descVal.getString(PLUGIN_EXTENSION_IMPL);
                if (StringUtils.isEmpty(impl)) {
                    if (attrDesc.isInputRequired()) {
                        throw new IllegalStateException("attrDesc:" + attrDesc.propertyName()
                                + " of property " + PLUGIN_EXTENSION_IMPL + " can not be empty,in " + JsonUtil.toString(descVal, true));
                    } else {
                        continue fieldCreate;
                    }
                }
                descriptor = TIS.get().getDescriptor(impl);
                if (descriptor == null) {
                    throw new IllegalStateException("impl:" + impl + " relevant descripotor can not be null");
                }

                ParseDescribable vals = descriptor.newInstance(pluginContext, context,
                        AttrVals.parseAttrValMap(descVal.get(AttrValMap.PLUGIN_EXTENSION_VALS)), Optional.empty(),
                        propValRewrite, attrDesc.getDescribablePropertyTypesProcess());
                attrDesc.setVal(describable, propValRewrite.rewrite(attrDesc, vals.getInstance()));
            } else {
                if (attrDesc.formField.type() == FormFieldType.MULTI_DESCRIBLE_PLUGIN) {
                    if (valJ.isEmpty()) {
                        // 字段缺席（LLM structured output 只会给出有值字段，缺省即「0 行」语义）：
                        // 交还字段初始化器 / Java 默认值，不往下走——下面 getSelectedMultiNestDescriblePlugin
                        // 对 descVal 缺失是抛错口径（那是「给了值但形态错」的信号），两者必须区分。
                        // 必填字段已在上面 valJ == null 时拦下，能走到这里的都是非必填。
                        continue fieldCreate;
                    }
                    List<Describable> nestPlugins = this.getSelectedMultiNestDescriblePlugin(pluginContext, context,
                            attrDesc, valJ, (valMap) -> /* 不校验*/ true);
                    if (!attrDesc.isCollectionType()) {
                        throw new IllegalStateException("attr:" + attrDesc.propertyName() + " must be a collection "
                                + "type");
                    }
                    attrDesc.setVal(describable, nestPlugins);

                } else if (attrDesc.typeIdentity() == FormFieldType.MULTI_SELECTABLE.getIdentity()) {
                    List<FormFieldType.SelectedItem> selectedItems = getSelectedMultiItems(pluginContext, context,
                            attrDesc, valJ);
                    List<IMultiElement> multi =
                            selectedItems.stream().filter((item) -> item.isChecked()).map((item) -> {
                                if (item.getCmeta() != null) {
                                    return item.getCmeta();
                                } else {
                                    // 只能落 CMeta 具体类，不能换成匿名 IMultiElement：
                                    // 1. IdList 字段的声明类型是 List<IdentityName> / List<CMeta>，
                                    //    匿名 IMultiElement 不实现 IdentityName，setVal 会失败；
                                    // 2. GET 回显侧 (MultiItemsViewType.ViewFormatType.IdList) 是
                                    //    (List<CMeta>) 强转 + CMeta::getName，匿名对象运行时 CCE；
                                    // 3. XStream 按实例 FQCN 落盘，匿名类名（Descriptor$xxx）无法在后续加载中还原。
                                    //
                                    // 取值必须用 identityValue()（线格式 val）而非 getName()（label）：
                                    // 回显时前端拿这个值和选项的 val 匹配勾选态，
                                    // MultiDescribleElementSetSelector 的 target 过滤也拿它和候选
                                    // config.identityValue() 做 contains，存 label 会在 label≠val 时静默失配。
                                    CMeta c = new CMeta();
                                    c.setName(item.identityValue());
                                    return c;
                                }
                            }).collect(Collectors.toList());

                    if (attrDesc.isCollectionType()) {
                        attrDesc.setVal(describable, propValRewrite.rewrite(attrDesc, multi));
                    } else {
                        for (IMultiElement type : multi) {
                            attrDesc.setVal(describable, propValRewrite.rewrite(attrDesc, type));
                        }
                    }

                } else {

                    boolean containVal =
                            valJ.containsKey(KEY_primaryVal) && StringUtils.isNotBlank(valJ.getString(KEY_primaryVal));
                    // describable
                    if (!containVal && attrDesc.isInputRequired()) {
                        throw new IllegalStateException("prop:" + attr + " can not be empty ,descriptor:" + this.clazz.getSimpleName());
                    }
                    if (containVal) {
                        attrVal = valJ.get(KEY_primaryVal);
                        attrDesc.setVal(describable, propValRewrite.rewrite(attrDesc, attrVal));
                    }
                }
            }
        }
        return describable;
    }

    public String getIdentityValue(T tDescribable) {
        return (String) getIdentityField().getFrontendOutput(tDescribable);
    }

    public PropertyType getIdentityField() {
        return this.getIdentityField(true);
    }

    public PropertyType getIdentityField(boolean validateNull) {
        if (identityProp == null) {
            getPropertyTypes();
            if (validateNull && identityProp == null) {
                throw new IllegalStateException("property identityProp can not be null,desc:" + this.getClass());
            }
        }
        return identityProp;
    }

    public static class ParseDescribable<T extends Object> {

        private final List<T> instance;
        public final boolean subFormFields;

        public final List<PluginMeta> extraPluginMetas = Lists.newArrayList();

        public ParseDescribable(T instance) {
            this(Collections.singletonList(instance), false);
        }

        public List<T> getSubFormInstances() {
            return this.instance;
        }

        public <TT> TT getInstance() {
            if (subFormFields) {
                throw new IllegalStateException("has multi instance");
            }
            Optional<T> first = this.instance.stream().findFirst();
            return first.isPresent() ? (TT) first.get() : null;
        }

        public ParseDescribable(List<T> instance) {
            this(instance, true);
        }

        private ParseDescribable(List<T> instance, boolean subFormFields) {
            this.instance = instance;
            this.subFormFields = subFormFields;
        }
    }


    public final boolean isSubTypeOf(Class type) {
        return type.isAssignableFrom(clazz);
    }

    public String getDisplayName() {
        return clazz.getSimpleName();
    }

    /**
     * 作为getDisplayName语句话描述
     *
     * @return
     */
    public String displayNameDescription() {
        return null;
    }

    public final String getDisplayNameAsAnchor() {
        final String displayName = this.getDisplayName();

        Matcher matcher = PATTERN_DISPLAY_NAME.matcher(displayName);
        if (matcher.find()) {
            return matcher.replaceAll((mr) -> "-" + StringUtils.lowerCase(mr.group(2)));
        }
        return displayName;
    }

    public String getId() {
        return clazz.getName();
    }

    /**
     * Unlike {@link #clazz}, return the parameter type 'T', which determines
     * the {@link DescriptorExtensionList} that this goes to.
     *
     * <p>
     * In those situations where subtypes cannot provide the type parameter,
     * this method can be overridden to provide it.
     */
    public Class<T> getT() {
        Type subTyping = Types.getBaseClass(getClass(), Descriptor.class);
        if (!(subTyping instanceof ParameterizedType)) {
            throw new IllegalStateException(getClass() + " doesn't extend Descriptor with a type parameter.");
        }
        return Types.erasure(Types.getTypeArgument(subTyping, 0));
    }

    /**
     * Special type indicating that {@link Descriptor} describes itself.
     *
     * @see Descriptor#Descriptor(Class)
     */
    public static final class Self {
    }

    protected static Class self() {
        return Self.class;
    }

    private final Map<String, PluginExtraProps.FieldRefConfig> /*** fieldname*/
            selectOptsRegister = Maps.newHashMap();
    /**
     * key的格式为：from_field +"_"+ to_field
     */
    private final Map<String, ValueChangePipe> valueChangePipes = Maps.newHashMap();

    public ValueChangePipe getValueChangePipe(String fromField) {
        return getValueChangePipe(fromField, true);
    }

    public List<java.lang.String> getValueChangeFromFieldKeys(String toFieldKey) {
        if (StringUtils.isEmpty(toFieldKey)) {
            throw new IllegalArgumentException("param toFieldKey can not be empty");
        }
        List<String> fromFieldKeys = Lists.newArrayList();
        for (ValueChangePipe pipe : valueChangePipes.values()) {
            if (Arrays.binarySearch(pipe.getToField(), toFieldKey) > -1) {
                fromFieldKeys.add(pipe.getFromField());
            }
        }
        return fromFieldKeys;
    }

    public ValueChangePipe getValueChangePipe(String fromField, boolean validateNull) {

        ValueChangePipe pipe = valueChangePipes.get(createMapperKey(fromField));

        if (validateNull) {
            Objects.requireNonNull(pipe
                    , "fromField:" + fromField + " relevant ValueChangePipe can not be null");
        }
        return pipe;
    }

    public Map<String, ValueChangePipe> getValueChangePipes() {
        return Collections.unmodifiableMap(valueChangePipes);
    }

    /**
     * 如果插件中有selectable的控件，则在descriptor中需要注册selectable控件中的内容
     *
     * @param fieldName
     * @param getter
     */
    protected final void registerSelectOptions(String fieldName, Supplier<List<? extends IdentityName>> getter) {
        selectOptsRegister.put(fieldName, new PluginExtraProps.FieldRefConfig(null, getter));
    }

    protected final void registerSelectOptions(String fieldName, PluginExtraProps.FieldRefConfig config) {
        selectOptsRegister.put(fieldName, config);
    }

    public final PluginExtraProps.FieldRefConfig getFieldRefConfig(String fieldName) {
        return selectOptsRegister.get(fieldName);
    }

    /**
     * 取出 selectable 控件的候选内容。
     * <p>
     * 返回的 {@link Option} 与 ENUM 控件（{@code Option.toJson}）、级联（{@code ValueChangePipe}）
     * 使用同一套选项模型，前端因此可以复用同一个选项渲染组件。
     */
    @SuppressWarnings("all")
    @Override
    public final List<Option> getSelectOptions(String name) {
        PluginExtraProps.FieldRefConfig opsCallable = selectOptsRegister.get(name);
        if (opsCallable == null) {
            throw new IllegalStateException("fieldName:" + name + " is select options has not been register,class:" //
                    + this.getClass().getName() + ",has registed:" + String.join(",", selectOptsRegister.keySet()));
        }
        try {
            List<? extends IdentityName> opts = opsCallable.getSelectOpts();
            if (opts == null) {
                return Collections.emptyList();
            }

            return opts.stream().map((r) -> {
                // OptionWithEndType 本身就是 Option，endType/help/comment 原样保留
                if (r instanceof Option option) {
                    return option;
                }
                IEndTypeGetter.EndType endType = null;
                if (r instanceof Describable describable) {
                    if (describable.getDescriptor() instanceof IEndTypeGetter desc) {
                        endType = desc.getEndType();
                    }
                } else if (r instanceof IEndTypeGetter endTypeGetter) {
                    endType = endTypeGetter.getEndType();
                }
                final String identityVal = r.identityValue();
                if (endType == null) {
                    return new Option(identityVal);
                }
                final String endTypeVal = endType.getVal();
                return new Option(identityVal) {
                    @Override
                    public String endType() {
                        return endTypeVal;
                    }
                };
            }).collect(Collectors.toList());
        } catch (Exception e) {
            throw new RuntimeException("field name:" + name + ",class:" + this.getClass().getName(), e);
        }
    }

    public static class PostFormVals {
        // public final Map<String, /*** attr key */com.alibaba.fastjson.JSONObject> rawFormData;
        public final AttrValMap.IAttrVals rawFormData;
        private final Descriptor desc;
        private final PluginFormProperties formProperties;
        private final Optional<SubFormFilter> subFormFilter;

        private final IControlMsgHandler msgHandler;
        private final Context context;

        private Describable instance;

        public <T extends Describable> T newInstance() {
            if (instance == null) {

                ParseDescribable<Describable> plugin = desc.parseDescribable(msgHandler, this.context,
                        this.rawFormData, Optional.of(this.formProperties), subFormFilter, ((propType, val) -> val),
                        Function.identity());
                instance = plugin.getInstance();
            }
            return (T) instance;
        }

        public PostFormVals(Descriptor desc //
                , IControlMsgHandler msgHandler, Context context, AttrValMap.IAttrVals rawFormData) {
            this(desc, desc.getPluginFormPropertyTypes(Optional.empty()), Optional.empty(), msgHandler, context,
                    rawFormData);
        }

        public PostFormVals(Descriptor desc, PluginFormProperties formProperties //
                , Optional<SubFormFilter> subFormFilter //
                , IControlMsgHandler msgHandler, Context context, AttrValMap.IAttrVals rawFormData) {
            this.rawFormData = rawFormData;
            this.desc = desc;
            this.formProperties = formProperties;
            this.subFormFilter = subFormFilter;
            this.msgHandler = msgHandler;
            this.context = context;
        }

        private Map<String, String> fieldVals = Maps.newHashMap();

        public String getField(String key) {
            return fieldVals.get(key);
        }
    }

    public PluginExtraProps fieldExtraDescs = new PluginExtraProps();

    public void addFieldDescriptor(String fieldName, Object dftVal, MarkdownHelperContent helperContent) {
        this.addFieldDescriptor(fieldName, dftVal, null, helperContent, Optional.empty(), false, false);
    }

    /**
     * @param fieldName
     * @param dftVal
     * @param helperContent
     * @param enums
     * @return
     */
    public PluginExtraProps.Props addFieldDescriptor(String fieldName, Object dftVal,
                                                     MarkdownHelperContent helperContent,
                                                     Optional<List<Option>> enums) {
        return addFieldDescriptor(fieldName, dftVal, null, helperContent, enums, false, false);
    }

    public PluginExtraProps.Props addFieldDescriptor(String fieldName, Object dftVal, String label,
                                                     MarkdownHelperContent helperContent,
                                                     Optional<List<Option>> enums) {
        return addFieldDescriptor(fieldName, dftVal, label, helperContent, enums, false, false);
    }

    public PluginExtraProps.Props addFieldDescriptor(String fieldName, Object dftVal, String label,
                                                     MarkdownHelperContent helperContent,
                                                     Optional<List<Option>> enums, OverwriteProps overwriteProps) {
        return addFieldDescriptor(fieldName, dftVal, label, helperContent, enums, overwriteProps.getDisabled(),
                overwriteProps.isReadOnly());
    }


    public PluginExtraProps.Props addFieldDescriptor(String fieldName, Object dftVal, String label,
                                                     MarkdownHelperContent helperContent,
                                                     Optional<List<Option>> enums, boolean disabled, boolean readonly) {
        JSONObject c = new JSONObject();
        PropertyType.setDefaultVal(dftVal, c);
        if (StringUtils.isNotEmpty(label)) {
            PropertyType.setLabel(label, c);
        }
        if (disabled) {
            PropertyType.setDisabled(c);
        }
        if (readonly) {
            PropertyType.setReadOnly(c);
        }
        PluginExtraProps.Props props = new PluginExtraProps.Props(c);
        if (helperContent.isNotEmpty()) {
            props.tagAsynHelp(helperContent);
        }
        enums.ifPresent(options -> c.put(KEY_ENUM_PROP, Option.toJson(options)));
        this.fieldExtraDescs.put(fieldName, props);
        return props;
    }


}
