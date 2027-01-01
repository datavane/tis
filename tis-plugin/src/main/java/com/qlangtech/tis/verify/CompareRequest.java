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

import java.util.List;

/**
 * 单次比对请求参数（{@link TargetEndData#compare} 第二入参）。
 *
 * <p>按请求携带而非 init 固化：目标端定位（{@code targetTable}）逐请求可变
 * （批量断言通路逐表比对，同一目标端点复用同一实现实例）；SQL 通道用它定位取数表，
 * 消息型通道（topic 已在 init 时绑定）忽略。
 */
public class CompareRequest {

    /** 目标端取数上限缺省值（防大表全量拉取，e2e 样例数据远小于此） */
    public static final int DFT_MAX_ROWS = 10000;

    /** 行对齐键（源端 orderBy 列 / 主键列） */
    private final String keyCol;
    /** 目标端取数定位（表名；消息型通道可忽略） */
    private String targetTable;
    /** 目标端按 keyCol 值去重（writer 追加模式下历史构建累积重复行，取每 key 首次出现） */
    private boolean dedupTargetRows = false;
    /** 虚拟列断言（transformer 产出列校验，可为 null） */
    private List<VirtualAssert> virtualAsserts;
    /** 目标端取数行数上限 */
    private int maxRows = DFT_MAX_ROWS;

    private CompareRequest(String keyCol) {
        if (keyCol == null || keyCol.isEmpty()) {
            throw new IllegalArgumentException("param keyCol can not be empty");
        }
        this.keyCol = keyCol;
    }

    public static CompareRequest of(String keyCol) {
        return new CompareRequest(keyCol);
    }

    public CompareRequest targetTable(String targetTable) {
        this.targetTable = targetTable;
        return this;
    }

    public CompareRequest dedupTargetRows(boolean dedup) {
        this.dedupTargetRows = dedup;
        return this;
    }

    public CompareRequest virtualAsserts(List<VirtualAssert> virtualAsserts) {
        this.virtualAsserts = virtualAsserts;
        return this;
    }

    public CompareRequest maxRows(int maxRows) {
        this.maxRows = maxRows;
        return this;
    }

    public String getKeyCol() {
        return keyCol;
    }

    public String getTargetTable() {
        return targetTable;
    }

    public boolean isDedupTargetRows() {
        return dedupTargetRows;
    }

    public List<VirtualAssert> getVirtualAsserts() {
        return virtualAsserts;
    }

    public int getMaxRows() {
        return maxRows;
    }
}
