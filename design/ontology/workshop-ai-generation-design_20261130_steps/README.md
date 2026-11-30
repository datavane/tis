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
- [ ] step-08 Widget profile 收集
- [ ] step-09 Variable profile 收集
- [ ] step-10 PromptBuilder
- [ ] step-11 ToolHandler
- [ ] step-12 选型 tool 循环
- [ ] step-13 AttrValMap 管线封装
- [ ] step-14 identity 校验
- [ ] step-15 引用/类型校验
- [ ] step-16 生成主循环
- [ ] step-16.5 Action 生成（v3.1 混合模式）
- [ ] step-17 真实 provider 冒烟
- [ ] step-18 两阶段落盘
- [ ] step-19 module-save 快照
- [ ] step-20 httpProcess 端点
- [ ] step-21 端到端验收
- [ ] step-22 场景测试 + 调优
