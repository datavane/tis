# step-11: ToolHandler（tool 回调执行）

**Phase 2** | 工程: **plugins** | 前置: step-07

## 目标

实现选型轮的两个 tool（get_widget_schema / get_variable_schema）的执行逻辑，供选型循环调用。

## 改动点

### 1. 新建 `ToolHandler.java`（ai/ 包）

```java
public class ToolHandler {

    public static final String TOOL_GET_WIDGET_SCHEMA = "get_widget_schema";
    public static final String TOOL_GET_VARIABLE_SCHEMA = "get_variable_schema";

    private final ComponentSchemaRegistry schemaRegistry;

    /** 执行 tool 调用，返回喂回模型的文本（JSON 字符串） */
    public String executeTool(String name, String argumentsJson) {
        return switch (name) {
            case TOOL_GET_WIDGET_SCHEMA -> JsonUtil.toString(
                    schemaRegistry.getWidgetSchema(
                            argImpl(argumentsJson)).schema());
            case TOOL_GET_VARIABLE_SCHEMA -> JsonUtil.toString(
                    schemaRegistry.getVariableSchema(
                            argImpl(argumentsJson)).schema());
            default -> errorResult("unknown tool: " + name);
            // 注意：未知 tool 不抛异常——返回错误文本让模型自行纠正，
            // 避免一次畸形调用打断整个循环
        };
    }

    /** 参数名统一为 impl（prompt 中已约定模型回传 FQCN） */
    private String argImpl(String argumentsJson) { ... }

    private String errorResult(String msg) {
        return "{\"error\": \"" + msg + "\"}";
    }
}
```

### 2. Tool 定义（LLMTool 实例，供选型循环注册）

同文件或独立常量类提供：

```java
public static List<LLMTool> toolDefinitions() {
    // get_widget_schema: parameters = {type:"object",
    //   properties:{impl:{type:"string",description:"Widget impl FQCN"}}, required:["impl"]}
    // get_variable_schema: 同构
}
```

### 3. 错误处理约定

- impl 不在 profile 清单内 → schemaRegistry 抛异常 → ToolHandler 捕获转 `{"error": ...}` 文本（模型看到后通常会纠正）
- schema 生成成功 → 原样返回 JSON 文本

## 验证

1. **编译** 同 step-05
2. **单测** `TestToolHandler`：
   - 合法 impl（ObjectTableWidget）→ 返回 schema JSON（可再 parse 回 JSONObject 验证含 impl 键）
   - 未知 tool 名 → 返回 error JSON 不抛异常
   - 缺 impl 参数 / impl 不存在 → error JSON
3. 与 step-12 的循环联调在 step-12 验证

## 验收标准

- [ ] 两 tool 执行 + 错误转文本策略就位
- [ ] toolDefinitions() 与 prompt 中的工具说明一致（名称、参数名）
- [ ] 单测通过

## 产出物

`ToolHandler.java` + `TestToolHandler.java`
