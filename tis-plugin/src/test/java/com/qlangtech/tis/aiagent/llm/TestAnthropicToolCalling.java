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
import com.qlangtech.tis.plugin.llm.AnthropicLLMProvider;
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
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * step-03 补充: Anthropic Messages API 的 tool calling 适配测试。
 *
 * <p>Anthropic 与 OpenAI 兼容族的协议差异点：
 * <ol>
 *   <li>请求侧 tools 格式：{name, description, input_schema}（非 function 包装）</li>
 *   <li>tool_choice：对象 {"type":"auto"}（非字符串）</li>
 *   <li>响应侧：content[] 中的 type:"tool_use" 块，input 是对象非字符串</li>
 * </ol>
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class TestAnthropicToolCalling {

    private static final Logger logger = LoggerFactory.getLogger(TestAnthropicToolCalling.class);

    /** Anthropic tool_use 响应（content 混合 text + tool_use 块） */
    private static final String TOOL_USE_RESPONSE = "{"
            + "\"id\":\"msg_001\","
            + "\"type\":\"message\","
            + "\"role\":\"assistant\","
            + "\"model\":\"claude-sonnet-4-6\","
            + "\"content\":["
            + "  {\"type\":\"text\",\"text\":\"我需要先查询 schema。\"},"
            + "  {\"type\":\"tool_use\",\"id\":\"toolu_01\",\"name\":\"get_widget_schema\","
            + "   \"input\":{\"impl\":\"com.example.Foo\"}}"
            + "],"
            + "\"stop_reason\":\"tool_use\","
            + "\"usage\":{\"input_tokens\":100,\"output_tokens\":50}}";

    /** 普通文本回答（stop_reason=end_turn） */
    private static final String PLAIN_RESPONSE = "{"
            + "\"id\":\"msg_002\",\"type\":\"message\",\"role\":\"assistant\","
            + "\"model\":\"claude-sonnet-4-6\","
            + "\"content\":[{\"type\":\"text\",\"text\":\"最终回答\"}],"
            + "\"stop_reason\":\"end_turn\","
            + "\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}";

    private static HttpServer server;
    private static String cannedResponse;
    private static final AtomicReference<String> lastRequestBody = new AtomicReference<>();

    @BeforeClass
    public static void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/messages", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            lastRequestBody.set(new String(body, StandardCharsets.UTF_8));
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

    private static class StubAnthropicProvider extends AnthropicLLMProvider {
        final URL apiUrl;

        StubAnthropicProvider(URL apiUrl) {
            this.apiUrl = apiUrl;
            this.name = "stub-anthropic";
            this.apiKey = "stub-key";
            this.maxTokens = 1024;
            this.model = AnthropicLLMProvider.DEFAULT_MODEL;
            this.printLog = false;
            this.maxRetry = 0;
            this.readTimeout = java.time.Duration.ofSeconds(10);
        }

        @Override
        public URL getApiUrl() {
            return apiUrl;
        }

        @Override
        public LLMProvider createConfigInstance() {
            return new StubAnthropicProvider(getApiUrl());
        }
    }

    private static LLMProvider.LLMResponse callChat(LLMOptionParams params) throws Exception {
        URL url = new URL("http://localhost:" + server.getAddress().getPort() + "/v1/messages");
        StubAnthropicProvider provider = new StubAnthropicProvider(url);
        return provider.chat(IAgentContext.createNull(), new UserPrompt("test", "test prompt"),
                List.of("system"), true, TISJsonSchema.off(), params);
    }

    // ──────────────────────── 请求侧格式 ────────────────────────

    @Test
    public void testToolsParamsAnthropicFormat() throws Exception {
        LLMOptionParams params = new LLMOptionParams();
        params.setTools(List.of(
                LLMTool.singleStringParam("get_widget_schema", "获取 schema", "impl", "FQCN")));

        LLMProvider.LLMResponse resp = callChat(params);
        Assert.assertTrue(resp.isSuccess());

        JSONObject reqBody = JSONObject.parseObject(lastRequestBody.get());
        JSONArray tools = reqBody.getJSONArray("tools");
        Assert.assertNotNull("应下发 tools", tools);
        Assert.assertEquals(1, tools.size());

        // Anthropic 格式：name/description/input_schema 平铺（非 function 包装）
        JSONObject tool = tools.getJSONObject(0);
        Assert.assertEquals("get_widget_schema", tool.getString("name"));
        Assert.assertEquals("获取 schema", tool.getString("description"));
        JSONObject inputSchema = tool.getJSONObject("input_schema");
        Assert.assertNotNull("应有 input_schema（非 parameters）", inputSchema);
        Assert.assertEquals("object", inputSchema.getString("type"));
        Assert.assertNull("不应有 OpenAI 的 function 包装", tool.getJSONObject("function"));

        // tool_choice: 对象形态 {"type":"auto"}
        JSONObject toolChoice = reqBody.getJSONObject("tool_choice");
        Assert.assertNotNull("tool_choice 应为对象", toolChoice);
        Assert.assertEquals("auto", toolChoice.getString("type"));
    }

    @Test
    public void testToolChoiceRequired_MapsToAny() throws Exception {
        LLMOptionParams params = new LLMOptionParams();
        params.setTools(List.of(
                LLMTool.singleStringParam("t", "d", "p", "pd")));
        params.setToolChoice("required");

        callChat(params);

        JSONObject reqBody = JSONObject.parseObject(lastRequestBody.get());
        Assert.assertEquals("required 应映射为 any", "any",
                reqBody.getJSONObject("tool_choice").getString("type"));
    }

    // ──────────────────────── 响应侧解析 ────────────────────────

    @Test
    public void testToolUseResponseParsing() throws Exception {
        cannedResponse = TOOL_USE_RESPONSE;
        LLMProvider.LLMResponse resp = callChat(new LLMOptionParams());
        Assert.assertTrue("tool_use 响应应视为成功", resp.isSuccess());
        Assert.assertTrue("应解析出 toolCalls", resp.hasToolCalls());
        Assert.assertEquals(1, resp.getToolCalls().size());

        ToolCallResult call = resp.getToolCalls().get(0);
        Assert.assertEquals("toolu_01", call.getId());
        Assert.assertEquals("get_widget_schema", call.getName());
        Assert.assertEquals("Anthropic input 对象应序列化为字符串", "{\"impl\":\"com.example.Foo\"}",
                call.getArguments());
    }

    @Test
    public void testPlainResponse_NoToolCalls() throws Exception {
        cannedResponse = PLAIN_RESPONSE;
        LLMProvider.LLMResponse resp = callChat(new LLMOptionParams());
        Assert.assertTrue(resp.isSuccess());
        Assert.assertEquals("最终回答", resp.getContent());
        Assert.assertFalse(resp.hasToolCalls());
    }

    @Test
    public void testMalformedToolUseBlocks_Skipped() throws Exception {
        // 畸形 tool_use（缺 name）跳过 + 非法块忽略
        cannedResponse = "{"
                + "\"content\":["
                + "  {\"type\":\"tool_use\",\"id\":\"bad_1\"},"   // 缺 name
                + "  {\"type\":\"text\",\"text\":\"hello\"},"      // 非 tool_use
                + "  {\"type\":\"tool_use\",\"id\":\"ok_1\",\"name\":\"ok_tool\",\"input\":{}}"
                + "],\"stop_reason\":\"tool_use\"}";
        LLMProvider.LLMResponse resp = callChat(new LLMOptionParams());
        Assert.assertTrue(resp.hasToolCalls());
        Assert.assertEquals(1, resp.getToolCalls().size());
        Assert.assertEquals("ok_tool", resp.getToolCalls().get(0).getName());
        Assert.assertEquals("空 input 归一为 {}", "{}", resp.getToolCalls().get(0).getArguments());
    }
}
