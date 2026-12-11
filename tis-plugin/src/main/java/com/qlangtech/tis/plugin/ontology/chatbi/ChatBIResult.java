/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */
package com.qlangtech.tis.plugin.ontology.chatbi;

import java.util.List;

/**
 * ChatBI 查询结果。
 * <p>
 * 07a 升级式 Auto 模式扩展：新增 {@link #mode} / {@link #escalated} / {@link #turns} /
 * {@link #failureKind} 四字段（协议字段，非用户配置）。既有 6 参构造器与三个静态工厂
 * 签名不变（旧调用点零改动），缺省按 pipeline / 未升级 / 无失败分类处理。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/6/2
 */
public class ChatBIResult {

    /** 执行模式标识（pipeline / react / auto），旧载荷缺省 pipeline */
    public static final String MODE_PIPELINE = "pipeline";
    public static final String MODE_REACT = "react";
    public static final String MODE_AUTO = "auto";

    private final String sql;
    private final QueryResult data;
    private final List<TraceStep> trace;
    private final String error;
    private final Exception exception;
    private final String reqId;

    /** 执行模式（07a §3.9） */
    private final String mode;
    /** auto 模式下 pipeline 失败后是否升级到了 agent */
    private final boolean escalated;
    /** agent 轮次（pipeline 模式 = 重试消耗数，react/auto = agent_turn 数） */
    private final int turns;
    /** 失败分类（07a §3.6.1 升级矩阵的数据化，非用户可见协议字段） */
    private final FailureKind failureKind;

    /**
     * 兼容构造器（既有调用点签名不变）：缺省 mode=pipeline / escalated=false /
     * turns=0 / failureKind=NONE
     */
    public ChatBIResult(String sql, QueryResult data, List<TraceStep> trace, String error, Exception exception, String reqId) {
        this(sql, data, trace, error, exception, reqId, MODE_PIPELINE, false, 0, FailureKind.NONE);
    }

    /**
     * 全参构造器（07a §3.9）：执行器层使用。
     */
    public ChatBIResult(String sql, QueryResult data, List<TraceStep> trace, String error, Exception exception,
                        String reqId, String mode, boolean escalated, int turns, FailureKind failureKind) {
        this.sql = sql;
        this.data = data;
        this.trace = trace;
        this.error = error;
        this.exception = exception;
        this.reqId = reqId;
        this.mode = mode;
        this.escalated = escalated;
        this.turns = turns;
        this.failureKind = failureKind;
    }

    public String sql() {
        return sql;
    }

    public QueryResult data() {
        return data;
    }

    public List<TraceStep> trace() {
        return trace;
    }

    public String error() {
        return error;
    }

    public Exception exception() {
        return exception;
    }

    /**
     * 请求 ID，格式为 yyyyMMddHHmmss-{uuid32}，与磁盘 trace 文件名对应。
     */
    public String reqId() {
        return reqId;
    }

    /** 执行模式（pipeline / react / auto） */
    public String mode() {
        return mode;
    }

    /** auto 模式下是否发生过 pipeline→agent 升级 */
    public boolean escalated() {
        return escalated;
    }

    /** agent 轮次（pipeline 模式下为 0，语义以 mode 为准） */
    public int turns() {
        return turns;
    }

    /** 失败分类（升级矩阵判定用） */
    public FailureKind getFailureKind() {
        return failureKind;
    }

    // ===================================================================
    //  静态工厂：旧签名原样保留（兼容链：ChatBIService default 重载 / OntologyAction / ITTest）
    // ===================================================================

    public static ChatBIResult success(String sql, QueryResult data, List<TraceStep> trace, String reqId) {
        return new ChatBIResult(sql, data, trace, null, null, reqId);
    }

    /**
     * 07a 全参 success：执行器层使用。
     */
    public static ChatBIResult success(String sql, QueryResult data, List<TraceStep> trace, String reqId,
                                       String mode, boolean escalated, int turns) {
        return new ChatBIResult(sql, data, trace, null, null, reqId, mode, escalated, turns, FailureKind.NONE);
    }

    public static ChatBIResult fail(String error, List<TraceStep> trace, String reqId) {
        return new ChatBIResult(null, null, trace, error, null, reqId);
    }

    public static ChatBIResult fail(String error, List<TraceStep> trace, String reqId, Exception exception) {
        return new ChatBIResult(null, null, trace, error, exception, reqId);
    }

    /**
     * 07a 全参 fail：failureKind 由执行器在每个 fail 出口设置（升级矩阵数据化，07a §3.6.1）。
     */
    public static ChatBIResult fail(String error, List<TraceStep> trace, String reqId, Exception exception,
                                    String mode, boolean escalated, int turns, FailureKind failureKind) {
        return new ChatBIResult(null, null, trace, error, exception, reqId, mode, escalated, turns, failureKind);
    }

    public boolean isSuccess() {
        return error == null;
    }

    /**
     * 失败分类枚举（07a §3.6.1）：pipeline 执行器在每个 fail 出口设置，升级判定退化为
     * 枚举白名单判断（∈ {VALIDATION_EXHAUSTED, EXTRACT_EXHAUSTED}）——
     * 替换现状 {@code reason().contains("keyword")} 的脆弱字符串匹配。
     */
    public enum FailureKind {
        /** keyword 白名单失败（安全边界：不重试不升级，错误不进 agent observation） */
        KEYWORD_VIOLATION,
        /** LLM API 调用失败（基础设施错误，升级无意义） */
        LLM_API,
        /** 检索结果为空（无 grounding） */
        RETRIEVE_EMPTY,
        /** AST/EXPLAIN 校验失败且重试预算耗尽（可升级） */
        VALIDATION_EXHAUSTED,
        /** SQL 提取失败且重试预算耗尽（可升级） */
        EXTRACT_EXHAUSTED,
        /** 兜底内部错误 */
        INTERNAL_ERROR,
        /** 用户主动终止（不重试不升级） */
        CANCELLED,
        /** 成功或旧构造器缺省 */
        NONE
    }
}
