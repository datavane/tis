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

import org.apache.commons.lang3.StringUtils;

/**
 * 模型请求的一次 tool 调用（由响应体 {@code choices[0].message.tool_calls} 解析而来）。
 *
 * <p>tool 循环中回喂时：{@code id} 原样作为 {@code tool_call_id} 传回，
 * {@code arguments} 经业务侧执行后把结果作为 {@code content} 传回。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/11/30
 */
public class ToolCallResult {

    /** tool_call_id，回喂时原样传回 */
    private final String id;

    /** function.name，即 {@link LLMTool#getName()} 声明的工具名 */
    private final String name;

    /** function.arguments，JSON 字符串（可能为空串，表示无参调用） */
    private final String arguments;

    public ToolCallResult(String id, String name, String arguments) {
        if (StringUtils.isBlank(name)) {
            throw new IllegalArgumentException("tool call name can not be blank");
        }
        this.id = StringUtils.trimToEmpty(id);
        this.name = name;
        this.arguments = StringUtils.trimToEmpty(arguments);
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getArguments() {
        return arguments;
    }

    @Override
    public String toString() {
        return "ToolCallResult{" + "id=" + id + ", name=" + name + ", arguments=" + arguments + "}";
    }
}
