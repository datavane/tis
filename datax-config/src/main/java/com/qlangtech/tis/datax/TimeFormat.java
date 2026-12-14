package com.qlangtech.tis.datax;

import com.qlangtech.tis.extension.DescriptorUseableShortComment;
import org.apache.commons.lang3.StringUtils;

import java.sql.Date;
import java.sql.Time;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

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

/**
 * 时间格式枚举，可直接作为 {@code FormFieldType.ENUM} 表单字段类型：
 * 实现 {@link DescriptorUseableShortComment} 后每个常量的中文说明会随下拉候选 help 下发
 * （label/val 恒为常量名，无需在 json 中手写 enum 数组）。
 *
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2023-02-23 13:31
 **/
public enum TimeFormat implements ITimeFormat, DescriptorUseableShortComment {
    yyyyMMdd_HH_mm_ss("yyyy-MM-dd HH:mm:ss") //
    , yyyyMMddHHmmss("yyyyMMddHHmmss") //
    , yyyyMMdd("yyyyMMdd") //
    , yyyy_MM_dd(DATA_FORMAT) //
    , yyyy_MM("yyyy-MM") //
    , yyyyMM("yyyyMM") //
    , yyyy_MM_dd_HH("yyyy-MM-dd HH") //
    , ISO_Week("YYYY-'W'ww");
    public static final ZoneId sysZoneId = ZoneOffset.systemDefault();
    /**
     * DateTimeFormatter 不保留原始 pattern，需要同时保存一份
     */
    public final String pattern;
    public final DateTimeFormatter timeFormatter;
    public static Long timestampForTest;

    TimeFormat(String pattern) {
        this.pattern = pattern;
        this.timeFormatter = DateTimeFormatter.ofPattern(pattern);
    }

    public static long getCurrentTimeStamp() {
        if (timestampForTest != null) {
            return timestampForTest;
        }
        //  Clock.systemDefaultZone().
        return Clock.system(sysZoneId).millis();
        //  return LocalDateTime.now().toInstant()
    }

    public String format(long epochMilli) {
        return this.ofInstant(epochMilli).format(this.timeFormatter);
    }

    public LocalDateTime ofInstant(long epochMilli) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), sysZoneId);
    }

    public String format(java.util.Date time) {
        return LocalDateTime.ofInstant(time.toInstant(), sysZoneId).format(this.timeFormatter);
    }

    /**
     * 各常量的一句中文说明，随 ENUM 下拉候选的 help 下发
     */
    @Override
    public String shortComment() {
        switch (this) {
            case yyyyMMdd_HH_mm_ss:
                return "日期时间（yyyy-MM-dd HH:mm:ss）";
            case yyyyMMddHHmmss:
                return "紧凑日期时间（yyyyMMddHHmmss）";
            case yyyyMMdd:
                return "紧凑日期（yyyyMMdd）";
            case yyyy_MM_dd:
                return "标准日期（yyyy-MM-dd），如 Paimon 按天分区";
            case yyyy_MM:
                return "按月（yyyy-MM）";
            case yyyyMM:
                return "按月紧凑（yyyyMM）";
            case yyyy_MM_dd_HH:
                return "按小时（yyyy-MM-dd HH）";
            case ISO_Week:
                return "按 ISO 周（2026-W51），如 Paimon 按周分区";
            default:
                return this.pattern;
        }
    }


    public static TimeFormat parse(String token) {

        for (TimeFormat f : TimeFormat.values()) {
            if (StringUtils.endsWithIgnoreCase(f.name(), token)) {
                return f;
            }
        }
        throw new IllegalStateException("illegal token:" + token);
    }

    public static void main(String[] args) {
        System.out.println(yyyyMMdd_HH_mm_ss.format(new java.util.Date()));
        // System.out.println(TimeFormat.yyyyMMddHHmmss.format(1709001500699l));
    }
}
