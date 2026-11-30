# step-13: AttrValMap 单实例创建管线封装

**Phase 3** | 工程: **plugins** | 前置: step-07

## 目标

把工程已验证的「LLM JSON → Describable 实例」管线封装为单实例创建入口。**禁止手写 {impl, vals} 反射装配**——必须走既有转换链，规避线格式互逆、type-13 vals 形态等已知坑。

## 改动点

### 1. 新建 `PluginInstanceBuilder.java`（ai/ 包）

```java
public class PluginInstanceBuilder {

    /**
     * 管线（LLMProviderTest 已全链路钉死）：
     * LLM 响应 JSON（扁平）
     *   → FlatJsonToTisConverter.convert(jsonObject)
     *   → AttrValMap.parseDescribableMap(Optional.empty(), flatMap)
     *   → attrValMap.createDescribable(IControlMsgHandler, Context)
     *   → Describable 实例
     */
    public <T extends Describable> T build(String llmJsonOutput, Class<T> expectType) {
        JSONObject raw = LLMProvider.parseJsonObjectFromLLMResponse(llmJsonOutput);
        JSONObject flat = FlatJsonToTisConverter.convert(raw);
        AttrValMap attrValMap = AttrValMap.parseDescribableMap(Optional.empty(), flat);
        Object instance = attrValMap.createDescribable(
                IControlMsgHandler.namedContext("ai-workshop-gen"), new DefaultContext());
        if (!expectType.isInstance(instance)) {
            throw new GenerationException("类型不符: 期望 " + expectType.getName()
                    + " 实际 " + instance.getClass().getName());
        }
        return expectType.cast(instance);
    }
}
```

### 2. 生成轮 prompt 构造（单实例）

```java
public String buildInstancePrompt(WidgetProfile profile, String requirement,
                                  List<String> availableVarIds, List<String> reusedOts) {
    // 内容：
    // 1. 该实例的角色与要求（来自需求 + profile.description）
    // 2. 绑定约束：objectSetVar 必须从 availableVarIds 中选
    // 3. identity 规则：snake_case、与已有实例不重名（把已有 identity 清单传入）
    // 4. displayName 用中文
}
// Variable 同构（definitionConfig 的类型由 variableType 决定，schema 会约束）
```

生成轮调用方（step-16）负责：chatJson(schema, prompt) → 得到 JSON 文本 → build() → 实例。

### 3. IPluginContext 准备

`createDescribable` 依赖插件上下文——检查 `ValueChangePipe 序列化硬依赖线程上下文`（memory）：getInstancePropsJson 两处取上下文无 null 分支。单测必须手铺上下文（PartialSettedPluginContext + setLoginUser，参照 LLMProviderTest 的 initialize）。

## 验证

1. **编译** 同 step-05
2. **单测** `TestPluginInstanceBuilder`（手铺上下文 + `--add-opens`）：
   - **关键测试（round-trip）**：不用 LLM，手工构造一个符合 ObjectTableWidget schema 的 JSON（impl + objectSetVar + columns 数组等真实字段）→ build() → 得到 ObjectTableWidget 实例，字段值逐个断言
   - 同样验证 ObjectSetVariable（含 definitionConfig 嵌套多态：ObjectSetDefinitionConfig + objectTypeReference）
   - 畸形 JSON（缺 impl / vals 形态错）→ 明确异常不静默
3. 此步是 Phase 3 的基石：round-trip 测试钉住的 JSON 样例存入 test resources，供 step-16 复用

## 验收标准

- [ ] 管线封装完成，零手写反射装配
- [ ] Widget 与 Variable（含嵌套多态 definitionConfig）两条 round-trip 单测通过
- [ ] 单测环境上下文手铺正确（不触发线程上下文 NPE）

## 产出物

`PluginInstanceBuilder.java` + round-trip 测试 + 测试 JSON 样例（test resources）
