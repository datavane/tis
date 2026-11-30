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

import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.DescriptorUseableShortComment;
import com.qlangtech.tis.manage.common.HttpUtils;
import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.plugin.annotation.FormFieldType;
import com.qlangtech.tis.plugin.annotation.Validator;

import java.util.List;
import java.util.Objects;

/**
 * OpenAI 模型抽象基类（嵌套多态 Describable，参考 {@code LLMProvider.sampling} 字段先例）<br/>
 * 每个具体模型对应一个子类，候选裁剪在各子类同名 .json 资源中完成
 * （PluginExtraProps.visitAncestorsClass 按 父类→子类 顺序合并，子类 json 同名 key 覆盖基类）。
 * <p>
 * 请求构造随模型多态分发：token 上限参数名、采样参数剔除、reasoning_effort
 * 的发送语义均由具体子类决定，消除 OpenAIProvider 中的 startsWith("gpt-6") 字符串分支。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public abstract class OpenAIModel implements Describable<OpenAIModel> {

    public static final String KEY_PARAM_TEMPERATURE = "temperature";
    public static final String KEY_PARAM_TOP_P = "top_p";
    public static final String KEY_PARAM_REASONING_EFFORT = "reasoning_effort";
    public static final String KEY_PARAM_MAX_TOKENS = "max_tokens";
    public static final String KEY_PARAM_MAX_COMPLETION_TOKENS = "max_completion_tokens";

    /**
     * 推理力度：GPT-6 系列为推理模型，reasoning effort 非 none 时
     * OpenAI 不允许请求携带 temperature / top_p（HTTP 400），
     * none 档是采样参数在 GPT-6 下唯一合法形态。
     * <p>
     * 常量集是 luna/astra 两子类候选的并集：
     * luna 支持 dft/none/low/medium/high；astra 仅支持 low/medium/high/xhigh
     * （OpenAI 官方 astra 模型页 reasoning.effort 从 low 起，实测 none 报 400）。
     * 候选裁剪在各子类 .json 资源的 "enum" 清单中完成
     * （&#64;EnumFormFieldType 静态谓词无法按子类区分，故走 json enum 显式清单）。
     */
    public enum ReasoningEffort implements DescriptorUseableShortComment {
        dft("默认"), none("关闭"), low("低"), medium("中"), high("高"), xhigh("超高");

        public final String label;

        ReasoningEffort(String label) {
            this.label = label;
        }

        @Override
        public String shortComment() {
            return this.label;
        }
    }

    /**
     * 推理力度，候选在各子类 .json 资源中按模型能力裁剪
     */
    @FormField(type = FormFieldType.ENUM, ordinal = 0, validate = {Validator.require})
    public ReasoningEffort reasoningEffort = ReasoningEffort.dft;

    /**
     * OpenAI API 侧的模型 ID（如 gpt-6-luna）
     */
    public abstract String getModelId();

    /**
     * token 上限参数名随模型分发：GPT-6 系列在 Chat Completions 接口只认
     * max_completion_tokens（max_tokens 被 HTTP 400 unsupported_parameter 拒绝，
     * 且该上限同时计入推理 token）。<br/>
     * 缺省实现面向 GPT-6（当前仅有的两个子类均为 GPT-6）；
     * 未来若引入非推理系列模型，覆写本方法回退 {@link #KEY_PARAM_MAX_TOKENS}。
     */
    public void appendTokenLimitParam(List<HttpUtils.PostParam> postParams, Integer maxTokens) {
        postParams.add(new HttpUtils.PostParam(KEY_PARAM_MAX_COMPLETION_TOKENS,
                Objects.requireNonNull(maxTokens, "maxTokens can not be null")));
    }

    /**
     * 模型专属请求参数：reasoning_effort 的发送语义 + 采样参数剔除，子类自行决定
     */
    public abstract void appendModelParams(List<HttpUtils.PostParam> postParams);

    /**
     * none 档：显式关闭推理，是采样参数在 GPT-6 下唯一合法形态 → 发 reasoning_effort=none，采样照发
     */
    protected final void appendNoneEffortParam(List<HttpUtils.PostParam> postParams) {
        postParams.add(new HttpUtils.PostParam(KEY_PARAM_REASONING_EFFORT, ReasoningEffort.none.name()));
    }

    /**
     * 非 none 档：OpenAI 拒绝 temperature / top_p（HTTP 400）→ 剔除采样参数；
     * dft 档不发送 reasoning_effort 走服务端默认档，其余档位显式发送
     */
    protected final void appendEffortWithSamplingRemoved(List<HttpUtils.PostParam> postParams,
                                                         ReasoningEffort effort) {
        ReasoningEffort e = (effort != null) ? effort : ReasoningEffort.dft;
        postParams.removeIf((param) -> KEY_PARAM_TEMPERATURE.equals(param.getKey())
                || KEY_PARAM_TOP_P.equals(param.getKey()));
        if (ReasoningEffort.dft != e) {
            postParams.add(new HttpUtils.PostParam(KEY_PARAM_REASONING_EFFORT, e.name()));
        }
    }
}
