/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.qlangtech.tis.plugin.ontology.chatbi;

/**
 * ChatBI 服务接口：NL2SQL 主流程。
 * <p>
 * 设计参见 {@code design/chat-bi/04-nl-to-sql.md}。
 * <p>
 * 每个 ontology 域对应一个独立实例，由 { com.qlangtech.tis.plugin.ontology.EnableChatBI} 持有。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/6/2
 * //@see DefaultChatBIService default implementation
 */
public interface ChatBIService {


    default ChatBIResult ask(String domain, String nlq, java.util.function.Consumer<TraceStep> stepCallback) {
        return this.ask(domain, nlq, false, stepCallback);
    }

    /**
     * 给定自然语言问句，生成并执行 SQL，同时通过回调实时推送每个 TraceStep。
     * <p>
     * tokenCallback 为 null 时忽略 token 用量推送（保持向后兼容，如 MCP 的 ChatBITool 通道）。
     *
     * @param domain            本体域名
     * @param nlq               自然语言问句
     * @param forceQueryExecute 强制执行查询需要生成结果集
     * @param stepCallback      每产生一个 TraceStep 时立即调用（用于 SSE 推送）
     * @param tokenCallback     每次 LLM 调用成功后立即调用，参数为<b>累计</b> token 消耗量
     *                          （prompt + completion；用于 SSE 实时推送，参考 AI_AGNET_TOKEN 事件契约）
     * @return ChatBI 结果（含 SQL、执行结果、trace、错误）
     */
    ChatBIResult ask(String domain, String nlq, boolean forceQueryExecute,
                     java.util.function.Consumer<TraceStep> stepCallback, java.util.function.LongConsumer tokenCallback);

    /**
     * 兼容旧签名：4 参重载委托到 5 参（tokenCallback = null）。
     */
    default ChatBIResult ask(String domain, String nlq, boolean forceQueryExecute,
                             java.util.function.Consumer<TraceStep> stepCallback) {
        return this.ask(domain, nlq, forceQueryExecute, stepCallback, null);
    }
}
