# step-01: LLMTool 定义类 + LLMOptionParams 扩展

**Phase 0** | 工程: **tis-solr** | 前置: 无

## 目标

定义 tool calling 的数据结构基础：`LLMTool` 工具定义类，`LLMOptionParams` 增加 tools / messageHistory / toolChoice 字段。纯数据结构，不改任何现有行为。

## 改动点

### 1. 新建 `tis-plugin/src/main/java/com/qlangtech/tis/aiagent/llm/LLMTool.java`

```java
package com.qlangtech.tis.aiagent.llm;

import com.alibaba.fastjson.JSONObject;

/**
 * 一次 tool 定义（OpenAI function calling 形态）。
 * toJson() 序列化为请求体 tools 数组元素:
 * { "type": "function", "function": { "name", "description", "parameters" } }
 */
public class LLMTool {
    private final String name;
    private final String description;
    private final JSONObject parameters; // 参数 JSON Schema

    public LLMTool(String name, String description, JSONObject parameters) { ... }

    public String getName() { return name; }

    public JSONObject toJson() {
        JSONObject function = new JSONObject();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        JSONObject tool = new JSONObject();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }
}
```

### 2. 修改 `LLMOptionParams.java`（tis-plugin/.../aiagent/llm/）

在既有字段（streamOutput / samplingOpt / streamOutputConsumer）后追加：

```java
/** 本次调用注册的 tools，默认空 */
private List<LLMTool> tools = Collections.emptyList();

/** 预组装的完整消息历史（tool 循环时使用），null 表示走原有单条构造 */
private List<JSONObject> messageHistory;

/** tool_choice，默认 "auto" */
private String toolChoice = "auto";

// 对应 getter/setter
```

## 验证

1. **编译**:
   ```bash
   cd /Users/mozhenghua/j2ee_solution/project/tis-solr
   mvn compile -pl tis-plugin -am -Dmaven.test.skip=true -o
   ```
2. **新建单测** `LLMToolTest`（tis-plugin/src/test/.../aiagent/llm/）：
   - `toJson()` 输出含 `type=function`、function 三键齐全
   - `LLMOptionParams` 默认值：tools 为空列表、toolChoice=="auto"、messageHistory==null
   - setter 生效

## 验收标准

- [ ] tis-plugin 编译通过
- [ ] LLMToolTest 通过（可用独立 javac + JUnitCore 旁路跑，见 memory「不得删既有红用例」条目）
- [ ] 未修改任何既有类行为（LLMOptionParams 只是追加字段）

## 产出物

`LLMTool.java`（新增）、`LLMOptionParams.java`（追加字段）、`LLMToolTest.java`
