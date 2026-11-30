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
import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * step-01: {@link LLMTool} 序列化 + {@link LLMOptionParams} 新增字段默认值测试。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class LLMToolTest {

    private static LLMTool createTool() {
        return LLMTool.singleStringParam("get_widget_schema", "获取指定 Widget 的完整配置 schema",
                "impl", "Widget 实现类 FQCN");
    }

    // ──────────────────────── LLMTool ────────────────────────

    @Test
    public void testToJsonStructure() {
        JSONObject json = createTool().toJson();

        Assert.assertEquals("function", json.getString("type"));

        JSONObject function = json.getJSONObject("function");
        Assert.assertNotNull(function);
        Assert.assertEquals("get_widget_schema", function.getString("name"));
        Assert.assertEquals("获取指定 Widget 的完整配置 schema", function.getString("description"));

        JSONObject parameters = function.getJSONObject("parameters");
        Assert.assertNotNull(parameters);
        Assert.assertEquals("object", parameters.getString("type"));

        JSONObject properties = parameters.getJSONObject("properties");
        Assert.assertNotNull(properties);
        JSONObject implProp = properties.getJSONObject("impl");
        Assert.assertNotNull("单参数 tool 应含 impl 属性", implProp);
        Assert.assertEquals("string", implProp.getString("type"));

        JSONArray required = parameters.getJSONArray("required");
        Assert.assertNotNull(required);
        Assert.assertEquals(1, required.size());
        Assert.assertEquals("impl", required.getString(0));
    }

    @Test
    public void testCustomParameters() {
        JSONObject parameters = new JSONObject();
        parameters.put("type", "object");
        LLMTool tool = new LLMTool("my_tool", "  desc  ", parameters);

        Assert.assertEquals("my_tool", tool.getName());
        Assert.assertEquals("desc", tool.getDescription()); // trim
        Assert.assertSame(parameters, tool.getParameters());
        Assert.assertSame(parameters, tool.toJson().getJSONObject("function").getJSONObject("parameters"));
    }

    @Test
    public void testIllegalArgs() {
        JSONObject parameters = new JSONObject();
        try {
            new LLMTool(null, "d", parameters);
            Assert.fail("name blank 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            // expected
        }
        try {
            new LLMTool("t", "d", null);
            Assert.fail("parameters null 应抛 IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }

    // ──────────────────────── LLMOptionParams ────────────────────────

    @Test
    public void testOptionParamsDefaults() {
        LLMOptionParams params = new LLMOptionParams();
        Assert.assertNotNull("tools 默认非 null", params.getTools());
        Assert.assertTrue("tools 默认为空列表", params.getTools().isEmpty());
        Assert.assertNull("messageHistory 默认 null（表示走原有单条构造）", params.getMessageHistory());
        Assert.assertEquals("toolChoice 默认 auto", "auto", params.getToolChoice());
        // 既有行为不受影响
        Assert.assertNull(params.getStreamOutput());
    }

    @Test
    public void testOptionParamsSetters() {
        LLMOptionParams params = new LLMOptionParams();

        LLMTool tool = createTool();
        params.setTools(Arrays.asList(tool));
        Assert.assertEquals(1, params.getTools().size());
        Assert.assertEquals("get_widget_schema", params.getTools().get(0).getName());

        params.setTools(null);
        Assert.assertTrue("setTools(null) 归一为空列表", params.getTools().isEmpty());

        List<JSONObject> history = Collections.singletonList(new JSONObject());
        params.setMessageHistory(history);
        Assert.assertSame(history, params.getMessageHistory());

        params.setToolChoice("required");
        Assert.assertEquals("required", params.getToolChoice());

        params.setToolChoice(null);
        Assert.assertEquals("toolChoice null 归一为 auto", "auto", params.getToolChoice());

        params.setToolChoice("");
        Assert.assertEquals("toolChoice 空串归一为 auto", "auto", params.getToolChoice());
    }
}
