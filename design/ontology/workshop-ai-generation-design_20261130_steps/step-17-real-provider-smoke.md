# step-17: 真实 Provider 端到端冒烟（选型 + 生成，不落盘）

**Phase 3** | 工程: **plugins** | 前置: step-16

## 目标

用真实 LLM Provider 跑通「选型 → 逐实例生成 → 校验通过」全流程（内存态，不落盘），验证 prompt 质量与管线健壮性。

## 改动点

### 1. 冒烟入口（main 方法或 @Test，加 Assume 环境保护）

```java
// 场景 A（最小）：需求"订单列表展示"
//   期望选型：ObjectSetVariable + ObjectTableWidget
//   期望产出：1 变量 + 1 widget，校验零错误
//
// 场景 B（组合）：需求"订单列表，可按状态筛选，并查看每日订单金额趋势"
//   期望选型：ObjectSetVariable / ObjectSetFilterVariable / TimeSeriesSetVariable
//            + ObjectTableWidget / FilterListWidget / ChartXYWidget
//   期望产出：3 变量 + 3 widget
//
// 前置：测试 domain 已定义订单相关 ObjectType（GraphRAG 可命中）
// 输出：GenerationBatch 打印（各实例 identity / 绑定关系 / 校验结果）
```

### 2. 过程观察点

- 选型轮：tool 调用序列是否合理（对每个候选取了 schema）、轮数、耗时
- 生成轮：每实例重试次数（>1 说明 prompt 或 schema 说明有改进空间）
- 失败模式归类：JSON 畸形 / 字段幻觉 / identity 不规范 / 绑定错误 —— 分别对应不同的 prompt 修正方向

### 3. 结果不落盘

本步只到内存校验通过为止。落盘在 step-18。

## 验证

1. **联调环境要求**：可用 LLM Provider（OpenAI 兼容任一）+ 已配置本体的 domain；无环境则记录 SKIP 清单
2. **场景 A/B 各跑一遍**，记录：
   - 成功率（2 场景须全过）
   - 每实例重试分布
   - 端到端耗时
3. **失败即修**：任何失败案例当场归类并微调 prompt（改动只允许发生在 PromptBuilder 文本 / step-13 的 prompt 构造），改后复跑

## 验收标准

- [ ] 场景 A、B 全部通过（内存态校验零错误）
- [ ] 失败案例有归类记录与对应 prompt 修正
- [ ] 端到端耗时记录（作为 step-22 调优基线）

## 产出物

冒烟测试类 + 场景记录（成功率 / 重试分布 / 失败归类 / 耗时）
