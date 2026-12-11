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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行中 ChatBI 查询的取消注册表：key = ontology domain。
 * <p>
 * JVM 本地静态 map（同 tis-console ChatPipelineAction.sessions 先例）：
 * 单节点部署下 cancel 端点必然命中本机 handle；多节点部署时 cancel 请求可能
 * 落在未持有执行 handle 的节点上，此限制与既有实现一致。
 * <p>
 * 并发语义：{@link #register} 用 putIfAbsent——同一 domain 已有查询在跑时返回
 * null（调用方快速失败拒绝并发第二个查询）；{@link #unregister} 用两参
 * {@link ConcurrentHashMap#remove(Object, Object)}，不会误删同一 domain 上
 * 新注册的 handle。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/11
 */
public class ChatBICancellationRegistry {

    private static final Map<String, CancellationHandle> RUNNING = new ConcurrentHashMap<>();

    private ChatBICancellationRegistry() {
    }

    /**
     * 注册一次查询执行。若该 domain 已有查询在跑（handle 未注销），返回 null。
     */
    public static CancellationHandle register(String domain) {
        CancellationHandle handle = new CancellationHandle();
        return RUNNING.putIfAbsent(domain, handle) == null ? handle : null;
    }

    /**
     * 注销执行 handle。两参 remove：只有 map 中仍保存着<b>本次</b> handle 时才删除，
     * 不会误删后续查询新注册的 handle。
     */
    public static void unregister(String domain, CancellationHandle handle) {
        RUNNING.remove(domain, handle);
    }

    /** 查找运行中查询的 handle；无运行中查询返回 null。 */
    public static CancellationHandle get(String domain) {
        return RUNNING.get(domain);
    }
}
