# step-02: LLMProvider 请求侧扩展（addToolsParams + messageHistory）

**Phase 0** | 工程: **tis-solr** | 前置: step-01

## 目标

让 LLMProvider 的请求组装链路能下发 tools 参数和预组装的消息历史。只改 tis-plugin 基类，15+ 个 OpenAI 兼容 Provider 子类零改动。

## 改动点

### 1. `LLMProvider.java`（tis-plugin/.../aiagent/llm/）

**a. 新增受保护方法**（供子类覆盖适配 Anthropic/Gemini）：

```java
/**
 * 基类默认实现：OpenAI 兼容格式下发 tools。
 * Anthropic / Gemini 覆盖此方法适配自家协议。
 */
protected void addToolsParams(LLMOptionParams params, List<HttpUtils.PostParam> postParams) {
    if (params.getTools() == null || params.getTools().isEmpty()) {
        return;
    }
    JSONArray tools = params.getTools().stream()
            .map(LLMTool::toJson)
            .collect(Collectors.toCollection(JSONArray::new));
    postParams.add(new HttpUtils.PostParam("tools", tools));
    postParams.add(new HttpUtils.PostParam("tool_choice", params.getToolChoice()));
}
```

**b. 修改 `addMessage()`**（LLMProvider.java:263）：在方法开头增加历史判断。注意该方法签名目前不含 params —— 两种落地方式任选，以对子类影响最小为准：

- 方式 A（推荐）：签名增加 `LLMOptionParams` 形参，`chat()` 调用处同步改；子类若有覆盖（先 grep 确认 `grep -rn "addMessage" tis-plugin/src/main/java --include="*.java"`），同步适配
- 方式 B：签名不动，在 `chat()` 中判断 messageHistory 非空时跳过 `addMessage` 直接追加历史 param

```java
// 方式 B 示意（chat() 内）：
if (params.getMessageHistory() != null && !params.getMessageHistory().isEmpty()) {
    postParams.add(new HttpUtils.PostParam("messages",
            new JSONArray(params.getMessageHistory())));
} else {
    this.addMessage(prompt, systemPrompt, postParams);
}
```

**c. 在 `chat()` 组装链中**，`this.addCustomizeParams(...)`（LLMProvider.java:315）之后追加：

```java
this.addToolsParams(params, postParams);
```

### 2. 兼容性排查

- grep 所有 Provider 子类的 `addCustomizeParams` / `addMessage` 覆盖（`tis-plugin/.../plugin/llm/` 目录 15 个 + plugins 仓库可能的），确认追加 param 位置不被覆盖逻辑清空
- Anthropic（`AnthropicLLMProvider.java`）本次**不实现**适配，仅记录：Anthropic 的 system 走顶级字段、tools 格式不同——留给独立步骤

## 验证

1. **编译**: 同 step-01
2. **单测** `TestLLMProviderRequestParams`：
   - 构造一个打桩 Provider（匿名子类，getApiUrl/getModel 等最小实现），拦截 `postParams`（可通过覆盖 `HttpUtils.post` 或把 postParams 组装提取为可测方法）
   - tools 空 → 请求体无 tools/tool_choice 键（行为不变）
   - tools 非空 → 请求体含 tools 数组（LLMTool.toJson 形态）+ tool_choice
   - messageHistory 非空 → messages 键使用历史数组；为 null → 走原 system+user 构造
3. **回归**: 跑既有 `LLMProviderTest.testChat`（不设 tools 的常规路径）确认不受影响——该测试需要真实 provider 配置，若环境不具备则用 Assume 跳过并在报告中注明

## 验收标准

- [ ] 编译通过，15+ Provider 子类无需改动（Anthropic 除外）
- [ ] 不设 tools 的既有调用行为完全不变（postParams 无新增键）
- [ ] 单测覆盖 tools 下发与 messageHistory 透传两条路径

## 产出物

`LLMProvider.java`（chat/addMessage 修改 + addToolsParams 新增）、`TestLLMProviderRequestParams.java`
