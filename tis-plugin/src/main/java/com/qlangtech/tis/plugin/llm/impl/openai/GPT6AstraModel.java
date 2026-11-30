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
 * GPT-6 Astra（推理模型）<br/>
 * OpenAI 官方 astra 仅支持 low/medium/high/xhigh，实测 none 报 400，
 * 候选裁剪在 {@code GPT6AstraModel.json} 的 "enum" 清单中完成
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class GPT6AstraModel extends OpenAIModel {

    @Override
    public String getModelId() {
        return "gpt-6-astra";
    }

    @Override
    public void appendModelParams(List<HttpUtils.PostParam> postParams) {
        // astra 无 dft/none 档（json 候选已裁剪），恒走「剔采样 + 显式发送档位」；
        // null 兜底 medium（与 GPT6AstraModel.json 的 dftVal 同值）
        appendEffortWithSamplingRemoved(postParams,
                (this.reasoningEffort != null) ? this.reasoningEffort : ReasoningEffort.medium);
    }

    @TISExtension
    public static class DefaultDesc extends Descriptor<OpenAIModel> implements DescriptorUseableShortComment {
        @Override
        public String getDisplayName() {
            return "GPT-6 Astra（推理模型）";
        }

        @Override
        public String shortComment() {
            return "推理模型，reasoning effort 仅支持 low/medium/high/xhigh（不支持关闭推理）";
        }
    }
}
