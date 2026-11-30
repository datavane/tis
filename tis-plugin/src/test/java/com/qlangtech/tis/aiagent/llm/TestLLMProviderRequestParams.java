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
package com.qlangtech.tis.aiagent.llm;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.aiagent.core.IAgentContext;
import com.qlangtech.tis.manage.common.ConfigFileContext;
import com.qlangtech.tis.manage.common.HttpUtils;
import com.qlangtech.tis.plugin.llm.TokenUsageSummary;
import com.sun.net.httpserver.HttpServer;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * step-02: LLMProvider 请求侧扩展测试。
 *
 * <p>两条路径：
 * <ol>
 *   <li>同包直测 {@code addToolsParams} / {@code addMessageHistory} 两个新 protected 方法</li>
 *   <li>本地 HttpServer 捕获真实请求体，全链路验证 chat() 组装</li>
 * </ol>
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class TestLLMProviderRequestParams {

    private static final Logger logger = LoggerFactory.getLogger(TestLLMProviderRequestParams.class);

    private static final String FIXED_RESPONSE = "{\"choices\":[{\"message\":{\"role\":\"assistant\","
            + "\"content\":\"ok\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1}}";

    private static HttpServer server;
    private static final AtomicReference<String> lastRequestBody = new AtomicReference<>();

    @BeforeClass
    public static void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            lastRequestBody.set(new String(body, StandardCharsets.UTF_8));
            byte[] resp = FIXED_RESPONSE.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();
    }

    @AfterClass
    public static void teardown() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ──────────────────────── 打桩 Provider ────────────────────────

    private static class StubProvider extends LLMProvider {

        final URL apiUrl;

        StubProvider(URL apiUrl) {
            this.apiUrl = apiUrl;
            this.printLog = false; // 避免默认 null 拆箱 NPE
            this.maxRetry = 0;
            this.readTimeout = java.time.Duration.ofSeconds(10);
        }

        @Override
        protected Logger getLogger() {
            return logger;
        }

        @Override
        protected Integer getMaxTokens() {
            return 1024;
        }

        @Override
        protected void addCustomizeParams(ITISJsonSchema jsonOutput, List<String> systemPrompt,
                                          LLMOptionParams params, List<HttpUtils.PostParam> postParams) {
            // 最小实现：什么都不加
        }

        @Override
        protected TokenUsageSummary getTokenUsageSummary(JSONObject responseJson) {
            return null;
        }

        @Override
        protected boolean processResponseJson(LLMResponse response, JSONObject responseJson) {
            response.setModel("stub-model");
            return true;
        }

        @Override
        protected StringBuilder getResponseBodyContent(JSONObject responseJson) {
            JSONArray choices = responseJson.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            return new StringBuilder(choices.getJSONObject(0).getJSONObject("message").getString("content"));
        }

        @Override
        protected Consumer<JSONObject> getDeltaContentConsumer(LLMOptionParams params) {
            return (data) -> {
            };
        }

        @Override
        protected void processErrorResponseBody(int status, java.io.IOException e, JSONObject errBody) {
        }

        @Override
        protected List<ConfigFileContext.Header> appendHeaders() {
            return Collections.emptyList();
        }

        @Override
        protected URL getApiUrl() {
            return apiUrl;
        }

        @Override
        protected String getModel() {
            return "stub-model";
        }

        @Override
        public String getProviderName() {
            return "stub";
        }

        @Override
        public String identityValue() {
            return "stub_provider";
        }

        @Override
        public LLMProvider createConfigInstance() {
            return new StubProvider(getApiUrl());
        }

        @Override
        public boolean isAvailable() {
            return true;
        }
    }

    private static LLMProvider.LLMResponse callChat(LLMOptionParams params) {
        StubProvider provider = new StubProvider(addr2Url(server.getAddress()));
        UserPrompt prompt = new UserPrompt("test", "test prompt");
        return provider.chat(IAgentContext.createNull(), prompt,
                List.of("system prompt"), true, TISJsonSchema.off(), params);
    }

    private static URL addr2Url(InetSocketAddress addr) {
        try {
            return new URL("http://localhost:" + addr.getPort() + "/v1/chat/completions");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static JSONObject parseLastRequest() {
        return JSONObject.parseObject(lastRequestBody.get());
    }

    private static HttpUtils.PostParam findParam(List<HttpUtils.PostParam> params, String key) {
        return params.stream().filter((p) -> p.getKey().equals(key)).findFirst().orElse(null);
    }

    // ──────────────────────── 同包直测 ────────────────────────

    @Test
    public void testAddToolsParamsEmpty() {
        StubProvider provider = new StubProvider(null);
        List<HttpUtils.PostParam> postParams = new ArrayList<>();
        provider.addToolsParams(new LLMOptionParams(), postParams);
        Assert.assertTrue("tools 为空时不写任何键", postParams.isEmpty());
    }

    @Test
    public void testAddToolsParamsNonEmpty() {
        StubProvider provider = new StubProvider(null);
        List<HttpUtils.PostParam> postParams = new ArrayList<>();

        LLMOptionParams params = new LLMOptionParams();
        params.setTools(List.of(
                LLMTool.singleStringParam("get_widget_schema", "获取 schema", "impl", "FQCN")));

        provider.addToolsParams(params, postParams);

        HttpUtils.PostParam toolsParam = findParam(postParams, "tools");
        Assert.assertNotNull("应下发 tools", toolsParam);
        JSONArray tools = (JSONArray) toolsParam.getRawVal();
        Assert.assertEquals(1, tools.size());
        JSONObject tool = tools.getJSONObject(0);
        Assert.assertEquals("function", tool.getString("type"));
        Assert.assertEquals("get_widget_schema", tool.getJSONObject("function").getString("name"));

        HttpUtils.PostParam choiceParam = findParam(postParams, "tool_choice");
        Assert.assertNotNull("应下发 tool_choice", choiceParam);
        Assert.assertEquals("auto", choiceParam.getValue());
    }

    @Test
    public void testAddMessageHistoryEmpty() {
        StubProvider provider = new StubProvider(null);
        List<HttpUtils.PostParam> postParams = new ArrayList<>();

        LLMOptionParams params = new LLMOptionParams();
        // null 与空列表两种情况
        Assert.assertFalse(provider.addMessageHistory(params, postParams));
        params.setMessageHistory(Collections.emptyList());
        Assert.assertFalse(provider.addMessageHistory(params, postParams));
        Assert.assertTrue("历史为空时不写任何键", postParams.isEmpty());
    }

    @Test
    public void testAddMessageHistoryNonEmpty() {
        StubProvider provider = new StubProvider(null);
        List<HttpUtils.PostParam> postParams = new ArrayList<>();

        JSONObject sysMsg = new JSONObject();
        sysMsg.put("role", "system");
        sysMsg.put("content", "sys");
        JSONObject toolResultMsg = new JSONObject();
        toolResultMsg.put("role", "tool");
        toolResultMsg.put("tool_call_id", "call_1");
        toolResultMsg.put("content", "result");

        LLMOptionParams params = new LLMOptionParams();
        params.setMessageHistory(List.of(sysMsg, toolResultMsg));

        Assert.assertTrue("历史非空返回 true", provider.addMessageHistory(params, postParams));

        HttpUtils.PostParam messagesParam = findParam(postParams, "messages");
        Assert.assertNotNull(messagesParam);
        JSONArray messages = (JSONArray) messagesParam.getRawVal();
        Assert.assertEquals(2, messages.size());
        Assert.assertEquals("tool", messages.getJSONObject(1).getString("role"));
    }

    // ──────────────────────── 全链路（HttpServer 捕获请求体） ────────────────────────

    @Test
    public void testChatWithoutTools_RequestBodyUnchanged() {
        // 不设 tools：请求体只有 model / max_tokens / messages（行为回归）
        LLMProvider.LLMResponse resp = callChat(new LLMOptionParams());
        Assert.assertTrue(resp.isSuccess());
        Assert.assertEquals("ok", resp.getContent());

        JSONObject reqBody = parseLastRequest();
        Assert.assertEquals("stub-model", reqBody.getString("model"));
        Assert.assertNull("tools 为空时请求体不含 tools 键", reqBody.getJSONArray("tools"));
        Assert.assertNull("请求体不含 tool_choice 键", reqBody.getString("tool_choice"));

        JSONArray messages = reqBody.getJSONArray("messages");
        Assert.assertEquals("走原有单条构造：1 system + 1 user", 2, messages.size());
        Assert.assertEquals("system", messages.getJSONObject(0).getString("role"));
        Assert.assertEquals("user", messages.getJSONObject(1).getString("role"));
    }

    @Test
    public void testChatWithTools_FullRequest() {
        LLMOptionParams params = new LLMOptionParams();
        params.setTools(List.of(
                LLMTool.singleStringParam("get_widget_schema", "获取 schema", "impl", "FQCN"),
                LLMTool.singleStringParam("get_variable_schema", "获取 schema", "impl", "FQCN")));

        LLMProvider.LLMResponse resp = callChat(params);
        Assert.assertTrue(resp.isSuccess());

        JSONObject reqBody = parseLastRequest();
        JSONArray tools = reqBody.getJSONArray("tools");
        Assert.assertNotNull("全链路请求体应含 tools", tools);
        Assert.assertEquals(2, tools.size());
        Assert.assertEquals("get_widget_schema",
                tools.getJSONObject(0).getJSONObject("function").getString("name"));
        Assert.assertEquals("get_variable_schema",
                tools.getJSONObject(1).getJSONObject("function").getString("name"));
        Assert.assertEquals("auto", reqBody.getString("tool_choice"));
    }

    @Test
    public void testChatWithMessageHistory_FullRequest() {
        // tool 循环场景：完整历史透传，跳过 addMessage 单条构造
        JSONObject sysMsg = new JSONObject();
        sysMsg.put("role", "system");
        sysMsg.put("content", "system prompt");

        JSONObject assistantMsg = new JSONObject();
        assistantMsg.put("role", "assistant");
        assistantMsg.put("content", null);

        JSONObject toolCall = new JSONObject();
        toolCall.put("id", "call_abc");
        toolCall.put("type", "function");
        JSONObject fn = new JSONObject();
        fn.put("name", "get_widget_schema");
        fn.put("arguments", "{\"impl\":\"com.example.Foo\"}");
        toolCall.put("function", fn);
        assistantMsg.put("tool_calls", Collections.singletonList(toolCall));

        JSONObject toolMsg = new JSONObject();
        toolMsg.put("role", "tool");
        toolMsg.put("tool_call_id", "call_abc");
        toolMsg.put("content", "{\"schema\":\"...\"}");

        LLMOptionParams params = new LLMOptionParams();
        params.setMessageHistory(List.of(sysMsg, assistantMsg, toolMsg));

        LLMProvider.LLMResponse resp = callChat(params);
        Assert.assertTrue(resp.isSuccess());

        JSONObject reqBody = parseLastRequest();
        JSONArray messages = reqBody.getJSONArray("messages");
        Assert.assertEquals("历史原样透传（1 system + 1 assistant(tool_calls) + 1 tool）",
                3, messages.size());
        Assert.assertEquals("assistant", messages.getJSONObject(1).getString("role"));
        Assert.assertNotNull(messages.getJSONObject(1).getJSONArray("tool_calls"));
        Assert.assertEquals("tool", messages.getJSONObject(2).getString("role"));
        Assert.assertEquals("call_abc", messages.getJSONObject(2).getString("tool_call_id"));
    }
}
