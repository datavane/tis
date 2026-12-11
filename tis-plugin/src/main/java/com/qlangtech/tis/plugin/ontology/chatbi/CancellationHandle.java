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

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

/**
 * 一次 ChatBI 查询的可变请求态：优雅取消标志 + token 消耗累计器（复用同一对象）。
 * <p>
 * 取消为<b>优雅语义</b>：{@link #cancel()} 只设置标志，不打断进行中的 LLM HTTP 调用；
 * 执行器在循环边界（pipeline 重试轮次 / agent 轮次 / 升级判定前）检查
 * {@link #isCancelled()}，于下一边界停止并产出
 * {@link ChatBIResult.FailureKind#CANCELLED} 结果。
 * <p>
 * 生命周期由 {@link ChatBICancellationRegistry} 管理：{@code ask} 进入时注册，
 * finally 中注销。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/11
 */
public class CancellationHandle {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    /** 累计 token 消耗（prompt + completion，成功响应才累计） */
    private final AtomicLong totalTokens = new AtomicLong(0);

    /**
     * 累计值监听器（SSE 实时推送用），由 ask() 设置，可为 null（如 MCP 通道不关心 token 推送）。
     * volatile：写入发生在执行线程开始循环之前，读取在执行线程内。
     */
    private volatile LongConsumer tokenListener;

    public void cancel() {
        this.cancelled.set(true);
    }

    public boolean isCancelled() {
        return this.cancelled.get();
    }

    /**
     * 累加 token 消耗并触发监听器（回调参数为累计值，与前端 AI_AGNET_TOKEN
     * 事件 data.count 契约一致）。
     */
    public void addTokens(long delta) {
        long total = totalTokens.addAndGet(delta);
        LongConsumer l = tokenListener;
        if (l != null) {
            l.accept(total);
        }
    }

    public long totalTokens() {
        return totalTokens.get();
    }

    public void setTokenListener(LongConsumer tokenListener) {
        this.tokenListener = tokenListener;
    }
}
