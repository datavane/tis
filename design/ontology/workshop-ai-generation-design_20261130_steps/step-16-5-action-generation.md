# step-16.5: Action 生成（混合模式：参数池程序化 + 映射行 LLM）

**Phase 3.5** | 工程: **plugins** | 前置: step-16（Variable/Widget 生成主循环）/ step-13（AttrValMap 管线）/ step-14（identity 校验）

> v3.1 新增步骤（原 v3.0 将 Action 生成裁剪为"后续单独立项"，经探索复核后推翻——CRUD 是 Workshop 核心价值，需求"生成订单列表 + 报表 + CRUD 执行逻辑"缺 Action 即无法满足）。设计依据：主设计文档 §4.11。

## 目标

为需求中的 CRUD 意图生成**最小可用的单 OT 单规则 Action**（CREATE / MODIFY / DELETE 三型），并接到 widget 按钮绑定上。每个 Action 产出三个落盘文件（宿主 XML / params XML / form groovy+json），执行期可真实跑通。

## 生成深度（用户已确认的混合模式）

| 层 | 由谁生成 | 落点 |
|---|---|---|
| 选型（OT × 规则类型 × Action 名） | LLM（选型轮） | `ComponentSelection.actionSpecs` |
| 步骤实例（Metadata + RuleSetter 浅层，含映射行） | LLM（生成轮 chatJson） | 本步骤 ActionInstanceBuilder |
| 参数池 parameters | **程序化**（`ActionParameterMapper.create` 遍历 OT 属性） | ActionParameters |
| submitButton / successMessage / displayConfig | 固定默认（None/None/Off） | 同上 |
| ridParameterName | 默认 `"rid"`，不让模型填 | ModifyObjectRule/DeleteObjectRule 字段默认值 |

## 改动点

### 1. ComponentSchemaRegistry 扩展

```java
/** ActionType 行 schema（含嵌套 ObjectActionType → rule → PropertyMappingConfig 三层） */
public ITISJsonSchema getActionTypeSchema() {
    // DescribableImpl(ActionType.class, Optional.empty())
    //   + addImpl("com.qlangtech.tis.plugin.ontology.impl.action.type.ObjectActionType")
    // 嵌套多态 schema 由 DescriptorsJSONForAIPrompt 递归生成（addOneOfProperty 链路），
    // 动工前抽查打印确认嵌套深度与形态
}
```

### 2. ActionSpec 选型解析（step-12 扩展）

- `ComponentSelection` 增加 `List<ActionSpec> actionSpecs`，每项 `{actionName, displayName, objectTypeReference, ruleType}`
- 选型轮 system prompt 增加 Action 概念段（三型语义、单 OT 单规则边界、CRUD 意图映射、snake_case）
- 白名单校验：actionSpecs 每个 objectTypeReference 必须在本批复用 OT 清单内；ruleType ∈ {CREATE, MODIFY, DELETE}
- 动工前必查：`ComponentSelection` 是 record（step-05 建），扩展组件需同步改紧凑构造器

### 3. ActionInstanceBuilder（核心新增类，ai/ 包）

```
build(ActionSpec spec, List<String> existingActionNames):
  1. 前置校验（fail fast，不产出半残 Action）：
     a. OT 存在（Ontology.loadObjectTypeDetail）
     b. OT 已绑定 DataSource（dataSourceBinding.hasBound()，锚点 ObjectActionType.executeActionRule 开头）
        —— 未绑定时错误信息引导用户先绑定数据源
  2. 步骤实例 LLM 浅层生成（一轮 chatJson）：
     schema = registry.getActionTypeSchema()
     prompt = Action 名/OT/规则类型/映射行要求（createdAt 等时间字段应映射 CurrentTimeValueSource；
              字面量默认值映射 LiteralValueSource；其余 FromParameterValueSource 按参数名引用）
     输出 → AttrValMap 管线（step-13 复用）→ ObjectActionType 实例
  3. 参数池程序化推导：
     复用 ActionParameterMapper.create(col, valueTypes) 遍历 OT 属性
     （锚点 ObjectActionType.getEnumableCandidateSet :812-863 的同款逻辑，
      动工前确认该方法可独立调用或需提取——它现在服务 valueChangePipe 候选生成，
      直接复用入口若依赖 http 上下文则抽取纯函数部分）
     → ActionParameters{parameters, submitButton=NoneCustomizeContent,
                         successMessage=NoneCustomizeContent, displayConfig=DisplayConfigOff}
  4. 校验（复用/扩展 ConfigValidator）：
     - actionName 查重（本批互斥 + Ontology.loadAllActions 存量）
     - 映射行 target ⊆ OT 属性集（validatePropertyCoverage 思路）
     - FromParameterValueSource 引用的参数名必须存在于推导出的参数池
     - parameterId 保留字（requireFieldName 逻辑复用）
  5. 失败回喂修复环（MAX_FIX_ROUNDS，与 Widget 同款；程序化层的失败直接报错不重试——它没有幻觉）
```

### 4. 组装 DefaultOntologyAction 宿主

```
DefaultOntologyAction action = new DefaultOntologyAction();
ActionMetadata metadata = new ActionMetadata();  // name/displayName/description
ActionRuleSetter ruleSetter = new ActionRuleSetter();
ruleSetter.actionTypes = List.of(objectActionType);   // 单条规则
action.setSteps(new OneStepOfMultiSteps[]{metadata, ruleSetter});
// 注意：setSteps 断言数组长度 === DefaultDesc.getStepDescriptionList().size()（当前 2）
```

动工前必查：`OneStepOfMultiSteps` 子类直接 new 后字段落盘是否需要走 XStream 前的其它初始化（对照 TestActionRuleSetterPersistence 的落盘测试怎么构造实例）。

### 5. 三文件落盘链（顺序硬约束）

```
① 宿主 XML:   OntologyEnum.Action 的 store.setPlugins(...)
             （meta = OntologyPluginMeta.create(OntologyEnum.Action, domain).setPluginIdVal(actionName)）
② form 产物:  ActionFormDescriptorBuilder.writeToDisk(meta, params)   // public static 纯程序入口
③ params XML: ActionParameters 的宿主级 store（getActionParamsStore(meta)）.setPlugins(...)
```

- 顺序依据：`ActionParameters.save` 注释——先写表单再落参数池（参数名不合法时在持久化前失败，避免半份配置）；宿主 XML 最先（它独立完整）
- 中途失败补偿：记录已写文件，逐个删除（幂等，可整体重跑）
- 动工前必查：`getActionParamsStore` 的可见性（ActionParameters 内部 static，若 private 需要走 ActionParameters 的公开保存路径或提可见性）；writeToDisk 的 meta 需要 pluginIdVal 已回填

### 6. Widget 按钮绑定（step-16 生成循环扩展）

- 生成顺序三段化：**Variable（全部）→ Action（全部）→ Widget（全部）**
- Widget 生成 prompt 附加 action 名池（`可绑定的 Action: create_order, modify_order, delete_order`）
- `ButtonGroupWidget.buttons[].onClick = OntologyActionClickAction{actionId, selectedObjectsVar(绑对象集变量), confirmBeforeExecute(DELETE 默认 true)}`
- `ObjectListWidget.cardActions = WidgetActionConfig{actionId, ...}`（动工前核对 cardActions 真实字段名与 ObjectTableWidget 是否有等价入口）

### 7. GenerationResult 扩展

`createdActions` 清单（step-05 的 record 加组件 + 紧凑构造器）。

## 验证

1. **编译**：`mvn compile -pl tis-ontology-plugin -am -Dmaven.test.skip=true -o`
2. **打桩单测** `TestActionGeneration`（Mock LLMProvider + 临时目录）：
   - ActionSpec → 前置校验拦截（OT 不存在 / 未绑定数据源各一条）
   - LLM 只出浅层 JSON → ObjectActionType 实例字段正确（映射行含三态 source）
   - 参数池断言：参数数量 = OT 属性数、required=!nullable、parameterId 无保留字
   - 三文件落盘顺序 + 内容（宿主 XML 含两步、params XML round-trip loadParameters 读回一致、form groovy 文件存在且可 loadFromDisk 编译）
   - 补偿：模拟 ③ 失败 → ①② 被清理
   - Widget 按钮绑定：actionId 出现在生成的 ButtonGroupWidget 配置里
3. **真实冒烟**（联调环境，扩展 step-17 场景 B）：需求"订单列表 + 趋势图 + 订单录入/编辑/删除"→ 3 Action + 按钮组 widget，界面点按钮弹表单、提交成功写库

## 验收标准

- [ ] CRUD 三种规则各生成一个 Action（单 OT 单规则）
- [ ] 参数池为程序化推导结果（非 LLM 生成，零幻觉）
- [ ] groovy form 文件产出且 loadFromDisk 可编译
- [ ] params XML round-trip（写后 loadParameters 读回一致）
- [ ] OT 未绑定 DataSource 时明确报错（不产出半残 Action）
- [ ] Widget 按钮 actionId 绑定生效（界面可触发）
- [ ] 落盘中途失败可补偿

## 产出物

`ActionInstanceBuilder.java`、`ActionPersistence.java`（三文件落盘链 + 补偿）、ComponentSchemaRegistry 扩展、ComponentSelection/GenerationResult 扩展、`TestActionGeneration.java`
