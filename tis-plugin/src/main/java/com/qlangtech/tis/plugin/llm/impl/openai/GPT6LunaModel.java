/**
 * Licensed to the Apache Software Foundation (Apache Software
 * Foundation) under one or more contributor license agreements. See the
 * NOTICE file distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file to you under
 * the Apache License, Version 2.0 (the "License"); you may not use this
 * file except in compliance with the License. You may obtain a copy of
 * the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package com.qlangtech.tis.plugin.llm.impl.openai;

import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.DescriptorUseableShortComment;
import com.qlangtech.tis.extension.TISExtension;
import com.qlangtech.tis.manage.common.HttpUtils;
import com.qlangtech.tis.plugin.llm.impl.openai.OpenAIModel.ReasoningEffort;

import java.util.List;

/**
 * GPT-6 Luna（旗舰推理模型）<br/>
 * reasoning effort 支持 dft/none/low/medium/high，none 档显式关闭推理并保留采样参数；
 * 候选清单见 {@code GPT6LunaModel.json}
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class GPT6LunaModel extends OpenAIModel {

    @Override
    public String getModelId() {
        return "gpt-6-luna";
    }

    @Override
    public void appendModelParams(List<HttpUtils.PostParam> postParams) {
        ReasoningEffort effort = (this.reasoningEffort != null) ? this.reasoningEffort : ReasoningEffort.dft;
        if (ReasoningEffort.none == effort) {
            appendNoneEffortParam(postParams);
            return;
        }
        appendEffortWithSamplingRemoved(postParams, effort);
    }

    /**
     * descriptor 必须嵌套在具体子类中（Descriptor.getId() 按类名派生，放基类会撞号），
     * 先例：TemperatureSampling.DefaultDesc / TopPSampling.DefaultDesc
     */
    @TISExtension
    public static class DefaultDesc extends Descriptor<OpenAIModel> implements DescriptorUseableShortComment {
        @Override
        public String getDisplayName() {
            return "GPT-6 Luna（旗舰推理模型）";
        }

        @Override
        public String shortComment() {
            return "旗舰推理模型，reasoning effort 支持关闭推理（none 档保留采样）";
        }
    }
}
