/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */
package com.qlangtech.tis.extension.model;

import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.DescriptorUseableShortComment;
import com.qlangtech.tis.extension.TISExtension;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.Validator;

/**
 * spike fixture（test 源码，不落 main）：concrete-extends-concrete 多态候选验证用。
 * 类层次刻意镜像 07a 设计 §3.2：抽象基类 + Pipeline/React 具体子类 + Auto 继承具体 React。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/11
 */
public class ExecutionModeSpikePlugin {

    /** 多态嵌套字段宿主（镜像 EnableChatBI.executionModeConfig 形态） */
    public static class Host implements Describable<Host> {

        /** 镜像 EnableChatBI.executionModeConfig：字段类型声明为抽象基类，TIS 自动检测为多态嵌套子表单 */
        @FormField(ordinal = 0, validate = {Validator.require})
        public ExecutionModeSpikeBase modeConfig;

        @TISExtension
        public static class DftDescriptor extends Descriptor<Host> {
        }
    }

    /** 镜像 ExecutionModeConfig 抽象基类 */
    public static abstract class ExecutionModeSpikeBase implements Describable<ExecutionModeSpikeBase> {
        public abstract String spikeMode();
    }

    /** 镜像 PipelineModeConfig：具体类，继承抽象基类（OpenAIModel 同款先例形态） */
    public static class PipelineMode extends ExecutionModeSpikeBase {
        @Override
        public String spikeMode() {
            return "pipeline";
        }

        @TISExtension
        public static class DftDesc extends Descriptor<PipelineMode> implements DescriptorUseableShortComment {
            @Override
            public String getDisplayName() {
                return "Pipeline";
            }

            @Override
            public String shortComment() {
                return "固定流水线";
            }
        }
    }

    /**
     * 镜像 ReactModeConfig：具体类 + agent 预算参数。两个参数都有默认值（json dftVal），
     * 供「父类 json 继承 / 子类 json 覆盖」断言用。
     */
    public static class ReactMode extends ExecutionModeSpikeBase {

        @FormField(ordinal = 1, validate = {Validator.require, Validator.integer})
        public Integer maxAgentTurns;

        @FormField(ordinal = 2, validate = {Validator.require, Validator.integer})
        public Integer maxSqlRuns;

        @Override
        public String spikeMode() {
            return "react";
        }

        @TISExtension
        public static class DftDesc extends Descriptor<ReactMode> implements DescriptorUseableShortComment {
            @Override
            public String getDisplayName() {
                return "ReAct";
            }

            @Override
            public String shortComment() {
                return "受限 ReAct";
            }
        }
    }

    /**
     * 镜像 AutoModeConfig：<b>具体类继承具体类</b>——本次 spike 的核心验证对象。
     * 自有 json（AutoMode.json）只覆盖 maxSqlRuns 的 dftVal=4，maxAgentTurns 落父类 ReactMode.json，
     * 验证「父类 json 继承 + 子类 json 覆盖」的两层合并语义。
     */
    public static class AutoMode extends ReactMode {

        @Override
        public String spikeMode() {
            return "auto";
        }

        @TISExtension
        public static class DftDesc extends Descriptor<AutoMode> implements DescriptorUseableShortComment {
            @Override
            public String getDisplayName() {
                return "Auto";
            }

            @Override
            public String shortComment() {
                return "流水线先行，失败升级（推荐）";
            }
        }
    }
}
