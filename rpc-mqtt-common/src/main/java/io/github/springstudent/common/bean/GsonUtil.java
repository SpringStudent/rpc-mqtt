/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.springstudent.common.bean;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.List;

/**
 * json工具类
 *
 * @author ZhouNing
 **/
public class GsonUtil {
    // weak reference of com.google.gson.Gson, prevent throw exception when init
    private static volatile Object gsonCache = null;


    public static <T> T toJavaObject(String json, Type type) {
        return getGson().fromJson(json, type);
    }

    public static <T> List<T> toJavaList(String json, Class<T> clazz) {
        return getGson()
                .fromJson(json, TypeToken.getParameterized(List.class, clazz).getType());
    }

    public static String toJson(Object obj) {
        if (obj == null) {
            return null;
        } else {
            return getGson().toJson(obj);
        }
    }

    /**
     * 统一关闭 HTML 转义。Gson 默认 {@code escapeHtmlChars=true}，会把 {@code = & < > '} 五个字符
     * 序列化成「反斜杠 + u003d / u0026 / u003c / u003e / u0027」形式的 Unicode 转义——带查询串的 URL
     * 因此在报文与日志里看起来像乱码。
     *
     * <p>本工具的输出全部经 MQTT 交给 JSON 解析器，从不直接嵌进 HTML 页面，转义没有收益；
     * 关掉后报文更易读。反序列化不受影响（读端始终解码 Unicode 转义），
     * 转义与未转义两种报文解析出的对象完全相同，新旧版本可混跑。</p>
     *
     * @author ZhouNing
     **/
    private static Gson getGson() {
        if (gsonCache == null || !(gsonCache instanceof Gson)) {
            synchronized (GsonUtil.class) {
                if (gsonCache == null || !(gsonCache instanceof Gson)) {
                    gsonCache = new GsonBuilder().disableHtmlEscaping().create();
                }
            }
        }
        return (Gson) gsonCache;
    }
}
