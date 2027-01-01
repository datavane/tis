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

/**
 * 虚拟列断言（transformer 转换结果校验）。
 *
 * <p>自原 JdbcComparator.VirtualAssert 原样迁出；补 sourceCol/expectVal 公有读取器
 * （比对实现与 SPI 不在同包）。仅 SQL 通道消费，消息型通道忽略。
 */
public final class VirtualAssert {

    /** 目标端列（transformer 产出） */
    private final String targetCol;
    /** 断言形态一：等于源端某列值（如 Copy Field） */
    private final String sourceCol;
    /** 断言形态二：等于字面量（如 Copy Constant） */
    private final String expectVal;

    private VirtualAssert(String targetCol, String sourceCol, String expectVal) {
        this.targetCol = targetCol;
        this.sourceCol = sourceCol;
        this.expectVal = expectVal;
    }

    /** targetCol 值 == sourceCol 值（Copy Field 语义） */
    public static VirtualAssert equalsSourceCol(String targetCol, String sourceCol) {
        return new VirtualAssert(targetCol, sourceCol, null);
    }

    /** targetCol 值 == 字面量（Copy Constant / SubStr 固定截取等） */
    public static VirtualAssert equalsValue(String targetCol, String expectVal) {
        return new VirtualAssert(targetCol, null, expectVal);
    }

    public String getTargetCol() {
        return targetCol;
    }

    public String getSourceCol() {
        return sourceCol;
    }

    public String getExpectVal() {
        return expectVal;
    }
}
