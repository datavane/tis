/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work is subject to the ASF license terms
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * limitations under the License.
 */
package com.qlangtech.tis.extension.model;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.qlangtech.tis.TIS;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.impl.PropertyType;
import com.qlangtech.tis.manage.common.CenterResource;
import com.qlangtech.tis.manage.common.HttpUtils;
import com.qlangtech.tis.trigger.util.JsonUtil;
import com.qlangtech.tis.util.DescriptorsJSON;
import com.qlangtech.tis.util.DescriptorsMeta;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 07a 设计 §3.2 硬规则 4 的前置 spike：验证「具体类继承具体类」的多态 Describable 候选机制
 * （AutoMode extends ReactMode，两者均为非 abstract 且各自持有 @TISExtension descriptor）。
 * <p>
 * 代码核验结论：全仓（main 源码）无此形态先例，{@code visitAncestorsClass} 合并路径只被
 * abstract→concrete（OpenAIModel → GPT6Astra/GPT6Luna）验证过。本 spike 用 test 源码 fixture
 * 镜像 ExecutionModeConfig 类层次逐项验证。
 * <p>
 * 断言维度（对应 07a §3.2 硬规则 3/4 与候选裁剪机制）：
 * <ol>
 *   <li>三候选齐全：父类 React 与子类 Auto descriptor 同时注册进候选集；</li>
 *   <li>宿主字段透传：modeConfig 字段（声明为抽象基类）的 applicableDescriptors 收齐三候选；</li>
 *   <li>GET 渲染：DescriptorsJSON 序列化线格式中嵌套候选含三 impl，Auto 候选渲染继承链全部字段；</li>
 *   <li>json 两层合并：AutoMode.json 只覆盖 maxSqlRuns，maxAgentTurns 从父类 ReactMode.json 继承。</li>
 * </ol>
 * <p>
 * 运行要求：需要 --add-opens（根 pom tis.test.argLine 已内置）；不走 BasicTestCase
 * （其 setFinalStatic modifiers hack 在 JDK17 已失效），按 TestTIS 先例直接 TIS.get()。
 *
 * @author 百岁 (baisui@qlangtech.com)
 * @date 2026/12/11
 */
public class TestExecutionModeSpikeConcreteExtendsConcrete {

    @Before
    public void setUp() throws Exception {
        CenterResource.setNotFetchFromCenterRepository();
        HttpUtils.addMockGlobalParametersConfig();
    }

    private static final String IMPL_PIPELINE = ExecutionModeSpikePlugin.PipelineMode.class.getName();
    private static final String IMPL_REACT = ExecutionModeSpikePlugin.ReactMode.class.getName();
    private static final String IMPL_AUTO = ExecutionModeSpikePlugin.AutoMode.class.getName();

    /**
     * 断言一（候选齐全性）：按抽象基类枚举 descriptor 候选，父类 React 与子类 Auto 的
     * descriptor 必须同时注册（{@code DescriptorExtensionList._load} 的
     * {@code describableType.isAssignableFrom(d.getT())} 判定）。
     */
    @Test
    public void testThreeCandidatesAllRegistered() {
        List<Descriptor> descs = TIS.get().getDescriptorList(ExecutionModeSpikePlugin.ExecutionModeSpikeBase.class)
                .stream().collect(Collectors.toList());

        List<String> impls = descs.stream()
                .map((d) -> d.clazz.getName()).sorted().collect(Collectors.toList());
        assertTrue("候选必须同时含 React(父) 与 Auto(子)，实际：" + impls,
                impls.contains(IMPL_REACT) && impls.contains(IMPL_AUTO));
        assertEquals("候选恰好 3 项（Pipeline/React/Auto），实际：" + impls, 3, impls.size());
    }

    /**
     * 断言二（宿主字段候选透传）：宿主 modeConfig 字段（类型声明为抽象基类）的
     * getApplicableDescriptors() 同样收齐三候选——前端多态子表单下拉的数据源。
     */
    @Test
    public void testHostFieldApplicableDescriptors() {
        ExecutionModeSpikePlugin.Host host = new ExecutionModeSpikePlugin.Host();
        PropertyType prop = host.getDescriptor().getPluginFormPropertyTypes().getSortedUseableProperties().stream()
                .filter((e) -> "modeConfig".equals(e.getKey()))
                .map((e) -> (PropertyType) e.getValue()).findFirst().orElse(null);
        assertNotNull("modeConfig property shall exist", prop);

        List<String> impls = prop.getApplicableDescriptors().stream()
                .map((d) -> d.clazz.getName()).sorted().collect(Collectors.toList());
        assertEquals(3, impls.size());
        assertTrue(impls.contains(IMPL_PIPELINE));
        assertTrue(impls.contains(IMPL_REACT));
        assertTrue(impls.contains(IMPL_AUTO));
    }

    /**
     * 断言三（GET 侧渲染）：DescriptorsJSON 渲染宿主 descriptor（序列化后的真实线格式），
     * 嵌套 describable 候选含三 impl，且 Auto 候选的表单渲染出继承链上的两个预算字段。
     */
    @Test
    public void testDescriptorsJSONNestedCandidates() {
        Map<String, JSONObject> candidates = loadNestedCandidates();
        assertTrue("嵌套候选必须含三 impl，实际键：" + candidates.keySet(),
                candidates.keySet().containsAll(List.of(IMPL_PIPELINE, IMPL_REACT, IMPL_AUTO)));

        // Auto 候选的表单必须渲染出继承链上的两个预算字段
        JSONObject autoJson = candidates.get(IMPL_AUTO);
        assertNotNull(autoJson);
        List<String> attrNames = attrNames(autoJson);
        assertTrue("Auto 候选表单须含继承的 maxAgentTurns，实际：" + attrNames, attrNames.contains("maxAgentTurns"));
        assertTrue("Auto 候选表单须含继承的 maxSqlRuns，实际：" + attrNames, attrNames.contains("maxSqlRuns"));
    }

    /**
     * 断言四（json 两层合并语义）：AutoMode.json 只覆盖 maxSqlRuns dftVal=4，
     * maxAgentTurns 从父类 ReactMode.json 继承 dftVal=6——
     * visitAncestorsClass 合并（父→子，子类同名 key 覆盖）在 concrete-extends-concrete 下成立。
     */
    @Test
    public void testJsonMergeInheritAndOverride() {
        assertDftVal(IMPL_REACT, "maxAgentTurns", 6);
        assertDftVal(IMPL_REACT, "maxSqlRuns", 5);
        assertDftVal(IMPL_AUTO, "maxAgentTurns", 6);  // 父类 json 继承
        assertDftVal(IMPL_AUTO, "maxSqlRuns", 4);     // 子类 json 覆盖
    }

    // ===================================================================
    //  helpers
    // ===================================================================

    /**
     * 从宿主 descriptor 渲染的线格式（序列化后再反解析——内存态 attrs 是 JSONAttrVal
     * 包装对象，直接 getJSONObject 取不到）取 modeConfig 嵌套的 {impl: descJson} 候选表。
     */
    private Map<String, JSONObject> loadNestedCandidates() {
        DescriptorsMeta meta = DescriptorsJSON.desc(ExecutionModeSpikePlugin.Host.class);
        JSONObject wire = JSONObject.parseObject(JsonUtil.toString(meta));

        // spike 产出：完整线格式快照（供 M2 编写断言与前端联调参考）
        System.out.println("===== host desc wire json =====");
        System.out.println(JsonUtil.toString(wire));

        JSONObject hostJson = wire.getJSONObject(ExecutionModeSpikePlugin.Host.class.getName());
        assertNotNull(hostJson);

        JSONObject nested = findNestedDescribable(hostJson, "modeConfig");
        assertNotNull("modeConfig 应渲染为嵌套 describable", nested);

        JSONObject descriptors = nested.getJSONObject("descriptors");
        assertNotNull("modeConfig 嵌套层应含 descriptors 键，实际：" + nested.keySet(), descriptors);

        Map<String, JSONObject> candidates = new HashMap<>();
        for (Map.Entry<String, Object> e : descriptors.entrySet()) {
            if (e.getValue() instanceof JSONObject) {
                candidates.put(e.getKey(), (JSONObject) e.getValue());
            }
        }
        return candidates;
    }

    private void assertDftVal(String implFQCN, String attrName, Integer expected) {
        Map<String, JSONObject> candidates = loadNestedCandidates();
        JSONObject descJson = candidates.get(implFQCN);
        assertNotNull("desc json of " + implFQCN + " shall exist", descJson);
        Integer dftVal = findDftVal(descJson, attrName);
        assertNotNull(implFQCN + "." + attrName + " 的 dftVal 未渲染", dftVal);
        assertEquals(implFQCN + "." + attrName + " dftVal", expected, dftVal);
    }

    private Integer findDftVal(JSONObject descJson, String attrName) {
        JSONArray attrs = descJson.getJSONArray("attrs");
        if (attrs == null) {
            return null;
        }
        for (Object attrObj : attrs) {
            JSONObject attr = (JSONObject) attrObj;
            if (attrName.equals(attr.getString("key"))) {
                JSONObject eprops = attr.getJSONObject("eprops");
                if (eprops != null) {
                    return eprops.getInteger("dftVal");
                }
            }
        }
        return null;
    }

    private List<String> attrNames(JSONObject descJson) {
        return descJson.getJSONArray("attrs").stream()
                .map((a) -> ((JSONObject) a).getString("key"))
                .collect(Collectors.toList());
    }

    /** 线格式中嵌套 describable 形态：modeConfig 属性对象内含 descriptors 键 */
    private JSONObject findNestedDescribable(JSONObject hostJson, String fieldName) {
        JSONArray attrs = hostJson.getJSONArray("attrs");
        for (Object attrObj : attrs) {
            JSONObject attr = (JSONObject) attrObj;
            if (fieldName.equals(attr.getString("key"))) {
                return attr;
            }
        }
        return null;
    }
}
