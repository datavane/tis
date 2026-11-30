# step-03: LLMProvider 响应侧扩展（tool_calls 解析）

**Phase 0** | 工程: **tis-solr** | 前置: step-02

## 目标

让各 OpenAI 兼容 Provider 能从响应中解析 `choices[0].message.tool_calls`，填充到 `LLMResponse`。

## 改动点

### 1. 新建 `ToolCallResult.java`（tis-plugin/.../aiagent/llm/）

```java
package com.qlangtech.tis.aiagent.llm;

/**
 * 模型请求的一次 tool 调用。
 */
public class ToolCallResult {
    private final String id;         // tool_call_id，回喂时原样传回
    private final String name;       // function.name
    private final String arguments;  // function.arguments，JSON 字符串
    // 构造 + getter
}
```

### 2. 修改 `LLMProvider.LLMResponse`

追加字段：

```java
/** 模型请求的 tool 调用；空列表表示模型给出最终回答 */
private List<ToolCallResult> toolCalls = Collections.emptyList();
// getter + hasToolCalls() 便捷方法
```

### 3. 基类解析助手（供各 Provider 复用）

在 LLMProvider 中新增 static 方法：

```java
/**
 * 解析 OpenAI 兼容响应体的 tool_calls 段。
 * 响应形态: choices[0].message.tool_calls = [{id, type:"function",
 *   function:{name, arguments}}]
 */
protected static List<ToolCallResult> parseToolCalls(JSONObject responseJson) {
    // 空安全：无 choices/message/tool_calls 时返回空列表
    // 每项转 ToolCallResult；function.arguments 允许为空串
}
```

### 4. Provider 子类接入

grep 确认哪些 OpenAI 兼容 Provider 有自己的 `processResponseJson` 覆盖（已知 `OpenAIProvider.java:103` 有）：

```java
// 在各 OpenAI 兼容子类的 processResponseJson 尾部追加：
response.setToolCalls(parseToolCalls(responseJson));
```

最小接入集：`OpenAIProvider`（主路径）。其余兼容子类（DeepSeek/QWen/Kimi/Doubao/Grok/Mistral/Mimo/Baichuan/MiniMax/Zhipu）逐一追加，每家一行；无法确认响应形态的先只接 OpenAIProvider 并在文档标注。

## 验证

1. **编译**: 同 step-01
2. **单测** `TestToolCallParsing`（喂固定响应 JSON）：
   - 含 tool_calls 的响应 → 解析出 N 个 ToolCallResult，id/name/arguments 正确
   - 无 tool_calls（普通回答）→ 空列表，`hasToolCalls()==false`
   - 畸形响应（tool_calls 空数组、缺 function 键）→ 不抛异常返回空列表
   - 经 OpenAIProvider.processResponseJson 全链路验证字段填充

## 验收标准

- [ ] 编译通过
- [ ] OpenAIProvider 解析链路单测通过
- [ ] 未设置 tools 的常规响应解析行为不变

## 产出物

`ToolCallResult.java`（新增）、`LLMResponse`（追加 toolCalls）、`parseToolCalls` 助手、OpenAIProvider 等子类接入
