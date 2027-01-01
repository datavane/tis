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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.qlangtech.tis.verify;

import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.annotation.Public;
import com.qlangtech.tis.extension.TISExtensible;

import java.util.List;
import java.util.Map;

/**
 * 目标端数据通道（同步校验 SPI，职责解耦的另一半）：
 * 以 {@link SourceEndData#fetchRows} 取到的源端数据为<b>入参</b>，内部自行取目标端
 * 数据（SQL 查询 / topic 重放 / ...），比对生成 {@link CompareResult}。
 *
 * <p>扩展判据 {@link #verifyType()} 为<b>通道</b>：目标端是 SQL 库（jdbc 通道，内置实现，
 * mysql/sqlserver 等方言由 DataSourceFactory 插件树吸收）还是 kafka topic / elastic 等
 * 消息型、REST 型端点——后者以 tpi 插件形式部署（先例：
 * tis-datax-kafka-plugin 的 kafka 通道实现，参考 EmbeddedDataXJobSubmit 的
 * {@code @TISExtension} 扩展注册），runner 经
 * {@code TIS.get().getExtensionList(TargetEndData.class)} 按
 * {@code incrVerify.verifyType} 判据查找，executor classpath 不引入任何端客户端依赖。
 *
 * <p><b>时序契约</b>：增量起点类状态（如 kafka 位点快照）在 {@link #init} 时打点，
 * 调用方保证 init 发生在「增量管道创建成功、源端 DML 提交之前」——位点之前的变更
 * 永久跳过，打点滞后会漏事件。
 */
@TISExtensible
@Public
public abstract class TargetEndData implements AutoCloseable {

    /**
     * 通道判据：扩展查找依据（case.json {@code incrVerify.verifyType}，缺省 jdbc）。
     */
    public abstract String verifyType();

    /**
     * 通道配置入口（插件实现专用，值须为 JDK 基本类型 / String）：
     * 配置键是 orchestrator 与插件实现间的 wire 契约（跨工程无法共享常量，
     * 两侧各自以同名字符串常量声明，键名变更即破坏性变更）。
     * kafka 通道契约：{@code bootstrapServers} / {@code topic} / {@code pkCol}。
     *
     * <p>内置 jdbc 实现走类型化构造器注入 {@code JdbcEndpoint}（携带 TIS ds 插件
     * 实例引用，无法 JSON 化），不使用本方法。
     */
    public abstract void init(JSONObject cfg);

    /**
     * 金丝雀就绪门观测原语：目标端上以 probeKey 定位的行中 probeCol 的当前值。
     * 行不存在返回 null（调用方做 marker 集合命中判定）。
     *
     * @param probeResource 目标端取数定位：SQL 通道=目标表名；消息型通道忽略
     *                      （重放终态为整个 topic 的行集）
     * @param probeCol      观测列（金丝雀 marker 所在列）
     * @param probeKey      行定位键值（主键列 = init/请求声明的 keyCol）
     */
    public abstract String probeValue(String probeResource, String probeCol, String probeKey);

    /**
     * 比对：以源端行集（已由 SourceEndData 归一化，行对齐键为 req 的 keyCol）为入参，
     * 自取目标端数据逐行比对生成结果。幂等可重入（轮询调用不重复消费/不重复取已读数据）。
     */
    public abstract CompareResult compare(List<Map<String, Object>> sourceRows, CompareRequest req);

    @Override
    public abstract void close();
}
