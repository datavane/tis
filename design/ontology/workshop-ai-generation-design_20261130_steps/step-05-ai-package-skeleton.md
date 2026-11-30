# step-05: ai/ 包骨架 + model 类

**Phase 1** | 工程: **plugins**（tis-ontology-plugin） | 前置: step-04（Phase 0 完成）

## 目标

在 tis-ontology-plugin 中创建 `workshop/ai/` 包结构与数据模型类。纯骨架，无业务逻辑，为后续步骤提供落点。

## 改动点

### 包结构创建

```
tis-ontology-plugin/src/main/java/com/qlangtech/tis/plugin/ontology/workshop/ai/
├── model/
│   ├── WidgetProfile.java       # widgetType(FQCN) / displayName / category / description
│   ├── VariableProfile.java     # variableType(VariableType 枚举) / impl(FQCN) / displayName / description
│   ├── ComponentSelection.java  # List<String> widgetImpls / List<String> variableImpls / analysis 说明
│   └── GenerationResult.java    # variables/widgets/pages 清单 + summary + 复用的本体 OT 名
└── （后续步骤填充: PromptBuilder / ComponentSchemaRegistry / ToolHandler /
     ConfigValidator / ComponentFactory / WorkshopAIGenerator / WorkshopAIGenerateDesc）
```

### model 类要点（JDK17：直接用 record）

```java
public record WidgetProfile(
        String widgetType,      // descriptor.getId()，即 impl 键 FQCN
        String displayName,     // descriptor.getDisplayName()
        String category,        // WorkShopWidgetCategory.val
        String description      // descriptor shortComment
) {}

public record VariableProfile(
        String impl,            // Variable 子类 FQCN
        VariableType variableType,  // 子类 getVariableType()
        String displayName,
        String description
) {}

public record ComponentSelection(
        List<String> widgetImpls,
        List<String> variableImpls,
        String reasoning
) {}

public record GenerationResult(
        List<String> createdVariables,
        List<String> createdWidgets,
        List<String> createdPages,
        List<String> reusedObjectTypes,   // GraphRAG 命中并复用的 OT
        String summary
) {}
```

### 依赖确认

- pom 已依赖 tis-plugin（`DescriptorsJSONForAIPrompt` / `LLMProvider` / `AttrValMap` 可用）
- GraphRAGService / WorkshopVariable / stores 均在本工程内，无跨工程问题

## 验证

1. **编译**:
   ```bash
   cd /Users/mozhenghua/j2ee_solution/project/plugins
   mvn compile -pl tis-ontology-plugin -am -Dmaven.test.skip=true -o
   ```
2. record 自动生成 getter/equals，无需额外单测；编译通过即达成本步目标

## 验收标准

- [ ] 包结构与 4 个 model record 就位
- [ ] tis-ontology-plugin 编译通过
- [ ] 未触碰任何既有类

## 产出物

`ai/` 包骨架 + 4 个 model record
