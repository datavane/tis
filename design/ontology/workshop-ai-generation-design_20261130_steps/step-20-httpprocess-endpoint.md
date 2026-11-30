# step-20: httpProcess 端点 + SSE 进度推送

**Phase 4** | 工程: **plugins** | 前置: step-18 / 19（生成+落盘全链路已在内存/文件层可用）

## 目标

暴露 HTTP 端点，接通前端。**不新建 MVC controller**（开闭原则）——走 `Descriptor.httpProcess()`，由 `PluginAction.doDescriptionProcess()` 统一路由，SSE 推送进度。

## 改动点

### 1. 新建 `WorkshopAIGenerateDesc.java`（ai/ 包）

```java
/**
 * Workshop AI 生成端点。请求形态：
 * POST /coredefine/corenodemanage.ajax
 *      ?event_submit_do_description_process=y
 *      &action=plugin_action
 *      &impl=com.qlangtech.tis.plugin.ontology.workshop.ai.WorkshopAIGenerateDesc
 *      &type=generate
 *      &ontologyDomainId=...&name=...&requirementDesc=...&llmProvider=...(可选)
 *
 * 参照: WorkshopModuleOperationDesc（CRUD 分派）、BasicInfterExecuteDesc（SSE）
 */
@TISExtension
public class WorkshopAIGenerateDesc extends Descriptor<...> {

    @Override
    public void httpProcess(IControlMsgHandler msgHandler, IPluginContext pluginContext,
                            Context context) throws Exception {
        String type = msgHandler.getString("type");
        if (!"generate".equals(type)) {
            pluginContext.addErrorMessage(context, "unsupported type: " + type);
            return;
        }

        // 1. 参数读取与校验
        //    ontologyDomainId / name / requirementDesc 非空、长度上限
        //    LLMProvider 选取: 请求参数 llmProvider → LLMProvider.load(pluginContext, id)
        //    缺省 → loadAll 后取第一个 isAvailable() 的；无可用 → 明确错误
        //
        // 2. SSE: SSEEventWriter sseWriter = msgHandler.getEventStreamWriter();
        //    （BasicInfterExecuteDesc:59 模式）
        //
        // 3. 组装 ProgressCallback → writeSSEEvent:
        //    PROGRESS {phase, percent, message}    // Phase 节点与逐实例节点
        //    ROUND {round, toolName, impl}         // tool 循环每轮
        //    DONE {GenerationResult JSON}
        //    ERROR {message}
        //    事件类型常量挂 SSERunnable.SSEEventType 或本地枚举（核对现有扩展方式）
        //
        // 4. 同步执行（同 BasicInfterExecuteDesc 的 CountDownLatch 模式，无任务队列）：
        //    generator.generate(req, callback) → 完成 writeSSEEvent(DONE, ...)
        //    异常 → ERROR 事件（不向前端泄漏堆栈，消息可读）
    }
}
```

### 2. WorkshopAIGenerator 顶层编排（generate 方法收口）

```java
public GenerationResult generate(GenerateRequest req, ProgressCallback cb) {
    // 选型（step-12）→ 生成（step-16）→ 落盘（step-18/19）
    // → GenerationResult(createdVariables/createdWidgets/createdPages/
    //    reusedObjectTypes/summary)
}
```

### 3. 事件契约（写进本文档，供前端对齐）

| 事件 | data | 时机 |
|---|---|---|
| PROGRESS | `{phase, percent, message}` | 知识准备/选型/逐实例/落盘各节点 |
| ROUND | `{round, toolName, impl}` | tool 循环每轮 |
| DONE | GenerationResult | 成功结束 |
| ERROR | `{message}` | 任何失败（含补偿结果） |

## 验证

1. **编译** 同 step-05
2. **descriptor 注册检查**：`@TISExtension` 标注（memory：忘标 = 全链静默失效）；TIS.get().getDescriptor(impl) 能路由到
3. **curl 端到端**（联调环境）：
   ```bash
   curl -N "POST .../corenodemanage.ajax?event_submit_do_description_process=y&action=plugin_action&impl=...WorkshopAIGenerateDesc&type=generate&ontologyDomainId=...&name=...&requirementDesc=..."
   # 观察 SSE 事件序列: PROGRESS...ROUND...DONE
   ```
4. **异常路径**: provider 不可用 → ERROR 事件文本可读；GraphRAG 空结果 → ERROR 含"先定义本体"提示

## 验收标准

- [ ] 端点经 plugin_action 统一路由可达（无新建 controller）
- [ ] SSE 四类事件契约兑现
- [ ] curl 端到端成功，错误路径友好
- [ ] @TISExtension 标注确认

## 产出物

`WorkshopAIGenerateDesc.java` + `GenerateRequest` + generate() 顶层编排 + SSE 事件契约文档（本步骤文档即契约）
