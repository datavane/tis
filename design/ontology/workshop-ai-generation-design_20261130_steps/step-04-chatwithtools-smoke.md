# step-04: chatWithTools 便捷入口 + 真实双轮 tool 循环冒烟

**Phase 0** | 工程: **tis-solr** | 前置: step-01/02/03（Phase 0 收口）

## 目标

提供 `chatWithTools` 便捷入口，并用真实 LLM Provider 完成一次完整的两轮 tool 循环，验证 Phase 0 全链路通电。

## 改动点

### 1. `LLMProvider.java` 新增便捷入口

```java
/**
 * 带 tools 的对话。调用方负责 tool 循环（消息历史经 LLMOptionParams 传入），
 * LLMProvider 保持无状态、单次请求语义。
 */
public final LLMResponse chatWithTools(IAgentContext context, UserPrompt prompt,
                                       List<String> systemPrompt, LLMOptionParams params) {
    return chat(context, prompt, systemPrompt, true, TISJsonSchema.off(), params);
}
```

### 2. 真实冒烟测试 `TestLLMProviderToolsSmoke`

参照 `LLMProviderTest` 的 Parameterized 模式（`tis-plugin/src/test/.../aiagent/llm/LLMProviderTest.java`）：

```java
// 场景：注册一个简单 tool（如 get_current_time），要求模型回答前必须查询时间
// 循环逻辑（业务侧，即未来 WorkshopAIGenerator 的雏形）：
List<JSONObject> history = new ArrayList<>();
history.add(systemMsg("回答时间相关问题前必须调用 get_current_time 工具"));
history.add(userMsg("现在几点了？"));
// 工具实现：返回固定时间字符串

LLMResponse resp = llmProvider.chatWithTools(ctx, prompt, sys, paramsWith(history));
int rounds = 0;
while (resp.hasToolCalls() && rounds++ < 5) {
    history.add(assistantToolCallMsg(resp.getToolCalls()));   // role=assistant, tool_calls=[...]
    for (ToolCallResult call : resp.getToolCalls()) {
        history.add(toolResultMsg(call.getId(), call.getName(), "2026-11-30 12:00:00"));
        // role=tool, tool_call_id=call.getId(), content=结果
    }
    resp = llmProvider.chatWithTools(ctx, prompt, sys, paramsWith(history));
}
Assert.assertFalse("模型应在限轮次内给出最终回答", resp.hasToolCalls());
Assert.assertNotNull(resp.getContent());
Assert.assertTrue("最终回答应包含工具返回的时间", resp.getContent().contains("12:00"));
```

assistant/tool 消息的 JSON 形态（OpenAI 兼容）：

```json
// assistant + tool_calls
{"role":"assistant","content":null,"tool_calls":[{"id":"...","type":"function",
  "function":{"name":"get_current_time","arguments":"{}"}}]}
// tool 结果
{"role":"tool","tool_call_id":"...","content":"2026-11-30 12:00:00"}
```

## 验证

1. **编译** + 单测编译
2. **真实冒烟**: 对已配置的 OpenAI 兼容 provider（如 OpenAIProvider / QWen）跑 `TestLLMProviderToolsSmoke`
   - 若测试环境无真实 provider：单测降级为打桩（预置响应序列：第一次返回 tool_calls、第二次返回最终回答），真实冒烟标注 SKIP 留待联调环境
3. **多轮验证**: 确认 messageHistory 累积正确（第一轮的 tool_calls + tool 结果出现在第二轮请求的 messages 中）

## 验收标准（Phase 0 收口）

- [ ] chatWithTools 入口可用
- [ ] 打桩单测通过（循环终止条件、消息累积）
- [ ] 真实 provider 冒烟通过（或明确记录 SKIP 原因与环境要求）
- [ ] Phase 0 交付：tis-plugin 具备通用 tool calling 能力，与 ontology 无任何耦合

## 产出物

`chatWithTools`、`TestLLMProviderToolsSmoke.java`、消息组装助手（assistantToolCallMsg / toolResultMsg 可放 LLMProvider static 或独立 helper）
