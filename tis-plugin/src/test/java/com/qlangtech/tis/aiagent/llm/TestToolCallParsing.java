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
import com.qlangtech.tis.plugin.llm.OpenAIProvider;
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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * step-03: tool_calls 响应解析测试。
 *
 * <p>三层验证：
 * <ol>
 *   <li>{@code LLMProvider.parseToolCalls} 静态助手（含畸形输入容错）</li>
 *   <li>{@code ToolCallResult} 构造防护</li>
 *   <li>{@code OpenAIProvider.processResponseJson} 全链路（HttpServer 喂固定响应，
 *       断言 LLMResponse.toolCalls 字段填充）</li>
 * </ol>
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class TestToolCallParsing {

    private static final Logger logger = LoggerFactory.getLogger(TestToolCallParsing.class);

    private static final String TOOL_CALL_RESPONSE = "{"
            + "\"choices\":[{"
            + "  \"message\":{"
            + "    \"role\":\"assistant\","
            + "    \"content\":null,"
            + "    \"tool_calls\":["
            + "      {\"id\":\"call_001\",\"type\":\"function\","
            + "       \"function\":{\"name\":\"get_widget_schema\",\"arguments\":\"{\\\"impl\\\":\\\"com.example.Foo\\\"}\"}},"
            + "      {\"id\":\"call_002\",\"type\":\"function\","
            + "       \"function\":{\"name\":\"get_variable_schema\",\"arguments\":\"{}\"}}"
            + "    ]"
            + "  },\"finish_reason\":\"tool_calls\""
            + "}],"
            + "\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5}}";

    private static final String PLAIN_RESPONSE = "{"
            + "\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"最终回答\"},"
            + "\"finish_reason\":\"stop\"}],"
            + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1}}";

    private static HttpServer server;
    private static String cannedResponse;

    @BeforeClass
    public static void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] resp = (cannedResponse == null ? PLAIN_RESPONSE : cannedResponse)
                    .getBytes(StandardCharsets.UTF_8);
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

    // ──────────────────────── parseToolCalls 静态助手 ────────────────────────

    @Test
    public void testParseToolCallsNormal() {
        JSONObject respJson = JSONObject.parseObject(TOOL_CALL_RESPONSE);
        List<ToolCallResult> calls = LLMProvider.parseToolCalls(respJson);

        Assert.assertEquals(2, calls.size());

        ToolCallResult first = calls.get(0);
        Assert.assertEquals("call_001", first.getId());
        Assert.assertEquals("get_widget_schema", first.getName());
        Assert.assertEquals("{\"impl\":\"com.example.Foo\"}", first.getArguments());

        ToolCallResult second = calls.get(1);
        Assert.assertEquals("call_002", second.getId());
        Assert.assertEquals("get_variable_schema", second.getName());
        Assert.assertEquals("\"{}\" 是合法的空参数对象", "{}", second.getArguments());
    }

    @Test
    public void testParseToolCallsNullSafe() {
        // null 输入
        Assert.assertTrue(LLMProvider.parseToolCalls(null).isEmpty());
        // 无 choices
        Assert.assertTrue(LLMProvider.parseToolCalls(new JSONObject()).isEmpty());
        // choices 空数组
        JSONObject noChoice = new JSONObject();
        noChoice.put("choices", new JSONArray());
        Assert.assertTrue(LLMProvider.parseToolCalls(noChoice).isEmpty());
        // message 缺失
        JSONObject noMessage = JSONObject.parseObject("{\"choices\":[{}]}");
        Assert.assertTrue(LLMProvider.parseToolCalls(noMessage).isEmpty());
        // 无 tool_calls（普通回答）
        JSONObject plain = JSONObject.parseObject(PLAIN_RESPONSE);
        Assert.assertTrue("普通响应解析结果为空且不抛异常", LLMProvider.parseToolCalls(plain).isEmpty());
        // tool_calls 空数组
        JSONObject emptyCalls = JSONObject.parseObject(
                "{\"choices\":[{\"message\":{\"tool_calls\":[]}}]}");
        Assert.assertTrue(LLMProvider.parseToolCalls(emptyCalls).isEmpty());
    }

    @Test
    public void testParseToolCallsMalformedItems() {
        // 畸形项：缺 function / 缺 name —— 跳过不抛异常
        String malformed = "{\"choices\":[{\"message\":{\"tool_calls\":["
                + "{\"id\":\"call_1\"},"                              // 缺 function
                + "{\"id\":\"call_2\",\"function\":{\"arguments\":\"{}\"}},"  // 缺 name
                + "{\"id\":\"call_3\",\"type\":\"function\","
                + "  \"function\":{\"name\":\"ok_tool\",\"arguments\":\"x\"}}"
                + "]}}]}";
        List<ToolCallResult> calls = LLMProvider.parseToolCalls(JSONObject.parseObject(malformed));
        Assert.assertEquals("畸形项跳过，只保留合法项", 1, calls.size());
        Assert.assertEquals("ok_tool", calls.get(0).getName());
        Assert.assertEquals("call_3", calls.get(0).getId());
    }

    // ──────────────────────── ToolCallResult 构造防护 ────────────────────────

    @Test
    public void testToolCallResultGuards() {
        try {
            new ToolCallResult("id", null, "{}");
            Assert.fail("name blank 应抛异常");
        } catch (IllegalArgumentException e) {
            // expected
        }
        ToolCallResult call = new ToolCallResult(null, "tool", null);
        Assert.assertEquals("id null 归一空串", "", call.getId());
        Assert.assertEquals("arguments null 归一空串", "", call.getArguments());
        Assert.assertTrue(call.toString().contains("tool"));
    }

    // ──────────────────────── OpenAIProvider 全链路 ────────────────────────

    private static class StubOpenAIProvider extends OpenAIProvider {
        final URL apiUrl;

        StubOpenAIProvider(URL apiUrl) {
            this.apiUrl = apiUrl;
            this.printLog = false;
            this.maxRetry = 0;
            this.readTimeout = java.time.Duration.ofSeconds(10);
            this.apiKey = "stub-key";
            this.maxTokens = 1024;
        }

        @Override
        protected URL getApiUrl() {
            return apiUrl;
        }

        @Override
        public LLMProvider createConfigInstance() {
            return new StubOpenAIProvider(getApiUrl());
        }
    }

    private static LLMProvider.LLMResponse callViaOpenAI(LLMOptionParams params) throws Exception {
        URL url = new URL("http://localhost:" + server.getAddress().getPort() + "/v1/chat/completions");
        StubOpenAIProvider provider = new StubOpenAIProvider(url);
        return provider.chat(IAgentContext.createNull(), new UserPrompt("test", "test prompt"),
                List.of("system"), true, TISJsonSchema.off(), params);
    }

    @Test
    public void testOpenAIProviderPlainResponse_NoToolCalls() throws Exception {
        cannedResponse = PLAIN_RESPONSE;
        LLMProvider.LLMResponse resp = callViaOpenAI(new LLMOptionParams());
        Assert.assertTrue(resp.isSuccess());
        Assert.assertEquals("最终回答", resp.getContent());
        Assert.assertFalse("普通回答无 tool_calls", resp.hasToolCalls());
        Assert.assertTrue(resp.getToolCalls().isEmpty());
    }

    @Test
    public void testOpenAIProviderToolCallResponse_FullChain() throws Exception {
        cannedResponse = TOOL_CALL_RESPONSE;
        LLMProvider.LLMResponse resp = callViaOpenAI(new LLMOptionParams());
        Assert.assertTrue("tool_calls 响应应视为成功（等待业务执行 tool）", resp.isSuccess());
        Assert.assertTrue("应解析出 tool_calls", resp.hasToolCalls());
        Assert.assertEquals(2, resp.getToolCalls().size());
        Assert.assertEquals("get_widget_schema", resp.getToolCalls().get(0).getName());
        Assert.assertEquals("call_001", resp.getToolCalls().get(0).getId());
        Assert.assertEquals("{\"impl\":\"com.example.Foo\"}", resp.getToolCalls().get(0).getArguments());
    }
}
