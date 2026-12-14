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
package com.qlangtech.tis.extension;

/**
 * 枚举/插件的一句话功能说明接口。实现者（通常是枚举常量集）的说明会随下拉候选项的
 * help 下发，前端以注释形式展示在选项旁。
 * <p>
 * 本接口原位于 tis-plugin，因 datax-config 模块中的枚举（如 {@code com.qlangtech.tis.datax.TimeFormat}）
 * 需要作为 ENUM 表单字段类型使用且模块依赖方向是 tis-plugin → datax-config，故下沉到本模块；
 * {@code com.qlangtech.tis.extension} 包在 datax-config / tis-manage-pojo / tis-plugin 间本就是
 * 跨模块分包（IPropertyType 先例），同包搬移对既有引用方零改动。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/5/19
 */
public interface DescriptorUseableShortComment {

    /**
     * 生成一句话descriptor的功能说明，最终会显示在前端页面中，让使用者更加直观地了解该该插件的功能
     *
     * @return
     */
    public String shortComment();
}
