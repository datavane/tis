# step-10: PromptBuilder（system prompt 全文构建）

**Phase 2** | 工程: **plugins** | 前置: step-06 / 08 / 09

## 目标

构建第一轮选型的完整 system prompt：本体上下文 + 组件 profiles + 结构约束 + 工具说明 + 输出格式约定。

## 改动点

### 1. 新建 `PromptBuilder.java`（ai/ 包）

```java
public class PromptBuilder {

    // 依赖注入: OntologyContextRetriever / WidgetProfileCollector /
    //          VariableProfileCollector / requirementDesc

    public SystemPromptBundle buildSelectionPrompt(String ontologyDomainId) {
        // 1. OntologyContextRetriever.retrieve(...) → toPromptSection
        //    空结果在此处直接抛出"需先定义本体"的业务异常（step-06 策略）
        // 2. WidgetProfileCollector.collect() → toPromptSection
        // 3. VariableProfileCollector.collect() → toPromptSection
        // 4. 拼接 system prompt 全文（见下骨架）+ 返回
    }
}
```

### 2. System Prompt 骨架（文本块，实现时按此展开）

```
# 角色
你是 TIS Workshop 配置生成专家。基于本体库已有定义和需求描述，完成组件选型。

# 知识库：已有本体定义
<GraphRAG promptContext>
指令：生成配置时必须复用以上 ObjectType 的 identity，禁止新建。

# 可用 Widget（按分类）
<WidgetProfileCollector.toPromptSection>
# 可用 Variable 类型
<VariableProfileCollector.toPromptSection>

# 关键结构约束
- 所有 Describable 实例用 {impl, vals} 结构（后续生成轮由 schema 约束）
- Widget 绑定 Variable 的类型契约（示例）：
  ObjectTableWidget.objectSetVar ← OBJECT_SET 类型变量
  ChartXYWidget ← TIME_SERIES_SET
  FilterListWidget ← OBJECT_SET_FILTER

# Action（数据操作，v3.1）
需求中出现数据操作意图时生成对应 Action（单对象类型单规则）：
- "录入/新增/创建" → ruleType CREATE
- "编辑/修改/更新" → ruleType MODIFY
- "删除" → ruleType DELETE
每个 Action: {actionName(snake_case), displayName(中文), objectTypeReference(上文 OT), ruleType}
只允许单 OT 单规则；需求未提数据操作则 actions 为空数组。

# 工具
需要某组件的完整字段 schema 时调用：
- get_widget_schema(impl)      // impl 为上文列出的 FQCN
- get_variable_schema(type)    // type 为上文列出的 Variable 类型
选型前必须先取得所有候选组件的 schema。

# 本轮任务
分析需求 → 选出需要的 widget impls、variable types 和 actions → 输出 JSON：
{ "components": { "widgets": ["FQCN", ...], "variables": ["FQCN", ...],
                  "actions": [{"actionName": "...", "displayName": "...",
                               "objectTypeReference": "...", "ruleType": "CREATE"}] },
  "reasoning": "一句话说明" }
（注意 variables 返回 impl FQCN 而非枚举名，与 schema 工具入参一致）
```

### 3. 设计要点

- 全部内容来自前序 collector 的真实输出，prompt 里不出现虚构类型/字段名
- 选型输出用 **impl FQCN**（与 ComponentSchemaRegistry / schema 工具入参同键，避免两种标识符转换）
- 空本体结果在 buildSelectionPrompt 内即抛（fail fast，不进 LLM 轮次）

## 验证

1. **编译** 同 step-05
2. **单测** `TestPromptBuilder`（Mock retriever/collector）：
   - 正常输入 → prompt 含本体上下文原文、至少 1 个 widget profile、12 类型说明、两个工具定义说明、输出格式 JSON 样例
   - GraphRAG 空结果 → 抛业务异常（消息含"本体"字样）
3. **人工审查**：把完整 prompt 打印出来通读一遍——这一步的质量直接决定选型质量，值得花时间；检查项：无虚构类型名、指令无歧义、工具入参与清单键一致

## 验收标准

- [ ] system prompt 全文可构建，全部原料来自真实 collector
- [ ] 空本体 fail-fast
- [ ] 单测通过 + prompt 全文人工审查通过

## 产出物

`PromptBuilder.java` + `SystemPromptBundle`（prompt 文本 + 检索结果引用）+ `TestPromptBuilder.java`
