# step-08: Widget profile 收集

**Phase 1** | 工程: **plugins** | 前置: step-07

## 目标

从真实 descriptor 元数据收集全部 Widget 的 profile（第一轮 prompt 的"可用组件清单"原料）。**全部来自 descriptor，不做类名字符串猜测。**

## 改动点

### 1. 新建 `WidgetProfileCollector.java`（ai/ 包）

```java
public class WidgetProfileCollector {

    public List<WidgetProfile> collect() {
        DescriptorExtensionList<IWorkshopWidget, Descriptor<IWorkshopWidget>> descriptors =
                TIS.get().getDescriptorList(IWorkshopWidget.class);

        List<WidgetProfile> profiles = new ArrayList<>();
        for (Descriptor<IWorkshopWidget> desc : descriptors) {
            profiles.add(new WidgetProfile(
                    desc.getId(),               // FQCN，即 impl 键
                    desc.getDisplayName(),
                    extractCategory(desc),      // WorkShopWidgetCategory.val
                    extractDescription(desc))); // shortComment
        }
        return profiles;
    }

    /**
     * 分类从 BaseWidgetDescriptor.getExtractProps() 序列化的 extractProps.category 读取
     * （WorkShopWidgetCategory: core-display / visualization / filtering /
     *  event-navigation / groovy-script / custom）。
     * 不做 "类名 contains Table" 式猜测（重复分类体系反模式）。
     */
    private String extractCategory(Descriptor<IWorkshopWidget> desc) {
        // 经 desc.getExtractProps() 读取 category 字段；
        // 实现时对照 BaseWidgetDescriptor 真实序列化键名
    }

    private String extractDescription(Descriptor<IWorkshopWidget> desc) {
        // BaseWidgetDescriptor 已有 shortComment() 具体方法，
        // 直接类型调用（必要时窄化类型或经接口），不用反射getMethod hack
    }
}
```

### 2. 转为 prompt 清单片段（供 PromptBuilder 复用）

```java
public String toPromptSection(List<WidgetProfile> profiles) {
    // 按 category 分组（LinkedHashMap 保持稳定顺序）：
    // ### core-display
    // **对象表格**
    // - impl: `com.qlangtech...ObjectTableWidget`
    // - 说明: ...
    // 尾部追加工具指引：需要详细字段时调用 get_widget_schema(impl)
}
```

## 实现时需核对的点（动工前先查）

- `BaseWidgetDescriptor.getExtractProps()` 中 category 的真实序列化键名与取值方式
- shortComment 在 descriptor 上的确切访问路径（`DescriptorUseableShortComment` 接口 or 子类方法）
- 实际会收集到几个 descriptor（impl 目录 22 个类，部分可能无 @TISExtension 或为抽象类，以运行结果为准）

## 验证

1. **编译** 同 step-05
2. **单测** `TestWidgetProfileCollector`（`--add-opens` + Assume）：
   - collect() 非空，条目数与实际 @TISExtension 的 widget descriptor 数一致
   - ObjectTableWidget 在列，category=="core-display"，impl 为 FQCN
   - FilterListWidget category=="filtering"
   - 无 category 缺失项（每个条目 category 非空）
3. **prompt 片段抽查**（人工）：toPromptSection 输出可读、分组正确

## 验收标准

- [ ] 全部 profile 来自 descriptor 真实元数据（零类名猜测、零反射 hack）
- [ ] 分类覆盖率 100%（无 unknown 类目堆积）
- [ ] 单测通过 + prompt 片段人工抽查通过

## 产出物

`WidgetProfileCollector.java` + `TestWidgetProfileCollector.java`
