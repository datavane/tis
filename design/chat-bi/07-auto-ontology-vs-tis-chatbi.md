# 07 - NVIDIA auto-ontology 与 TIS ChatBI 对比分析

> 分析日期：2026-12-02
> 对比对象：NVIDIA 开源项目 [auto-ontology](https://github.com/NVIDIA/auto-ontology)（本地克隆 `/opt/misc/auto-ontology`）与 TIS 基于本体的 ChatBI（本目录 00~06 设计文档 + tis-ontology-plugin 实现）
> 分析方法：auto-ontology 代码级深度探索（32 张表 schema、ReAct 循环、语义编译管线）+ TIS 侧设计文档与代码（`EnableChatBI`、`chatbi/`、`graphrag/`，约 2000 行实现）逐一对照
> 增补：2026-12-09 会话增补 §9——ReAct 延迟机制拆解、两侧 ChatBI/推断流程 UI 代码级对比、§7.2 路线已落设计稿（07a + issue datavane/tis#520）

---

## 1. 一句话定位

| | NVIDIA auto-ontology | TIS ChatBI |
|---|---|---|
| 定位 | **独立部署的语义层服务**：从已有数据库自动起草本体，通过 MCP/REST/CLI 喂给任意 agent harness | **数据平台内置功能**：本体域上的一个"技能包"（`EnableChatBI`），端到端从数据集成到问数 |
| 技术栈 | Python + Postgres/pgvector + Next.js 16/React 19 前端，Docker Compose / Helm (NGC) 独立部署 | Java（tis-ontology-plugin）+ 嵌入式 Neo4j + tis-console Angular |
| 数据假设 | **数据已在库中**，只做 catalog + 语义层，不搬数据（11 种 connector 只 "read schema, sample values, run SQL"） | **从源库到 OLAP 全链路负责**：MySQL CDC → Doris 同步（02 文档）→ 本体建模 → 问数 |
| 榜单成绩 | BIRD-Interact、BEAVER 第一（README 徽章） | 自定目标 Falcon dev 集 EX@1 ≥ 60%（05 文档） |

## 2. 核心相同点

两者本质是同一个 idea 的两种实现——**用本体/语义层做 LLM 的 grounding，而不是把裸 schema 扔给模型**：

1. **业务术语桥接**：TIS 的 `OntologyGlossary`（term + synonyms + MetricExpr）≈ auto-ontology 的 `term` 表（name/synonyms ARRAY）+ Settings 里的 glossary definitions 注入 ReAct system prompt。
2. **表间关系显式化**：TIS 的 `ObjectLinkInfo` 四元组 + Neo4j `LINKED_TO` ≈ auto-ontology 的 `column__semantic_fk` 边 + `find_join_path` BFS。两者都不信任模型自己猜 JOIN。
3. **度量口径沉淀**：TIS 的 `Glossary.MetricExpr`（SQL 片段）/ `MeasureRole`（derived property，链路+聚合+单位）≈ auto-ontology 的 `sql_attribute`（reviewed SQL expression under a term）。
4. **自动建模 + 人工把关**：TIS 的 `InferOntologyFromLLMHost` 自动推导本体 → 人工修剪（演示稿第 3/4 步）≈ auto-ontology 的 LLM 起草（term_extractor / semantic_fk）→ `certified` 人工认证。**都不做纯手工建模，都信"LLM 推导 90% + 专家 10%"。**
5. **幻觉防护都是"白名单 + 校验闭环"**，而非只靠 prompt 约束。

## 3. 关键差异（5 个结构性分歧）

### 3.1 查询架构：ReAct agent vs 固定 pipeline —— 最本质的分歧

- **auto-ontology**：ReAct 循环，模型自主选工具（`retrieve` / `run_sql` / `submit` / `predict` / `grep` / `ask_user`），`react/loop.py` 的 episode 同时服务线上请求和 **RL 训练 rollout**。检索工具内部**无 LLM**——"找什么、结果是否相关"都是策略决策，留给可训练的模型。
- **TIS**：固定五步流水线（检索 → 拼 prompt → LLM 生成 → 静态校验 → EXPLAIN → 执行，04 文档 §2），失败重试 ≤2 次，全程可 trace。

**含义**：ReAct 路线对模糊问题、需要多轮探索的复杂查询上限更高（榜单第一不是白来的），且天然是 RL 载体；TIS 的 pipeline 路径确定、可审计、延迟可控（检索 P95 ≤ 200ms 有硬指标，03 文档 R4），但复杂查询一次性赌赢。这是 agent 化 vs 工程化的路线之争。TIS 的 trace jsonl + `stepCallback` 已经有了向 agent 模式演进的观测基础，但执行循环是硬编码的。（ReAct 延迟代价的机制级拆解见 §9.1）

### 3.2 检索方式：pgvector 双通道 vs Neo4j GraphRAG 四路召回

- **auto-ontology**：向量检索（pgvector）+ 名称子串检索双通道，命中后图扩展一跳；**没有独立图数据库**，"图"就是 Postgres 里的关系表。
- **TIS**：嵌入式 Neo4j 承担图遍历 + HNSW 向量召回，4 路并行（Glossary 词典精确匹配、OT/Property/SharedProperty/Glossary 向量召回、关键词回退）+ 1~2 跳子图扩展 + token 预算剪枝（03 文档）。

**含义**：TIS 的多路召回 + 子图剪枝对"中文同义词命中""一次把相关子图喂全"设计得更重；auto-ontology 的单通道检索更轻，靠 agent 多轮 retrieve 补偿召回深度。TIS 方案多养一个 Neo4j 组件（但嵌入式、无外部依赖）；auto-ontology 复用主库 pgvector，运维面更小。

### 3.3 语义模型成熟度：TIS 更接近 Palantir，auto-ontology 刻意做薄

- **TIS**：完整本体对象体系（OntologyDomain → ObjectType → Property + Linker + ValueType + **ValueConstraint 体系**）+ `SemanticRole` 五角色（Dimension/Measure/TimeDimension/Identifier/Unknown）+ `MeasureSpec`（默认聚合/单位/精度）+ 三种 RelationshipType（FK/JoinTable/BackingObjectType）。
- **auto-ontology**：概念体系刻意收敛为 4 个——term / column_attribute / sql_attribute / semantic FK。**没有 metric/dimension 的显式区分**（维度 = term 的列属性，度量 = SQL attribute），**没有 time grain / 财政日历概念**（只有日期格式推断），聚合语义靠 system prompt 一句话约束 + 默认关闭的 fanout 检查兜底。

**含义**：TIS 语义层表达力更强（尤其时间维、值约束进 prompt、MeasureRole 跨 3 跳链路聚合），这些正是 NL→SQL 的高频错因；auto-ontology 用"薄语义层 + 强 agent"换简单性，把复杂度转移给模型的推理能力和 RL 训练。

### 3.4 本体自动生成管线：auto-ontology 明显更深

- **auto-ontology**：三段式（catalog ingest → per-table → cross-table），其中语义外键推断是重头戏：声明 FK 快路径 → embedding 检索 + LLM 选 → **两列 distinct 值对比验证 + 实际 join 试跑确认**才落库，带防"巧合值"的 containment 守卫。还从查询历史（`sql_query` 表）建议 SQL attributes。
- **TIS**：`InferOntologyFromLLMHost` 一次 LLM 推导出关系/语义角色/术语，演示稿（chat-bi-demon.md）自述覆盖 90% 工作量。

**含义**：TIS 的自动推导是"LLM 说了算"，auto-ontology 的推导带**数据验证闭环**（拿真实数据试 join），置信度体系更扎实。这是 TIS 最值得借鉴的一点——`ExportToOntologyInDataSource` / `InferOntologyFromLLMHost` 完全有能力在推导 Linker 时对 Doris 源库跑一次 `SELECT ... LIMIT` 值域验证。

### 3.5 边界与生态

| 维度 | auto-ontology | TIS |
|---|---|---|
| 数据源 | 11 种 connector（Snowflake/BigQuery/ClickHouse/Trino/Databricks/DuckDB…） | DataX/Flink-CDC 插件体系，聚焦同步到 Doris 后查询 |
| 跨源 | **明确不支持**：`find_join_path` 拒绝跨库路径，语义路由要求一个 connector 拥有全部相关表 | 同样锁定 Doris 单库（00 文档非目标），但物理数据可达性由 TIS 同步保证——"先集成再问数"使单库限制在实际场景中是解掉了的 |
| 出口 | MCP server（FastMCP，只读工具自动生成，端口 3003）+ REST + CLI | MCP 工具出口（演示稿方式二，接 Claude Desktop / Hermes Agent）+ SSE 流式 + tis-console 前端 |
| 治理 | zone/tag/rule/PII 检测/RBAC/certified，体系完整但 certified **不改检索行为**（只影响 UI 标记与搜索展示） | 用户级插件隔离（LLMProvider/ChatBIConfig 均为用户隔离 ParamsConfig），列级 ACL 在规划中 |
| 多轮对话 | conversation 检索是 plan 文档自述 "not built yet"；ReAct 不主动澄清（ask_user 默认关） | 同样单轮（00 文档非目标），两者打平 |
| 安全边界 | 3001/3002 信任前端转发的 user-id 头，ingestion 端点无鉴权，必须内网隔离 | 复用 TIS 平台鉴权体系 |

## 4. auto-ontology 自动生成管线细节（供借鉴参考）

三段式流水线（README + docs/architecture.md）：

1. **Catalog ingest**：SQL 抽取表/列/键/视图/查询历史 → 规则优先 + LLM 兜底的 PII 检测 → 表和列嵌入 pgvector。
2. **Per-table pass**（一次 3 张表）：采样 ≤1000 行算 distinct_ratio → LLM 找 FK 候选和 junction 表 → LLM 写列描述 → LLM 命名 Term + 同义词（强约束"每表优先一个 Term"）→ 嵌入。
3. **Cross-table pass**：同名前缀副本聚成 term families → 语义外键推断（最核心：声明 FK 快路径；否则 embedding 检索 + LLM 选 + 两列 distinct 值对比验证 + 实际 join 试跑确认才落库；防"巧合值"的 containment 守卫）→ 未匹配 FK 列挂接 → 从查询历史建议 SQL attributes（最多 10 条）→ bridge table SQL attributes（LLM + RERANK）。

存储 = Postgres + pgvector，32 张表；`certified` 布尔标记由人在 UI/REST 打上，不影响检索行为。

## 5. auto-ontology 的硬局限（代码级证据）

1. 单库 join 边界：`dal/attributes.py:1497` find_join_path 拒绝跨库路径；语义路由要求一个 connector 拥有全部相关表。
2. conversation 检索未实现：`docs/conversation-retrieval-plan.md:9` 自述 "A plan, not a built thing. Nothing here is implemented yet"。
3. SQL attribute 用量排序未实现："Usage ranking isn't active yet, so these are the first 10 found, not the most used"。
4. certified 不影响检索行为；无版本谱系（"do not prove atomic promotion"）。
5. MCP 只读，无结果行写回端点。
6. ReAct agent 不主动澄清：ask_user 工具默认关闭，interactive 模块未接线到主 pipeline。
7. 编译失败时落 fallback 占位 term 需人工修；每次编译会重选 semantic FK join 默认（"turning one off doesn't stick"）。
8. join 验证需要源库可连（采样/join 试跑都要 live connection）。
9. ingestion scheduler 有一处 NotImplementedError。

## 6. 优劣势总结

### 6.1 auto-ontology 的优势（TIS 可借鉴处，按价值排序）

1. **语义 FK 的数据验证闭环**（采样对比 + join 试跑）——TIS 的 LLM 推导 Linker 没有这层，是最值得抄的单一能力。
2. **ReAct + 可训练 episode 架构**——为 RL/自优化留了路，长期上限高；TIS 的固定 pipeline 想升级要重构执行循环。
3. **agent 自主检索的 token 效率**——不预拼 3000 token 子图，按需 retrieve，大本体下不会 prompt 爆炸（03 文档把"prompt 爆炸"列为高风险）。
4. **查询历史反哺语义层**（从 sql_query 建议 SQL attributes）——TIS 有同步链路和历史 trace，具备同等原料。
5. **connector 广度** + 成熟的 Helm/NGC 分发。

### 6.2 TIS 的优势（auto-ontology 的短板）

1. **端到端**：数据可能根本不在数仓里的场景 auto-ontology 直接出局，TIS 从 CDC 到问数一站式。这是定位差异也是护城河。
2. **语义层表达力**：ValueConstraint 进 prompt（"取值={A:活跃…}"直接消除枚举歧义）、TimeDimension、MeasureRole 聚合链路、Cardinality——这些都是 NL→SQL 高频错因的**确定性消解**，auto-ontology 全靠模型自己想。
3. **执行前硬校验**：关键字白名单（安全边界，不重试直接拒）+ AST 表/列/JOIN 白名单 + EXPLAIN。与 auto-ontology 的 run_sql 确定性检查强度相当，但 TIS 的**危险 SQL 硬拦截是明确设计过的安全边界**（04 文档 §5.1 第 0 步）；auto-ontology 的 fanout/empty-result 检查默认关、无 dedicated 危险关键字层。
4. **无外部 Postgres / 无独立服务**：嵌入式 Neo4j + 文件持久化，部署面小；auto-ontology 要养 pgvector + 3 个服务 + Next.js auth 网关。
5. **插件 SPI 形态**：ChatBI 是本体域的开关（`EnableChatBI.DftDesc.validateAll` 还校验"所有 OT 已绑数据源才允许开启"），与平台生命周期、插件体系、workshop 生态天然整合。

## 7. 给 TIS 的可执行建议

1. **短期（低成本高收益）**：给 `InferOntologyFromLLMHost` 的 Linker/类型推导加**数据验证环节**——对候选 FK 跑 distinct 值对比与试 join，抄 auto-ontology 的 containment 守卫思路。这是它工程上最扎实的一块。
2. **中期**：评估把固定 pipeline 的 Step3~5 改造成**受限 ReAct**（工具集 = retrieve/run_sql/submit/validate），TIS 已有的 `stepCallback` + TraceStep + trace jsonl 正是现成的观测层；不必抄它的 RL 野心，但"模型自主决定再检索一轮"能显著提升复杂多表题的上限。（2026-12-09：已落正式设计稿，见 §9.3）
3. **不必跟进**：pgvector 替换 Neo4j（TIS 嵌入式方案自洽）、认证流体系（TIS 用户隔离已有）、connector 广度（TIS 定位不同）。
4. **警惕一点**：auto-ontology 榜单第一的含金量建立在"数据已就位 + agent 多轮探索 + 可训练模型"三个前提上；TIS 的 Falcon EX@1 ≥ 60% 目标是单轮固定 pipeline 口径，两者不可直接横比——若要比，需固定"单轮 + 同模型"的对照实验。

## 8. 总体判断

这不是竞品关系，而是**同一个语义层 idea 在"独立语义服务"与"数据平台内置能力"两条路线上的实现**。auto-ontology 赢在自动建模深度（数据验证闭环的语义 FK 推断）和 agent 架构前瞻性（RL-ready episode）；TIS 赢在端到端闭环、语义层厚度（ValueConstraint/TimeDimension/MeasureRole）和企业落地形态（插件化、平台鉴权、部署面小）。最值得搬过来的一课：**推导结果用真实数据验证**。

---

## 9. 增补（2026-12-09 会话）：延迟机制、UI 对比、路线落稿

### 9.1 ReAct 的延迟代价——机制级拆解（补充 §3.1）

同一个 NL→SQL 任务，ReAct 更慢是结构性的，不是实现差异：

1. **LLM 调用次数 1 → N，且天然串行**。TIS pipeline 全程只有一次真 LLM 推理（生成 SQL），其余步骤——检索（P95 ≤ 200ms）、静态校验、EXPLAIN——是毫秒级确定性步骤，失败重试 ≤ 2，最坏 3 次 LLM 调用，延迟有硬上界。ReAct 每轮「思考→选工具→读观察」都是一次完整推理，下一轮依赖上一轮 observation，无法并行；auto-ontology 单 episode 上限 24 次工具调用 / 10 次 SQL（附录参数）就是最坏长尾，典型简单题 2~3 轮（retrieve→run_sql→submit），复杂题 5~10 轮常见。
2. **每轮重付上下文成本**。对话历史（含全部历史工具观察）逐轮增长重发，TTFT 随轮次恶化，token 费用线性上涨。
3. **检索工具本身不慢，慢的是「决定用检索」这件事**。auto-ontology 的 `retrieve` 内部无 LLM（纯向量 + 子串），速度没问题——开销全在模型决策轮次上。
4. **快慢取决于题目难度，且不对称**：

| 场景 | 谁快 |
|---|---|
| 简单题（首轮命中就对） | pipeline 明显快，ReAct 多付 1~2 轮纯开销 |
| 复杂多表题 | pipeline 一次性赌输 → 重试 2 次还错，总时间白花；ReAct 多轮探索「时间花在了刀刃上」 |

5. **定性**：ReAct 用平均延迟 + 延迟方差（长尾，上界 = 工具调用数封顶）换复杂题的命中上限。auto-ontology 的 episode 同时是 RL rollout，「慢」是训练价值的原料——榜单第一与单题耗时不矛盾。若横比需固定「单轮 + 同模型」口径（§7.4）。

### 9.2 界面 UI 对比（本次会话新增维度，两侧均代码级取证）

**ChatBI 流程 UI——auto-ontology 完整度显著更高：**

| 能力 | auto-ontology（frontend/） | TIS（tis-console） |
|---|---|---|
| ReAct 过程展示 | `ThinkingMessage.tsx` 渲染 `GraphStep[]`（node/label/thought/status=active\|completed）+ `liveSql`——**进行时叙事**（types/chat.ts:90） | 「执行流水线」面板实时流式渲染每步（彩色类型标签 + ✓/✗ + 耗时 + data 详情，ontology.chat-bi.query.component.ts:112-134），但是**事后流水账**式，无 thought 叙事层、无「当前轮在干什么」 |
| 流式与断线 | SSE `/api/chat/completions` + **`/api/chat/watch`**（被动旁观端点：刷新页面可重新 attach 到仍在跑的 episode，不提交不落盘） | SSE `LLM_CHAT_BI_STEP_RECORD` 实时推；**无 watch**——刷新即丢 traceSteps（纯内存态） |
| 中途取消 | `/api/chat/cancel` | 无 |
| 会话持久化 | conversation 存取 UI + API（注意：conversation **检索**仍未实现，§5.2） | `historyQueries` 仅本地标签回填，非会话存储 |
| 结果呈现 | DynamicTable + ResultChart + CSV + FormattedContent | nz-table + SQL 代码块 + 截断提示 |
| 未就绪态 | `SemanticNotReady` 引导（语义层未编译完进 chat 页） | — |
| 历史回放 | —（无独立 trace 回放页） | **历史 Trace tab 已有**（`doGetChatbiTraces`/`doGetChatbiTraceDetail`，`parseTraceSummary` OntologyAction.java:853 现算 retryCnt/llmMs/executeMs），逐条展开回放完整步骤明细——缺的是「进行中 episode 的断线重连」，不是回放 |

**本体实例推断流程 UI——auto-ontology 是「触发 + 状态灯 + 人工把关」，无过程钻取：**

- **触发层**：/data + /connections（`ConnectionModal`：connector 选择、schema allowlist——"Leave empty to ingest all schemas"、测连），连接即触发 ingestion。
- **状态层**：/settings/semantic-compilation（`SemanticCompilationForm.tsx`，294 行）：开关打开**立即触发一次编译**（PUT route），平时 24h 定时；状态只有 running/failed/ready 三盏灯 + last_success_at/last_failure_at 时间戳；Reset semantic layer 后台重置；distinct-value probing 开关。**短板：无 per-table/cross-table pass 进度明细、无失败定位**——编译失败只得红状态，fallback 占位 term（§5.7）要去 terms 页自己翻。
- **把关层**：/terms 是 human-in-the-loop 核心——LLM 推断结果全部可编辑，certified 认证到**三级粒度**：term 的 `name_certified`/`description_certified`、column attribute 的 `certified`、sql attribute 的 `certified`（TermsView.tsx:806-876，PATCH 端点）；/discovery 为全库搜索浏览；/exploration 本体图（graphology/sigma/d3-force）。

**对 TIS 的启示**：①agent 轮次展示可抄 ThinkingMessage 模式——TIS 已有 `stepCallback`→SSE，react 轮次发带 thought/status 的 TraceStep 即可复刻「思考中」组件，简单题不出现（升级式天然实现「有时快有时慢」的感知管理）；②watch 端点值得抄（长耗时 episode 刷新不丢过程流）；③TIS 本体推导结果若做 UI，应做到「每个推导对象带置信度 + 可编辑 + 可认证」（terms certified 粒度），而非只给状态灯；④TIS 本体域详情页已有 tab 体系（推断过程钻取反而是 TIS 更容易补的形态）。

### 9.3 路线落稿：升级式 auto 模式（§7.2 的后续）

§7.2 的「受限 ReAct」评估已推进为正式设计稿：**[07a - ChatBI 升级式 Auto 执行模式设计](./07-auto-ontology-vs-tis-chatbi-upgrade-auto-mode-design.md)**（GitHub issue [datavane/tis#520](https://github.com/datavane/tis/issues/520)，中文）。与本文相关的结论：

- 三模式并存：pipeline / react / auto（`ExecutionModeConfig` 多态 Describable 三子类），`auto` 为生产默认；
- **升级式路由而非预测式**：所有请求先进 pipeline，仅校验失败且重试耗尽才升级（失败 SQL + 校验错误作 agent 初始 observation）——不需要预判难度，「实际失败」即最准路由信号，规避 §9.1 第 4 条的不对称问题（简单题零额外开销）；
- **keyword 白名单失败永不升级**、错误不进 agent 观察窗口（§6.2 第 3 条安全边界在 agent 化后不松动）；轮次/SQL 双封顶 + 观察截断；
- 评估口径单列：首轮命中率 / 升级率 / 挽回率 / 分模式延迟单独记账，Falcon EX@1 ≥ 60% 继续按 pipeline 单轮口径跟踪，不与 auto-ontology 榜单横比。

---

## 附录：auto-ontology 技术事实速查

- 模型四角色：REASONING / NON_REASONING / EMBED / RERANK（OpenAI 兼容端点，NVIDIA NIM 默认 nemotron-3.5 系列），`.env.example:36-56`。
- ReAct 工具限流：24 次工具调用 / 10 次 SQL / 8000 字符观察窗口（`TEXT_TO_SQL_REACT_*`，architecture.md:311-330）。无独立意图分类器 / SQL judge / 修复模型。
- `retrieve` 工具内部无 LLM：向量检索 + 名称子串检索双通道，命中后沿图扩展一跳（term→表、attr→列、find_join_path 给出到已见表的 join 路径、near-copy siblings）。
- `run_sql`/`submit`：确定性检查——表列名对照 catalog，未知名给最接近建议，拒绝任何 retrieve 没展示过的表；submit 出错把错误回给模型修。
- `predict`：唯一会调 LLM 的额外工具（LLM 写 PQL + KumoRFM 预测），默认关闭。
- answerability 检查（`retrieval/entity_coverage/`）：LLM 抽实体 → 嵌入+LLM 召回 → 确定性计算覆盖率，暴露为 MCP `check_answerable`。
- 默认关闭的兜底：fanout 检查（聚合被 join 放大）、empty-result 过滤器探测、answer synthesis（开则由 NON_REASONING 基于执行行重写答案并用数字核对拦截编造数值）。
- 前端页面：chat（问答+SQL+CSV+图表）、terms（编辑+certified 标记）、exploration（本体图，graphology/sigma/d3-force）、analytics、settings（connections/semantic-compilation/pii/rules/tags/zones/semantic-input[glossary]/import-export[Ossie YAML]/sso/users/api-tokens）。
- ChatBI 过程 UI（2026-12-09 补）：ThinkingMessage 渲染 GraphStep[]（node/label/thought/status + liveSql，types/chat.ts:90）；`/api/chat/watch` 被动旁观重连（刷新 reattach 进行中 episode）、`/api/chat/cancel`；conversation 存取有 UI 而检索未实现。terms 页 certified 三级粒度（name_certified/description_certified、column attr、sql attr）；settings/semantic-compilation 仅 running/failed/ready 状态灯 + 24h 定时 + reset，无过程钻取。详见 §9.2。
- 部署：docker-compose（pgvector/pg17、pgAdmin、backend:3001、ingestion:3002、frontend:3000）；Helm chart v1.3.0，镜像发布在 NGC；自注册关闭须提供 adminEmail/adminPassword。
