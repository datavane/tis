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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 比对结果（源端 vs 目标端）：各通道 {@link TargetEndData#compare} 的统一产物。
 *
 * <p>字段与 toJson 结构自原 JdbcComparator.CompareResult 原样迁出——
 * events.jsonl 的 assertJdbc 事件与报表 UI 消费该结构，勿改字段名。
 */
public class CompareResult {

    public boolean passed;
    public int sourceRows;
    public int targetRows;
    public int diffRows;
    /** 差异样例：key=对齐键值，value={col, source, target} */
    public List<Map<String, String>> diffSamples = new ArrayList<>();
    /** 虚拟列断言结果（transformer 产出列 → 是否通过） */
    public Map<String, Boolean> virtualAsserts = new LinkedHashMap<>();
    public String error;

    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("passed", passed);
        m.put("sourceRows", sourceRows);
        m.put("targetRows", targetRows);
        m.put("diffRows", diffRows);
        m.put("diffSamples", diffSamples);
        if (!virtualAsserts.isEmpty()) {
            m.put("virtualAsserts", virtualAsserts);
        }
        if (error != null) {
            m.put("error", error);
        }
        return m;
    }
}
