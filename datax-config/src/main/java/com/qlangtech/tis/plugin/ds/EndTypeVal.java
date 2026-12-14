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
package com.qlangtech.tis.plugin.ds;

/**
 * 本体数据类型端类型的 val 常量，与 tis-plugin 中 {@code IEndTypeGetter.EndType} 枚举
 * "data type for ontology" 段常量（{@code DataTypeString} 等）的 val 一一对应。
 * <p>
 * datax-config 处于模块依赖链最底层（tis-plugin → tis-manage-pojo → datax-config），
 * 无法直接引用 tis-plugin 的 {@code IEndTypeGetter.EndType} 枚举，故将 val 字符串收敛为此
 * 共享常量类：本模块的 {@link JDBCTypes#endType} 与 tis-plugin 侧 EndType 常量定义两侧均引用
 * 本类，杜绝字面量漂移；tis-plugin 侧经 {@code EndType.parse(val, true, false)} 解析回枚举。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @see JDBCTypes
 * // @see com.qlangtech.tis.plugin.IEndTypeGetter
 */
public final class EndTypeVal {

    private EndTypeVal() {
    }

    public static final String STRING = "type_string";
    public static final String INTEGER = "type_integer";
    public static final String TIME = "type_time";
    public static final String BOOLEAN = "type_boolean";
    public static final String BYTE = "type_byte";
    public static final String DECIMAL = "type_decimal";
    public static final String ARRAY = "type_array";
    public static final String STRUCT = "type_struct";
    public static final String BLOB = "type_blob";
    // 地理相关
    public static final String GEO = "type_geo";
    public static final String VECTOR = "type_vector";
}
