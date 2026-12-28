# Action 规则对接两种 Linker 的配置要点（ObjectTypeForeignKeys / BackingObjectType）

> 2026-12-27 整理。来源：Palantir 官方文档（联网核实）+ 本地镜像
> `/opt/misc/palantir-study/foundry/ontology/action-types/detail/00-overview/`。
> 对应 TIS 侧 `RelationshipType` 枚举
> （`tis-plugin/.../ontology/impl/linker/RelationshipType.java`）。
>
> 注意：`object-link-types` 板块（链接类型/背衬方式）官方文档**未镜像到本地**，
> 且公开文档对 "backing object type" 背衬几乎没有专页；本文 BackingObjectType 一节
> 的运行期语义是按官方模型 + allow-editing/writeback 文档拼合推断的，已标注。

## 0. 三种 RelationshipType 与 Action 规则的对应总览

| RelationshipType | 基数 | 链接存储 | Action 规则 | 运行期落地 |
|---|---|---|---|---|
| `ObjectTypeForeignKeys` | one-to-one / one-to-many | 多端对象的外键属性 | **无链接规则**，用 `Modify object` 改外键属性 | UPDATE 多端对象的外键列 |
| `JoinTableDataset` | many-to-many | 独立 join 表（两端 PK 列） | `Create link` / `Delete link` | INSERT / DELETE join 表一行 |
| `BackingObjectType` | many-to-many（带属性） | middle 背衬对象类型 | `Create link` / `Delete link` | INSERT / DELETE middle 对象类型的一个对象 |

核心原则（官方文档反复强调）：**规则选择只看基数，不看背衬方式**。
many-to-many 一律走链接规则；one-to-one / one-to-many 一律走对象规则改外键。

## 1. 通用契约（两种 Linker 共用）

1. **一张表单多规则**：Action Type 对外形态 = 一个提交入口 + 一张扁平参数表单，
   规则只决定提交后往 Ontology 写什么（rules.md "Invalid combinations"）。
2. **链接规则两端只能取 object reference 参数**
   （rules.md:28 "Rules on links can only take object reference parameters"）。
3. **属性取值四选项**（rules.md:30-33）：
   - `From parameter`：同名参数自动创建并映射（默认行为）；
   - `Object parameter property`：对象引用参数的某个属性（两端 PK 挂接的关键手段）；
   - `Static value`：搭建期写死，终端用户不可改；
   - `Current User/Time`：上下文值，同 Static value 不可交互。
4. **规则顺序 = 编辑合并顺序**，同对象的多次编辑合并为一次；
   禁止组合：先 Delete 再 Create/Modify、先 Modify 再 Create、同对象 Create 两次。
   Create object + Add link 允许在同一 Action 里"先建对象再建链"
   （rules.md:35-41 "Creating an object & many-to-many link"）。
5. **可编辑前提**：object type **和 link type** 都要在 Datasources 页生成
   **writeback dataset** 并启用编辑（官方 allow-editing 页）；
   "edits are written to the writeback dataset and not the dataset backing an
   object type or link type"。

## 2. ObjectTypeForeignKeys（FK 链接，one-to-one / one-to-many）

### 2.1 配置要点

- **没有专属链接规则**。官方总则第一句（rules.md:11）：
  "To create or delete one-to-many or one-to-one links, object rules need to be
  used and the foreign key property on the object needs to be modified."
- **建链** = `Modify object` 规则（选多端 object type，如 `Flight`），
  把外键属性（如 `assigned aircraft ID`）映射为
  **`Object parameter property`** → 另一端 object reference 参数（`Aircraft`）的主键。
- **删链** = 同一条 Modify object 规则里把外键**清空**（官方原话 "set or clear"，
  explore-action-types.md:67）。
- FK 链接在 Ontology 里是从外键**推导**出来的视图，没有独立的可写链接存储——
  所以"操作链接"在数据面永远等价于"操作外键属性"。

### 2.2 Workshop 终端用户形态

- Action 表单 = 当前对象 + 一个对象选择器（object reference 参数选另一端对象），
  提交后平台改外键。
- **额外通道：inline edits 可用**。inline-edits.md:56 只禁了 join table 链接
  （"adding or deleting join table links is not supported by inline edits"）；
  FK 链接本质是属性编辑，可直接在对象表格/列表 widget 里内联改外键单元格换绑/解绑。

## 3. BackingObjectType（middle 背衬对象类型，many-to-many 带属性）

### 3.1 配置要点

- 用 **`Create link` / `Delete link`** 规则（rules.md:17-18），配置面与
  JoinTableDataset 背衬完全一致：
  1. 选 link type；
  2. 绑两端 object reference 参数（对象需已存在，或同一 Action 里先行 Create）；
  3. 逐个映射链接属性（middle 类型的属性）到四选项之一。
- **运行期落地（推断，官方无专页）**：Create link = 向 middle 背衬对象类型的
  数据源插入一个对象（两端 PK 是它的两个属性、额外属性即链接属性）；
  Delete link = 删除该对象。
- **前提**：该 link type 必须已生成 writeback dataset 并开编辑，否则提交失败。
- **inline edits 不可用**（join 类链接被 inline-edits.md:56 明确排除），
  只能走 action 表单/按钮。
- 一对一/一对多需求**不要**用这种背衬再套链接规则，直接改外键（见 §2）。

### 3.2 Workshop 终端用户形态

表单 = 两个对象选择器 + 链接属性字段；提交后平台把 "create link" 编辑
翻译成 middle 对象的 create。搭建者与终端用户均不感知 middle 类型的存在
（不会也不应该让用户直接对 middle 类型配 Create object 规则）。

## 4. TIS 实现对照

| 契约 | TIS 落点 |
|---|---|
| 一个 Action 只对应一条链接边 | `linkInfo` / `resolveDrivingRule` 单槽（与 Palantir "外键靠 Modify object" 建模一致） |
| `ObjectTypeForeignKeys` 的 create/delete link 语义 | 翻译为 UPDATE 多端对象外键列，不引入链接规则通道 |
| `BackingObjectType` 的 create/delete link 语义 | 翻译为 INSERT/DELETE middle object type 的对象；`EndType.Ontology`（写回走对象写回）与其自洽 |
| 规则配置形态 | 两种背衬对搭建者暴露同一配置面（按基数分发规则），不按背衬方式分叉 UI |

已知边界：`executePreviewForm` 无事务/回滚（顺序执行、失败即停），跨规则原子性
属配置责任（rules.md 中文设计笔记 Q2/Q4 已记录）。

## 5. 参考

本地镜像（action-types 板块，自检零缺口）：

- `foundry/ontology/action-types/detail/00-overview/rules.md`（:11、:17-18、:28-41、:43-52）
- `foundry/ontology/action-types/detail/00-overview/explore-action-types.md`（:61-69 "Manage links between objects"）
- `foundry/ontology/action-types/detail/00-overview/inline-edits.md`（:56）

官方文档（未镜像板块，联网核实）：

- <https://www.palantir.com/docs/foundry/object-link-types/link-types-overview/>
- <https://www.palantir.com/docs/foundry/object-link-types/create-link-type/>
- <https://www.palantir.com/docs/foundry/object-link-types/allow-editing/>
