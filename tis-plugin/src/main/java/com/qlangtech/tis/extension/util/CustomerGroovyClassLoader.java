/**
 *   Licensed to the Apache Software Foundation (ASF) under one
 *   or more contributor license agreements.  See the NOTICE file
 *   distributed with this work for additional information
 *   regarding copyright ownership.  The ASF licenses this file
 *   to you under the Apache License, Version 2.0 (the
 *   "License"); you may not use this file except in compliance
 *   with the License.  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package com.qlangtech.tis.extension.util;

import com.qlangtech.tis.TIS;
import groovy.lang.GroovyClassLoader;
import org.codehaus.groovy.control.CompilationUnit;
import org.codehaus.groovy.control.Phases;
import org.codehaus.groovy.control.SourceUnit;

/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2024-01-12 10:02
 **/
public final class CustomerGroovyClassLoader extends GroovyClassLoader {
    public CustomerGroovyClassLoader(ClassLoader parent) {
        super(new ClassLoader(parent) {
                  @Override
                  protected Class<?> findClass(String name) throws ClassNotFoundException {
                      return TIS.get().getPluginManager().uberClassLoader.findClass(name);
                  }
              }
        );
    }

    /**
     * 编译脚本并将产物逐个写入类缓存，返回本源码单元的主类（外层类）——
     * 调用方无需再走 {@code loadClass(pkg, className)} 二次查缓存。
     *
     * <p>主类判定：编译产物按模块声明序生成，外层类最先；嵌套/合成类名必含 {@code $}，
     * 故取第一个不含 {@code $} 的类，兜底取首个产物。
     */
    /**
     * 逐出类缓存中指定 FQCN 的编译产物（如 ontology function 实现代码更新后，将其旧的
     * 动态编译类从本共享类加载器的类缓存中移除）。缓存中无该条目时静默返回。
     */
    public void evictCachedClass(String fqcn) {
        if (fqcn != null && !fqcn.isEmpty()) {
            this.removeClassCacheEntry(fqcn);
        }
    }

    @SuppressWarnings("all")
    public Class<?> loadMyClass(String name, String script) throws Exception {
        CompilationUnit unit = new CompilationUnit(this);
        SourceUnit su = unit.addSource(name, script);
        ClassCollector collector = createCollector(unit, su);
        unit.setClassgenCallback(collector);
        unit.compile(Phases.CLASS_GENERATION);
        Class<?> mainClass = null;
        for (Object o : collector.getLoadedClasses()) {
            Class<?> c = (Class<?>) o;
            setClassCacheEntry(c);
            if (mainClass == null && !c.getName().contains("$")) {
                mainClass = c;
            }
        }
        return (mainClass != null) ? mainClass : (Class<?>) collector.getLoadedClasses().iterator().next();
    }
}
