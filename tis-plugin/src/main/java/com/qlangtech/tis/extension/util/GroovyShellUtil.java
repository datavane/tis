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

package com.qlangtech.tis.extension.util;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.qlangtech.tis.extension.Describable;
import com.qlangtech.tis.extension.Descriptor;
import com.qlangtech.tis.extension.util.impl.DefaultGroovyShellFactory;
import groovy.lang.GroovyShell;
import groovy.lang.Script;

import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2024-01-12 09:20
 **/
@SuppressWarnings("all")
public class GroovyShellUtil {
    public final static ThreadLocal<Descriptor> descriptorThreadLocal = new ThreadLocal<>();
    public final static ThreadLocal<Map<Class<? extends Descriptor>, Describable>> pluginThreadLocal
            = new ThreadLocal<Map<Class<? extends Descriptor>, Describable>>() {
        @Override
        protected Map<Class<? extends Descriptor>, Describable> initialValue() {
            return new ConcurrentHashMap<>();
        }
    };
    private static CustomerGroovyClassLoader loader;
    private static GroovyShell shell;
    private static LoadingCache<String, Script> scriptCache;

    public static Class<?> loadMyClass(String className, String script) {
        try {
            return getGroovyLoader().loadMyClass(className, script);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 逐出共享 Groovy 类加载器类缓存中指定 FQCN 的编译产物（如 ontology function 实现代码
     * 更新后清除旧的动态编译类）。缓存中无该条目时静默返回。
     */
    public static void evictCachedClass(String fqcn) {
        getGroovyLoader().evictCachedClass(fqcn);
    }

    public static LoadingCache<String, Script> getScriptCache() {
        if (scriptCache == null) {
            synchronized (GroovyShellUtil.class) {
                if (scriptCache == null) {
                    scriptCache
                            = CacheBuilder.newBuilder().build(new CacheLoader<String, Script>() {
                        @Override
                        public Script load(String key) throws Exception {
                            Script parse = getGroovyShell().parse(key);
                            return parse;
                        }
                    });
                }
            }
        }
        return scriptCache;
    }

    private static GroovyShell getGroovyShell() {
        if (shell == null) {
            synchronized (GroovyShellUtil.class) {
                if (shell == null) {
//                    shell = new GroovyShell(new ClassLoader(GroovyShellEvaluate.class.getClassLoader()) {
//                        @Override
//                        protected Class<?> findClass(String name) throws ClassNotFoundException {
//                            return TIS.get().getPluginManager().uberClassLoader.findClass(name);
//                        }
//                    });
                    shell = getGroovyShellFactory().createGroovyShell();
                }
            }
        }
        return shell;
    }

    private static GroovyShellFactory shellFactory;

    public  static GroovyShellFactory getGroovyShellFactory() {

        if (shellFactory == null) {
            ServiceLoader<GroovyShellFactory> shellFactoryLoader = ServiceLoader.load(GroovyShellFactory.class);
            for (GroovyShellFactory f : shellFactoryLoader) {
                return shellFactory = f;
            }
            return shellFactory = new DefaultGroovyShellFactory();
        }


        return shellFactory;
    }

    private static CustomerGroovyClassLoader getGroovyLoader() {
        if (loader == null) {
            synchronized (GroovyShellUtil.class) {
                if (loader == null) {
                    loader = getGroovyShellFactory().createGroovyLoader();
                }
            }
        }
        return loader;
    }

    public static <T extends Describable<T>> void setPlugin(T plugin) {
        Map<Class<? extends Descriptor>, Describable> pluginThreadLocal =
                GroovyShellUtil.pluginThreadLocal.get();
        pluginThreadLocal.put(plugin.getDescriptor().getClass(), plugin);
    }
}
