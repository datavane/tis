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
 * distributed under the License is distributed in an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.qlangtech.tis.plugin.llm;

import com.qlangtech.tis.aiagent.llm.LLMOptionParams;
import com.qlangtech.tis.aiagent.llm.TISJsonSchema;
import com.qlangtech.tis.manage.common.HttpUtils;
import com.qlangtech.tis.plugin.llm.impl.qwen.sampling.TemperatureSampling;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * OpenAIProvider GPT-6 reasoning effort 参数档位单元测试<br/>
 * 对应 issue #516：gpt-4o 于 2027-01-14 停服，默认模型切换 gpt-6-luna；
 * reasoning effort 非 none 时 OpenAI 拒绝 temperature / top_p（HTTP 400）
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/29
 */
public class TestOpenAIProvider {

    private OpenAIProvider createProvider(String model) {
        OpenAIProvider provider = new OpenAIProvider();
        provider.name = "test-openai";
        provider.apiKey = "test-api-key";
        provider.baseUrl = "https://api.openai.com";
        provider.model = model;
        provider.maxTokens = 16384;
        TemperatureSampling sampling = new TemperatureSampling();
        sampling.temperature = 0.7f;
        provider.sampling = sampling;
        return provider;
    }

    /**
     * 模拟基类 chat() 的参数写入顺序：先 sampling 后 addCustomizeParams
     */
    private List<HttpUtils.PostParam> buildPostParams(OpenAIProvider provider) {
        List<HttpUtils.PostParam> postParams = new ArrayList<>();
        postParams.add(new HttpUtils.PostParam("model", provider.getModel()));
        postParams.add(new HttpUtils.PostParam("temperature", 0.7f));
        provider.addCustomizeParams(TISJsonSchema.off(), new ArrayList<>(),
                new LLMOptionParams(), postParams);
        return postParams;
    }

    private static boolean containsKey(List<HttpUtils.PostParam> postParams, String key) {
        return postParams.stream().anyMatch((p) -> key.equals(p.getKey()));
    }

    /**
     * GPT-6 默认档：不发 reasoning_effort（走服务端默认档），剔除 temperature/top_p
     */
    @Test
    public void testGPT6DftEffortRemoveSampling() {
        OpenAIProvider provider = createProvider("gpt-6-luna");
        provider.reasoningEffort = OpenAIProvider.ReasoningEffort.dft;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertFalse(containsKey(postParams, "temperature"));
        assertFalse(containsKey(postParams, "top_p"));
        assertFalse(containsKey(postParams, "reasoning_effort"));
    }

    /**
     * GPT-6 none 档：显式发 reasoning_effort=none，保留 sampling（采样在 GPT-6 下唯一合法形态）
     */
    @Test
    public void testGPT6NoneEffortKeepSampling() {
        OpenAIProvider provider = createProvider("gpt-6-luna");
        provider.reasoningEffort = OpenAIProvider.ReasoningEffort.none;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertTrue(containsKey(postParams, "temperature"));
        assertTrue(containsKey(postParams, "reasoning_effort"));
        Optional<HttpUtils.PostParam> effort = postParams.stream()
                .filter((p) -> "reasoning_effort".equals(p.getKey())).findFirst();
        assertEquals("none", effort.get().getRawVal());
    }

    /**
     * GPT-6 low/medium/high 档：发对应 reasoning_effort，剔除 temperature/top_p
     */
    @Test
    public void testGPT6ExplicitEffortRemoveSampling() {
        for (OpenAIProvider.ReasoningEffort effort : new OpenAIProvider.ReasoningEffort[]{
                OpenAIProvider.ReasoningEffort.low, OpenAIProvider.ReasoningEffort.medium,
                OpenAIProvider.ReasoningEffort.high}) {
            OpenAIProvider provider = createProvider("gpt-6-luna");
            provider.reasoningEffort = effort;

            List<HttpUtils.PostParam> postParams = buildPostParams(provider);
            assertFalse("档位 " + effort.name() + " 不应携带 temperature", containsKey(postParams, "temperature"));
            assertFalse(containsKey(postParams, "top_p"));
            assertTrue("档位 " + effort.name() + " 应携带 reasoning_effort", containsKey(postParams, "reasoning_effort"));
            Optional<HttpUtils.PostParam> sent = postParams.stream()
                    .filter((p) -> "reasoning_effort".equals(p.getKey())).findFirst();
            assertEquals(effort.name(), sent.get().getRawVal());
        }
    }

    /**
     * reasoningEffort 为 null（存量落盘实例反序列化场景）：按 dft 档处理
     */
    @Test
    public void testGPT6NullEffortFallbackDft() {
        OpenAIProvider provider = createProvider("gpt-6-luna");
        provider.reasoningEffort = null;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertFalse(containsKey(postParams, "temperature"));
        assertFalse(containsKey(postParams, "reasoning_effort"));
    }

    /**
     * 旧模型（存量 gpt-4.1 等落盘实例）：不走 GPT-6 分支，采样参数照发行为不变
     */
    @Test
    public void testLegacyModelSamplingUnchanged() {
        OpenAIProvider provider = createProvider("gpt-4.1");
        provider.reasoningEffort = OpenAIProvider.ReasoningEffort.high;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertTrue(containsKey(postParams, "temperature"));
        assertFalse(containsKey(postParams, "reasoning_effort"));
    }

    /**
     * GPT-6 系列：发送 max_completion_tokens，不发送 max_tokens（后者会被 OpenAI 以 HTTP 400 拒绝）
     */
    @Test
    public void testGPT6SendsMaxCompletionTokens() {
        for (String model : new String[]{"gpt-6-luna", "gpt-6-astra"}) {
            OpenAIProvider provider = createProvider(model);
            List<HttpUtils.PostParam> postParams = new ArrayList<>();
            provider.addMaxTokenParam(postParams);
            assertFalse(model + " 不应携带 max_tokens", containsKey(postParams, "max_tokens"));
            Optional<HttpUtils.PostParam> sent = postParams.stream()
                    .filter((p) -> "max_completion_tokens".equals(p.getKey())).findFirst();
            assertTrue(model + " 应携带 max_completion_tokens", sent.isPresent());
            assertEquals(Integer.valueOf(16384), sent.get().getRawVal());
        }
    }

    /**
     * 旧模型（存量 gpt-4.1 等落盘实例）：仍发送 max_tokens，行为不变
     */
    @Test
    public void testLegacyModelKeepsMaxTokens() {
        OpenAIProvider provider = createProvider("gpt-4.1");
        List<HttpUtils.PostParam> postParams = new ArrayList<>();
        provider.addMaxTokenParam(postParams);
        assertTrue(containsKey(postParams, "max_tokens"));
        assertFalse(containsKey(postParams, "max_completion_tokens"));
    }

    /**
     * 默认模型常量已切换为 gpt-6-luna（issue #516）
     */
    @Test
    public void testDefaultModelSwitched() {
        assertEquals("gpt-6-luna", OpenAIProvider.DEFAULT_MODEL);
        assertEquals("gpt-6-luna", new OpenAIProvider().getModel());
    }
}
