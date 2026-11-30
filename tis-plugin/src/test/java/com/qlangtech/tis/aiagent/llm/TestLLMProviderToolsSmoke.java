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

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * step-04: chatWithTools 便捷入口 + 双轮 tool 循环冒烟。
 *
 * <p>场景（打桩，预置响应序列）：注册 get_current_time 工具，system prompt 要求
 * 回答时间问题前必须调用工具 ——
 * <ol>
 *   <li>第 1 轮：返回 tool_calls（get_current_time）</li>
 *   <li>业务侧执行 tool → assistant(tool_calls) + tool 结果消息追加进历史</li>
 *   <li>第 2 轮：模型结合工具结果给出最终回答（含 12:00）</li>
 * </ol>
 *
 * <p>验证点：循环终止条件、messageHistory 累积正确（第 2 轮请求体含第 1 轮的
 * tool_calls + tool 结果）、最终回答引用工具返回内容。
 *
 * <p><b>真实 Provider 冒烟</b>：本环境无已配置的 LLM Provider 实例，真实冒烟
 * 留待联调环境执行（方法 {@link #testRealProviderSmoke()}，以系统属性
 * {@code tis.llm.smoke=true} 显式开启，默认 Assume 跳过）。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class TestLLMProviderToolsSmoke {

    private static final Logger logger = LoggerFactory.getLogger(TestLLMProviderToolsSmoke.class);

    private static final String TOOL_TIME_RESULT = "2026-11-30 12:00:00";

    private static final String ROUND1_RESPONSE = "{"
            + "\"choices\":[{"
            + "  \"message\":{\"role\":\"assistant\",\"content\":null,\"tool_calls\":["
            + "    {\"id\":\"call_time_1\",\"type\":\"function\","
            + "     \"function\":{\"name\":\"get_current_time\",\"arguments\":\"{}\"}}"
            + "  ]},\"finish_reason\":\"tool_calls\""
            + "}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}";

    private static final String ROUND2_RESPONSE = "{"
            + "\"choices\":[{\"message\":{\"role\":\"assistant\","
            + "\"content\":\"根据工具查询结果，现在是 " + TOOL_TIME_RESULT + "。\"},"
            + "\"finish_reason\":\"stop\"}],"
            + "\"usage\":{\"prompt_tokens\":20,\"completion_tokens\":10}}";

    private static HttpServer server;
    /** 预置响应队列：每收到一个请求弹出一个响应 */
    private static final java.util.Deque<String> cannedResponses = new java.util.ArrayDeque<>();
    private static final AtomicReference<String> lastRequestBody = new AtomicReference<>();
    private static final AtomicInteger requestCount = new AtomicInteger();

    @BeforeClass
    public static void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            lastRequestBody.set(new String(body, StandardCharsets.UTF_8));
            requestCount.incrementAndGet();
            String resp = cannedResponses.poll();
            byte[] respBytes = (resp == null ? ROUND2_RESPONSE : resp).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, respBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(respBytes);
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

    private static class StubProvider extends LLMProvider {

        final URL apiUrl;

        StubProvider(URL apiUrl) {
            this.apiUrl = apiUrl;
            this.printLog = false;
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
        }

        @Override
        protected TokenUsageSummary getTokenUsageSummary(JSONObject responseJson) {
            return null;
        }

        @Override
        protected boolean processResponseJson(LLMResponse response, JSONObject responseJson) {
            response.setModel("stub-model");
            response.setToolCalls(parseToolCalls(responseJson));
            return true;
        }

        @Override
        protected StringBuilder getResponseBodyContent(JSONObject responseJson) {
            JSONArray choices = responseJson.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                return new StringBuilder();
            }
            String content = choices.getJSONObject(0).getJSONObject("message").getString("content");
            return new StringBuilder(content == null ? "" : content);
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

    // ──────────────────────── 消息组装助手单测 ────────────────────────

    @Test
    public void testAssistantToolCallsMsg() {
        List<ToolCallResult> calls = Arrays.asList(
                new ToolCallResult("call_1", "tool_a", "{\"x\":1}"),
                new ToolCallResult("call_2", "tool_b", "{}"));

        JSONObject msg = LLMProvider.assistantToolCallsMsg(calls);
        Assert.assertEquals("assistant", msg.getString("role"));
        Assert.assertNull(msg.get("content"));

        JSONArray toolCalls = msg.getJSONArray("tool_calls");
        Assert.assertEquals(2, toolCalls.size());
        JSONObject first = toolCalls.getJSONObject(0);
        Assert.assertEquals("call_1", first.getString("id"));
        Assert.assertEquals("function", first.getString("type"));
        Assert.assertEquals("tool_a", first.getJSONObject("function").getString("name"));
        Assert.assertEquals("{\"x\":1}", first.getJSONObject("function").getString("arguments"));
    }

    @Test
    public void testToolResultMsg() {
        JSONObject msg = LLMProvider.toolResultMsg("call_9", "result text");
        Assert.assertEquals("tool", msg.getString("role"));
        Assert.assertEquals("call_9", msg.getString("tool_call_id"));
        Assert.assertEquals("result text", msg.getString("content"));
    }

    // ──────────────────────── 双轮 tool 循环冒烟（打桩） ────────────────────────

    @Test
    public void testTwoRoundToolLoop() throws Exception {
        cannedResponses.clear();
        cannedResponses.add(ROUND1_RESPONSE);
        cannedResponses.add(ROUND2_RESPONSE);
        requestCount.set(0);
        lastRequestBody.set(null);

        URL url = new URL("http://localhost:" + server.getAddress().getPort() + "/v1/chat/completions");
        StubProvider provider = new StubProvider(url);

        // ══ 业务侧 tool 循环（WorkshopAIGenerator 的雏形）══
        // 无参工具：properties 为空对象（非 singleStringParam 的 required 形态）
        JSONObject noArgParams = new JSONObject();
        noArgParams.put("type", "object");
        noArgParams.put("properties", new JSONObject());
        LLMTool noArgTool = new LLMTool("get_current_time", "获取当前时间", noArgParams);

        List<JSONObject> history = new ArrayList<>();
        JSONObject sysMsg = new JSONObject();
        sysMsg.put("role", "system");
        sysMsg.put("content", "回答时间相关问题前必须调用 get_current_time 工具");
        history.add(sysMsg);
        JSONObject userMsg = new JSONObject();
        userMsg.put("role", "user");
        userMsg.put("content", "现在几点了？");
        history.add(userMsg);

        final int MAX_ROUNDS = 5;
        int rounds = 0;
        LLMProvider.LLMResponse resp;
        do {
            LLMOptionParams params = new LLMOptionParams();
            params.setTools(Collections.singletonList(noArgTool));
            params.setMessageHistory(new ArrayList<>(history));

            resp = provider.chatWithTools(IAgentContext.createNull(),
                    new UserPrompt("smoke", "现在几点了？"), List.of("system"), params);
            Assert.assertTrue("round" + rounds + " 调用应成功", resp.isSuccess());

            if (!resp.hasToolCalls()) {
                break;
            }
            // 执行 tool（此处为固定结果）并追加消息
            history.add(LLMProvider.assistantToolCallsMsg(resp.getToolCalls()));
            for (ToolCallResult call : resp.getToolCalls()) {
                Assert.assertEquals("get_current_time", call.getName());
                history.add(LLMProvider.toolResultMsg(call.getId(), TOOL_TIME_RESULT));
            }
            rounds++;
            Assert.assertTrue("超过最大轮次仍未收敛", rounds <= MAX_ROUNDS);
        } while (true);

        // ══ 断言 ══
        Assert.assertEquals("恰好两轮请求", 2, requestCount.get());
        Assert.assertFalse("第 2 轮模型给出最终回答", resp.hasToolCalls());
        Assert.assertNotNull(resp.getContent());
        Assert.assertTrue("最终回答应引用工具返回的时间: " + resp.getContent(),
                resp.getContent().contains("12:00"));

        // 第 2 轮请求体应包含完整历史（system + user + assistant(tool_calls) + tool 结果）
        JSONObject round2Req = JSONObject.parseObject(lastRequestBody.get());
        JSONArray messages = round2Req.getJSONArray("messages");
        Assert.assertEquals(4, messages.size());
        Assert.assertEquals("system", messages.getJSONObject(0).getString("role"));
        Assert.assertEquals("user", messages.getJSONObject(1).getString("role"));
        Assert.assertEquals("assistant", messages.getJSONObject(2).getString("role"));
        JSONArray r2Calls = messages.getJSONObject(2).getJSONArray("tool_calls");
        Assert.assertNotNull("assistant 消息应含 tool_calls", r2Calls);
        Assert.assertEquals("call_time_1", r2Calls.getJSONObject(0).getString("id"));
        Assert.assertEquals("tool", messages.getJSONObject(3).getString("role"));
        Assert.assertEquals("call_time_1", messages.getJSONObject(3).getString("tool_call_id"));
        Assert.assertEquals(TOOL_TIME_RESULT, messages.getJSONObject(3).getString("content"));

        // 第 2 轮请求也应携带 tools 声明
        Assert.assertNotNull("后续轮请求仍应携带 tools", round2Req.getJSONArray("tools"));
    }

    // ──────────────────────── 真实 Provider 冒烟（联调环境） ────────────────────────

    /**
     * 真实 Provider 冒烟：需联调环境（已配置 LLM Provider 实例 + 可访问外网）。
     * 显式以 {@code -Dtis.llm.smoke=true} 开启，默认跳过。
     */
    @Test
    public void testRealProviderSmoke() {
        org.junit.Assume.assumeTrue("联调环境专用（-Dtis.llm.smoke=true 开启）",
                Boolean.getBoolean("tis.llm.smoke"));
        // 联调环境下参照 LLMProviderTest 的 data() 加载真实 Provider 后执行
        // testTwoRoundToolLoop 相同的循环逻辑（tool 实现返回真实时间）。
        // 详见 step-04 文档；本环境无 provider 配置，Assume 跳过。
        throw new IllegalStateException("not implemented: 需联调环境，见方法 javadoc");
    }
}
