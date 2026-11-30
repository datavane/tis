# step-07: ComponentSchemaRegistry（schema 注册表）

**Phase 1** | 工程: **plugins** | 前置: step-05

## 目标

封装 `DescriptorsJSONForAIPrompt.desc()` 调用，提供按 impl FQCN 获取 Widget / Variable 完整配置 schema 的统一入口（带缓存）。

## 改动点

### 1. 新建 `ComponentSchemaRegistry.java`（ai/ 包）

```java
public class ComponentSchemaRegistry {

    private final ConcurrentMap<String, ITISJsonSchema> widgetCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ITISJsonSchema> variableCache = new ConcurrentHashMap<>();

    /**
     * DescribableImpl 真实构造（LLMProviderTest 范式）：
     * new DescribableImpl(extendPointClass, Optional.of(endType)) + addImpl(FQCN)
     * 不要用单参构造（不存在）。
     */
    public ITISJsonSchema getWidgetSchema(String implFqcn) {
        return widgetCache.computeIfAbsent(implFqcn, impl -> {
            DescribableImpl pluginImpl = new DescribableImpl(
                    IWorkshopWidget.class, Optional.empty());
            pluginImpl.addImpl(impl);
            return loadSchema(pluginImpl, impl);
        });
    }

    public ITISJsonSchema getVariableSchema(String implFqcn) {
        return variableCache.computeIfAbsent(implFqcn, impl -> {
            DescribableImpl pluginImpl = new DescribableImpl(
                    WorkshopVariable.class, Optional.empty());
            pluginImpl.addImpl(impl);
            return loadSchema(pluginImpl, impl);
        });
    }

    private ITISJsonSchema loadSchema(DescribableImpl pluginImpl, String impl) {
        Pair<DescriptorsMeta, DescriptorsJSONForAIPrompt> pair =
                DescriptorsJSONForAIPrompt.desc(pluginImpl);
        return pair.getLeft().getFirstPluginJsonSchema();
        // impl 不存在时 desc 内部会抛错——捕获后转为带 impl 名的明确异常
    }
}
```

### 2. 注意事项

- `DescriptorsJSONForAIPrompt.desc()` 的入参是 `DescribableImpl`，`getImplDesc()` 内部会 `TIS.get()` 查 descriptor——单测环境需要 descriptor 已加载（参考 memory：JDK17 下扫 descriptor 需 `--add-opens`）
- schema 生成结果依赖 descriptor 的 `.json` 资源（help/dftVal/enum 等），生成的是含 `impl` + `vals` 结构约束的完整 schema，正是 LLM 需要的

## 验证

1. **编译** 同 step-05
2. **单测** `TestComponentSchemaRegistry`（需 `--add-opens`，Assume 保护）：
   - `getWidgetSchema("com.qlangtech.tis.plugin.ontology.workshop.widget.impl.ObjectTableWidget")` → schema 非空，含 `impl` 属性约束（const 为该 FQCN）
   - `getVariableSchema` 对 `ObjectSetVariable` 同上
   - 二次调用走缓存（可用构造计数或返回同一实例断言）
   - 不存在的 impl → 抛出含 impl 名的明确异常
3. **输出抽查**（人工）：把 ObjectTableWidget 的 schema JSON 打印出来人工检查——这是后续 PromptBuilder/生成轮的原料，需确认字段说明（help/dftVal/enum）齐全

## 验收标准

- [ ] 两个 extendPoint 的 schema 获取 + 缓存就位
- [ ] ObjectTableWidget / ObjectSetVariable 的 schema 单测通过
- [ ] schema JSON 人工抽查通过（impl const 约束 + vals 字段齐全）

## 产出物

`ComponentSchemaRegistry.java` + `TestComponentSchemaRegistry.java` + schema 抽查样例（可存 test resources）
