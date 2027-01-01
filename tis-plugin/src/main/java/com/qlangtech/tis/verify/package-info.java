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
/**
 * 端到端同步校验 SPI（e2e runner 与各端类型插件共享的比对内核）。
 *
 * <p>职责解耦：{@link SourceEndData} 负责「初始化数据 + 取源端数据」，
 * {@link TargetEndData} 负责「以源端数据为入参、内部取目标端数据、比对生成
 * {@link CompareResult}」。原先两套 Comparator（JDBC 比对 / kafka topic 重放比对）
 * 各自混杂源端取数、目标端取数、比对三块职责，且源端 JDBC 取数逻辑双份重复——
 * 本包把它们拆成两个正交的扩展点。
 *
 * <p><b>三个正交的多态维度</b>（设计判据，勿混淆）：
 * <ol>
 *   <li><b>通道</b>（{@code verifyType()} 判据，如 jdbc / kafka / elastic）：
 *       决定「怎么取数」——SQL 查询、topic 重放、REST 拉取。SourceEndData /
 *       TargetEndData 的扩展实现按此分叉，扩展查找判据即 case.json 的
 *       {@code meta.verify.source.verifyType}（源端，缺省 jdbc）/
 *       {@code incrVerify.verifyType}（目标端，缺省 jdbc）；</li>
 *   <li><b>端类型方言</b>（mysql / sqlserver / dameng ...）：已由
 *       {@code com.qlangtech.tis.plugin.ds.DataSourceFactory} 插件树承担
 *       （方言 jdbcUrl 构建、驱动注册封装在各工厂插件内），verify 通道层
 *       <b>禁止</b>按 endType 再分叉——新增端类型 = 注册 ds 工厂插件，不改 verify 层；</li>
 *   <li><b>实例配置</b>（step3/step5 的 dbName 引用 + meta.verify 端点声明）：
 *       由调用方（e2e runner orchestrator）组装成 init 配置传入。</li>
 * </ol>
 *
 * <p><b>内置实现与插件实现的边界</b>：jdbc 通道两端实现为 e2e runner 内置
 * （mysql-connector 在 runner classpath，常规 case 无需启动 TIS 运行时，直接
 * 构造器注入 {@code JdbcEndpoint}，不走 {@link #init}）；其他通道实现以 tpi 插件
 * 形式部署（如 kafka 通道实现在 tis-datax-kafka-plugin），经
 * {@code TIS.get().getExtensionList(...)} 按 {@code verifyType()} 判据查找，
 * 配置经 {@link #init}(JSONObject) 跨类加载器传入（值必须为 JDK 基本类型/String，
 * 携带 TIS 插件实例等对象引用的配置只能走内置实现的构造器注入）。
 *
 * <p><b>SPI 稳定性契约</b>：本包签名变更后必须同步重建部署全部 verify 插件 tpi
 * （防跨类加载器 AbstractMethodError）。SPI 类由 runner classpath 的 tis-plugin jar
 * 提供（parent-first），tpi 内实现类经插件类加载器加载，同 JVM 内无序列化问题。
 */
package com.qlangtech.tis.verify;
