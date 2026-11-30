/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.qlangtech.tis.plugin.llm;

import com.qlangtech.tis.aiagent.llm.LLMOptionParams;
import com.qlangtech.tis.aiagent.llm.TISJsonSchema;
import com.qlangtech.tis.extension.IPropertyType;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.extension.impl.XmlFile;
import com.qlangtech.tis.manage.common.HttpUtils;
import com.qlangtech.tis.manage.common.Option;
import com.qlangtech.tis.plugin.llm.impl.openai.GPT6AstraModel;
import com.qlangtech.tis.plugin.llm.impl.openai.GPT6LunaModel;
import com.qlangtech.tis.plugin.llm.impl.openai.OpenAIModel;
import com.qlangtech.tis.plugin.llm.impl.openai.OpenAIModel.ReasoningEffort;
import com.qlangtech.tis.plugin.llm.impl.qwen.sampling.TemperatureSampling;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * OpenAIProvider 模型多态（OpenAIModel 嵌套 Describable）单元测试<br/>
 * 对应 issue #516：gpt-6-astra 不支持 none 档（实测 HTTP 400），model 与 reasoningEffort
 * 强相关——候选裁剪在各子类 .json 资源中完成，请求构造随模型多态分发
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/29
 */
public class TestOpenAIProvider {

    private OpenAIProvider createProvider(OpenAIModel model) {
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

    private OpenAIProvider createLunaProvider() {
        return createProvider(new GPT6LunaModel());
    }

    private OpenAIProvider createAstraProvider() {
        return createProvider(new GPT6AstraModel());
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
     * Luna 默认档：不发 reasoning_effort（走服务端默认档），剔除 temperature/top_p
     */
    @Test
    public void testGPT6DftEffortRemoveSampling() {
        OpenAIProvider provider = createLunaProvider();
        provider.model.reasoningEffort = ReasoningEffort.dft;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertFalse(containsKey(postParams, "temperature"));
        assertFalse(containsKey(postParams, "top_p"));
        assertFalse(containsKey(postParams, "reasoning_effort"));
    }

    /**
     * Luna none 档：显式发 reasoning_effort=none，保留 sampling（采样在 GPT-6 下唯一合法形态）
     */
    @Test
    public void testGPT6NoneEffortKeepSampling() {
        OpenAIProvider provider = createLunaProvider();
        provider.model.reasoningEffort = ReasoningEffort.none;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertTrue(containsKey(postParams, "temperature"));
        assertTrue(containsKey(postParams, "reasoning_effort"));
        Optional<HttpUtils.PostParam> effort = postParams.stream()
                .filter((p) -> "reasoning_effort".equals(p.getKey())).findFirst();
        assertEquals("none", effort.get().getRawVal());
    }

    /**
     * Luna low/medium/high 档：发对应 reasoning_effort，剔除 temperature/top_p
     */
    @Test
    public void testGPT6ExplicitEffortRemoveSampling() {
        for (ReasoningEffort effort : new ReasoningEffort[]{
                ReasoningEffort.low, ReasoningEffort.medium, ReasoningEffort.high}) {
            OpenAIProvider provider = createLunaProvider();
            provider.model.reasoningEffort = effort;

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
     * Luna reasoningEffort 为 null（反序列化兜底场景）：按 dft 档处理
     */
    @Test
    public void testGPT6NullEffortFallbackDft() {
        OpenAIProvider provider = createLunaProvider();
        provider.model.reasoningEffort = null;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertFalse(containsKey(postParams, "temperature"));
        assertFalse(containsKey(postParams, "reasoning_effort"));
    }

    /**
     * Astra 各档位（low/medium/high/xhigh）：恒剔采样 + 显式发送对应 reasoning_effort；
     * astra 不支持 none（OpenAI 实测 400），故无 none 档用例
     */
    @Test
    public void testAstraEffortPins() {
        for (ReasoningEffort effort : new ReasoningEffort[]{
                ReasoningEffort.low, ReasoningEffort.medium, ReasoningEffort.high, ReasoningEffort.xhigh}) {
            OpenAIProvider provider = createAstraProvider();
            provider.model.reasoningEffort = effort;

            List<HttpUtils.PostParam> postParams = buildPostParams(provider);
            assertEquals("gpt-6-astra", provider.getModel());
            assertFalse("档位 " + effort.name() + " 不应携带 temperature", containsKey(postParams, "temperature"));
            assertFalse(containsKey(postParams, "top_p"));
            Optional<HttpUtils.PostParam> sent = postParams.stream()
                    .filter((p) -> "reasoning_effort".equals(p.getKey())).findFirst();
            assertTrue("档位 " + effort.name() + " 应携带 reasoning_effort", sent.isPresent());
            assertEquals(effort.name(), sent.get().getRawVal());
        }
    }

    /**
     * Astra reasoningEffort 为 null（兜底场景）：按 medium 档处理（与其 json dftVal 同值）
     */
    @Test
    public void testAstraNullEffortFallbackMedium() {
        OpenAIProvider provider = createAstraProvider();
        provider.model.reasoningEffort = null;

        List<HttpUtils.PostParam> postParams = buildPostParams(provider);
        assertFalse(containsKey(postParams, "temperature"));
        Optional<HttpUtils.PostParam> sent = postParams.stream()
                .filter((p) -> "reasoning_effort".equals(p.getKey())).findFirst();
        assertTrue(sent.isPresent());
        assertEquals("medium", sent.get().getRawVal());
    }

    /**
     * token 上限参数随模型多态分发：luna/astra 均发 max_completion_tokens
     * （GPT-6 系列拒绝 max_tokens，HTTP 400 unsupported_parameter），不发送 max_tokens
     */
    @Test
    public void testTokenLimitParamDispatch() {
        for (OpenAIModel model : List.of(new GPT6LunaModel(), new GPT6AstraModel())) {
            OpenAIProvider provider = createProvider(model);
            List<HttpUtils.PostParam> postParams = new ArrayList<>();
            provider.addMaxTokenParam(postParams);
            assertFalse(provider.getModel() + " 不应携带 max_tokens", containsKey(postParams, "max_tokens"));
            Optional<HttpUtils.PostParam> sent = postParams.stream()
                    .filter((p) -> "max_completion_tokens".equals(p.getKey())).findFirst();
            assertTrue(provider.getModel() + " 应携带 max_completion_tokens", sent.isPresent());
            assertEquals(Integer.valueOf(16384), sent.get().getRawVal());
        }
    }

    /**
     * XStream round-trip：model 嵌套元素按 impl（FQCN）还原为具体子类，reasoningEffort 保留
     */
    @Test
    public void testModelXStreamRoundTrip() {
        OpenAIProvider provider = createLunaProvider();
        provider.model.reasoningEffort = ReasoningEffort.high;

        String xml = XmlFile.DEFAULT_XSTREAM.toXML(provider);
        Object back = XmlFile.DEFAULT_XSTREAM.fromXML(xml);
        assertTrue("shall be OpenAIProvider", back instanceof OpenAIProvider);
        OpenAIProvider deserialized = (OpenAIProvider) back;
        assertTrue("model impl shall round-trip as GPT6LunaModel (by FQCN)",
                deserialized.model instanceof GPT6LunaModel);
        assertEquals("gpt-6-luna", deserialized.getModel());
        assertEquals(ReasoningEffort.high, deserialized.model.reasoningEffort);
    }

    /**
     * Luna 的 reasoningEffort 候选清单（GPT6LunaModel.json）：支持关闭推理，无 xhigh
     */
    @Test
    public void testLunaEffortCandidates() {
        assertCandidateVals(GPT6LunaModel.class, List.of("dft", "none", "low", "medium", "high"));
    }

    /**
     * Astra 的 reasoningEffort 候选清单（GPT6AstraModel.json）：
     * 仅 low/medium/high/xhigh（与 OpenAI 官方报错逐字对齐），不含 dft/none
     */
    @Test
    public void testAstraEffortCandidates() {
        assertCandidateVals(GPT6AstraModel.class, List.of("low", "medium", "high", "xhigh"));
    }

    /**
     * 候选断言：buildPropertyTypes 直构（不走 descriptor 扫描，无需线程上下文 / --add-opens），
     * 比照 TestPropertyType 范式；子类 json 的 enum 清单覆盖字段声明类的反射候选
     */
    private static void assertCandidateVals(Class<? extends OpenAIModel> modelClazz, List<String> expectedVals) {
        Map<String, IPropertyType> props = PropertyType.buildPropertyTypes(Optional.empty(), modelClazz);
        PropertyType effortProp = (PropertyType) props.get("reasoningEffort");
        assertTrue("reasoningEffort property shall exist in " + modelClazz.getSimpleName(), effortProp != null);
        List<String> vals = effortProp.getEnumPropOptions().stream()
                .map(Option::identityValue).collect(Collectors.toList());
        assertEquals(expectedVals, vals);
    }

    /**
     * 默认模型常量已切换为 gpt-6-luna（issue #516）；model 未装配时 getModel() 兜底 DEFAULT_MODEL
     */
    @Test
    public void testDefaultModelSwitched() {
        assertEquals("gpt-6-luna", OpenAIProvider.DEFAULT_MODEL);
        assertEquals("gpt-6-luna", new OpenAIProvider().getModel());
    }
}
