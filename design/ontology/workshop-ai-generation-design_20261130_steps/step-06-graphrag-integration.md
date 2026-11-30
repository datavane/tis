# step-06: GraphRAG 本体检索集成

**Phase 1** | 工程: **plugins** | 前置: step-05

## 目标

封装 GraphRAG 检索调用，产出可直接拼入 prompt 的本体上下文。v1 只复用检索命中的 ObjectType，不隐式创建。

## 改动点

### 1. 新建 `OntologyContextRetriever.java`（ai/ 包）

```java
public class OntologyContextRetriever {

    private final GraphRAGService graphRAGService;   // DefaultGraphRAGService.getInstance()

    /**
     * RetrievalOptions 是 record（无 wither），真实签名:
     * (topKSeeds, maxHops, tokenBudget, includeValueExamples)
     * defaults() = (5, 2, 3000, false)
     */
    public RetrievalResult retrieve(String ontologyDomainId, String requirementDesc) {
        RetrievalOptions opts = new RetrievalOptions(10, 2, 4000, true);
        return graphRAGService.retrieve(ontologyDomainId, requirementDesc, opts);
    }

    /**
     * 转换为 prompt 片段。RetrievalResult 四元组:
     * promptContext(Markdown) / objectTypes / linkers / glossaryTerms
     */
    public String toPromptSection(RetrievalResult result) {
        if (result == null || StringUtils.isBlank(result.promptContext())) {
            return """
                    当前本体库中未检索到与需求相关的对象类型定义。
                    本流程不会创建新的 ObjectType，后续生成只能引用下文提供的已有对象类型。""";
        }
        return """
                以下是本体库中与需求相关的已有定义（ObjectType / 关系 / 术语）。\
                生成配置时**必须复用**这些 identity，禁止新建 ObjectType：\
                \n\n""" + result.promptContext();
    }

    /** 供结果展示：命中的 OT 名清单（GenerationResult.reusedObjectTypes） */
    public List<String> hitObjectTypes(RetrievalResult result) {
        return result == null ? List.of() : result.objectTypes();
    }
}
```

### 2. 前置校验（空结果策略）

检索不到 OT 时**不终止流程但降级**：生成只能产出与 OT 无关的部分（如纯文本/装饰 widget），或向调用方返回"需先定义本体"的错误——实现时选择：**返回明确错误**（简单、不产出半残配置）。

## 验证

1. **编译** 同 step-05
2. **单测** `TestOntologyContextRetriever`：
   - Mock GraphRAGService：命中场景 → prompt section 含 promptContext 原文与"必须复用"指令
   - 未命中场景 → 降级文案正确
   - RetrievalOptions 参数值断言 (10, 2, 4000, true)
3. **真实冒烟**（可选，有本体环境时）：对已配置 domain 跑一次 retrieve，检查日志 `[GraphRAG] domain=... seeds=... ots=...`

## 验收标准

- [ ] OntologyContextRetriever 就位，参数为真实 record 构造
- [ ] 空结果策略明确（返回错误，不产出半残配置）
- [ ] 单测通过

## 产出物

`OntologyContextRetriever.java` + `TestOntologyContextRetriever.java`
