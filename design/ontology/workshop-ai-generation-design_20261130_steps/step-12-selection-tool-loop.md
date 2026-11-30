# step-12: 选型 tool 循环（WorkshopAIGenerator Phase 1-2）

**Phase 2** | 工程: **plugins** | 前置: step-04 / 10 / 11

## 目标

实现生成服务的选型阶段：system prompt + tools → 多轮 tool 循环 → 得到 ComponentSelection。这是 Phase 0 通用能力在业务侧的第一次落地。

## 改动点

### 1. 新建 `WorkshopAIGenerator.java`（ai/ 包，本步只实现选型部分）

```java
public class WorkshopAIGenerator {

    private static final int MAX_TOOL_ROUNDS = 8;

    private final LLMProvider llmProvider;        // 构造注入（ChatBI 模式）
    private final PromptBuilder promptBuilder;
    private final ToolHandler toolHandler;

    /**
     * 选型阶段：多轮 tool 循环。
     */
    public ComponentSelection selectComponents(String ontologyDomainId,
                                               ProgressCallback cb) {
        // 1. promptBuilder.buildSelectionPrompt(ontologyDomainId)
        //    → SystemPromptBundle（空本体已 fail-fast）
        // 2. 组装初始消息历史：system + user
        // 3. 循环：
        //    params.setTools(ToolHandler.toolDefinitions());
        //    params.setMessageHistory(history);
        //    LLMResponse resp = llmProvider.chatWithTools(...);
        //    cb.onProgress(...) 每轮回传（"正在获取 ObjectTableWidget schema..."）
        //    if (!resp.hasToolCalls()) break;   // 模型给出最终选型
        //    history.add(assistantToolCallMsg(...));
        //    for (call : resp.getToolCalls()) {
        //        history.add(toolResultMsg(call.getId(),
        //                toolHandler.executeTool(call.getName(), call.getArguments())));
        //    }
        //    超过 MAX_TOOL_ROUNDS 仍未收敛 → 抛 GenerationException("选型未收敛")
        // 4. 解析最终回答 JSON → ComponentSelection
        //    （用 LLMProvider.parseJsonObjectFromLLMResponse 提取 JSON，
        //     容错：模型可能包裹 markdown 代码块）
        // 5. 校验 selection：widgetImpls / variableImpls 每个 FQCN 必须在
        //    profile 清单内（防模型幻觉出不存在的 impl）→ 不在则回喂重试或报错
    }
}
```

### 2. SelectionJsonParser（解析 + 白名单校验）

- 最终回答可能带 markdown 包裹 → 用既有 `parseJsonObjectFromLLMResponse`
- `components.widgets` / `components.variables` 数组逐项对照 profile 白名单
- `components.actions`（v3.1 新增）：`[{actionName, displayName, objectTypeReference, ruleType}]`——objectTypeReference 必须在本批复用 OT 清单内，ruleType ∈ {CREATE, MODIFY, DELETE}，actionName snake_case
- 白名单外 impl：策略 = 把非法项错误信息回喂再试一轮（简单实现：直接抛错 + 错误列出合法清单，由上层决定是否重试整体流程）

### 3. ProgressCallback（简单接口）

```java
public interface ProgressCallback {
    void onProgress(int percent, String message);
}
// step-20 的 SSE 端点会实现它；本步用 lambda 打日志即可
```

## 验证

1. **编译** 同 step-05
2. **打桩单测** `TestSelectionLoop`（Mock LLMProvider）：
   - 脚本化响应序列：R1 返回 get_widget_schema 调用 → R2 返回 get_variable_schema 调用 → R3 返回最终选型 JSON
   - 断言：toolHandler 被调用 2 次且参数正确；历史消息累积顺序正确（assistant→tool→assistant→tool→assistant）；终止于 R3
   - MAX_TOOL_ROUNDS 用尽 → GenerationException
   - 选型含非法 impl → 抛错且消息含合法清单
3. **真实冒烟**（联调环境）：输入"订单系统报表，含趋势与列表"，观察日志中 tool 调用序列与最终选型合理性

## 验收标准

- [ ] tool 循环 + 收敛判定 + 轮次上限就位
- [ ] 选型 JSON 解析 + 白名单校验就位
- [ ] 打桩单测通过；真实冒烟（可选）记录结果

## 产出物

`WorkshopAIGenerator.java`（选型部分）+ `ComponentSelection` 解析校验 + `ProgressCallback` + `TestSelectionLoop.java`
