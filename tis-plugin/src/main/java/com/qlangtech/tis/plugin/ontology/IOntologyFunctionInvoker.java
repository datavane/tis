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

package com.qlangtech.tis.plugin.ontology;

import java.util.Map;

/**
 * Ontology Function 运行时调用接口。
 *
 * <p>抽象「运行期其他组件真实调用一个 ontology function」的接缝，典型调用方：
 * ontology action 的 {@code FunctionActionType.executeActionRule}、workshop 变量计算
 * ({@code VariableComputationService})、后续 ChatBI 工具化等。
 *
 * <p><b>调用契约</b>：
 * <ul>
 * <li>{@code params} 的 key = 函数参数定义（第二步骤 {@code FunctionParamsSpec.inputParameters}）
 * 中声明的参数名；值为对应实参，可以为 {@code null}（「未绑定」是合法中间态）。</li>
 * <li>实现语言为 Groovy 时，实现代码是动态编译类（继承
 * {@code AdapterOntologyFunctionInvoker}）中 {@code invoke(Map<String,Object> params)}
 * 方法的<b>方法体</b>：形参经 {@code params} map 访问（{@code params.形参名} /
 * {@code params['形参名']}，缺失键取值为 {@code null}），方法体尾表达式的值即返回值。</li>
 * <li>返回值类型遵循 {@code FunctionParamsSpec.returnType} 定义。</li>
 * <li>超时/异步等执行策略由调用方负责（如 action 规则的 {@code timeoutSeconds}/{@code async}），
 * 本接口只承载同步求值语义。</li>
 * </ul>
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/12
 * @see OntologyFunction
 */
public interface IOntologyFunctionInvoker {

    /**
     * 以给定实参执行函数，返回遵循 returnType 定义的返回值
     *
     * @param params 形参名 → 实参 映射，可为空 map
     * @return 函数执行结果
     * @throws IllegalStateException 函数体为空等不可执行状态
     */
    Object invoke(Map<String, Object> params);
}
