package io.github.springstudent.common.filter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * RPC 调用上下文：既作为报文字段（{@code RpcMqttPayLoad#attributes}）的载体，
 * 也作为当前线程的上下文（{@link #getContext()}）。
 * <p>
 * 两个使用约定：
 * <ul>
 *     <li>由 payload 通过 {@code getRpcMqttContext()} 创建的上下文，其 attributes 与报文
 *     共用同一个 Map。因此写入的内容会随请求/响应一起序列化传输，只应放可 JSON 序列化的对象。</li>
 *     <li>作为线程上下文使用时，绑定与恢复由 filter 负责（见
 *     {@code ClientContextFilter}/{@code ServerContextFilter}），业务代码不要自己 remove。</li>
 * </ul>
 *
 * @author ZhouNing
 * @date 2025/7/28 13:59
 **/
public class RpcMqttContext {
    private static final ThreadLocal<RpcMqttContext> context = ThreadLocal.withInitial(RpcMqttContext::new);

    private Map<String, Object> attributes = new ConcurrentHashMap<String, Object>(4);

    private Object data;

    private transient Consumer<Object> dataSetter;

    public RpcMqttContext() {
    }

    public RpcMqttContext(Map<String, Object> attributes, Object data, Consumer<Object> dataSetter) {
        if (attributes != null) {
            this.attributes = attributes;
        }
        this.data = data;
        this.dataSetter = dataSetter;
    }

    public Object getAttribute(Class<?> clazz) {
        return attributes.get(clazz.getName());
    }

    public Object setAttribute(Object obj) {
        return attributes.put(obj.getClass().getName(), obj);
    }

    public Object getAttribute(String attrName) {
        return attributes.get(attrName);
    }

    public Object setAttribute(String name, Object obj) {
        if (obj != null) {
            return attributes.put(name, obj);
        }
        return null;
    }

    public void setAttributes(Map<String, Object> map) {
        if (map != null) {
            this.attributes.putAll(map);
        }
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public Object removeAttribute(String key) {
        return attributes.remove(key);
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
        if (dataSetter != null) {
            dataSetter.accept(data);
        }
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        builder.append("RpcMqttContext [attributes=");
        builder.append(attributes);
        builder.append(", data=");
        builder.append(data);
        builder.append("]");
        return builder.toString();
    }

    public static RpcMqttContext getContext() {
        return context.get();
    }

    public static void setContext(RpcMqttContext rpcMqttContext) {
        context.set(rpcMqttContext);
    }

    public static void removeContext() {
        context.remove();
    }
}
