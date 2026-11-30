# step-15: ConfigValidator —— 引用完整性 + 类型匹配

**Phase 3** | 工程: **plugins** | 前置: step-14

## 目标

校验生成实例间的引用关系：widget 绑定的变量 identity 必须存在，且变量类型与 widget 绑定契约匹配。定义Config 组合合法性一并校验。

## 改动点

### 1. 类型匹配规则表（按真实绑定契约）

| Widget 绑定字段 | 期望 VariableType |
|---|---|
| `ObjectTableWidget.objectSetVar` | OBJECT_SET |
| ObjectListWidget 的对象集绑定字段 | OBJECT_SET（实现时核对该类真实字段名） |
| `ChartXYWidget` 的序列绑定字段 | TIME_SERIES_SET |
| `FilterListWidget` 的绑定字段 | OBJECT_SET_FILTER |

**实现前必查**：逐个打开 widget 类读 `@FormField` 声明（如 ObjectTableWidget.java:98-134 可见 objectSetVar / activeObjectVar / selectedObjectsVar 三个绑定字段），把真实字段名和变量类型补全规则表——不凭记忆。

### 2. ConfigValidator 扩展

```java
/**
 * @param widgetBindings (widgetId, bindingField, varId) —— 从生成实例反射读
 *        SELECTABLE 绑定字段值（实现时确定提取方式：字段名按规则表遍历）
 * @param varId2Type (varId, VariableType) —— 本批 + 存量变量
 */
public List<ValidationError> validateBindings(
        List<WidgetBinding> widgetBindings,
        Map<String, VariableType> varId2Type) {
    // 1. 引用存在性：varId 不在 varId2Type → "引用了不存在的变量"
    // 2. 类型匹配：查规则表，不匹配 → "widget X 的字段 Y 需要 Z 类型变量，"
    //      "实际为 W 类型"
    // 3. 规则表外的绑定字段跳过（v1 不校验未收录的 widget）
}

/** definitionConfig 组合合法性：对照 VariableDefinitionConfig.TYPE_DEFINITIONS */
public List<ValidationError> validateDefinitionConfigs(List<WorkshopVariable> vars) {
    // 变量类型与 definitionConfig 子类的合法组合以
    // VariableDefinitionConfig.TYPE_DEFINITIONS 映射表为权威（12×8 多对多），
    // 越界组合 → 报错
}
```

### 3. WidgetBinding 提取器

从 build() 产出的 Widget 实例上提取绑定字段值——SELECTABLE 字段是 `public String`，直接反射遍历规则表字段名即可（或各 widget 类若有 getXxx 访问器如 `getBoundObjectSetVar()`——ObjectTableWidget.java:137 已有——优先用访问器）。

## 验证

1. **编译** 同 step-05
2. **单测** `TestValidatorBindings`：
   - 引用存在 → 通过
   - 引用悬空 varId → 报"不存在的变量"
   - ObjectTableWidget.objectSetVar 绑了 TIME_SERIES_SET 变量 → 报类型不匹配
   - 三个关键 widget 的规则表条目与真实 @FormField 字段名一致（用反射断言字段存在）
   - definitionConfig 非法组合（如 OBJECT_SET 配 FunctionConfig 若越界）→ 报错
3. **规则表核对记录**：把逐 widget 核对的字段名清单写进测试注释或独立 md，供后续维护

## 验收标准

- [ ] 引用存在性 + 类型匹配 + definitionConfig 组合三类校验就位
- [ ] 规则表字段名 100% 对照真实 @FormField（有核对记录）
- [ ] definitionConfig 组合以 TYPE_DEFINITIONS 为权威
- [ ] 单测通过

## 产出物

`ConfigValidator.java`（bindings/definitionConfig 部分）+ 绑定规则表 + `TestValidatorBindings.java`
