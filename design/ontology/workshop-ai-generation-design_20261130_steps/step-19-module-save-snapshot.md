# step-19: module-save 快照组装（pages）

**Phase 4** | 工程: **plugins** | 前置: step-18

## 目标

生成页面（WorkshopPage + sections 引用 widget identity）并经 `module-save` 整对象快照保存。pages 不走独立 store——是 WorkshopModule 聚合根的子实体，只能走快照路径。

## 改动点

### 1. 页面结构生成（生成轮的一部分）

```java
// 生成轮最后一步：让 LLM 产出页面结构（或后端直接按 widget 分类拼装默认页）
// v1 建议：后端确定性拼装（不用 LLM）——
//   单页 "主页面"：sections 按 widget category 排布
//   （filtering 在前、visualization 次之、core-display 在后）
// 简单、可控、零失败面；LLM 排版留后续增强
public WorkshopPage buildDefaultPage(List<WorkshopWidget> widgets,
                                     List<WidgetProfile> profiles) { ... }
```

### 2. 快照组装与保存

```java
// ComponentFactory.persist 追加：
// 3. 读取 WorkshopModule 当前快照（module-save 是整对象覆盖写 + 差集删除，
//    不能只发新增 pages——必须带全量，否则已有 pages 会被差集删除！）
//    → 加载既有 module（pages/overlays/headerWidgets 等）
//    → 追加/替换本批 page
//    → 以客户端快照同构的 JSON 经 module-save 路径保存
//    → invalidateCache
```

**动工前必查**（WorkshopModule.java）：
- `module-save` 处理入口（:892 case）与快照 JSON 结构（parsePages :2148 附近）
- 快照数组的语义：「数组即全量」——追加 page 必须携带既有 pages 全量
- 若模块尚不存在（AI 生成即模块创建）：确认创建 module 本体的 API 与 module-save 的先后关系
- headerWidgets 哨兵键等特殊键是否需要默认值

### 3. 危险点（memory 钉过）

- 覆盖写 + 差集删除：快照里缺了已有 page → 该 page 被删。**快照必须全量**
- `initializeLayout` 只能首次调（memory）：新模块首次快照时的调用语义要核对

## 验证

1. **编译** 同 step-05
2. **单测** `TestModuleSaveSnapshot`（临时目录）：
   - 空模块 → 快照含 1 个新 page，保存后 module 加载回 page 结构一致
   - **非空模块回归（关键）**：已有 page "A" → 追加新 page 后快照含 A + 新 page，A 未被差集删除
   - page.sections 引用的 widget identity 与已落盘 widget 一致
3. **界面验证**（联调环境）：TIS 界面打开 module，page 与 widget 正常渲染

## 验收标准

- [ ] page 生成采用后端确定性拼装（v1 不用 LLM 排版）
- [ ] 快照全量语义正确（非空模块已有 pages 不丢）
- [ ] round-trip 单测 + 界面渲染验证通过
- [ ] invalidateCache 在快照保存后调用

## 产出物

`buildDefaultPage` + 快照组装保存逻辑（并入 ComponentFactory）+ `TestModuleSaveSnapshot.java`
