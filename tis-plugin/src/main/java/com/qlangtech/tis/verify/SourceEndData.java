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
 * 源端数据操作（同步校验 SPI，职责解耦的一半）：
 * <b>初始化数据</b>（金丝雀 DML / changeFile 变更 DML 执行）+ <b>取源端数据</b>
 * （归一化行集，供 {@link TargetEndData#compare} 比对）。
 *
 * <p>扩展判据 {@link #verifyType()} 为<b>通道</b>（怎么取数），不是端类型
 * （mysql/sqlserver 等方言差异由 DataSourceFactory 插件树吸收，见包 javadoc）。
 * jdbc 通道实现为 e2e runner 内置（verifyType 缺省分发，无需扩展查找）；
 * 非 jdbc 通道（如 kafka 源）实现 tpi 插件化。
 */
@TISExtensible
@Public
public abstract class SourceEndData implements AutoCloseable {

    /** jdbc 通道标识（verifyType 缺省值；内置实现，不走扩展查找） */
    public static final String VERIFY_TYPE_JDBC = "jdbc";

    /** 通道判据：扩展查找依据（{@code meta.verify.source.verifyType}，缺省 {@value #VERIFY_TYPE_JDBC}） */
    public abstract String verifyType();

    /**
     * 通道配置入口（插件实现专用）：值须为 JDK 基本类型 / String——
     * 携带 TIS 插件实例等对象引用的配置只能走内置实现的构造器注入。
     * 内置 jdbc 实现走类型化构造器，本方法禁用。
     */
    public abstract void init(JSONObject cfg);

    /**
     * 注入变更数据（金丝雀 marker / changeFile 变更统一入口）。
     * 载荷语义由通道实现解释：SQL 通道=可执行语句；消息通道=待生产消息体。
     * 实例级静态定位（SQL 的库名等）已在构造/init 期收敛进端点配置，不经本方法传入。
     *
     * @param changes 变更载荷清单（非空元素），通道语义自解释
     * @return 逐载荷结果计数（SQL=受影响行数；消息=确认计数），0 如实回传
     *         （调用方据此下发 sourceDml 事件账目）
     */
    public abstract int[] applyChanges(List<String> changes);

    /**
     * 取源端数据，返回归一化行集（{@code Map<列名, 规范化值>}，LinkedHashMap 保持列序）。
     *
     * @param resource 通道语义资源定位：SQL 通道=表名；消息通道=topic 名
     * @param keyCol   行对齐键：SQL 通道=排序列（无主键场景也适用，排序保证顺序确定）；
     *                 消息通道=消息键
     */
    public abstract List<Map<String, Object>> fetchRows(String resource, String keyCol);
    // SPI 演进注记：将来某通道需要逐调用作用域/多可选参数时，参照 CompareRequest
    // 引入请求对象承载，不往方法签名上追加通道参数。

    @Override
    public abstract void close();
}
