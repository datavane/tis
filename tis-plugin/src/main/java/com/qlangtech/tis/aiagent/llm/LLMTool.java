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

import com.alibaba.fastjson.JSONObject;
import org.apache.commons.lang3.StringUtils;

/**
 * 一次 tool 定义（OpenAI function calling 形态）。
 *
 * <p>{@link #toJson()} 序列化为请求体 {@code tools} 数组元素：
 * <pre>
 * {
 *   "type": "function",
 *   "function": { "name", "description", "parameters" }
 * }
 * </pre>
 *
 * <p>用于 {@link LLMOptionParams#setTools(List)} 下发给 LLM，
 * 由 {@link LLMProvider} 请求组装链路写入 postParams（见
 * {@code LLMProvider.addToolsParams}）。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class LLMTool {

    /** 工具名，如 "get_widget_schema"，同一请求内须唯一 */
    private final String name;

    /** 工具用途说明，供模型判断何时调用 */
    private final String description;

    /** 参数的 JSON Schema（{"type":"object","properties":{...},"required":[...]}） */
    private final JSONObject parameters;

    public LLMTool(String name, String description, JSONObject parameters) {
        if (StringUtils.isBlank(name)) {
            throw new IllegalArgumentException("tool name can not be blank");
        }
        if (parameters == null) {
            throw new IllegalArgumentException("parameters can not be null, tool:" + name);
        }
        this.name = name;
        this.description = StringUtils.trimToEmpty(description);
        this.parameters = parameters;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public JSONObject getParameters() {
        return parameters;
    }

    /**
     * 序列化为 OpenAI 兼容请求体 tools 数组元素。
     */
    public JSONObject toJson() {
        JSONObject function = new JSONObject();
        function.put("name", this.name);
        function.put("description", this.description);
        function.put("parameters", this.parameters);

        JSONObject tool = new JSONObject();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    /**
     * 快捷构造一个单字符串参数的 tool（本工程 tool 均为单参数形态）。
     *
     * @param paramName  参数名，如 "impl"
     * @param paramDesc  参数说明
     */
    public static LLMTool singleStringParam(String name, String description,
                                            String paramName, String paramDesc) {
        JSONObject prop = new JSONObject();
        prop.put("type", "string");
        if (StringUtils.isNotEmpty(paramDesc)) {
            prop.put("description", paramDesc);
        }
        JSONObject properties = new JSONObject();
        properties.put(paramName, prop);

        JSONObject parameters = new JSONObject();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        parameters.put("required", new String[]{paramName});

        return new LLMTool(name, description, parameters);
    }

    @Override
    public String toString() {
        return "LLMTool{" + name + "}";
    }
}
