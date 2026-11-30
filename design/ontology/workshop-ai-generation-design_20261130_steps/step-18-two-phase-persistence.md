# step-18: 两阶段落盘（stores 写入 + 缓存失效）

**Phase 4** | 工程: **plugins** | 前置: step-16

## 目标

实现 Phase B 落盘第一阶段：内存校验通过的 GenerationBatch 写入 variableStore / widgetStore，含缓存失效与中途失败补偿。pages 快照在 step-19。

## 改动点

### 1. 新建 `ComponentFactory.java`（ai/ 包，落盘职责）

```java
public class ComponentFactory {

    /**
     * 两阶段提交的 Phase B（前提：GenerationBatch 已通过全部校验）。
     * 文件落盘无事务回滚——先全部构建校验、再统一写，任何写失败走补偿。
     */
    public List<String> persist(GenerationBatch batch,
                                String ontologyDomainId, String moduleName,
                                ProgressCallback cb) {
        List<String> written = new ArrayList<>();
        try {
            // 1. 变量: WorkshopVariableStore.create(ontologyDomainId, moduleName)
            //    逐实例保存 → written 记录
            // 2. widget: WorkshopWidgetStore.create(ontologyDomainId, moduleName)
            //    （文件落 widgets/ 目录，XStream）→ written 记录
            // 3. module-save 快照（step-19 实现，本步留接口）
            return written;
        } catch (Exception e) {
            rollback(written, ontologyDomainId, moduleName);  // 尽力补偿
            throw new GenerationException("落盘失败，已回滚 " + written.size() + " 项", e);
        }
    }

    /** 补偿：删除本次新增文件。幂等——重跑生成流程可整体重来 */
    private void rollback(List<String> written, ...) {
        // 按 store 的删除 API 逐项删除；实现时核对 store 的删除方法签名
    }

    /** 缓存失效——必须在落盘完成后调用，否则读到旧数据（memory 钉过） */
    public void invalidateCache(...) {
        // WorkshopModule 的缓存失效入口：invalidateWorkshopData
        // 实现时核对该方法的真实类与方法签名
    }
}
```

### 2. 动工前核对清单

- `WorkshopWidgetStore.create(ontologyDomainId, moduleName)` 签名（WorkshopWidgetStore.java:47 已见）与保存单实例的 API
- `WorkshopVariableStore` 同构 API（若类名不同以实际为准）
- store 保存时的 XStream 落盘细节（impl FQCN 落 `<impl>` 键等）——round-trip：保存后 load 回来字段一致
- `invalidateWorkshopData` 的真实位置（WorkshopModule 或 service）与调用方式
- UploadPluginMeta / IPluginContext 在 store 保存路径上的要求（memory：ValueChangePipe 线程上下文硬依赖）

### 3. 顺序约束

变量先写 → widget 后写（widget 绑定变量 identity）；module-save 快照最后（引用 widget identity）。

## 验证

1. **编译** 同 step-05
2. **单测** `TestComponentFactoryPersist`（临时目录作 store root，手铺上下文）：
   - persist 后 widgetStore.listAll() / variableStore 加载回实例，identity 与字段一致（**round-trip 断言**）
   - 落盘后 invalidateCache 被调用（可打桩验证）
   - 模拟第 2 项写入失败（如 widget 落盘抛异常）→ 已写变量被补偿删除 → 目录回到生成前状态
3. **目录检查**（人工）：widgets/ 目录文件命名、XML 内容含 impl FQCN

## 验收标准

- [ ] 落盘 round-trip 通过（写后读回一致）
- [ ] 中途失败补偿可用（目录状态可恢复）
- [ ] invalidateCache 在落盘后调用
- [ ] 写入顺序：变量 → widget

## 产出物

`ComponentFactory.java` + `TestComponentFactoryPersist.java`
