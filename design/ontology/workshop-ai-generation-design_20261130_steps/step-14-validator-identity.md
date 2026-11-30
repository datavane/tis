# step-14: ConfigValidator —— identity 校验

**Phase 3** | 工程: **plugins** | 前置: step-13

## 目标

实现生成实例的 identity 合法性校验：命名规范、批内唯一、与模块已有实例不重名。错误信息格式统一（供修复环回喂 LLM）。

## 改动点

### 1. 新建 `ConfigValidator.java`（ai/ 包，本步只做 identity 部分）

```java
public class ConfigValidator {

    /** 校验错误，msg 面向 LLM 可读（修复环会原样回喂） */
    public record ValidationError(String instanceId, String message) {}

    /**
     * @param newIdentities 本批生成实例的 (identity, kind) 清单
     * @param existingIdentities 模块已有实例 identity（来自 store.listAll()）
     *   —— 生成时模块可能非空
     */
    public List<ValidationError> validateIdentities(
            Map<String, String> newIdentities /* id -> kind(variable/widget) */,
            Set<String> existingIdentities) {

        List<ValidationError> errors = new ArrayList<>();
        for (var e : newIdentities.entrySet()) {
            String id = e.getKey();
            // 1. 命名规范：与 Validator.identity 规则对齐
            //    （小写字母开头，[a-z0-9_]，不含中文）——正则以
            //    Validator.identity 的实际 pattern 为准，实现时先读
            //    tis-plugin/.../annotation/Validator.java 核对
            if (!id.matches("<identity-pattern>")) {
                errors.add(new ValidationError(id,
                        "identity '" + id + "' 不符合命名规范（小写字母开头的 snake_case）"));
            }
            // 2. 批内重复
            //    （用 Map 统计，重复的报一次并列出全部重复项）
            // 3. 与已有实例重名
            if (existingIdentities.contains(id)) {
                errors.add(new ValidationError(id,
                        "identity '" + id + "' 与模块中已有实例重名，请换一个名字"));
            }
        }
        return errors;
    }
}
```

### 2. 已有实例清单来源

调用方（step-16/18）传入：
- `widgetStore.listAll()` 的 identity
- variableStore 同理
- 实现时核对两个 store 取 identity 的真实 API（listAll 已见于 WorkshopWidgetStore.java:83）

## 验证

1. **编译** 同 step-05
2. **单测** `TestValidatorIdentity`：
   - 合法 snake_case 通过
   - 驼峰 / 中文 / 数字开头 / 空串 → 各产出对应错误
   - 批内重复 → 报错且列出重复项
   - 与 existingIdentities 撞名 → 报错
   - 混合场景多条错误并存、消息可读
3. **pattern 一致性**：实现时把 `Validator.identity` 真实 pattern 找出来写进断言（不要凭记忆写正则）

## 验收标准

- [ ] 三类 identity 校验就位（规范 / 批内 / 存量）
- [ ] 错误消息面向 LLM 可读（修复环可用）
- [ ] 正则与 Validator.identity 真实规则对齐（有代码锚点）
- [ ] 单测通过

## 产出物

`ConfigValidator.java`（identity 部分）+ `ValidationError` + `TestValidatorIdentity.java`
