# Workshop AI 自动生成功能详细设计

**文档版本**: v3.1
**创建日期**: 2026-11-30
**更新日期**: 2026-11-30
**作者**: Claude Code
**状态**: 设计中

---

## 文档变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| v1.0 | 2026-11-30 | 初稿：单轮生成 + 手写 Prompt/Few-shot |
| v2.0 | 2026-11-30 | 引入 GraphRAG、Schema 分级加载、多轮对话（草案，未经代码核实） |
| v3.0 | 2026-11-30 | 对照真实代码全面核实重写：LLMProvider tools 扩展设计、端点改走 `Descriptor.httpProcess()`、修正全部虚构 API/类型名、实例创建走 AttrValMap 管线、持久化对齐真实 store 语义 |
| v3.1 | 2026-11-30 | **重新纳入 Action 生成**（推翻 v3.0 裁剪决策，§4.11）：混合生成模式——参数池程序化推导（ActionParameterMapper）+ 步骤实例浅层 LLM 生成；生成顺序三段化（Variable → Action → Widget，actionId 名池传递）；实施计划插入 Phase 3.5（step-16.5） |

**v3.0 关键决策**（经用户确认）：
1. **趁此机会扩展 LLMProvider 增加 tools（function calling）支持**，作为通用能力沉淀，tool calling 是主路径
2. **不在 tis-console 新建 MVC controller**（违反开闭原则），所有 REST 请求走 `Descriptor.httpProcess()`，由 `PluginAction.doDescriptionProcess()` 统一路由
3. ~~v1 范围**裁掉 Action 生成**~~（v3.1 推翻：CRUD 是 Workshop 核心价值；经探索确认 `ActionParameterMapper` 推导链 + `writeToDisk` 纯程序入口使复杂度可控，重新纳入，见 §4.11）

**v3.1 关键决策**（经用户确认）：
1. Action 生成深度 = **混合**：参数池程序化推导（硬骨架零幻觉）+ 映射行浅层 LLM 生成（可表达 createdAt=CURRENT_TIME 语义）
2. 实施编排 = 插入为 **step-16.5**（生成主循环与落盘之间），保持 22 步框架

---

## 1. 需求背景

### 1.1 问题描述

当前用户创建一个功能完整的 Workshop 需要手动配置大量组件：

- **ObjectType**（对象类型定义，本体侧）
- **WorkshopVariable**（变量定义，12 个类型子类）
- **WorkshopPage**（页面结构，含 Section 分区）
- **WorkshopWidget**（约 22 种组件：表格、图表、过滤器等）
- **OverlayConfig**（弹窗配置）

这些组件之间还需要正确串联（变量引用、字段绑定、事件触发），对小白用户门槛较高。

### 1.2 目标方案

参考 Palantir Pilot 的设计思路，在创建 `WorkshopModule` 时：

1. 用户输入自然语言需求，例如：
   > "我想创建一个订单系统的可视化报表，可以看到订单的趋势，并且可以实现订单的录入"
2. 系统先通过 **GraphRAG** 检索已有本体实例（ ObjectType / Property / Linker / Glossary），作为生成的知识基础
3. 调用大模型（经 `LLMProvider`，**支持 tools**）：
   - 第一轮：需求分析 + 组件选型，模型通过 tool calling 按需获取组件详细 schema
   - 生成轮：根据详细 schema 产出完整配置
4. 经校验、修复循环后创建并持久化所有组件
5. 用户在生成结果的基础上进行二次调整和完善

**核心价值**：从"完全手工配置"变为"AI 生成初稿 + 人工精修"。

---

## 2. 总体架构

### 2.1 总体流程

```
┌───────────────────────────────────────────────────────────────────────┐
│  前端：创建 WorkshopModule 向导（前端设计暂缓，本文档聚焦后端）           │
│  Step 1: 基本信息（moduleName, displayName, ontologyDomainId）         │
│  Step 2: AI 辅助生成（可选，输入需求描述）                              │
│  Step 3: 确认生成结果                                                  │
└───────────────────────────────────────────────────────────────────────┘
                                ↓ SSE
┌───────────────────────────────────────────────────────────────────────┐
│  HTTP 层（走既有统一路由，不新建 MVC controller）                        │
│                                                                         │
│  POST /coredefine/corenodemanage.ajax                                   │
│       ?event_submit_do_description_process=y                           │
│       &action=plugin_action                                             │
│       &impl=...ontology.workshop.ai.WorkshopAIGenerateDesc              │
│    → PluginAction.doDescriptionProcess()                                │
│    → TIS.get().getDescriptor(impl)                                      │
│    → WorkshopAIGenerateDesc.httpProcess(paramGetter, ctx, context)      │
│        ├─ type=generate：启动生成（SSE 流式回传进度）                    │
│        └─ SSEEventWriter 推送 progress / round / done / error 事件       │
└───────────────────────────────────────────────────────────────────────┘
                                ↓
┌───────────────────────────────────────────────────────────────────────┐
│  生成服务（plugins/tis-ontology-plugin .../workshop/ai/ 包）             │
│                                                                         │
│  Phase 1: 知识准备                                                      │
│    1. GraphRAGService.retrieve(domain, requirementDesc, opts)           │
│       └─ RetrievalResult(promptContext, objectTypes, linkers, terms)    │
│    2. collectWidgetProfiles()：TIS.get().getDescriptorList              │
│       (IWorkshopWidget.class) → profile（含 WorkShopWidgetCategory）    │
│    3. collectVariableProfiles()：TIS.get().getDescriptorList            │
│       (WorkshopVariable.class) → 12 个真实子类 profile                  │
│    4. PromptBuilder 构建 system prompt + 注册 LLMTool                   │
│                                                                         │
│  Phase 2: 组件选型（LLM + tool calling）                                │
│    5. LLMProvider.chatWithTools(...)                                     │
│    6. while (response.toolCalls 非空 && 轮数 < MAX_ROUNDS):             │
│         ToolHandler.executeTool(name, args)                             │
│           ├─ get_widget_schema → ComponentSchemaRegistry                │
│           │    (DescriptorsJSONForAIPrompt.desc → TISJsonSchema)        │
│           └─ get_variable_schema → 同上                                 │
│         追加 tool 结果消息，继续 chat                                    │
│    7. 模型产出：选中组件类型清单 + 需求分析 JSON                          │
│                                                                         │
│  Phase 3: 实例生成（逐 widget 小步生成）                                 │
│    8. 对每个选中组件：chatJson(schema) → JSON out                       │
│    9. FlatJsonToTisConverter → AttrValMap.parseDescribableMap           │
│       → 校验失败时把 ValidationError 回喂重试（N 轮）                    │
│                                                                         │
│  Phase 4: 落盘（两阶段提交）                                             │
│   10. 全部实例构建 + 校验通过后统一写                                    │
│       ├─ variableStore / widgetStore（各自文件落盘）                     │
│       └─ pages 经 WorkshopModule module-save 整对象快照                 │
│   11. invalidateWorkshopData 失效缓存 → 返回生成结果摘要                 │
└───────────────────────────────────────────────────────────────────────┘
```

### 2.2 核心组件

| 组件 | 职责 | 位置（均为 plugins 仓库） |
|------|------|------|
| **WorkshopAIGenerator** | 生成服务主入口，协调 tool 循环与生成轮 | `tis-ontology-plugin/.../ontology/workshop/ai/` |
| **PromptBuilder** | 构建 prompt（GraphRAG 上下文 + profiles） | 同上 |
| **ComponentSchemaRegistry** | 组件 schema 注册表（DescriptorsJSONForAIPrompt 封装 + 缓存） | 同上 |
| **ToolHandler** | 处理模型的 tool calling 回调 | 同上 |
| **ConfigValidator** | 配置校验（identity 查重、引用完整性、类型匹配） | 同上 |
| **ComponentFactory** | 经 AttrValMap 管线创建实例 + 两阶段落盘 | 同上 |
| **WorkshopAIGenerateDesc** | HTTP 端点（Descriptor.httpProcess + SSE） | 同上 |
| **LLMTool / tools 扩展** | LLMProvider 通用 tool calling 能力（**tis-solr 仓库**） | `tis-plugin/.../aiagent/llm/` |

### 2.3 工程边界（关键约束）

本功能跨两个工程，归属必须清晰（符合 CLAUDE.md 工程边界约定）：

| 内容 | 工程 | 位置 | 原因 |
|---|---|---|---|
| LLMProvider tools 扩展 | **tis-solr** | `tis-plugin/src/main/java/com/qlangtech/tis/aiagent/llm/` | 通用 AI 能力，与 ontology 无关，所有 Provider 子类在此工程 |
| AI 生成服务全部类 | **plugins** | `tis-ontology-plugin/.../ontology/workshop/ai/` | 强依赖 GraphRAGService、WorkshopVariable、各 store，这些类只在 plugins 工程 |

**禁止**：把 `ai/` 包放进 tis-solr 的 tis-plugin —— 抽象层无法 import GraphRAG/Workshop 实体，编译失败。

tis-ontology-plugin 已依赖 tis-plugin（pom 可见），因此 `ai/` 包可以使用 `DescriptorsJSONForAIPrompt`、`AttrValMap`、`LLMProvider` 等抽象层设施（ChatBI 已验证此依赖方向可用）。

---

## 3. LLMProvider tools 扩展设计（通用能力，tis-solr 工程）

**现状**（已核实）：`LLMProvider`（`tis-plugin/.../aiagent/llm/LLMProvider.java`）目前**不支持 tool calling**。请求组装链路为：

```
chat(context, prompt, systemPrompt, ...)
  → postParams 组装：model / max_tokens / sampling
  → addMessage(prompt, systemPrompt, postParams)      // system+user 两条消息
  → addCustomizeParams(jsonOutput, systemPrompt, params, postParams)  // 各 Provider 自定义
  → HttpUtils.post(apiUrl, postParams, ...)
  → processResponseJson(response, responseJson)       // 各 Provider 解析响应
```

扩展设计遵循该链路的既有扩展点，最小侵入。

### 3.1 新增 LLMTool 定义

```java
package com.qlangtech.tis.aiagent.llm;

/**
 * 一次 tool 定义（OpenAI function 形态）。
 * 序列化为 OpenAI 兼容请求体中的 tools 数组元素。
 */
public class LLMTool {
    private final String name;           // 如 "get_widget_schema"
    private final String description;
    private final JSONObject parameters; // 参数的 JSON Schema

    public JSONObject toJson() {
        JSONObject function = new JSONObject();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        JSONObject tool = new JSONObject();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }
    // builder() 略
}
```

### 3.2 LLMOptionParams 扩展

```java
public class LLMOptionParams {
    // 既有字段不动：streamOutput / samplingOpt / streamOutputConsumer

    /** 本次调用注册的 tools */
    private List<LLMTool> tools = Collections.emptyList();
    /** 预组装的完整消息历史（tool 循环时使用，见 3.4） */
    private List<JSONObject> messageHistory;
    /** tool_choice，默认 "auto" */
    private String toolChoice = "auto";

    public void setTools(List<LLMTool> tools) { ... }
    public void setMessageHistory(List<JSONObject> history) { ... }
}
```

### 3.3 LLMProvider 基类扩展

```java
public abstract class LLMProvider {

    /**
     * 基类默认实现：OpenAI 兼容格式下发 tools。
     * Anthropic / Gemini 覆盖此方法适配自家协议。
     */
    protected void addToolsParams(LLMOptionParams params, List<HttpUtils.PostParam> postParams) {
        if (params.getTools().isEmpty()) {
            return;
        }
        JSONArray tools = params.getTools().stream()
                .map(LLMTool::toJson).collect(Collectors.toCollection(JSONArray::new));
        postParams.add(new HttpUtils.PostParam("tools", tools));
        postParams.add(new HttpUtils.PostParam("tool_choice", params.getToolChoice()));
    }

    /**
     * 消息组装扩展：存在预组装历史时直接使用（tool 循环依赖），
     * 否则走原有 system+user 单条构造。
     */
    protected void addMessage(UserPrompt prompt, List<String> systemPrompt,
                              List<HttpUtils.PostParam> postParams) {
        if (params 存在 messageHistory) {   // 由 chat() 透传
            postParams.add(new HttpUtils.PostParam("messages", params.getMessageHistory()));
            return;
        }
        // ... 原有逻辑不变
    }

    // chat() 组装链中，在 addCustomizeParams 之后追加：
    //   this.addToolsParams(params, postParams);
}
```

> 注：`addMessage` 签名需增加 `LLMOptionParams` 形参（或在 chat() 内先判断再调用），具体以实现时对既有子类影响最小的方式落地；`addCustomizeParams` 已有 params 形参，tools 注入放在基类 `chat()` 里调用 `addToolsParams` 即可，不动抽象签名。

### 3.4 响应侧：LLMResponse 扩展

```java
public static class LLMResponse {
    // 既有字段不动

    /** 模型请求的 tool 调用；空列表表示模型给出最终回答 */
    private List<ToolCallResult> toolCalls = Collections.emptyList();
}

public class ToolCallResult {
    private final String id;         // tool_call_id
    private final String name;
    private final String arguments;  // JSON 字符串
}
```

各 Provider 在 `processResponseJson()` 中解析 `choices[0].message.tool_calls` 并填充 `response.toolCalls`（OpenAI 兼容家族同一段代码可提取到基类助手方法）。

### 3.5 Provider 兼容矩阵

| 协议族 | Provider | 适配方式 |
|---|---|---|
| OpenAI 兼容 | OpenAIProvider、DeepSeek、QWen、Kimi、Doubao、Grok、Mistral、Mimo、Baichuan、MiniMax、Zhipu | 基类默认实现即可（请求 tools + 解析 tool_calls），逐家实测 |
| Anthropic | AnthropicLLMProvider | 覆盖 `addToolsParams`（顶级 `tools` 数组、`tool_use` content block），响应解析 `tool_use` block |
| Gemini | GeminiLLMProvider | `functionDeclarations` + `functionCall` 响应适配 |
| 不支持 tools 的模型 | 任意 | 降级：tools 清单序列化进 system prompt，约定模型以 JSON 形态输出"调用请求"，后端识别后模拟执行 |

**实施顺序**：先落 OpenAI 兼容族（覆盖绝大多数场景），Anthropic/Gemini 适配作为独立任务，降级路径作为保底。

### 3.6 便捷入口

```java
/**
 * 带 tools 的对话。调用方负责 tool 循环（见 WorkshopAIGenerator），
 * LLMProvider 保持无状态、单次请求语义。
 */
public final LLMResponse chatWithTools(IAgentContext context, UserPrompt prompt,
                                       List<String> systemPrompt, LLMOptionParams params) {
    // 委托 chat(context, prompt, systemPrompt, true, TISJsonSchema.off(), params)
}
```

**Tool 循环控制器放在业务侧（WorkshopAIGenerator）而非 LLMProvider**：循环策略（最大轮数、工具执行、消息历史追加）是业务决策，Provider 保持传输层职责。

### 3.7 单测

`TestLLMProviderTools`（tis-plugin test，参照 `LLMProviderTest` 的 Parameterized 模式）：
- tools 正确下发到请求体（拦 HttpUtils 或打桩校验 postParams）
- `tool_calls` 解析正确（喂固定响应 JSON）
- 消息历史透传（messageHistory 存在时请求体使用之）
- 真实 Provider 冒烟：对 OpenAI 兼容 provider 走一次真实 tool 循环

---

## 4. 生成服务详细设计（plugins 工程）

### 4.1 包结构

```
tis-ontology-plugin/src/main/java/com/qlangtech/tis/plugin/ontology/workshop/ai/
├── WorkshopAIGenerator.java       # 主入口：tool 循环 + 生成轮 + 修复环
├── PromptBuilder.java             # prompt 构建（GraphRAG + profiles）
├── ComponentSchemaRegistry.java   # schema 注册表（DescriptorsJSONForAIPrompt 封装 + 缓存）
├── ToolHandler.java               # tool 回调执行
├── ConfigValidator.java           # 校验（identity 查重 / 引用 / 类型匹配）
├── ComponentFactory.java          # AttrValMap 管线实例化 + 两阶段落盘
├── WorkshopAIGenerateDesc.java    # httpProcess 端点（SSE）
└── model/
    ├── WidgetProfile.java
    ├── VariableProfile.java
    ├── ComponentSelection.java
    └── GenerationResult.java
```

### 4.2 PromptBuilder

**设计原则**：
1. GraphRAG 检索已有本体，prompt 中明确"优先复用"
2. 第一轮只发 **profile**（类型名 / displayName / 分类 / 短说明），不发完整 schema
3. tools 注册 `get_widget_schema` / `get_variable_schema`，模型按需拉取
4. `ontologyDomainId` 是**向导显式输入**（module-save 必填参数），不做 split 猜测

```java
public class PromptBuilder {

    private final String ontologyDomainId;   // 显式输入，非推导
    private final String moduleName;
    private final String requirementDesc;
    private final GraphRAGService graphRAGService;   // DefaultGraphRAGService.getInstance()

    /**
     * GraphRAG 检索。RetrievalOptions 是 record，无 wither：
     * (topKSeeds, maxHops, tokenBudget, includeValueExamples)
     */
    private RetrievalResult retrieveOntologyContext() {
        RetrievalOptions opts = new RetrievalOptions(10, 2, 4000, true);
        return graphRAGService.retrieve(ontologyDomainId, requirementDesc, opts);
        // 注意：tokenBudget=4000 限制 promptContext 体量（默认 3000），
        // 需纳入整体 prompt token 预算估算
    }

    /**
     * Widget profile 收集 —— 全部来自真实 descriptor 元数据，不做类名字符串猜测。
     * 分类用既有 WorkShopWidgetCategory（core-display / visualization / filtering /
     * event-navigation / groovy-script / custom），经 BaseWidgetDescriptor.getExtractProps()
     * 序列化的 extractProps.category 读取。
     */
    private List<WidgetProfile> collectWidgetProfiles() {
        DescriptorExtensionList<IWorkshopWidget, Descriptor<IWorkshopWidget>> descriptors =
                TIS.get().getDescriptorList(IWorkshopWidget.class);
        for (Descriptor<IWorkshopWidget> desc : descriptors) {
            // profile.widgetType   = desc.getId()          // FQCN，即 impl 键
            // profile.displayName  = desc.getDisplayName()
            // profile.category     = extractProps.category  // WorkShopWidgetCategory.val
            // profile.description  = descriptor 的 shortComment（直接类型调用，非反射 hack；
            //                         BaseWidgetDescriptor 已实现，可直接引用具体类型）
        }
    }

    /**
     * Variable profile 收集 —— VariableType 枚举没有 getVariableClass() 之类的 API，
     * 改为扫 WorkshopVariable 扩展点，从子类实例反查类型。
     */
    private List<VariableProfile> collectVariableProfiles() {
        // TIS.get().getDescriptorList(WorkshopVariable.class)
        // 每个子类（ObjectSetVariable / ObjectSetFilterVariable / TimeSeriesSetVariable /
        // StringVariable / NumericVariable / BooleanVariable / DateVariable / ... 共 12 个）
        // profile.variableType = 子类 getVariableType()（VariableType 枚举）
        // profile.displayName  / description 来自 descriptor
    }
}
```

**真实类型名对照**（替换 v2.0 中所有虚构名）：

| v2.0 虚构名 | 真实类 / 真实概念 |
|---|---|
| `AggregationVariable` | 不存在。"聚合"是 definitionConfig 的一种：`ObjectSetAggregationConfig` |
| `FilterVariable` | `ObjectSetFilterVariable`（`VariableType.OBJECT_SET_FILTER`，值由运行时交互写入） |
| `TextVariable` | `StringVariable` |
| `NumberVariable` | `NumericVariable` |
| 趋势图绑定"聚合变量" | 趋势图（ChartXYWidget）绑定 `TimeSeriesSetVariable`（`TIME_SERIES_SET`） |
| `VariableType.getOutputType()` 等方法 | 不存在；`VariableType implements DescriptorUseableShortComment, IEndTypeGetter`，构造为 `(String label, EndType)` |

**System Prompt 骨架**（要点，全文在实现时展开）：

```
# 角色
你是 TIS Workshop 配置生成专家……

# 知识库：已有本体定义（来自 GraphRAG promptContext）
<retrieval.promptContext()>
→ 明确指示：实体已存在时必须复用其 identity，不要新建

# 可用 Widget（按 WorkShopWidgetCategory 分组的 profile 清单）
## core-display: ObjectTableWidget / ObjectListWidget / ...
   - impl 键、displayName、适用场景一句话
## visualization: ChartXYWidget / ChartPieWidget / MetricCardWidget / ...
## filtering: FilterListWidget / ...
## event-navigation / groovy-script / custom ...

# 可用 Variable 类型（12 个真实子类 profile）
OBJECT_SET / OBJECT_SET_FILTER / TIME_SERIES_SET / STRING / NUMERIC / ...

# 关键结构约束
- 所有 Describable 实例必须用 {impl, vals} 结构
- Variable 的 definitionConfig 是嵌套多态（ObjectSetDefinitionConfig /
  ObjectSetAggregationConfig / SQLQueryConfig / StaticConfig / ... ）
- Widget 与 Variable 的绑定关系（如 ObjectTableWidget.objectSetVar
  必须是 OBJECT_SET 类型变量的 identity）

# 工具
你可以在需要某个组件的完整字段 schema 时调用：
- get_widget_schema(impl)
- get_variable_schema(type)

# 本轮任务输出格式
{ "analysis": {...}, "components": {"widgets": [...impl...], "variables": [...type...]} }
```

### 4.3 ComponentSchemaRegistry

```java
public class ComponentSchemaRegistry {
    // 缓存：ConcurrentHashMap<String, ITISJsonSchema>

    public ITISJsonSchema getWidgetSchema(String implFqcn) {
        return cache.computeIfAbsent(implFqcn, impl -> {
            // DescribableImpl 真实构造（两参 + addImpl，LLMProviderTest 范式）：
            DescribableImpl pluginImpl = new DescribableImpl(
                    IWorkshopWidget.class, Optional.empty());
            pluginImpl.addImpl(impl);
            Pair<DescriptorsMeta, DescriptorsJSONForAIPrompt> pair =
                    DescriptorsJSONForAIPrompt.desc(pluginImpl);
            return pair.getLeft().getFirstPluginJsonSchema();
        });
    }

    public ITISJsonSchema getVariableSchema(String implFqcn) {
        // 同上，extendPoint = WorkshopVariable.class
    }
}
```

**体量控制**：一个含 MULTI_DESCRIBLE（如 ObjectTableWidget.columns → WidgetColumnConfig 列表）的 widget schema 本身就不小。Tool 层面模型"按需取"已解决第一轮瘦身；**生成轮改为逐 widget 小步生成**（见 4.4 Phase 3），每轮只带一个实例的 schema，避免一次性灌入全部。

### 4.4 WorkshopAIGenerator（主流程）

```java
public class WorkshopAIGenerator {

    private static final int MAX_TOOL_ROUNDS = 8;
    private static final int MAX_FIX_ROUNDS = 3;

    private final LLMProvider llmProvider;               // 由调用方选取后注入（同 ChatBI 模式）
    private final GraphRAGService graphRAGService;
    private final ComponentSchemaRegistry schemaRegistry;
    private final ToolHandler toolHandler;

    public GenerationResult generate(GenerateRequest req, ProgressCallback cb) {

        // ══ Phase 1: 知识准备 ══
        PromptBuilder pb = new PromptBuilder(req.ontologyDomainId, req.moduleName,
                req.requirementDesc, graphRAGService);
        RetrievalResult retrieval = pb.retrieveOntologyContext();
        List<WidgetProfile> widgetProfiles = pb.collectWidgetProfiles();
        List<VariableProfile> variableProfiles = pb.collectVariableProfiles();

        // ══ Phase 2: 选型 + tool 循环 ══
        //   system prompt（含 GraphRAG 上下文 + profiles + 工具说明）
        //   LLMOptionParams: tools = [get_widget_schema, get_variable_schema]
        List<LLMTool> tools = List.of(
                tool("get_widget_schema", "获取指定 Widget 的完整配置 schema",
                        paramSchema("impl", "Widget 实现类 FQCN")),
                tool("get_variable_schema", "获取指定 Variable 类型的完整配置 schema",
                        paramSchema("type", "Variable 类型标识")));

        List<JSONObject> messageHistory = new ArrayList<>();
        messageHistory.add(systemMsg(pb.buildSystemPrompt()));
        messageHistory.add(userMsg("请分析需求并选型，需要详细 schema 时调用工具。"));

        LLMResponse resp = null;
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            LLMOptionParams params = new LLMOptionParams();
            params.setTools(tools);
            params.setMessageHistory(messageHistory);
            resp = llmProvider.chatWithTools(ctx, userPrompt, systemPrompt, params);

            if (resp.getToolCalls().isEmpty()) {
                break;   // 模型给出最终选型 JSON
            }
            // 1) 追加 assistant(tool_calls) 消息
            messageHistory.add(assistantToolCallMsg(resp.getToolCalls()));
            // 2) 执行每个 tool，追加 tool 结果消息
            for (ToolCallResult call : resp.getToolCalls()) {
                String result = toolHandler.executeTool(call.getName(), call.getArguments());
                messageHistory.add(toolResultMsg(call.getId(), result));
            }
        }

        ComponentSelection selection = parseSelection(resp);  // components.widgets / variables

        // ══ Phase 3: 逐实例生成 + 修复环 ══
        //  顺序：先 Variable 后 Widget（widget 绑定变量需要先有变量 identity 池）
        //  每个实例独立一轮 chatJson：
        //    prompt = 实例的自然语言要求 + 已生成的 identity 池（供绑定引用）
        //           + 该实例的 TISJsonSchema（来自 ComponentSchemaRegistry）
        //    失败/校验不过 → 把 ConfigValidator 的错误信息拼回 prompt 重试（MAX_FIX_ROUNDS）

        // ══ Phase 4: 两阶段落盘 ══
        //  见 4.6
    }
}
```

**逐实例小步生成的收益**：
- 单轮 prompt 小、成功率高
- 失败重试只重做单实例，不牵连整体
- 已生成实例的 identity 作为"上下文池"传入后续轮次，保证引用一致

### 4.5 实例创建：复用既有 LLM→插件实例管线（不手写解析）

**关键决策**：Variable / Widget 实例创建**必须**走工程已验证的管线，不在 ConfigParser/ComponentFactory 里手写 `{impl, vals}` 反射装配 —— 手写平行实现会踩 Describable GET/POST 线格式互逆、type-13 MULTI_DESCRIBLE 的 vals 形态、MULTI_SELECTABLE 兜底存 val 等已知坑。

管线（`LLMProviderTest` 已全链路钉死）：

```
chatJson(context, prompt, systemPrompt, ITISJsonSchema, LLMOptionParams)   # schema 约束输出
  → LLMResponse.getJsonContent()                                          # 扁平 JSON
  → LLMProvider.parseJsonObjectFromLLMResponse(content)
  → FlatJsonToTisConverter.convert(jsonObject)                            # 扁平 → TIS 嵌套线格式
  → AttrValMap.parseDescribableMap(Optional.empty(), flatMap)
  → attrValMap.createDescribable(IControlMsgHandler, Context)             # 得到 Describable 实例
```

ComponentFactory 的职责收敛为：
1. 为每个待创建实体准备 `DescribableImpl` + schema（复用 ComponentSchemaRegistry）
2. 调 chatJson 走上述管线得到实例
3. 对结果跑 ConfigValidator（identity 查重等）
4. 校验失败 → 错误回喂重试
5. 全部通过 → 进入落盘

### 4.6 持久化（两阶段提交）

**真实 store 语义**（与 v2.0 虚构的 `addPlugins` 不同）：

| 实体 | 存储方式 |
|---|---|
| Variable | `WorkshopVariableStore`（`create(ontologyDomainId, moduleName)` 工厂） |
| Widget | `WorkshopWidgetStore.create(ontologyDomainId, moduleName)`，文件落盘 `widgets/` 目录，XStream |
| DisplayConfig | `WorkshopWidgetDisplayStore`（`widgets/{widgetId}_display.xml`）—— v1 可全部走默认，不生成 |
| **Page / Overlay** | **不走独立 store**：是 `WorkshopModule` 聚合根的子实体，只能经 `module-save` 整对象快照保存（覆盖写 + 差集删除） |

**两阶段提交**（文件落盘无事务回滚，防半写状态）：

```
Phase A（构建期）：所有实例在内存中构建完成并通过全部校验 —— 任何失败都不触碰磁盘
Phase B（落盘期）：
  1. variableStore 写入全部变量
  2. widgetStore 写入全部 widget
  3. 组装 WorkshopModule 快照（pages 引用 widget identity）→ module-save
  4. invalidateWorkshopData()  ← 必须调用，否则缓存回填导致读到旧数据
  Phase B 中途失败的补偿：记录已写文件清单，尽力删除本次新增文件（幂等重试由用户重新生成）
```

**顺序约束**：Page 的 sections 引用 widget identity，故 widget 先于 module-save 落盘；widget 的 `objectSetVar` 引用变量 identity，故变量先于 widget 生成（Phase 3 已按此排序）。

### 4.7 ConfigValidator

校验规则（全部可编程检查，错误信息用于回喂 LLM 修复）：

1. **identity 唯一性**：
   - 模块内新生成的 widget/variable identity 互不重复
   - 与模块**已有**实例（store 中现存）不重名 —— 生成时模块可能非空
   - 命名规范：`Validator.identity` 规则（小写字母/数字/下划线）
2. **引用完整性**：
   - widget 的绑定字段（如 `ObjectTableWidget.objectSetVar`）引用的 identity 必须在本批或已有变量中
3. **类型匹配**（按真实绑定契约）：
   - `ObjectTableWidget.objectSetVar` / `ObjectListWidget` 的对象集绑定 → `VariableType.OBJECT_SET`
   - `ChartXYWidget` → `TIME_SERIES_SET`
   - `FilterListWidget` → `OBJECT_SET_FILTER`
   - 精确绑定字段以各 widget 真实 `@FormField` 为准（实现时逐 widget 核对 descriptor）
4. **definitionConfig 合法组合**：`VariableDefinitionConfig.TYPE_DEFINITIONS` 映射表约束（如 OBJECT_SET 类型只能配 ObjectSetDefinitionConfig 系）

### 4.8 ToolHandler

```java
public class ToolHandler {
    public String executeTool(String name, String argumentsJson) {
        return switch (name) {
            case "get_widget_schema"  -> JsonUtil.toString(
                    schemaRegistry.getWidgetSchema(arg(argumentsJson, "impl")).schema());
            case "get_variable_schema" -> JsonUtil.toString(
                    schemaRegistry.getVariableSchema(arg(argumentsJson, "type")).schema());
            default -> throw new IllegalArgumentException("unknown tool: " + name);
        };
    }
}
```

### 4.9 HTTP 端点：WorkshopAIGenerateDesc

**不新建 MVC controller**。在 `ai/` 包内定义 descriptor，走既有统一路由：

```
POST /coredefine/corenodemanage.ajax
     ?event_submit_do_description_process=y
     &action=plugin_action
     &impl=com.qlangtech.tis.plugin.ontology.workshop.ai.WorkshopAIGenerateDesc
     &type=generate
     &ontologyDomainId=xxx&name=order_module&requirementDesc=...
     &llmProvider=<provider identityValue，可选，默认取第一个可用>
```

路由链：`PluginAction.doDescriptionProcess()` → `TIS.get().getDescriptor(impl)` → `httpProcess(paramGetter, pluginContext, context)`

```java
public class WorkshopAIGenerateDesc extends Descriptor<Describable> {

    @Override
    public void httpProcess(IControlMsgHandler msgHandler, IPluginContext pluginContext,
                            Context context) throws Exception {
        String type = msgHandler.getString("type");
        if ("generate".equals(type)) {
            // SSE：paramGetter.getEventStreamWriter() → SSEEventWriter
            //   参照 BasicInfterExecuteDesc 模式：
            //   - 生成过程逐 Phase writeSSEEvent(PROGRESS, {phase, percent, message})
            //   - tool 每轮回传 ROUND 事件（可展示"正在获取 ObjectTableWidget schema..."）
            //   - 结束 writeSSEEvent(DONE, GenerationResult JSON)
            //   - 异常 writeSSEEvent(ERROR, message)
        }
    }
}
```

要点：
- 参数读取 `msgHandler.getString(...)`，响应用 `pluginContext.setBizResult(context, json)`（非 SSE 的轻量查询）
- 用户身份：`pluginContext.getLoginUser()`
- SSE 事件类型复用/扩展 `SSERunnable.SSEEventType`（现有 `LLM_ONTOLOGY_REFER_RECORD` / `AI_AGNET_DONE` 即先例）
- 生成是长任务（多轮 LLM 调用），httpProcess 内同步执行 + SSE 推送即可（同 BasicInfterExecuteDesc 的 CountDownLatch 模式），不需要独立任务队列

### 4.10 LLMProvider 实例选取

与 ChatBI 一致：`LLMProvider.load(pluginContext, identityName)` / `loadAll(user)` 选取后注入 `WorkshopAIGenerator`。来源：
- 请求参数 `llmProvider`（前端向导可选）
- 缺省取第一个 `isAvailable()` 的 provider
- `isAvailable() == false` 时给出明确错误（"请先在 TIS 中配置 LLM Provider"）

---

### 4.11 Action 生成（v3.1 新增，混合生成模式）

**需求动因**：需求描述如"生成订单列表 + 可视化分析报表 + **CRUD 执行逻辑**"时，无 Action 生成则 CRUD 诉求无法满足——AI 生成退化为只读看板。v3.1 重新纳入。

**Action 体系关键事实**（经代码核实）：

| 事实 | 锚点 |
|---|---|
| `DefaultOntologyAction` 是两步向导宿主（MultiStepsSupportHost） | Step1 `ActionMetadata{name, displayName, description}` + Step2 `ActionRuleSetter{List<ActionType>}`；`DefaultDesc.getStepDescriptionList()` 只声明这两步 |
| 三个落盘文件 | ① `<domain>/action-type/<actionName>.xml`（宿主，Metadata+RuleSetter）② `params/<actionName>.xml`（ActionParameters 宿主级 store）③ `form/<actionName>.groovy|.json`（`ActionFormDescriptorBuilder.writeToDisk`，public static **纯程序入口**，不依赖 http 上下文） |
| 规则三层嵌套 | `ActionType`（行）→ `ObjectActionType{objectTypeReference, objectRule: OntologyActionRule 多态}` → `CreateObjectRule/ModifyObjectRule/DeleteObjectRule{propertyMappings: List<PropertyMappingConfig>}`，映射行 `PropertyMappingConfig{target, source: ValueSourceConfig 三态多态}` |
| **程序化推导链已存在** | `ObjectActionType.getEnumableCandidateSet()`（:812-863）遍历 OT 属性调 `ActionParameterMapper.create(col, valueTypes)` 自动推导参数池（控件/required=!nullable/order）；`PropertyMappingConfig.defaultSource()` 推导映射行默认来源 |
| 映射校验兜底 | `ObjectActionType.validatePropertyCoverage`（typo ref 硬拦、CREATE 未覆盖只 WARN） |
| Widget 绑定引用 **Action 名字符串** | `ButtonGroupWidget.buttons[].onClick=OntologyActionClickAction{actionId(SELECTABLE, require)}`；`ObjectListWidget.cardActions=WidgetActionConfig{actionId}` → 生成顺序约束：Action 先于带按钮的 widget |
| 执行前置 | 目标 OT 必须已绑定 DataSource（`executeActionRule` 开头硬检查 `hasBound()`）——生成期前置校验 |

#### 4.11.1 生成深度：混合模式

| 层 | 由谁生成 | 理由 |
|---|---|---|
| **选型**：对哪个 OT、生成哪些 Action（名称 + 规则类型组合） | **LLM**（选型轮） | 语义决策：需求中"录入/新增"→CREATE、"编辑/修改"→MODIFY、"删除"→DELETE |
| **步骤实例**（Metadata + RuleSetter 浅层）：名称/displayName/描述/OT 引用/映射行 | **LLM**（生成轮，浅层 chatJson） | 映射行有语义（如 `createdAt=CURRENT_TIME`、字面量默认值），LLM 可表达 |
| **参数池**（ActionParameters.parameters） | **程序化推导**（`ActionParameterMapper.create` 遍历 OT 属性） | 骨架零幻觉风险；控件/required/order 均可从 OT 元数据确定性推导，LLM 无增益 |
| submitButton / successMessage / displayConfig | 固定默认（NoneCustomizeContent ×2 + DisplayConfigOff） | v1 不定制 |
| **ridParameterName** | 默认值 `"rid"`，**不让模型填** | 执行期 `resolveIdentityParameterName` 有主键优先兜底，模型填反而引入错误面 |

#### 4.11.2 选型轮扩展

`ComponentSelection` 增加 `List<ActionSpec> actionSpecs`，每项 `{actionName, displayName, objectTypeReference, ruleType}`。

System Prompt 增加 Action 概念段：
- CREATE/MODIFY/DELETE 三种规则的语义与最小配置
- **v1 边界：只生成单 OT 单规则的简单 Action**（多 OT 命名空间 Action 明确不生成）
- CRUD 意图映射（"录入/新增"→CREATE 等）
- Action 名 snake_case、同模块内不与存量 Action 重名

Tool 可选增加 `get_action_schema`（供模型取规则嵌套 schema）；参数池 schema 不发（程序化生成）。

#### 4.11.3 生成轮顺序修订（三段）

```
Variable（全部）→ Action（全部）→ Widget（全部，带按钮 widget 的 prompt 携带 action 名池）
```

每个 ActionSpec 独立一轮，流程：

1. **前置校验**：OT 存在于白名单 + **OT 已绑定 DataSource**（`hasBound()`，否则明确报错拒绝生成——不产出执行期必失败的半残 Action）
2. **步骤实例 LLM 生成**（浅层）：chatJson(schema) 产出 ActionMetadata + ActionRuleSetter{ObjectActionType{objectTypeReference, objectRule{propertyMappings}}}；schema 经 ComponentSchemaRegistry 扩展（`DescribableImpl(ActionType.class)` + 嵌套 rule / mapping schema）
3. **参数池程序化推导**：复用 `ActionParameterMapper.create` 逻辑生成 ActionParameters（默认按钮/提示/显示配置）
4. **校验 + 修复环**：action 名查重（含存量 `Ontology.loadAllActions`）、OT 引用白名单、映射行 target ⊆ OT 属性集、parameterId 合法性（保留字，复用 `requireFieldName` 逻辑）；失败回喂 LLM 修复（与 Widget 同款 MAX_FIX_ROUNDS）
5. **落盘**（顺序硬约束：先表单后参数池，宿主最先）：
   ```
   宿主 XML（OntologyEnum.Action store setPlugins）
     → ActionFormDescriptorBuilder.writeToDisk(meta, params)
     → params store setPlugins
   ```
   中途失败按两阶段提交模式补偿（记录已写文件，尽力删除）
6. **Widget 按钮绑定**：带 CRUD 意图的 widget 生成时 prompt 附 action 名池；`OntologyActionClickAction.actionId` 从池中选，`selectedObjectsVar` 绑定已生成的对象集变量

#### 4.11.4 GenerationResult 扩展

增加 `createdActions` 清单；SSE DONE 事件与前端预览含 Action 数量与明细。

#### 4.11.5 风险与边界

| 风险 | 应对 |
|---|---|
| groovy 表单生成失败（parameterId 保留字等） | 前置校验 requireFieldName；writeToDisk 失败即整体补偿回滚该 Action 的三个文件 |
| OT 未绑定 DataSource | 前置校验硬拦，错误信息引导先绑定数据源 |
| 模型生成多 OT 复杂 Action | prompt 明确边界；解析层拒绝多 OT 结构（只接受单条规则单 OT） |
| UPDATE 预填语义（全字段 SET，未预填写空值） | v1 接受该语义（与手动配置的 ModifyObjectRule 行为一致），prompt 不做特殊处理 |

---

## 5. 范围界定

**Action 生成已纳入 v3.1**（见 §4.11，原 v3.0 裁剪决策经探索复核后推翻：CRUD 是 Workshop 核心价值，"生成订单列表 + 可视化报表 + CRUD 执行逻辑"类需求缺 Action 即无法满足；且 `ActionParameterMapper` 程序化推导链与 `ActionFormDescriptorBuilder.writeToDisk` 纯程序落盘入口让复杂度可控）。

**明确不做**（后续单独立项）：

| 裁剪项 | 原因 |
|---|---|
| 多 OT 命名空间 Action | Action 生成 v1 只做**单 OT 单规则**的简单 Action；多对象类型 Action（参数名 `<OT>_<attr>` 前缀隔离）结构复杂，留后续 |
| ActionSubmissionCriteria（提交条件） | 四步向导时代的 Step4 已移出主流程，v1 不生成 |
| Overlay 生成 | 依赖 Action / 变量路由，v1 只生成主页面 |
| 新建 ObjectType | v1 **只复用** GraphRAG 命中的已有 ObjectType；需求里的实体检索不到时，提示用户先在本体模块定义（生成入口前置校验），不在 AI 流程里隐式创建本体 |
| Widget DisplayConfig | 走默认（Compact/Full 默认值），不生成 |
| 前端向导细化 | 本文档聚焦后端；前端沿用 v1.0 草案骨架，另文细化 |

---

## 6. 实施计划

### Phase 0：LLMProvider tools 扩展（tis-solr，3 天）

- [ ] `LLMTool` 定义类 + toJson
- [ ] `LLMOptionParams` 增加 tools / messageHistory / toolChoice
- [ ] 基类 `chat()` 链路注入 `addToolsParams`（OpenAI 兼容默认实现）
- [ ] `addMessage` 支持预组装 messageHistory
- [ ] `LLMResponse.toolCalls` + `ToolCallResult`，OpenAI 兼容族 `processResponseJson` 解析
- [ ] `chatWithTools` 便捷入口
- [ ] `TestLLMProviderTools`（Parameterized，参照 LLMProviderTest）

**验收**：OpenAI 兼容 provider 真实完成一次两轮 tool 循环（发起→tool_calls→回喂→最终 JSON）

### Phase 1：知识准备（plugins，3 天）

- [ ] `ai/` 包骨架 + model 类
- [ ] GraphRAG 集成（`RetrievalOptions(10,2,4000,true)`，ontologyDomainId 显式入参）
- [ ] `ComponentSchemaRegistry`（DescribableImpl 两参构造 + addImpl；缓存）
- [ ] Widget profile 收集（descriptorList + extractProps.category，真实 22 个 impl）
- [ ] Variable profile 收集（WorkshopVariable descriptorList，12 个真实子类）
- [ ] 单测：profiles 完整性、schema 可获取性（ObjectTableWidget / ObjectSetVariable 各验一个）

### Phase 2：Prompt + 选型循环（plugins，3 天）

- [ ] System Prompt 全文（真实类型名、真实绑定契约）
- [ ] `PromptBuilder` 各 section 构建方法
- [ ] `ToolHandler`
- [ ] `WorkshopAIGenerator` Phase 1-2（tool 循环 + MAX_TOOL_ROUNDS）
- [ ] 单测：Mock LLMProvider 验证循环终止条件、选型 JSON 解析

### Phase 3：实例生成 + 校验（plugins，3 天）

- [ ] 逐实例 chatJson 生成（先 Variable 后 Widget，identity 池传递）
- [ ] AttrValMap 管线接入（FlatJsonToTisConverter → parseDescribableMap → createDescribable）
- [ ] `ConfigValidator`（identity 查重含已有实例、引用完整性、类型匹配、definitionConfig 组合）
- [ ] 修复环（错误回喂，MAX_FIX_ROUNDS）
- [ ] 单测：真实 provider 冒烟一个"订单列表"场景（1 变量 + 1 widget）

### Phase 3.5：Action 生成（plugins，3 天，v3.1 新增，详见 step-16.5）

- [ ] ComponentSchemaRegistry 增加 ActionType / rule / mapping 嵌套 schema 路径
- [ ] ActionSpec 选型解析 + 前置校验（OT 存在 + DataSource 已绑定）
- [ ] ActionInstanceBuilder：步骤实例 LLM 浅层生成 + 参数池程序化推导（ActionParameterMapper）
- [ ] Action 校验（名查重 / OT 白名单 / 映射行 target ⊆ OT 属性 / parameterId 保留字）+ 修复环
- [ ] 三文件落盘链（宿主 XML → writeToDisk → params store）+ 补偿
- [ ] Widget 按钮绑定接线（actionId 名池传递）
- [ ] 单测：CRUD 三规则各一个、groovy form 产出、params round-trip、按钮绑定生效

### Phase 4：落盘 + 端点（plugins，2 天）

- [ ] 两阶段落盘（variableStore / widgetStore / module-save 快照 + invalidateWorkshopData）
- [ ] `WorkshopAIGenerateDesc.httpProcess`（type 分派 + SSE 事件）
- [ ] 中途失败补偿（已写文件清理）
- [ ] 端到端验收：curl 发起 → SSE 收进度 → 打开 TIS 界面看到生成的 Workshop 可编辑

### Phase 5：测试与优化（2 天）

- [ ] 10 个典型场景端到端（列表 / 列表+筛选 / 趋势图 / 组合 / **CRUD**）
- [ ] Prompt 调优（失败案例回溯）
- [ ] 风险预案演练（provider 不可用、GraphRAG 空结果、模块非空重名、**OT 未绑定数据源**）

**总计**：约 19 天

---

## 7. 技术难点与应对

| 难点 | 应对 |
|---|---|
| Anthropic / Gemini 的 tools 协议差异 | 兼容矩阵（§3.5）分任务适配；OpenAI 兼容族先行覆盖主场景 |
| 模型不支持 tools | prompt 模拟降级（tools 清单进 system prompt + JSON 约定输出） |
| 单实例 schema 仍偏大（MULTI_DESCRIBLE 嵌套） | 逐实例小步生成；schema 由 `DescriptorsJSONForAIPrompt` 生成，天然含 help/default/enum，模型可依样填 |
| `{impl, vals}` 结构生成错误 | 走 chatJson + TISJsonSchema structured output（管线已钉死），不靠 prompt 约束格式 |
| 半写状态 | 两阶段提交（先全量校验后落盘）+ 失败补偿清单 |
| 生成重名 / 引用悬空 | ConfigValidator 三层校验 + 错误回喂修复环 |
| GraphRAG 空结果 | 前置校验提示用户先建本体（v1 不隐式创建 ObjectType） |
| 成本 | 第一轮 profile 模式（~5K tokens）+ 逐实例小轮次；失败重试限 MAX_FIX_ROUNDS |

---

## 8. 风险表

| 风险 | 影响 | 概率 | 应对 |
|---|---|---|---|
| tools 扩展波及 15+ Provider 子类 | 高 | 低 | 扩展点为基类默认实现，子类零改动（Anthropic/Gemini 例外） |
| 模型选型后不调 tool 直接生成 | 中 | 中 | prompt 明确"生成前必须持有 schema"；首轮可强制 tool_choice |
| module-save 快照格式组装出错 | 高 | 中 | 快照结构对照 WorkshopModule.parsePages 真实格式；单测钉住 round-trip |
| 生成质量不达预期 | 中 | 中 | 修复环 + 场景化 prompt 迭代；失败可整体重试（幂等：清理后重生成） |

---

## 9. 前端部分（暂缓说明）

本文档 v3.0 聚焦后端。前端向导（三步式、SSE 进度展示、结果预览）沿用 v1.0 草案骨架，后续单独细化，需对齐：
- 请求走 `/coredefine/corenodemanage.ajax?event_submit_do_description_process=y&action=plugin_action&impl=...`（非自建 REST 路径）
- SSE 事件契约（PROGRESS / ROUND / DONE / ERROR）以 §4.9 为准
- `ontologyDomainId` 作为向导 Step 1 的显式输入

---

## 10. 参考资料（真实代码锚点）

| 内容 | 位置 |
|---|---|
| GraphRAG 检索 | `plugins/tis-ontology-plugin/.../ontology/graphrag/DefaultGraphRAGService.java`（`retrieve(domain, nlq, opts)`）、`RetrievalOptions`（record：topKSeeds/maxHops/tokenBudget/includeValueExamples）、`RetrievalResult`（promptContext/objectTypes/linkers/glossaryTerms） |
| Schema 生成 | `tis-solr/tis-plugin/.../util/DescriptorsJSONForAIPrompt.java`（`desc(DescribableImpl)`）、`DescriptorsMeta.getFirstPluginJsonSchema()` |
| DescribableImpl 构造 | `tis-solr/tis-plugin/.../aiagent/plan/DescribableImpl.java`（`new DescribableImpl(extendPoint, Optional.of(endType))` + `addImpl(FQCN)`） |
| LLM 调用范式 | `tis-solr/tis-plugin/.../aiagent/llm/LLMProvider.java`（chat/chatJson/addMessage/addCustomizeParams/processResponseJson）、`LLMProviderTest`（Parameterized + AttrValMap 管线钉死） |
| ChatBI 先例 | `plugins/tis-ontology-plugin/.../ontology/chatbi/DefaultChatBIService.java`（GraphRAG + LLMProvider 组合范式） |
| httpProcess 路由 | `tis-solr/tis-console/.../coredefine/module/action/PluginAction.java:184`（`targetPlugin.httpProcess(this, this, context)`）；SSE 模式参照 `plugins/.../impl/infer/BasicInfterExecuteDesc.java` |
| Widget 体系 | `plugins/.../workshop/widget/WorkshopWidget.java`（基类）、`widget/impl/`（22 个实现）、`WorkShopWidgetCategory`（分类枚举） |
| Variable 体系 | `plugins/.../workshop/model/WorkshopVariable.java` + `model/variable/`（12 子类）、`model/definition/`（VariableDefinitionConfig 子类族） |
| 持久化 | `plugins/.../workshop/store/WorkshopWidgetStore.java`（`create(ontologyDomainId, moduleName)`）、`WorkshopModule.java`（module-save 快照，:892/:1315） |

---

**文档结束**
