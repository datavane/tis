# Workshop AI 生成功能 — 分步实施索引

**依据**: `../workshop-ai-generation-design_20261130_155042.md` (v3.1，v3.1 新增 step-16.5 Action 生成)
**拆分原则**: 每步可独立编译、独立验证、可单独提交；后一步依赖前一步的产出

## 工程归属提醒

| Phase | 工程 | 模块 |
|---|---|---|
| Phase 0 (step 01-04) | **tis-solr** | `tis-plugin/.../aiagent/llm/` |
| Phase 1-4 (step 05-21) | **plugins** | `tis-ontology-plugin/.../ontology/workshop/ai/` |
| Phase 5 (step 22) | 两工程 | 测试与调优 |

## 步骤总览与依赖图

```
Phase 0: LLMProvider tools 扩展（tis-solr）
  step-01 LLMTool 定义 + LLMOptionParams 扩展
    └→ step-02 请求侧：addToolsParams + messageHistory
        └→ step-03 响应侧：tool_calls 解析
            └→ step-04 chatWithTools + 真实双轮循环冒烟

Phase 1: 知识准备（plugins）
  step-05 ai/ 包骨架 + model 类
    ├→ step-06 GraphRAG 集成
    └→ step-07 ComponentSchemaRegistry
        ├→ step-08 Widget profile 收集
        └→ step-09 Variable profile 收集

Phase 2: Prompt + 选型循环（plugins）
  step-10 PromptBuilder（依赖 06/08/09）
  step-11 ToolHandler（依赖 07）
  step-12 选型 tool 循环（依赖 04/10/11）

Phase 3: 实例生成 + 校验（plugins）
  step-13 AttrValMap 单实例创建管线
  step-14 Validator: identity 校验
  step-15 Validator: 引用完整性 + 类型匹配
  step-16 生成主循环（先 Variable 后 Widget + 修复环，依赖 12/13/14/15）
  step-16.5 Action 生成（v3.1 混合模式，依赖 12/13/14/15/16）
  step-17 真实 provider 冒烟（依赖 16/16.5）

Phase 4: 落盘 + 端点（plugins）
  step-18 两阶段落盘（stores + 缓存失效，依赖 16）
  step-19 module-save 快照组装（pages，依赖 18）
  step-20 httpProcess 端点 + SSE（依赖 18/19）
  step-21 端到端验收（依赖 20）

Phase 5: 测试与调优
  step-22 场景测试 + Prompt 调优（依赖 21）
```

## 通用约定

- **编译验证**（tis-solr）: `mvn compile -pl tis-plugin -am -Dmaven.test.skip=true -o`（本地仓库 `~/j2ee_solution/mvn_repository`）
- **编译验证**（plugins）: `mvn compile -pl tis-ontology-plugin -am -Dmaven.test.skip=true -o`
- **单测注意**（memory 钉过）: plugins 工程扫 descriptor 的单测，surefire 需 `--add-opens`，否则 `InaccessibleObjectException`；惰性列表在 try 内物化 + Assume 跳过
- **不得删既有红用例**来让构建变绿（memory 钉过）
- 每步完成后建议单独 git commit，方便回退
- JDK17 语法约定: instanceof 模式匹配、switch 表达式、record、文本块

## 进度清单

- [x] step-01 LLMTool 定义 + LLMOptionParams 扩展
- [x] step-02 LLMProvider 请求侧扩展
- [x] step-03 LLMProvider 响应侧扩展（含 Anthropic tool calling 适配，15 家全覆盖）
- [x] step-04 chatWithTools + 真实循环冒烟（打桩双轮循环通过；真实 provider 冒烟留联调环境，-Dtis.llm.smoke=true 开启）
- [x] step-05 ai/ 包骨架
- [x] step-06 GraphRAG 集成
- [x] step-07 ComponentSchemaRegistry
- [x] step-08 Widget profile 收集
- [x] step-09 Variable profile 收集
- [x] step-10 PromptBuilder
- [x] step-11 ToolHandler（executeTool 错误转文本策略 + toolDefinitions；TestToolHandler 6 条全绿）
- [x] step-12 选型 tool 循环（WorkshopAIGenerator 选型段 + SelectionJsonParser + ActionSpec/ComponentSelection 扩展；TestSelectionLoop 10 条全绿，HTTP 打桩走真实 Phase 0 组装链路）
- [x] step-13 AttrValMap 管线封装（PluginInstanceBuilder + Widget/Variable 两条 round-trip 全绿 + 样例入 test resources；补齐两处核心：FlatJsonToTisConverter 增 type-13 扁平数组分支、buildPluginInstance 对缺省非必填 type-13 字段跳过不再炸 descVal；多态判别键实测是 $id 非 id）
- [x] step-14 identity 校验（ConfigValidator + TestValidatorIdentity 9 条全绿；签名按 kind 分组偏离草图——Map 形态无法表达批内重复且跨 kind 重名合法；AI 约定取 snake_case（平台 Validator.identity 真实 pattern `[A-Z\da-z_\-]+`+`^\D` 的子集，子集性质用真实 Validator 交叉断言钉住）；存量来源锚点：WorkshopWidgetStore.listAll(:83) / AbstractWorkshopEntityStore.listAll(:150)→identityValue()）
- [x] step-15 引用/类型校验（ConfigValidator 扩展：BINDING_RULES 规则表 10 条逐字段对照真实代码 + extractBindings 反射提取（含 layers[] 嵌套）+ validateBindings/validateDefinitionConfigs（supports 权威判定）；TestValidatorBindings 12 条全绿；**核对发现并纠正 step-10 prompt 错误契约**：图表数据源在 ChartLayer.dataSourceVar 且为 OBJECT_SET（SeriesConfig.variable 已删），TIME_SERIES_SET 只属 TimelineWidget——TestPromptBuilder 已钉住新契约）
- [x] step-16 生成主循环（WorkshopAIGenerator.generateInstances + generateOne 修复环 + GenerationBatch；TestGenerationLoop 8 条全绿。三处有意偏差：① 存量参数拆为 existingVarTypes/existingWidgetIds——悬空引用校验需要存量变量类型；② Action 轮为 step-16.5 落点占位（actionSpecs 透传 + prompt 名池先行）；③ 整批校验实现为单实例累积池校验（修复粒度更细）+ 批级终验防御网。**widget id 约定实测定为 snake_case**（样例从 UUID 改 order_table——AI_IDENTITY_PATTERN 拒数字开头/连字符，与前端 UUID 惯例分叉但同为合法 identity=文件名））
- [x] step-16.5 Action 生成（ActionInstanceBuilder 混合模式 + ActionPersistence 三文件落盘链/补偿 + getActionTypeSchema + GenerationBatch/GenerationResult 扩展 + generateInstances Action 轮接线（新增 domainId 参数）；TestActionGeneration 6 条全绿（落盘 round-trip/form loadFromDisk 可编译/② 失败补偿全真跑）。**测试钉出核心第二处缺口**：转换器嵌套层（convertDescribableField inner 循环）漏 type-13 分支——已抽 convertFieldValue 三路分发共用（ tis-solr 已重装）；另 ActionParameterMapper.create 不填 order（扁平表单必查），deriveParams 按属性顺序补齐；getActionParamsStore 提升为 public（文档预判的可见性改动）
- [x] step-17 真实 provider 冒烟（TestRealProviderWorkshopSmoke 就位：场景 A/B + Assume 三级环境保护（`-Dtis.llm.smoke` / `-Dtis.ai.smoke.domain` / provider 选择），真实装配（loadAll Provider + DefaultGraphRAGService 单例 + 真实 collector），GraphRAG 未命中按 SKIP 清单化；**本机无 LLM 环境整体 SKIP（Skipped: 2），联调执行命令与观察记录模板见 step-17-smoke-record.md**。配套重构：selectComponents 拆 bundle 复用入口（一次检索供冒烟/端点复用 reusedOts）+ generateOne 修复轮次进进度消息「（修复 N 轮）」（重试分布可观察，step-22 基线）
- [x] step-18 两阶段落盘（ComponentFactory.persist：变量 → Action → widget 三段顺序写入 + 逆序补偿 + WorkshopModule.invalidateWorkshopData 兜底；TestComponentFactoryPersist 3 条全绿（round-trip / widget 落盘抛异常→已写变量补偿删除 / 更新后缓存失效读到新值）。**核对发现**：WorkshopVariableStore 整文件已注释非活链路——变量真实落盘走 WorkshopVariable.WorkshopVariableStoreGetter 裸 store（meta 须带 domain+workshop+identity）；widget 的 sectionId 是保存期必填归属字段（step-19 组装职责），ComponentFactory 刻意不伪造，缺失即失败走补偿
- [x] step-19 module-save 快照（buildDefaultPage 后端确定性拼装（filtering→visualization→core-display 排序，就地赋 widget.sectionId/sortOrder）+ persist 扩展 page/sections 落盘：pages 走 WorkshopPageStore.replaceAll（既有+新批全量，防差集删除丢页）、sections 走 self-management 路径+deleteNotIn（keep 含既有）——**核对发现**：WorkshopModuleService.addPage/updateModule 已死（UnsupportedOperationException），活链路是 doSaveModule 的 store 原语；section 落盘必须带 createSelfManagementMeta 的 workshop extraParam。TestModuleSaveSnapshot 3 条全绿（空模块 round-trip / 非空模块既有 page+section 不被差集删除 / sectionOrder 排布），界面验证留联调环境）
- [x] step-20 httpProcess 端点（**按用户定案修订**：不新建 WorkshopAIGenerateDesc——直接在 WorkshopModule.DefaultDescriptor.httpProcess 的 switch 加 `workshop_ai_generate` 分支（doWorkshopAIGenerate）；SSE 走 AI_AGNET_PROGRESS/LLM_CHAT_STATUS/DONE/ERROR 四事件（BasicInfterExecuteDesc 同款 getEventStreamWriter）；WorkshopAIGenerator.generate 顶层编排收口 + GenerateRequest。TestWorkshopAIGenerateEndpoint 5 条全绿（真实 SSEEventWriter+StringWriter sink 解析事件流）。**两个坑钉进 memory 级教训**：① 嵌套 Descriptor 泛型 T 取自最外层类——测试无法子类化 DefaultDescriptor（"Perhaps wrong outer class?"），打桩走 ThreadLocal 测试钩子（TEST_GENERATOR_HOOK，try/finally 清理，同时短路 provider 选取）；② supplyAsync 不跟随 IPluginContext ThreadLocal——端点层捕获请求线程上下文、新线程铺底+finally 清理）
- [ ] step-21 端到端验收
- [ ] step-22 场景测试 + 调优
