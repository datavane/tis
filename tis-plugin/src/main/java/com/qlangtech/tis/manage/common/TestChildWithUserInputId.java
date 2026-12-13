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

package com.qlangtech.tis.manage.common;

import com.alibaba.citrus.turbine.Context;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.TISExtension;
import com.qlangtech.tis.plugin.IPluginStore;
import com.qlangtech.tis.plugin.MultiDescribleElementSetSelector;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.annotation.Validator;
import com.google.common.collect.Lists;
import com.qlangtech.tis.runtime.module.misc.IControlMsgHandler;
import com.qlangtech.tis.util.IPluginContext;
import com.qlangtech.tis.util.UploadPluginMeta;

import java.util.List;
import java.util.Optional;

/**
 * {@link UserProfile#children2} 的子表单行配置，开放集合（非枚举候选集）：
 * 用户点击「添加」直接进入空白行表单自行填写，element descriptor 无需实现
 * {@code getEnumableCandidateSet()}。
 * <p>
 * identity 字段 {@code username} 由用户手工输入（对比 {@link TestChild} 的枚举候选集模式）。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/13
 */
public class TestChildWithUserInputId implements Describable<TestChildWithUserInputId>, IPluginStore.MultiDescribleElement {

    /**
     * 用户输入的唯一标识，编辑模式下该字段自动锁定不可修改
     */
    @FormField(identity = true, ordinal = 0, type = FormFieldType.INPUTTEXT, validate = {Validator.require})
    public String username;

    /**
     * 年龄
     */
    @FormField(ordinal = 1, type = FormFieldType.INT_NUMBER, validate = {Validator.require})
    public Integer age;

    @Override
    public void manipuldateProcess(IPluginContext pluginContext, UploadPluginMeta pluginMeta, Optional<Context> context) {
        IPluginStore.MultiDescribleElement.super.manipuldateProcess(pluginContext, pluginMeta, context);
    }

    @Override
    public String identityValue() {
        return this.username;
    }

    @TISExtension
    public static class DftDescriptor extends MultiDescribleElementSetSelector.MultiDescribleElementDescriptor<TestChildWithUserInputId> {

        @Override
        public String getDisplayName() {
            return "TestChildWithUserInputId";
        }

        @Override
        public String shortComment() {
            return "用户输入ID子表单";
        }

        @Override
        public ViewStyle viewStyle() {
            return ViewStyle.Table;
        }



        @Override
        public List<ColConfig> colsConfig() {
            // Table 视图要求至少有一列 clickable：点击该列打开该行记录的编辑对话框
            return Lists.newArrayList(new ColConfig("username", 12).setClickable(), new ColConfig("age", 12));
        }
    }
}
