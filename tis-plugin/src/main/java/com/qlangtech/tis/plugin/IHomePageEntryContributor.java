package com.qlangtech.tis.plugin;

import com.alibaba.fastjson.JSONObject;

/**
 * 首页入口贡献者 —— manipulate 插件实例（如 Workshop Module）借此把自己在
 * 系统首页的进入链接贡献到首页入口列表（前端 root-welcome-component 的 nz-list）。
 *
 * <p>收集端在 UserAction#doGetUserInfo：随 get_user_info 的 bizresult（键
 * {@code homePageEntries}）一并下发，前端首页不必再为入口列表单独发一次 REST 请求。
 * 遍历本体域的 manipulate 插件实例时以 {@code instanceof} 识别贡献者 —— 与
 * {@link com.qlangtech.tis.datax.IManipulateStatus} 同一套「core 定义接口、插件实现、
 * core 收集」的装配方式，core 不感知任何具体插件类型。
 *
 * @see com.qlangtech.tis.plugin.ontology.OntologyDomain#collectHomePageEntries
 */
public interface IHomePageEntryContributor {

    /**
     * 贡献一个首页入口项。
     *
     * @param ontologyDomain 本实例所属本体域的名称（收集端遍历时提供，是权威值 ——
     *                       实例自身的归属字段在存量数据上可能缺省）
     * @return 入口项；返回 null 表示本实例不展示（如展示开关关闭）
     */
    Entry toHomePageEntry(String ontologyDomain);

    /**
     * 首页入口项（不可变数据载体）。{@code url} 是前端路由（形如
     * "/ontology/falcon/workshop/demo/page/9b04bab0-555b-415b-bea3-9556c8caa7a6"），
     * 由前端 routerLink 直接消费。
     */
    record Entry(String name, String domain, String description, String url) {

        public JSONObject toJSON() {
            JSONObject json = new JSONObject();
            json.put("name", this.name);
            json.put("domain", this.domain);
            json.put("description", this.description);
            json.put("url", this.url);
            return json;
        }
    }
}
