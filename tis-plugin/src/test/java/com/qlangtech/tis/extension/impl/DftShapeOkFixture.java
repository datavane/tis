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
package com.qlangtech.tis.extension.impl;

import com.qlangtech.tis.plugin.annotation.FormField;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.plugin.annotation.FormFieldType;

import java.util.List;

/**
 * {@link TestEnumFieldModeDftValAssert} 用 fixture：multiple+数组 dftVal、单选+标量 dftVal
 * 两个合法组合，构建期照常通过。资源见同名 json。
 */
public class DftShapeOkFixture implements Describable<DftShapeOkFixture> {

    @FormField(ordinal = 0, type = FormFieldType.ENUM, validate = {})
    public List<String> multiVals;

    @FormField(ordinal = 1, type = FormFieldType.ENUM, validate = {})
    public String singleVal;
}
