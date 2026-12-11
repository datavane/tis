# 07a - ChatBI 升级式 Auto 执行模式设计（Pipeline + 受限 ReAct 并存）

> 设计日期：2026-12-09
> 上游文档：[07-auto-ontology-vs-tis-chatbi.md](./07-auto-ontology-vs-tis-chatbi.md) §3.1（查询架构分歧）、§7.2（受限 ReAct 建议）、§7.4（评估口径警告）
> 状态：设计稿（2026-12-11 已对照两仓库代码核验并修订——主要修正：LLMProvider.chat 实际签名、升级矩阵实施要点；同日 concrete-extends-concrete spike 验证 4/4 全绿，M2 前置阻塞项解除，见 §3.2 硬规则 4）
> 涉及仓库：`tis-solr`（core 抽象层）、`plugins/tis-ontology-plugin`（实现层）、`tis-console`（前端）

---

## 0. TL;DR

在 ChatBI 执行层引入**双执行器**：现有的固定五步 pipeline 保持不变，作为**快速路径**；新增**受限 ReAct 执行器**（工具集 = retrieve / run_sql / submit），作为复杂查询的兜底路径。`auto` 模式下**所有请求先进 pipeline，仅当校验失败且重试预算耗尽时升级**进 ReAct——升级决策不需要预判难度，「实际失败」这个事实信号本身就是路由依据。简单题零额外开销，复杂题用多轮探索换命中上限。

| 模式 | 行为 | 适用 |
|---|---|---|
| `pipeline` | 现状五步流水线，重试 ≤2（完全等价于今天的行为） | 延迟敏感、行为需完全确定的场景 |
| `react` | 直接进受限 ReAct 循环 | 调试/评估 agent 路径 |
| `auto`（默认） | pipeline 先行 → 失败升级 react | 生产默认 |

核心约束一句话：**keyword 白名单失败永不升级（安全边界）；agent 轮次硬封顶；观察窗口截断；校验器三步全复用零改动。**

---

## 1. 背景与目标

### 1.1 现状（代码事实）

- `DefaultChatBIService.ask()`（`plugins/tis-ontology-plugin/.../chatbi/DefaultChatBIService.java:100-253`）是唯一执行路径：检索 → 拼 prompt → LLM 生成 → 静态校验（keyword/AST/EXPLAIN）→ 执行，校验失败后用 `buildRetryPrompt` 把上一轮错误反馈带回（:217），做**仅带错误反馈的固定重试** ≤ `maxRetry`（`:154-222`）——重试时不能调工具（不能再检索）、轮次是固定重试而非模型自主决策。
- 这个 while 循环已经是一个**退化版 ReAct**：有 observation 回传（`validationResult.reasonAndIssue()`），只是重试时**不能调工具**（不能再检索）、轮次是固定盲重试而非模型自主决策。agent 化的真实改动面 = 把循环体抽成策略 + 给模型加工具。
- 观测层现成：`stepCallback` + `TraceStep`（core，`tis-plugin/.../chatbi/TraceStep.java`）+ `TraceWriter` jsonl + SSE 事件 `LLM_CHAT_BI_STEP_RECORD`（`OntologyAction.java:114-127` → 前端 `ontology.chat-bi.query.component.ts:252-258`）。
- 历史 Trace 回放已有：`/base/ontology/{domain}/chat-bi` 的「历史 Trace」tab，`doGetChatbiTraces` / `doGetChatbiTraceDetail`（`OntologyAction.java:743/784`），汇总列 retryCnt/llmMs/executeMs 由 `parseTraceSummary`（`:853`）从 jsonl 现算。

### 1.2 目标

1. 简单题（pipeline 首轮/重试内命中）**延迟与成本零增加**；
2. 复杂多表题失败后能**再检索一轮、多轮改 SQL**，提升最终命中率；
3. 延迟上界可控（轮次硬封顶），SSE 全程可见 agent 每轮动作与思考；
4. trace jsonl 与前端历史 Trace 完整区分两种模式，支撑后续评估（升级率/挽回率）。

### 1.3 非目标（本期明确不做）

- ❌ 预测式路由（先分类难度再选模式）——误判成本不对称，且分类器本身也是一次调用；
- ❌ RL rollout / episode 训练（auto-ontology 的野心，不抄）；
- ❌ 多轮对话 / conversation 持久化（07 文档已确认两者均为单轮，维持）；
- ❌ `ask_user` 澄清、`predict` 预测等扩展工具；
- ❌ 跨域 / 跨库 join。

---

## 2. 总体架构

### 2.1 架构图

```
                          ask(domain, nlq, forceQueryExecute, stepCallback)
                                            │
                              ┌─────────────▼──────────────┐
                              │  DefaultChatBIService      │  ← 入口签名不变（ChatBIService 接口零改动）
                              │  (编排者 orchestrator)      │
                              └──────┬─────────────────────┘
                                     │ 按 executionModeConfig.execute(ctx) 多态分派
              ┌──────────────────────┼──────────────────────────┐
              │ mode=pipeline        │ mode=auto                │ mode=react
              ▼                      ▼                          ▼
   ┌────────────────────┐  ┌────────────────────┐   ┌────────────────────┐
   │ PipelineExecutor   │  │ PipelineExecutor   │   │ ReactExecutor      │
   │ (现状 Step2~6 平移) │→ │ 失败? ──升级条件──→ │   │ (受限 ReAct 循环)   │
   └────────────────────┘  │  └───── yes ───────┘   └────────────────────┘
                           │        │ no                     ▲
                           └────────┼────────────────────────┘
                                    │ 升级时携带:
                                    │  失败 SQL + validationResult.reasonAndIssue()
                                    │  作为 agent 初始 observation
                                    ▼
                     共用：GraphRAGService.retrieve / validateSql(keyword→AST→EXPLAIN)
                          / executeQuery / TraceWriter / stepCallback→SSE
```

### 2.2 关键设计决策

| # | 决策点 | 选定方案 | 理由 / 被否方案 |
|---|---|---|---|
| D1 | 路由方式 | **升级式**（失败后升级） | 预测式误判成本不对称（简单题误判白烧 3~5 轮、复杂题误判双份启动费）；「实际失败」是最准的难度信号 |
| D2 | agent 协议形态 | **JSON action 协议**（`LLMProvider.chat` + `TISJsonSchema.oneOf`，每轮输出 `{action, args, thought}`） | 文本 ReAct（`Thought:/Action:/Observation:`）需正则解析、易碎；TIS 已有 `TISJsonSchema`（支持 oneOf/enum/required/const，`tis-plugin/.../aiagent/llm/TISJsonSchema.java`）可直接做结构化约束 |
| D3 | SSE 事件类型 | **复用** `LLM_CHAT_BI_STEP_RECORD`，载荷 `data` 内新增字段 | 新增 EventType 需动 `SSERunnable` 枚举 + 前端 EventSourceSubject 订阅三处；`OntologyAction.java:120-122` 对 `step.data()` 本来就是整包透传（`createUdfDescs`），新字段**自动到达前端** |
| D4 | TraceStep 签名 | **不动 record 五字段签名**，新信息（mode/turn/thought）放 `data` JSONObject | `TraceStep` 是 core record，改签名波及全部工厂方法与历史 jsonl 兼容 |
| D5 | 工程边界 | 接口（`ChatBIExecutor`、action 常量）进 **core tis-plugin**；两个执行器实现进 **tis-ontology-plugin** | 遵循 CLAUDE.md 工程边界规则：抽象层不放具体实现，实现层不放可复用抽象 |
| D6 | 检索信号预分流 | **P2 可选项**，本期不实现 | 先用纯升级式拿到「升级率/挽回率」真实数据，再决定是否值得预分流 |
| D7 | 模式配置形态 | **抽象基类 `ExecutionModeConfig` + Pipeline/React/Auto 三子类**（多态 Describable，子类实现抽象 `execute(ctx)` 执行入口、一行委托执行器类；**不设 ChatBIExecutor 接口与工厂**） | 三模式的参数集与行为正在分化（agent 预算参数与 pipeline 无关、预分流开关只属 auto），平铺类 + mode 枚举会把互斥参数混在一屏、分派靠 switch；「多态体系旁挂同长度枚举」是既定反模式 |

---

## 3. 后端设计

### 3.1 文件改动总览

**core（tis-solr/tis-plugin）**——只加抽象与常量：

| 文件 | 动作 | 内容 |
|---|---|---|
| `.../ontology/chatbi/ExecutionContext.java` | 新增 | 请求级上下文 record（domain/nlq/检索结果/LLMProvider/各 config/stepCallback/traceSink/reqId；执行器与模式子类共用） |
| `.../ontology/chatbi/ChatBIConstants.java` | 修改 | 新增 step 常量、data 字段键名常量（`KEY_MODE`/`KEY_TURN`/`KEY_THOUGHT`/`KEY_TOOL`…） |
| `.../ontology/chatbi/ChatBIResult.java` | 修改 | 新增 `mode`/`escalated`/`turns`/`failureKind` 四字段与 getter（含内嵌 `FailureKind` 失败分类枚举；加兼容构造器，旧静态工厂委托） |

**实现层（plugins/tis-ontology-plugin）**：

| 文件 | 动作 | 内容 |
|---|---|---|
| `.../chatbi/DefaultChatBIService.java` | 重构 | `ask()` 收敛为编排者：检索一次 + 分派执行器；Step2~6 循环体迁出 |
| `.../chatbi/execute/PipelineChatBIExecutor.java` | 新增 | 现 pipeline 逻辑平移（行为逐字节不变） |
| `.../chatbi/execute/ReactChatBIExecutor.java` | 新增 | 受限 ReAct 循环 |
| `.../chatbi/execute/EscalationChatBIExecutor.java` | 新增 | auto 升级编排：pipeline 先行 + 失败分类（FailureKind）+ 升级引导 |
| `.../chatbi/execute/AgentActionProtocol.java` | 新增 | JSON action schema 定义 + 解析/校验 |
| `.../chatbi/execute/AgentPrompts.java` | 新增 | agent system prompt 模板 + 升级引导 prompt |
| `.../chatbi/config/ExecutionModeConfig.java` | 新增 | **抽象基类**：多态判别 + 抽象 `execute(ctx)` 执行入口（基类不放公共参数） |
| `.../chatbi/config/PipelineModeConfig.java` | 新增 | pipeline 模式（零专属参数，重试预算仍由 RetryConfig 承载） |
| `.../chatbi/config/ReactModeConfig.java` | 新增 | react 模式：maxAgentTurns / maxSqlRuns / observationMaxChars |
| `.../chatbi/config/AutoModeConfig.java` | 新增 | auto 模式：继承 React 预算；P2 预分流等私有开关将来落此类 |
| `.../ontology/EnableChatBI.java` | 修改 | 注入 `ExecutionModeConfig`（ordinal 8）+ `getChatBIService()` 透传 |

### 3.2 配置：`ExecutionModeConfig` 多态化（抽象基类 + 三子类）

模式不只是「一个枚举值 + 一组平铺参数」——三种模式各自拥有专属参数集（agent 预算三参数与 pipeline 无关）与专属行为（P2 检索信号预分流只属 auto），持续分化中。因此按 CLAUDE.md 原则一「单个结构对象 → 字段声明为 Describable 子类」的形态改写为**抽象基类 + 三个具体子类**（参照 OpenAIModel.model——tis-solr/tis-plugin 内唯一含候选裁剪的多态先例；MetricConfig.valueType 在 plugins 侧工程），模式判别由 descriptor 承担，**不再设平行枚举**（`ChatBIExecMode` 之类同长度枚举 = 重复分类体系，既定反模式）；模式相关行为封装进子类。原则二 ENUM 管的是「取值是固定选项的叶子字段」，此处判别背后是行为分化，不适用。

#### 类层次与字段

```java
/**
 * 模式配置基类：判别 + 执行入口。基类不放任何公共参数字段。
 */
public abstract class ExecutionModeConfig implements Describable<ExecutionModeConfig> {

    /** 本模式的执行入口；行为本体在 execute 包执行器类，子类一行委托 */
    public abstract ChatBIResult execute(ExecutionContext ctx);
}

/** 固定流水线：零专属参数（重试预算等仍由 RetryConfig/ValidationConfig 承载，各模式共用） */
public class PipelineModeConfig extends ExecutionModeConfig {

    @Override
    public ChatBIResult execute(ExecutionContext ctx) {
        return PipelineChatBIExecutor.INSTANCE.execute(ctx);
    }

    @TISExtension
    public static class DftDesc extends Descriptor<PipelineModeConfig>
            implements DescriptorUseableShortComment {
        @Override public String getDisplayName() { return "Pipeline"; }
        @Override public String shortComment() { return "固定五步流水线，失败盲重试≤N，延迟最低"; }
    }
}

/** 受限 ReAct：agent 预算三参数 */
public class ReactModeConfig extends ExecutionModeConfig {

    /** agent 最大轮次（一次 LLM 决策 + 一次工具执行 = 一轮），硬上界 */
    @FormField(type = FormFieldType.INT_NUMBER, ordinal = 1, validate = {Validator.require, Validator.integer})
    public Integer maxAgentTurns;          // dft 6

    /** agent 单次 run_sql 最大次数，防止「无限试错」 */
    @FormField(type = FormFieldType.INT_NUMBER, ordinal = 2, validate = {Validator.require, Validator.integer})
    public Integer maxSqlRuns;             // dft 5

    /** 工具观察结果注入 prompt 前的字符截断（对齐 auto-ontology 8000） */
    @FormField(type = FormFieldType.INT_NUMBER, ordinal = 3, validate = {Validator.require, Validator.integer})
    public Integer observationMaxChars;    // dft 8000

    @Override
    public ChatBIResult execute(ExecutionContext ctx) {
        return ReactChatBIExecutor.INSTANCE.execute(ctx);
    }

    @TISExtension
    public static class DftDesc extends Descriptor<ReactModeConfig>
            implements DescriptorUseableShortComment {
        @Override public String getDisplayName() { return "ReAct"; }
        @Override public String shortComment() { return "受限 ReAct：模型自主多轮检索/改写"; }
    }
}

/** Auto = pipeline 优先 + 失败升级，agent 预算继承 React（升级复用同一套预算） */
public class AutoModeConfig extends ReactModeConfig {

    // P2 预分流等 auto 私有开关将来落在这里（如 weakSignalPreRoute，默认 false）

    @Override
    public ChatBIResult execute(ExecutionContext ctx) {
        return EscalationChatBIExecutor.INSTANCE.execute(ctx); // 内部复用 Pipeline/React 两个执行器
    }

    @TISExtension
    public static class DftDesc extends Descriptor<AutoModeConfig>
            implements DescriptorUseableShortComment {
        @Override public String getDisplayName() { return "Auto"; }
        @Override public String shortComment() { return "先流水线，校验失败后升级多轮推理（推荐）"; }
    }
}
```

#### 工程约定（4 条硬规则）

1. **默认选中与回填**：`EnableChatBI` 增加 `@FormField(ordinal = 8, validate = {Validator.require}) public ExecutionModeConfig executionModeConfig;`——TIS 自动检测为多态嵌套子表单，前端渲染三候选下拉（displayName 供选择，shortComment 派生 help）。默认选中靠 json `dftVal` **逐字匹配** `getDisplayName()`；`createDefaultExecutionModeConfig()` 必须**物化成完整子树**——返回字段全非 null 的 `AutoModeConfig` 实例（参照 `EnableChatBI.java:165-202` 现有 default 工厂模式与「重建路径默认值物化完整子树」约定）。
2. **无存量兼容负担**：本字段为设计阶段新增（M1 未实施），不存在旧 XML，无需 LegacyEnumShapeConverter / readResolve / omitField 兜底。日后若再改子类类名，才按「同名字段换类型必抛 InstantiationException」「删已落盘字段靠 XStream omitField」既有惯例处理。
3. **descriptor 注册一个不能漏**：三个具体子类各配 `@TISExtension DftDesc`，漏标任一 = 候选静默缺失（动态 SPI resolver 链路特性，全链无报错）。
4. **具体继承具体的候选验证（✅ 已完成 spike，2026-12-11）**：`AutoModeConfig extends ReactModeConfig`（具体类继承具体类）——代码核验证实 main 源码零先例（`visitAncestorsClass` 合并路径只被 abstract→concrete 的 `OpenAIModel` 验证过），但 **spike 测试 `TestExecutionModeSpikeConcreteExtendsConcrete` 4/4 全绿**，机制逐项成立：
    - **候选齐全**：`DescriptorExtensionList._load` 用 `describableType.isAssignableFrom(d.getT())` 判定，按抽象基类枚举时父类 React 与子类 Auto descriptor **同时注册**（三候选齐）；
    - **宿主字段透传**：`PropertyType.getApplicableDescriptors()`（`PropertyType.java:936`）同样收齐三候选——前端下拉数据源无缺口；
    - **GET 渲染**：嵌套候选含三 impl，Auto 候选完整渲染继承链字段（maxAgentTurns/maxSqlRuns 均在 attrs）；
    - **json 两层合并**：`AutoMode.json` 只覆盖 maxSqlRuns（dftVal=4），maxAgentTurns 从父类 `ReactMode.json` 继承（dftVal=6）——`visitAncestorsClass` 父→子合并、子类同名 key 覆盖语义在 concrete-extends-concrete 下行为正确；
    - 测试落位 `tis-plugin/src/test/java/com/qlangtech/tis/extension/model/TestExecutionModeSpikeConcreteExtendsConcrete.java`（fixture `ExecutionModeSpikePlugin` + json 资源同包 test 资源目录），可直接改造为 M2 的 `TestExecutionModeDescriptors` 骨架。

#### 边界

子类承载「参数 + 执行入口（一行委托）」，循环/编排本体仍在 `execute/PipelineChatBIExecutor` / `execute/ReactChatBIExecutor` / `execute/EscalationChatBIExecutor`——**配置类落盘、执行器运行期**，序列化载荷不混入行为代码。这样两种结构各归其位：继承树（config 子类）表达三选一的**判别**，执行器层表达 Escalation 对 Pipeline+React 的**组合复用**。把执行逻辑直接搬进 config 子类的四条出路（兄弟类跨类借行为 / 双份循环复制 / instanceof 泄漏回编排者 / Flow helper 重生）均劣于现状，故不合并。

### 3.3 执行入口与请求上下文（core）

**不设** `ChatBIExecutor` 接口与 `newExecutor()` 工厂——模式子类直接实现抽象 `execute(ctx)`（对外「模式类即执行入口」），行为本体委托 execute 包执行器类，避免「config → factory → executor」双重分派（该接口无第二个实现来源，属纯间接层）。

```java
package com.qlangtech.tis.plugin.ontology.chatbi;

/**
 * 请求级上下文 record（core 定义，模式子类与执行器共用）。
 * 无状态执行器单例 + 请求级上下文，天然并发安全。
 */
public record ExecutionContext(
        String domain,
        String nlq,
        boolean forceQueryExecute,
        RetrievalResult retrievalResult,     // Step1 检索结果，编排者统一执行后传入
        LLMProvider llmProvider,
        RetryConfig retryConfig,
        ValidationConfig validationConfig,
        ExecutionConfig executionConfig,
        ExecutionModeConfig modeConfig,      // 被分派的模式子类实例；React/Auto 执行器入口收敛转型取预算参数
        Consumer<TraceStep> stepCallback,    // SSE 透出
        List<TraceStep> traceSink,           // trace jsonl 收集（与 stepCallback 同步 append）
        String reqId) {
}
```

要点：

1. **检索上移到编排者**。`DefaultChatBIService.ask()` 只做：reqId 生成 → Step1 检索（`:113-136` 原样保留，含空结果短路 fail）→ 组装 `ExecutionContext` → `executionModeConfig.execute(ctx)` 多态分派（无 mode switch）。两种模式共享同一次检索结果（升级路径不重复检索的钱）。
2. `traceSink` 与 `stepCallback` 由编排者用一个同时 append 两处的 Consumer 包装，执行器不感知 jsonl 落盘细节。

### 3.4 `PipelineChatBIExecutor`：现状平移

把 `DefaultChatBIService.ask()` 的 `:138-253`（prompt 组装 → while 重试循环 → 执行）**逐行迁入** `execute()`，仅做机械替换：

- `retrievalResult` / `domain` / `nlq` 从 `ctx` 取；
- trace 收集改走 `ctx.traceSink()` + `ctx.stepCallback()`；
- 最终 `ChatBIResult` 构造携带 `mode=pipeline, escalated=false, turns=retryCnt`。

**验收标准：mode=pipeline 下，同一 nlq 的 trace jsonl 与改造前逐行一致（除新增 mode 字段）。**

### 3.5 `ReactChatBIExecutor`：受限 ReAct 循环

#### 3.5.1 工具集

| 工具 | 参数 | 实现 | 确定性检查 | 对应 auto-ontology |
|---|---|---|---|---|
| `retrieve` | `query: string` | 对已构建的 `retrievalResult.promptContext()` 做**追加检索**：以 `query` 为新 nlq 调 `GraphRAGService.retrieve(domain, query, options)`，将两次子图合并去重后重建 promptContext | 无 LLM（同 auto-ontology 原则：「找什么」是策略决策） | retrieve |
| `run_sql` | `sql: string` | 走 `validateSql()` 三步（keyword→AST→EXPLAIN）→ 全部通过才 `executeQuery()` | 失败原因原文回给模型（= observation） | run_sql（含 submit 前置检查） |
| `submit` | `sql: string` | 同 `run_sql` 校验，通过即**终止循环**，结果作为最终答案 | 同上 | submit |

明确**不做**：`ask_user`（单轮约束）、`predict`（依赖外部服务）、自由 `grep`（检索面已由 GraphRAG 收敛）。

`run_sql` 与 `submit` 的区别：`run_sql` 是**试探**（看行数/看数据形态再决定下一步，如先查 distinct 值再聚合），`submit` 是**交付**。两者共用确定性检查，但只有 `submit` 结束 episode；`run_sql` 的结果行不进入最终 `ChatBIResult`。

#### 3.5.2 JSON action 协议（决策 D2）

每轮让模型输出结构化 JSON，用 `TISJsonSchema` 强约束（经 `LLMProvider` 现有 schema 通道传入）。⚠️ 签名事实核正：`LLMProvider` **不存在** `chat(context, userPrompt, systemPrompt)` 三参 String 版——实际入口是 final 的 `chat(IAgentContext, UserPrompt, List<String> systemPrompt)`（`LLMProvider.java:240`），结构化约束走其重载 `chat(..., ITISJsonSchema)`（`:244`），TISJsonSchema 经由此通道生效；`LLMResponse` 已自带 promptTokens/completionTokens（`:821-890`），agent_turn 的 token 记账零新增通道：

```json
{
  "oneOf": [
    {
      "properties": {
        "action": {"const": "retrieve"},
        "thought": {"type": "string", "description": "一句话说明为什么要再检索"},
        "query":   {"type": "string", "description": "新的检索问句"}
      },
      "required": ["action", "thought", "query"]
    },
    {
      "properties": {
        "action": {"const": "run_sql"},
        "thought": {"type": "string"},
        "sql":     {"type": "string"}
      },
      "required": ["action", "thought", "sql"]
    },
    {
      "properties": {
        "action": {"const": "submit"},
        "thought": {"type": "string"},
        "sql":     {"type": "string"}
      },
      "required": ["action", "thought", "sql"]
    }
  ]
}
```

解析失败（模型输出不合 schema）的容错：先尝试 `PromptBuilder.extractSqlFromCodeBlock` 兜底提取 SQL 当作 `run_sql`；仍失败则记一轮 `agent_turn(ok=false)`，连续 2 轮协议违例 → 终止并 fail。

#### 3.5.3 循环主体

```java
public ChatBIResult execute(ExecutionContext ctx) {
    // 工厂保证 modeConfig 一定是 ReactModeConfig（Auto 继承之），入口收敛转型一次
    ReactModeConfig cfg = (ReactModeConfig) ctx.modeConfig();
    int turn = 0, sqlRuns = 0;
    String conversationTail = bootstrap(ctx); // 见 3.6 升级引导
    while (turn < ctx.modeConfig().getMaxAgentTurns()) {
        turn++;
        // 1) LLM 决策（TISJsonSchema 约束）
        AgentAction action = callLLM(ctx, conversationTail, turn);   // TraceStep: agent_turn
        // 2) 工具执行（确定性）
        switch (action) {
            case Retrieve r -> {
                retrieval = mergeRetrieve(ctx, r.query());             // TraceStep: tool_retrieve
                conversationTail = renderObservation(retrieval, ctx);  // 截断 observationMaxChars
            }
            case RunSql s -> {
                if (++sqlRuns > ctx.modeConfig().getMaxSqlRuns()) { /* fail: sql 预算耗尽 */ }
                ValidationResult v = validateSql(ctx, s.sql());       // TraceStep: tool_validate
                if (v.valid()) {
                    QueryResult qr = executeQuery(ctx, s.sql());      // TraceStep: tool_execute
                    conversationTail = renderRows(qr);                // 截断
                } else {
                    conversationTail = v.reasonAndIssue();            // 错误原文回给模型
                }
            }
            case Submit s -> {
                ValidationResult v = validateSql(ctx, s.sql());
                if (v.valid()) return success(ctx, s.sql(), turn);    // 唯一成功出口
                else conversationTail = v.reasonAndIssue();           // submit 校验失败继续循环
            }
        }
    }
    return fail(ctx, "agent turn budget exhausted", turn);
}
```

**终止条件**（全列表）：`submit` 校验通过（成功）｜`maxAgentTurns` 耗尽｜`maxSqlRuns` 耗尽｜**keyword 白名单失败（立即 fail，不回给模型）**｜连续 2 轮协议违例｜LLM API 层失败。

keyword 白名单是设计过的安全边界（07 文档 §6.2 第 3 条），在 agent 循环里同样**不进入 observation**——模型不能通过多轮对话「学会」绕过白名单的说法。

#### 3.5.4 上下文与 token 控制

- system prompt 固定不变（含本体子图 context + 工具说明 + 约束），每轮**只重写 user prompt 的尾部 observation**（`UserPrompt` 每轮重建，`chat(IAgentContext, UserPrompt, List<String> systemPrompt, ...)` 现有签名即支持）；
- observation（检索结果/结果行/错误）统一过 `observationMaxChars` 截断（`dft 8000`，对齐 auto-ontology `TEXT_TO_SQL_REACT_*` 附录参数）；
- `run_sql` 返回行渲染只取前 N 行 + 列名 + 行数摘要（不整表灌入）。

### 3.6 升级编排（`DefaultChatBIService` 收敛后）

#### 3.6.1 升级条件矩阵（唯一权威表）

| pipeline 结局 | 升级？ | 理由 |
|---|---|---|
| 校验通过（首轮或重试内） | 否（成功返回） | — |
| keyword 白名单失败 | **否，直接 fail** | 安全边界，不重试不升级 |
| AST/EXPLAIN 校验失败，且 `maxRetry` 已耗尽 | **是** | 典型的「盲重试解决不了，需要换个信息增量」场景 |
| SQL 提取失败（`extract` 空白）且 `maxRetry` 已耗尽 | **是** | 模型输出格式问题，agent 协议（JSON schema）反而更稳 |
| LLM API 调用失败（网络/限流/鉴权） | **否，直接 fail** | 基础设施错误，升级无意义且会放大故障 |
| 检索结果为空（`objectTypes` 空） | **否，直接 fail**（现状行为） | 无 grounding，agent 也没有原料 |

判定机制：矩阵**不解析错误字符串**——`PipelineChatBIExecutor` 在每个 fail 出口设置 `ChatBIResult.failureKind`（内嵌枚举：`KEYWORD_VIOLATION` / `LLM_API` / `RETRIEVE_EMPTY` / `VALIDATION_EXHAUSTED` / `EXTRACT_EXHAUSTED` / `INTERNAL_ERROR` / `NONE`），升级判定退化为一次枚举白名单判断（∈ {`VALIDATION_EXHAUSTED`, `EXTRACT_EXHAUSTED`}）。

⚠️ 实施要点（代码核验发现）：①现状 `ask()` :207-212 用 `reason().contains("keyword")` 字符串匹配判定 keyword 不重试——落 failureKind 时**必须一并替换**该脆弱匹配；②fail 出口共 6 处（:135/:168/:184/:211/:242/:251），:251 兜底异常对应 `INTERNAL_ERROR`；③SQL 提取失败（:178-185）**不经 ValidationResult**、无错误文本可带回，EXTRACT_EXHAUSTED 升级分支的初始 observation 无校验错误原文，升级引导 prompt 需为该分支单独措辞（如「此前生成的 SQL 无法从模型输出中提取」）。

#### 3.6.2 升级上下文传递

升级不是「重头再来」，pipeline 的失败产物是 agent 的**初始信息增量**（等价于把现有 `buildRetryPrompt` 的错误反馈从单发变多轮）：

```
agent 初始 user prompt =
  原始 nlq + 语义子图 context
  + "首轮流水线已尝试以下 SQL 但未通过校验：{失败SQL}"
  + "校验失败原因：{validationResult.reasonAndIssue()}"
  + "你可以检索更多上下文、试运行 SQL 观察，或提交修正后的 SQL。"
```

升级瞬间发一条独立 TraceStep 供前端渲染提示条：

```java
TraceStep.of("escalation", true,
    "pipeline failed after " + retryCnt + " attempts, escalating to agent mode",
    data: {failReason, failedSql, mode:"auto", turn:0}, 0);
```

#### 3.6.3 检索信号预分流（P2，本期不实现，留判定函数草案）

Step1 检索后已有免费确定性信号：`objectTypes.size()`、linker 数、glossary 命中数、子图 token 占用。可定义：

```
weakSignal = (objectTypes.size() >= 3) || (linkers.size() >= 2)
          || (estimatedTokens > tokenBudget * 0.8)
```

信号弱 → 跳过 pipeline 直接进 react。**上线前置条件**：M2 结束后用真实 trace 数据回答「升级率多少、其中多少是 weakSignal 命中的」，若 > 60% 再启用，避免拍脑袋路由。

### 3.7 TraceStep 扩展（决策 D4：不动 record 签名）

新增 step 常量（进 `ChatBIConstants`，与前端 `STEP_COLORS` 对齐）：

| step 常量 | 含义 | data 约定字段 |
|---|---|---|
| `escalation` | 升级事件（仅 auto 模式） | `mode`, `failReason`, `failedSql`, `turn=0` |
| `agent_turn` | 一轮 LLM 决策 | `mode`, `turn`, `thought`, `action`（retrieve/run_sql/submit）, `model`, `promptTokens`, `completionTokens`, `millis` |

⚠️ 实施要点：现有 step 名 `retrieve`/`prompt`/`extract`/`validate` 在 `ChatBIConstants` 中**没有常量**（`ChatBIConstants` 仅有 llm/execute/error 三个，其余是 `TraceStep` 工厂方法内字面量）——新增上述 5 个 step 常量时顺手把既有字面量一并收编进 `ChatBIConstants`。
| `tool_retrieve` | 追加检索执行 | `mode`, `turn`, `otsCount`, `linkersCount`, `millis` |
| `tool_validate` | agent 内 SQL 校验 | `mode`, `turn`, ok, `reason`, `issues` |
| `tool_execute` | agent 内试运行 | `mode`, `turn`, `rows`, `millis` |

前端渲染规则：凡 `data.mode` 存在即 agent 侧 step；`turn` 用于分组。

`parseTraceSummary`（`OntologyAction.java:853`）同步扩展：汇总 `mode`（出现 escalation 即 auto+升级）、`turnCnt`（max of agent_turn.turn）、`escalated` 布尔——**从 jsonl 现算，TraceWriter 不改**。⚠️ 现有 success 判定（`:895` `hasExecute && !hasError`）会把「只生成 SQL 不执行」的请求标为失败——mode 化后需同步修正该口径。

### 3.8 SSE 契约扩展（决策 D3）

- 步事件：复用 `LLM_CHAT_BI_STEP_RECORD`。`OntologyAction.java:120-122` 对 `step.data()` 整包透传（`createUdfDescs(step.data())`），3.7 的 data 新字段**无需改 OntologyAction 的步转发代码**；
- 终事件：`AI_AGNET_DONE` 载荷新增 `mode` / `escalated` / `turns` 三键（`OntologyAction.doChatbiQuery` 结果组装处，`:133-146` 附近加 3 行）；
- **向后兼容**：前端对无 `mode` 字段的旧载荷一律按 pipeline 处理。

### 3.9 `ChatBIResult` 扩展

新增字段与 getter：`mode`（String）、`escalated`（boolean）、`turns`（int）、`failureKind`（内嵌枚举 `FailureKind`，pipeline 执行器在每个 fail 出口设置，供升级矩阵判定与 trace 归因）。既有构造器保留（旧字段缺省 `mode="pipeline", escalated=false, turns=retryCnt, failureKind=NONE`），新增全参构造器。调用点改动：`DefaultChatBIService`（迁入 executor 后的 3 处 return）+ 无其他（`ChatBIResult.fail/success` 静态工厂签名兼容不动）。

### 3.10 `DefaultChatBIService` 重构后的形态

```java
public ChatBIResult ask(String domain, String nlq, boolean forceExecute,
                        Consumer<TraceStep> stepCallback) {
    // reqId + Step1 检索（原 :106-136 原样保留）
    // 包装 traceSink + stepCallback → 组装 ExecutionContext
    // 多态分派，无 mode switch（D7）：
    //   PipelineModeConfig → PipelineChatBIExecutor
    //   ReactModeConfig    → ReactChatBIExecutor
    //   AutoModeConfig     → EscalationChatBIExecutor（内部：pipeline 先行
    //                         → 按 FailureKind 矩阵判定 → 发 escalation step
    //                         → 转 ReactChatBIExecutor 并注入初始 observation）
    return executionModeConfig.execute(ctx);
}
```

`ChatBIService` 接口、`EnableChatBI.ask()` 委托（`:137-139`）、`OntologyAction.doChatbiQuery` 入口签名**全部不变**。

---

## 4. 前端设计（tis-console）

改动收敛在两个文件：`src/base/ontology.chat-bi.query.component.ts`（实时查询）与 `src/base/ontology.chat-bi.component.ts`（历史 Trace tab）。`EnableChatBI` 的 mode 配置表单由 TIS 表单机制按**多态 Describable** 自动渲染（Pipeline/ReAct/Auto 三候选下拉，dftVal 匹配 displayName、shortComment 派生 help），**前端零改动**。

### 4.1 实时查询组件（`ontology.chat-bi.query.component.ts`）

#### 4.1.1 类型与配色扩展

```ts
interface TraceStepItem {
  step: string;
  ok: boolean;
  message: string;
  millis: number;
  data?: any;   // 新增约定字段：data.mode / data.turn / data.thought
}

const STEP_COLORS: Record<string, string> = {
  retrieve: 'blue', prompt: 'purple', llm: 'geekblue', extract: 'cyan',
  validate: 'green', execute: 'success', error: 'error', exception: 'error',
  // ↓ 新增（与 3.7 表逐字对应）
  escalation:    'orange',
  agent_turn:    'magenta',
  tool_retrieve: 'blue',
  tool_validate: 'green',
  tool_execute:  'success',
};
```

#### 4.1.2 升级提示条

SSE 收到 `step === 'escalation'` 时置 `escalated = true` 并在流水线面板顶部插入一次性提示（对应「有时快有时慢」的感知管理——简单题此条永不出现）：

```html
<div class="trace-panel">
  <nz-alert *ngIf="escalated" nzType="warning" nzShowIcon
            nzMessage="首轮流水线未命中，已升级为多轮推理（Agent 模式），耗时会更长"
            style="margin-bottom:8px"></nz-alert>
  <div class="trace-title">…</div>
```

#### 4.1.3 agent 轮次分组渲染

同一 `data.turn` 的步骤渲染进一个分组行，`thought` 以引用样式展示（对标 auto-ontology `ThinkingMessage` 的叙事层，但只在 agent 模式出现）：

```html
<ng-container *ngFor="let g of groupedSteps">
  <div *ngIf="g.turn > 0" class="turn-row">
    <nz-tag nzColor="magenta">第 {{ g.turn }} 轮</nz-tag>
    <span class="turn-action">{{ g.action }}</span>
    <div *ngIf="g.thought" class="thought-block">💭 {{ g.thought }}</div>
  </div>
  <div *ngFor="let s of g.steps" class="step-row">  <!-- 复用现有行渲染 -->
    …
  </div>
</ng-container>
```

```ts
// 按 turn 归组：turn===0（pipeline 侧 + escalation）平铺在前，
// agent 步骤按 data.turn 升序分组；纯前端计算，SSE 逐条 push 时增量归组
get groupedSteps(): TurnGroup[] { ... }
```

运行中状态：`running` 时 agent 分组行尾跟随 nz-spin（复用现有 `:115` 的模式）。

#### 4.1.4 SSE 解析兼容

订阅处理（`:258-285`）不动事件类型；`LLM_CHAT_BI_STEP_RECORD` 分支内 `escalation` 触发提示条，其余照旧 push。旧后端（无 data.mode）行为与现状完全一致——**前端先发或后发都兼容**。

### 4.2 历史 Trace tab（`ontology.chat-bi.component.ts`）

数据源 `doGetChatbiTraces` / `parseTraceSummary` 已扩展（3.7），列表新增两列、明细支持分组：

| 改动 | 内容 |
|---|---|
| 列「模式」 | `item.mode` → nz-tag：pipeline=blue / react=purple / auto未升级=green / **auto已升级=orange**（escalated=true） |
| 列「轮次」 | `item.turnCnt > 1` 时显示 `N 轮`，pipeline 单轮显示「—」（对齐现有 retryCnt 列样式 `:283-288`） |
| 明细行渲染 | 展开 `item._detail.steps` 时复用 4.1.3 的 turn 分组 + thought 渲染（抽成共享片段或双文件内各自实现，避免过度抽象） |

### 4.3 前端改动清单

| 文件 | 动作 |
|---|---|
| `src/base/ontology.chat-bi.query.component.ts` | TraceStepItem 注释扩展、STEP_COLORS 5 项、escalated 状态 + 提示条、turn 分组渲染、SSE 分支处理 |
| `src/base/ontology.chat-bi.component.ts` | 历史 Trace 两列 + 明细 turn 分组 |

验证链路：`ng build --configuration development`（`npm run build` 只跑 tsc，测不出模板错误）；如有单测覆盖 stepColor/分组函数则同步更新。

---

## 5. 配置项汇总

| 配置 | 位置 | 类型 | 默认值 | 说明 |
|---|---|---|---|---|
| 模式选择 | `EnableChatBI.executionModeConfig`（ordinal 8） | 多态 Describable（Pipeline/ReAct/Auto 三子类） | `Auto`（dftVal 逐字匹配 displayName） | M1 先默认 `Pipeline`，M2 落 Auto 子类后切默认 |
| `maxAgentTurns` | `ReactModeConfig`（Auto 继承） | INT | 6 | agent 轮次硬上界（auto-ontology 是 24，TIS 取保守值） |
| `maxSqlRuns` | `ReactModeConfig`（Auto 继承） | INT | 5 | run_sql+submit 合计次数上界（auto-ontology 是 10） |
| `observationMaxChars` | `ReactModeConfig`（Auto 继承） | INT | 8000 | 对齐 auto-ontology 观察窗口 |
| `failureKind` | `ChatBIResult`（内嵌枚举） | enum | NONE | 协议字段：升级矩阵数据化，非用户配置 |
| `mode` / `escalated` / `turns` | ChatBIResult / SSE `AI_AGNET_DONE` | — | pipeline / false / — | 协议字段，非用户配置 |

---

## 6. 安全与资源边界

1. **keyword 白名单永不升级、永不进入 agent observation**（3.6.1 / 3.5.3）——安全边界不因 agent 化松动；
2. 轮次/SQL 次数双封顶 + 观察截断，防上下文爆炸与无限试错；
3. 校验器三步（keyword/AST/EXPLAIN）与 `executeQuery`（maxResultRows 截断、queryTimeout）**全复用零改动**，agent 的每条 SQL 都过同一闸门；
4. 单请求时长上界估算：pipeline 最多 3 次 LLM + agent 6 轮 = 9 次串行 LLM 调用，最坏 ≈ 2~3 分钟（取决于模型）；**生产部署需同步调大反向代理 `proxy_read_timeout`**（SSE 长连接），并在文档标注；
5. agent 循环全程同步占用请求线程（与现状一致），并发能力由 TIS 既有请求模型承载，不做异步化改造（非目标）。

---

## 7. 可观测性与评估口径

指标全部从 trace jsonl 现算（`parseTraceSummary` 已有先例），建议按域按日聚合成报表（脚本/后台 SQL 均可，本期只定义口径）：

| 指标 | 定义 | 用途 |
|---|---|---|
| 首轮命中率 | auto 模式下 pipeline 未升级直接成功的比例 | 证明「简单题零开销」 |
| 升级率 | escalation 事件占比 | 分母敏感度 |
| 挽回率 | 升级后 submit 成功的比例 | 证明「升级值得」 |
| 分模式延迟 P50/P95 | pipeline 成功 vs 升级成功两条曲线 | 上界管理 |
| token 成本 | agent_turn 的 promptTokens/completionTokens 累加 | 成本核算 |

**口径警告**（07 文档 §7.4 重申）：升级后整体命中率提升不能与 auto-ontology 榜单横比（其口径是「数据已就位 + 多轮 + 可训练模型」）；Falcon EX@1 ≥ 60% 目标继续按 **pipeline 单轮口径** 单独跟踪，agent 收益单独记账。

---

## 8. 测试计划

### 8.1 后端单测（tis-ontology-plugin，JUnit；descriptor 扫描类用例需 `--add-opens`，参照工程既有惯例）

| 测试类 | 覆盖 |
|---|---|
| `TestPipelineExecutorEquivalence` | mode=pipeline trace 与改造前逐行一致（黄金文件比对） |
| `TestReactChatBIExecutor` | 假 `LLMProvider` 脚本化输出 action 序列：retrieve→run_sql(失败)→run_sql(成功)→submit 的完整链；断言 TraceStep 序列与 data 字段 |
| `TestAutoEscalationMatrix` | 3.6.1 矩阵逐行：keyword 失败不升级、LLM API 失败不升级、检索空不升级、AST/EXPLAIN 耗尽升级、extract 耗尽升级 |
| `TestReactBudgetGuards` | maxTurns 耗尽 fail、maxSqlRuns 耗尽 fail、连续 2 轮协议违例 fail、observation 截断生效 |
| `TestAgentActionProtocol` | TISJsonSchema oneOf 合法/非法样例、extractSqlFromCodeBlock 兜底路径 |
| `TestExecutionModeDescriptors` | 三子类 descriptor 注册齐备（候选 3 项）、dftVal 匹配 displayName、default 工厂物化完整子树、AutoModeConfig 继承字段渲染（对应 3.2 硬规则 1/3/4 的静默失效点） |

假 LLMProvider 做法：覆写 `chat(...)` 按 `UserPrompt` 内容序贯返回预设 JSON（不依赖网络；descriptor 扫描用惰性列表 + Assume 跳过，同既有锚点测试风格）。

### 8.2 前端

- `ng build --configuration development` 通过（模板类型检查）；
- SSE 兼容：无 `data.mode` 的模拟事件流渲染不回归（手工/快照）。

### 8.3 集成验证

真实域端到端：简单问句（pipeline 命中，无提示条）+ 构造复杂问句（升级，提示条 + 轮次分组 + 最终成功）；历史 Trace tab 模式/轮次列正确；旧版前端 + 新版后端、新版前端 + 旧版后端两组交叉兼容各验一遍（SSE 契约跨仓库，改后端必须同回合同步前端）。

---

## 9. 实施里程碑

| 里程碑 | 内容 | 验收 |
|---|---|---|
| **M1 重构（行为不变）** | 抽象执行入口（基类 `execute(ctx)` + `ExecutionContext`）+ PipelineChatBIExecutor 平移 + 多态配置基类 `ExecutionModeConfig` + `PipelineModeConfig` 子类（dftVal 默认 `Pipeline`）+ ChatBIResult 扩展 | 黄金文件 trace 等价测试绿；上线无感 |
| **M2 agent 路径** | ReactChatBIExecutor + EscalationChatBIExecutor + `ReactModeConfig`/`AutoModeConfig` 子类（dftVal 切 `Auto`）+ AgentActionProtocol/AgentPrompts + 升级矩阵 + TraceStep/SSE 扩展 | TestReactChatBIExecutor/TestAutoEscalationMatrix/TestExecutionModeDescriptors 绿 |
| **M3 前端 + 评估** | 两组件改造 + parseTraceSummary 扩展 + 指标统计脚本 | 交叉兼容验证通过；指标报表可出 |

M1 独立可发布（纯重构），M2/M3 可并行（后端先行、前端跟进）。

---

## 10. 风险与开放问题

| # | 风险/问题 | 缓解 |
|---|---|---|
| R1 | `LLMProvider` 对 `TISJsonSchema` 的支持随 provider 实现而异，弱 provider 可能 schema 失效退化为自由文本 | 协议解析层已备 `extractSqlFromCodeBlock` 兜底 + 协议违例计数终止；上线前对目标 provider 做一轮真实 schema 遵从度测试 |
| R2 | agent 拉长单请求时长，SSE 经反代易被掐断 | 部署侧调 `proxy_read_timeout`；SSE 心跳——代码核验**确认现状无心跳**（唯一 heartbeat 在 WebSocket 侧 `WorkflowMonitorWebSocketHandler:64`，30s ScheduledExecutorService），M2 参照该先例在 SSE 侧新建 |
| R3 | 升级上下文里携带失败 SQL 与校验错误，可能诱导模型「修 bug 式绕过 AST 白名单」而非改正 | AST 失败原因是确定性白名单提示（哪个表/列不在子图），模型只能换合法对象；keyword 层不可见兜底 |
| R4 | 升级率过高（>30%）说明 pipeline prompt 本身有系统性缺陷，agent 只是遮丑 | 指标报表按周复盘；升级样本的 nlq 反哺 prompt 修复 |
| R5 | 检索信号预分流（3.6.3）何时启用 | M2 数据说话（升级样本中 weakSignal 命中率 >60% 才启用） |

---

## 附录 A：auto-ontology 参照参数对照

| 参数 | auto-ontology（`architecture.md:311-330`，TEXT_TO_SQL_REACT_*） | TIS 本设计 | 说明 |
|---|---|---|---|
| 工具调用上限 | 24 次/episode | 6 轮 | TIS 定位是「升级兜底」非主力路径，且无 RL 训练诉求，取保守值 |
| run_sql 上限 | 10 次 | 5 次 | 同上 |
| 观察窗口 | 8000 字符 | 8000 | 直接对齐 |
| retrieve 内部 | 无 LLM | 无 LLM（GraphRAG 确定性检索） | 同原则：找什么是策略决策，留给可训练/更强模型 |
| 检索工具面 | 全库级 retrieve | 域内追加检索（两次子图合并） | TIS 有 token 预算剪枝（03 文档），合并后仍过预算 |
| 危险关键字层 | 无 dedicated 层 | keyword 白名单**优先级高于一切且不进 observation** | TIS 明确设计过的安全边界，保留强化 |
