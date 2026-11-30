# step-16: 生成主循环（逐实例小步生成 + 修复环）

**Phase 3** | 工程: **plugins** | 前置: step-12 / 13 / 14 / 15

> v3.1 修订：生成顺序从两段扩展为三段——Variable → Action → Widget（Action 生成见 step-16.5）。widget 按钮绑定 actionId 需要 Action 名先就位，与"先 Variable 后 Widget"是同一条排序约束。

## 目标

WorkshopAIGenerator 的完整生成阶段：**先 Variable、再 Action（v3.1）、后 Widget** 逐实例生成，每个实例独立 chatJson 轮，校验失败回喂修复。

## 改动点

### 1. WorkshopAIGenerator 扩展（生成部分）

```java
private static final int MAX_FIX_ROUNDS = 3;

/**
 * 逐实例生成。顺序硬约束：Variable 全部生成后才生成 Widget
 * （widget 的 objectSetVar 引用变量 identity，identity 池需先就位）。
 */
public GenerationBatch generateInstances(ComponentSelection selection,
                                         String requirementDesc,
                                         List<String> reusedOts,
                                         Set<String> existingIds,
                                         ProgressCallback cb) {

    List<WorkshopVariable> variables = new ArrayList<>();
    List<WorkshopWidget> widgets = new ArrayList<>();

    // ══ 变量轮 ══
    for (String varImpl : selection.variableImpls()) {
        variables.add(generateOne(
                /* schema */ schemaRegistry.getVariableSchema(varImpl),
                /* prompt  */ PluginInstanceBuilder.buildVariablePrompt(varImpl,
                                  requirementDesc, reusedOts, currentIdPool(), existingIds),
                /* 解析     */ v -> (WorkshopVariable) v,
                /* 校验     */ errs -> validateOneVariable(v, errs)));
        cb.onProgress(...);
    }

    // ══ Action 轮（v3.1，详见 step-16.5）══
    //   widget 按钮的 actionId 引用 Action 名，必须先于 Widget 生成
    List<GeneratedAction> actions = actionInstanceBuilder.buildAll(selection.actionSpecs(), ...);

    // ══ Widget 轮（identity 池已含全部变量；prompt 额外携带 action 名池，v3.1）══
    for (String wImpl : selection.widgetImpls()) { ...同构...
        // buildWidgetPrompt 额外注入 availableActions 池：
        //   ButtonGroupWidget/OntologyActionClickAction.actionId、
        //   ObjectListWidget.cardActions.actionId 从池中选
    }

    // ══ 整批校验 ══
    // identity: validateIdentities(批内 + existingIds)
    // bindings: validateBindings(提取器 + varId2Type)
    // definitionConfig: validateDefinitionConfigs(variables)
    // 全部通过 → GenerationBatch；否则 → 整批修复环（对错误实例重新生成）
}

/** 单实例生成 + 修复环 */
private <T> T generateOne(schema, prompt, caster, validator) {
    for (int fix = 0; fix <= MAX_FIX_ROUNDS; fix++) {
        LLMResponse resp = llmProvider.chatJson(ctx, userPrompt(prompt), sys,
                schema, new LLMOptionParams());
        try {
            T instance = pluginInstanceBuilder.build(resp.getContent(), ...);
            List<ValidationError> errs = validator.apply(instance);
            if (errs.isEmpty()) return instance;
            prompt = appendErrors(prompt, errs);   // 回喂重试
        } catch (Exception e) {
            prompt = appendError(prompt, e.getMessage()); // JSON 畸形也回喂
        }
    }
    throw new GenerationException("实例生成失败(重试" + MAX_FIX_ROUNDS + "次): " + prompt.title());
}
```

### 2. identity 池管理

- 生成一个实例成功后立即入池（`currentIdPool()`），后续实例的 prompt 携带池内容供绑定引用
- 同时把 `existingIds`（存量）传给 prompt：要求避开重名

### 3. 进度语义

- 每实例完成 = 一个进度节点（percent 按实例数比例），message 形如 "已生成变量 订单列表(2/5)"

## 验证

1. **编译** 同 step-05
2. **打桩单测** `TestGenerationLoop`（Mock LLMProvider + step-13 的 round-trip JSON 样例）：
   - 2 变量 + 1 widget 场景：生成顺序正确（变量先于 widget）；widget prompt 中含变量 identity 池
   - 单实例第一次校验失败 → prompt 追加错误 → 第二次成功（断言第二次请求的 prompt 含上次错误文本）
   - MAX_FIX_ROUNDS 用尽 → GenerationException
   - 整批校验（跨实例重名 / 悬空引用）触发修复
3. **错误回喂格式**人工检查：错误文本清晰指向实例与字段

## 验收标准

- [ ] 逐实例小步生成 + 先 V 后 W 顺序 + identity 池传递
- [ ] 单实例修复环（JSON 畸形与校验错误都回喂）
- [ ] 整批校验（identity/bindings/definitionConfig）与修复路径
- [ ] 打桩单测通过

## 产出物

`WorkshopAIGenerator` 生成部分 + `GenerationBatch` + `TestGenerationLoop.java`
