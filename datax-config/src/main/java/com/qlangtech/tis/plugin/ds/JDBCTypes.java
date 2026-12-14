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

import java.sql.Types;

/**
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2023/9/1
 */
public enum JDBCTypes {
    CHAR(Types.CHAR, "CHAR", EndTypeVal.STRING) //
    , LONGNVARCHAR(Types.LONGNVARCHAR, "LONGNVARCHAR", EndTypeVal.STRING) //
    , NVARCHAR(Types.NVARCHAR, "NVARCHAR", EndTypeVal.STRING) //
    , REAL(Types.REAL, "REAL", EndTypeVal.DECIMAL) //
    , CLOB(Types.CLOB, "CLOB", EndTypeVal.STRING) //
    , NUMERIC(Types.NUMERIC, "NUMERIC", EndTypeVal.DECIMAL) //
    , VARCHAR(Types.VARCHAR, "VARCHAR", EndTypeVal.STRING) //
    , INTEGER(Types.INTEGER, "INTEGER", EndTypeVal.INTEGER) //
    , TINYINT(Types.TINYINT, "TINYINT", EndTypeVal.BYTE) //
    // 无本体数据类型语义，endType 置 null（消费侧 EndType.parse(val, true, false) 对 null 安全返回 null）
    , OTHER(Types.OTHER, "OTHER", null) //
    , SMALLINT(Types.SMALLINT, "SMALLINT", EndTypeVal.INTEGER) //
    , BIGINT(Types.BIGINT, "BIGINT", EndTypeVal.INTEGER) //
    , FLOAT(Types.FLOAT, "FLOAT", EndTypeVal.DECIMAL) //
    , DOUBLE(Types.DOUBLE, "DOUBLE", EndTypeVal.DECIMAL) //
    , DECIMAL(Types.DECIMAL, "DECIMAL", EndTypeVal.DECIMAL) //
    , DATE(Types.DATE, "DATE", EndTypeVal.TIME) //
    , TIME(Types.TIME, "TIME", EndTypeVal.TIME) //
    , TIMESTAMP(Types.TIMESTAMP, "TIMESTAMP", EndTypeVal.TIME) //
    , BIT(Types.BIT, "BIT", EndTypeVal.BOOLEAN) //
    , LONGVARCHAR(Types.LONGVARCHAR, "LONGVARCHAR", EndTypeVal.STRING) //
    , BOOLEAN(Types.BOOLEAN, "BOOLEAN", EndTypeVal.BOOLEAN) //
    , BLOB(Types.BLOB, "BLOB", EndTypeVal.BLOB)//
    , BINARY(Types.BINARY, "BINARY", EndTypeVal.BLOB)//
    , LONGVARBINARY(Types.LONGVARBINARY, "LONGVARBINARY", EndTypeVal.BLOB)//
    , VARBINARY(Types.VARBINARY, "VARBINARY", EndTypeVal.BLOB);


    final int type;
    final String literia;
    /**
     * 对应本体数据类型端类型的 val 常量（见 {@link EndTypeVal}），
     * tis-plugin 侧经 {@code IEndTypeGetter.EndType.parse(endType, true, false)} 解析回枚举
     */
    public final String endType;

    public static JDBCTypes parse(int type) {
        return parse(type, true);
    }


    public static JDBCTypes parse(int type, boolean validateMatch) {
        for (JDBCTypes t : JDBCTypes.values()) {
            if (t.type == type) {
                return t;
            }
        }
        if (validateMatch) {
            throw new IllegalArgumentException("illegal type value:" + type);
        } else {
            return null;
        }

    }

    private JDBCTypes(int type, String literia, String endType) {
        this.type = type;
        this.literia = literia;
        this.endType = endType;
    }

    public int getType() {
        return type;
    }

    public String getLiteria() {
        return literia;
    }

    @Override
    public String toString() {
        return "type=" + type + ", literia='" + literia + '\'';
    }
}
