# step-17: 真实 Provider 冒烟场景记录

**状态（2026-12-01）：本机（开发环境）无已配置的 LLM Provider 实例、无已导入本体的 domain——冒烟整体 SKIP，待联调环境执行。**

## SKIP 清单（本机实测）

| 项 | 状态 | 说明 |
|---|---|---|
| `-Dtis.llm.smoke=true` | ⬜ 未开启 | 本机无已配置的 LLM Provider 实例（`LLMProvider.loadAll` 为空） |
| `-Dtis.ai.smoke.domain=<domainId>` | ⬜ 未配置 | 需已定义订单相关 ObjectType 且 GraphRAG 可命中的域 |
| TIS descriptor 运行期 | ✅ 可用 | 本机 descriptor 扫描可用（`--add-opens` 后） |

## 联调环境执行命令

```bash
cd /Users/mozhenghua/j2ee_solution/project/plugins/tis-ontology-plugin
mvn -o test -Dtest=TestRealProviderWorkshopSmoke \
    -DargLine="--add-opens java.base/java.lang=ALL-UNNAMED" \
    -Dtis.llm.smoke=true \
    -Dtis.ai.smoke.domain=<domainId> \
    [-Dtis.ai.smoke.provider=<providerIdentity>]
```

## 场景定义

| 场景 | 需求 | 期望选型量级 | 断言口径 |
|---|---|---|---|
| A（最小） | 订单列表展示 | ObjectSetVariable + ObjectTableWidget（1 变量 + 1 widget） | 结构级：≥1 变量、≥1 widget、generateInstances 不抛（=校验零错误） |
| B（组合） | 订单列表，可按状态筛选，并查看每日订单金额趋势 | ObjectSetVariable / ObjectSetFilterVariable / TimeSeriesSetVariable + ObjectTableWidget / FilterListWidget / ChartXYWidget（3+3 量级） | 同上；组件组合以选型为准（不硬编码断言） |

## 观察记录模板（联调环境跑完填写）

- **Provider**：`<identity>`；**domain**：`<domainId>`
- **成功率**：场景 A ⬜ 过 / ⬜ 挂；场景 B ⬜ 过 / ⬜ 挂（2 场景须全过才算本步完成）
- **选型轮**：A 轮数 __ / 耗时 __ms；B 轮数 __ / 耗时 __ms（tool 调用序列见 progress 日志）
- **生成轮重试分布**（进度消息带「（修复 N 轮）」后缀的即重试）：A：变量 __ / widget __；B：……
- **端到端耗时**：A __ms；B __ms（step-22 调优基线）
- **失败归类**（失败即修：只允许改 PromptBuilder 文本 / step-13 的 prompt 构造，改后复跑）：
  - JSON 畸形：__ 例（修法：__________）
  - 字段幻觉：__ 例（修法：__________）
  - identity 不规范：__ 例（修法：__________）
  - 绑定错误：__ 例（修法：__________）
