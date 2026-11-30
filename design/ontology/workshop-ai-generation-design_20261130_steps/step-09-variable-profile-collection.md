# step-09: Variable profile 收集

**Phase 1** | 工程: **plugins** | 前置: step-07

## 目标

收集全部 WorkshopVariable 子类的 profile。**VariableType 枚举没有 getVariableClass() 之类的映射 API**，采用扫扩展点反查方式。

## 改动点

### 1. 新建 `VariableProfileCollector.java`（ai/ 包）

```java
public class VariableProfileCollector {

    public List<VariableProfile> collect() {
        // 扫 WorkshopVariable 扩展点（12 个真实子类，运行时为准）：
        // TIS.get().getDescriptorList(WorkshopVariable.class)
        // 每个子类的类型标识来自其实例方法 getVariableType()（返回 VariableType 枚举）：
        //   ObjectSetVariable → OBJECT_SET
        //   ObjectSetFilterVariable → OBJECT_SET_FILTER
        //   TimeSeriesSetVariable → TIME_SERIES_SET
        //   StringVariable / NumericVariable / BooleanVariable / DateVariable /
        //   TimestampVariable / ArrayVariable / StructVariable / GeopointVariable /
        //   GeoshapeVariable
        //
        // getVariableType() 是实例方法——获取方式二选一：
        // A. descriptor.newInstance() 后调用（TIS 惯例，注意创建成本）
        // B. 若 descriptor 暴露了类型信息（实现时核查 BaseDescriptor），直接取
    }

    public String toPromptSection(List<VariableProfile> profiles) {
        // 逐类型列出：类型名 / impl FQCN / displayName / 一句话说明
        // 说明中点明关键语义（实现时人工补写进 profile 或此处）：
        //   - OBJECT_SET: 对象集合，表格/列表类 widget 的数据源
        //   - OBJECT_SET_FILTER: 过滤条件，值由运行时交互写入
        //   - TIME_SERIES_SET: 时间序列，趋势图(ChartXYWidget)的数据源
        //   - 定义方式在 definitionConfig（嵌套多态），生成轮会给 schema
    }
}
```

### 2. 与 v2.0 虚构类型的对照（已废弃，防止回潮）

| 已废弃虚构名 | 真实概念 |
|---|---|
| AggregationVariable | "聚合"是 definitionConfig 的一种：`ObjectSetAggregationConfig` |
| FilterVariable | `ObjectSetFilterVariable` |
| TextVariable / NumberVariable | `StringVariable` / `NumericVariable` |

## 验证

1. **编译** 同 step-05
2. **单测** `TestVariableProfileCollector`（`--add-opens` + Assume）：
   - collect() 恰好覆盖 12 个 VariableType 常量（每个枚举值都有对应 profile，无缺漏）
   - 无重复类型（两个子类映射同一枚举 = 异常）
   - OBJECT_SET / OBJECT_SET_FILTER / TIME_SERIES_SET 三个关键类型的 impl 与真实子类 FQCN 一致
3. **prompt 片段抽查**（人工）

## 验收标准

- [ ] 12 个类型全覆盖（以 VariableType.values() 为基准对照）
- [ ] 类型→子类映射经 getVariableType() 反查，无平行枚举
- [ ] 单测通过 + prompt 片段人工抽查通过

## 产出物

`VariableProfileCollector.java` + `TestVariableProfileCollector.java`
